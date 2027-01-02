package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.{Document, Siblings, Stretch, WikiSyntax, Wikitext}

import Problem.Kind

/** Reads the pages that are put into others, and keeps each as long as its text stays the same. */
private[expand] final class TemplateCache(syntax: WikiSyntax):

  private val documents = ConcurrentHashMap[PageTitle, Document]()

  def read(title: PageTitle, text: String): Document =
    val written = Siblings.readFrom(text)
    Option(documents.get(title))
      .filter(_.source == written)
      .getOrElse:
        val document = Wikitext.parseTranscluded(written, syntax)
        documents.put(title, document)
        document

/** The page that a call reached, over redirects, and what it puts in; `None` when there is none. */
private[expand] final case class Reached(name: PageTitle, page: Option[Document])

/** The pages that one expansion asks for, each of them once. */
private[expand] final class Templates(
    source: PageSource,
    cache: TemplateCache,
    site: ExpansionSite,
    titles: Titles,
    messages: Messages,
    limits: Limits
):
  /** What the source told of each page: it is asked once, so all that is put in is of one time. */
  private val answers = mutable.Map.empty[PageTitle, Option[PageAnswer]]
  private val reached = mutable.Map.empty[PageTitle, Reached]
  private val asked = mutable.Map.empty[PageTitle, Boolean]
  private val pages = mutable.Map.empty[PageTitle, Option[RevisionId]]
  private val sizes = mutable.Map.empty[PageTitle, Long]
  private val made = mutable.Map.empty[PageTitle, Option[LastRevision]]
  private val guarded = mutable.Map.empty[PageTitle, Vector[OwnProtection]]
  private val disambiguations = mutable.Map.empty[PageTitle, Boolean]
  private val categories = mutable.Map.empty[PageTitle, Option[CategorySize]]
  private val works = mutable.Map.empty[PageTitle, Option[ScansOf]]
  private val languages = mutable.Map.empty[PageTitle, Option[String]]

  /** Those of which the source was told what they call. */
  private val callsTold = mutable.Set.empty[PageTitle]
  private val ids = mutable.Map.empty[PageTitle, PageId]
  private val models = mutable.Map.empty[PageTitle, String]
  private val told = mutable.LinkedHashMap.empty[FileName, FileAnswer]

  /** Those of [[told]] that count among the files of the page. */
  private val ofPage = mutable.Set.empty[FileName]
  private val missing = mutable.Set.empty[PageTitle]
  private val notKnown = mutable.Set.empty[PageTitle]

  /** Those of [[notKnown]] of which the source does not know whether they are there. */
  private val notKnownToBe = mutable.Set.empty[PageTitle]

  /** The tables of Commons, by their names there: a page of the wiki may be called the same. */
  private val tables = mutable.Map.empty[TitleText, Option[RevisionId]]
  private val missingTables = mutable.Set.empty[TitleText]
  private val entities = mutable.Set.empty[EntityUse]

  /** Those of [[guarded]] about which another question does not count. */
  private val protectionRead = mutable.Set.empty[PageTitle]
  // scalafix:off DisableSyntax.var
  private var readsItself = false
  private var counted: Option[Option[SiteInfo.Numbers]] = None

  /** The files that the page asks about by itself, until the first of them is needed. */
  private var expected = Vector.empty[FileName]
  private var ahead = Map.empty[FileName, FileAnswer]

  /** How many characters of texts were read for what they call, before they were put in. */
  private var readAhead = 0L

  /** What was asked about before it is needed: [[answers]] has it once it is. */
  private var pagesAhead = Map.empty[PageTitle, Option[PageAnswer]]
  // scalafix:on DisableSyntax.var

  def used(readsTime: Boolean, clockOffset: Option[ZoneOffset]): Used =
    Used(
      pages.toMap,
      missing.toSet,
      asked.keySet.toSet,
      notKnown.toSet,
      readsTime,
      tables.toMap,
      missingTables.toSet,
      readsItself,
      entities.toSet,
      sizes.keySet.toSet ++ made.keySet,
      guarded.keySet.toSet,
      counted.isDefined,
      disambiguations.keySet.toSet,
      categories.keySet.toSet,
      works.keySet.toSet,
      clockOffset
    )

  /** Keeps that the page took this of Wikidata. */
  def uses(use: EntityUse): Unit = entities += use

  /** Whether `title` is there, when that is known already: also of one that was put in. */
  def known(title: Title): Option[Boolean] =
    val name = titles.pageTitle(title)
    asked
      .get(name)
      .orElse(Option.when(pages.contains(name))(true))
      .orElse(Option.when(missing(name))(false))
      .orElse(answers.get(name).flatten.map(_ != PageAnswer.Missing))

  /** Whether `title` is there. */
  def ask(title: Title): Boolean =
    val name = titles.pageTitle(title)
    if notKnownToBe(name) then notKnownTo(name)
    val isThere = source
      .exist(Vector(name))
      .getOrElse(
        name, {
          notKnownToBe += name
          notKnownTo(name)
        }
      )
    asked(name) = isThere
    isThere

  /** The number of the page `title`, which is there. */
  def id(title: Title): PageId =
    val name = titles.pageTitle(title)
    ids.getOrElseUpdate(name, source.ids(Vector(name)).getOrElse(name, notKnownTo(name)))

  /** What the page `title`, which is there, holds. */
  def model(title: Title): String =
    val name = titles.pageTitle(title)
    models.getOrElseUpdate(name, source.models(Vector(name)).getOrElse(name, notKnownTo(name)))

  /** Whether there is the file that `title` names, one of `Media:`. */
  def askForFile(title: Title): Boolean =
    val name = titles.pageTitle(title)
    asked.getOrElse(
      name, {
        val file = FileName(title.text.value)
        val isThere = source.filesExist(Vector(file)).getOrElse(file, notKnownTo(name))
        asked(name) = isThere
        isThere
      }
    )

  /** Tells which files the page may ask about by [[fileOfAddress]]. */
  def expect(files: Vector[FileName]): Unit = expected = files.distinct

  /** What is known of the file that `title` names, one of `Media:`; `None` when it is missing. */
  def file(title: Title): Option[FileFacts] =
    ofPage += FileName(title.text.value)
    factsOf(title)

  /** The same for a page that only gives the address of the file. */
  def fileOfAddress(title: Title): Option[FileFacts] =
    if expected.nonEmpty then
      ahead = source.files(expected.filterNot(told.contains))
      expected = Vector.empty
    factsOf(title)

  private def factsOf(title: Title): Option[FileFacts] =
    val file = FileName(title.text.value)
    told.getOrElseUpdate(file, tellOf(title, file)) match
      case FileAnswer.Found(facts) => Some(facts)
      case FileAnswer.Missing      => None

  /** A source may tell only whether a file is there: then a missing one is known all the same. */
  private def tellOf(title: Title, file: FileName): FileAnswer =
    val name = titles.pageTitle(title)
    val answer =
      if asked.get(name).contains(false) then FileAnswer.Missing
      else
        ahead
          .get(file)
          .orElse(source.files(Vector(file)).get(file))
          .getOrElse(if askForFile(title) then notKnownTo(name) else FileAnswer.Missing)
    asked(name) = answer != FileAnswer.Missing
    answer

  /** The files that were asked about, in that order. */
  def files: Vector[ToldFile] =
    told.iterator.map((name, answer) => ToldFile(name, answer, ofPage(name))).toVector

  /** The JSON of the table `title` of Commons, `None` when there is none. */
  def data(title: TitleText): Option[String] =
    source.data(Vector(title)).get(title) match
      case Some(PageAnswer.Found(text, revision)) =>
        tables(title) = revision
        Some(text)
      case Some(PageAnswer.Missing) =>
        missingTables += title
        None
      case None => notKnownTo(PageTitle(s"${Templates.Data}:${title.value}"))

  private def notKnownTo(name: PageTitle): Nothing =
    notKnown += name
    throw Unsupported(Kind.PageNotKnown(name))

  /** Whether nothing is asked any more for the newest revision of `title`. */
  def isRead(title: Title): Boolean =
    val name = titles.pageTitle(title)
    answers.contains(name) || sizes.contains(name) || made.contains(name)

  /** The bytes of the newest text of `title`, 0 when there is no such page. */
  def size(title: Title): Long =
    val name = titles.pageTitle(title)
    if answers.contains(name) then answer(title).map(_.size).getOrElse(notKnownTo(name))
    else
      sizes.getOrElseUpdate(
        name,
        if title.ns.value < Namespace.Main.value then 0L
        else source.sizes(Vector(name)).getOrElse(name, notKnownTo(name))
      )

  /** Counts `title` among the pages that were asked for their `size`, which is known. */
  def sized(title: Title, size: Long): Long = sizes.getOrElseUpdate(titles.pageTitle(title), size)

  /** The number of the newest revision of `title`, `None` when there is no such page. */
  def revision(title: Title): Option[RevisionId] =
    val name = titles.pageTitle(title)
    answer(title) match
      case Some(PageAnswer.Found(_, Some(id))) => Some(id)
      case Some(PageAnswer.Missing)            => None
      case _                                   => notKnownTo(name)

  /** When the newest revision of `title` was saved and by whom, `None` when there is no such page.
    */
  def lastRevision(title: Title): Option[LastRevision] =
    val name = titles.pageTitle(title)
    made.getOrElseUpdate(
      name,
      if title.ns.value < Namespace.Main.value || known(title).contains(false) then None
      else
        source
          .revisions(Vector(name))
          .get(name)
          .orElse(if ask(title) then notKnownTo(name) else None)
    )

  /** Whether [[protections]] of `title` are known. */
  def isProtectionRead(title: Title): Boolean = protectionRead(titles.pageTitle(title))

  /** Keeps that MediaWiki would have read it by now. */
  def readProtection(title: Title): Unit = protectionRead += titles.pageTitle(title)

  /** The protections of `title`, which may be no page that is there. */
  def protections(title: Title): Vector[OwnProtection] =
    val name = titles.pageTitle(title)
    guarded.getOrElseUpdate(
      name,
      source.protections(Vector(name)).getOrElse(name, notKnownTo(name))
    )

  /** Whether `title` is a page of disambiguation, or leads to one. */
  def isDisambiguation(title: Title): Boolean =
    val name = titles.pageTitle(title)
    disambiguations.getOrElseUpdate(
      name,
      source.disambiguations(Vector(name)).getOrElse(name, notKnownTo(name))
    )

  /** How many pages the category `title` has; asked for once. */
  def categorySize(title: Title): Option[CategorySize] =
    val name = titles.pageTitle(title)
    val size = categories.getOrElseUpdate(name, source.categorySizes(Vector(name)).get(name))
    if size.isEmpty then notKnown += name
    size

  /** The scans of the work whose index page is `index`; asked for once. */
  def scans(index: Title): Option[ScansOf] =
    val name = titles.pageTitle(index)
    val scans = works.getOrElseUpdate(name, source.scans(name))
    if scans.isEmpty then notKnown += name
    scans

  /** The languages of those of `all`, scans, of which the source knows them; asked for once. */
  def scanLanguages(all: Vector[PageTitle]): Map[PageTitle, String] =
    val left = all.distinct.filterNot(languages.contains)
    if left.nonEmpty then
      val found = source.scanLanguages(left)
      languages ++= left.map(name => name -> found.get(name))
    all.flatMap(name => languages(name).map(name -> _)).toMap

  /** Asks at once about `all`, which the page is to put in, and those `beside` them, and tells the
    * source what the former call: of each once, and of no more than the page has room for.
    */
  def expectPutIn(all: Vector[PageTitle], beside: Vector[PageTitle]): Unit =
    expectPages(all ++ beside)
    // An iterator, so that none is read after those that are too long together.
    val calls = all.iterator
      .takeWhile(_ => readAhead <= limits.includeBytes)
      .filter(callsTold.add)
      .flatMap(callsOf)
      .toVector
    if calls.nonEmpty then source.expectCalled(calls)

  private def callsOf(name: PageTitle): Option[(PageTitle, Vector[PageTitle])] =
    for
      title <- titles.parsed(name)
      case PageAnswer.Found(text, _) <- answers.getOrElse(name, pagesAhead.get(name).flatten)
      body = putInOf(title, text)
      _ = readAhead += body.length
      // The page reads the same document later.
      called = cache.read(name, body).templates.flatMap(_.title)
      if called.nonEmpty
    yield name -> called.distinct

  /** Asks at once about all of `all` that are not known. */
  private def expectPages(all: Vector[PageTitle]): Unit =
    val left = all.distinct.filterNot(name => answers.contains(name) || pagesAhead.contains(name))
    if left.nonEmpty then
      val found = source.pages(left)
      pagesAhead = pagesAhead ++ left.map(name => name -> found.get(name))

  private def answerTo(name: PageTitle): Option[PageAnswer] =
    answers.getOrElseUpdate(
      name,
      pagesAhead.getOrElse(name, source.pages(Vector(name)).get(name))
    )

  /** What the wiki counts; asked for once. */
  def numbers: Option[SiteInfo.Numbers] =
    val told = counted.getOrElse(source.numbers)
    counted = Some(told)
    told

  /** What `{{title}}` puts in, a page called `name` (`Parser::getTemplateDom`). */
  def template(title: Title, name: PageTitle): Reached =
    reached.getOrElse(
      name, {
        val found = follow(title, name, Templates.Redirects)
        reached(name) = found
        found
      }
    )

  /** `from` is the page before `title`, for which it stays when `title` is not there. */
  @tailrec private def follow(title: Title, from: PageTitle, redirects: Int): Reached =
    val name = titles.pageTitle(title)
    putIn(title, name).orElse(message(title)) match
      case None       => Reached(from, None)
      case Some(text) =>
        redirect(text).filter(_ => redirects > 0) match
          case Some(target) if target.interwiki.isDefined => Reached(name, None)
          case Some(target)                               => follow(target, name, redirects - 1)
          case None => Reached(name, Some(cache.read(name, text)))

  /** What the source knows of the page `title`, `None` when it does not know about it. */
  def answer(title: Title): Option[PageAnswer] =
    val name = titles.pageTitle(title)
    val known = answerTo(name)
    known match
      case Some(PageAnswer.Found(_, revision)) => pages(name) = revision
      case Some(PageAnswer.Missing)            => missing += name
      case None                                => notKnown += name
    known

  /** The text of the page `title`, called `name`, a redirect's own too. */
  def source(title: Title, name: PageTitle): Option[String] = textOf(title, name)

  /** The text of the page itself, called `name`, as the source has it: a page is no template of its
    * own for that (`TitleLibrary::getContentInternal`).
    */
  def ownSource(name: PageTitle): Option[String] =
    readsItself = true
    answerTo(name) match
      case Some(PageAnswer.Found(text, _)) => Some(text)
      case Some(PageAnswer.Missing)        => None
      case None                            => notKnownTo(name)

  /** The page that `text` is only a redirect to. */
  def redirect(text: String): Option[Title] =
    titles
      .redirect(text, site.syntax)
      .map((target, _) => target.copy(fragment = None))
      .filterNot(Templates.isUnsafe)

  /** What `title` puts in: of a scan only its text, not what stands above and below it. */
  private def putIn(title: Title, name: PageTitle): Option[String] =
    textOf(title, name).map(putInOf(title, _))

  private def putInOf(title: Title, text: String): String =
    if site.scanSpaces.exists(_.scans == title.ns) then ScanText.of(text).body else text

  private def textOf(title: Title, name: PageTitle): Option[String] =
    if title.ns.value < Namespace.Main.value then None
    else
      answerTo(name) match
        case Some(PageAnswer.Found(text, revision)) =>
          pages(name) = revision
          Some(text)
        case Some(PageAnswer.Missing) =>
          missing += name
          None
        case None => notKnownTo(name)

  /** A message that no page of the wiki changes still has its text. */
  private def message(title: Title): Option[String] =
    if title.ns != Namespace.MediaWiki then None
    else
      val key = Messages.keyOf(title.text.value)
      messages(key) match
        case Some(MessageAnswer.Found(text))                               => Some(text)
        case Some(MessageAnswer.Missing) if !Messages.mayBeOfLanguage(key) => None
        case _ => throw Unsupported(Kind.MessageNotKnown(key))

private[wikitext] object Templates:

  /** The namespace of tables, on Commons. */
  private val Data = "Data"

  /** Special pages that no redirect leads to (`$wgInvalidRedirectTargets`), by their English names.
    */
  private val Unsafe =
    Set("userlogout", "logout", "filepath", "mypage", "mytalk", "redirect", "mylog", "mylogs")

  private def isUnsafe(title: Title): Boolean =
    title.ns == Namespace.Special &&
      Unsafe(Stretch.lowerCase(title.text.value.takeWhile(_ != '/')))

  /** How many redirects MediaWiki follows before it takes the text it has reached. */
  private val Redirects = 2
