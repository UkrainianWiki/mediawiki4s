package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.{Matcher, Pattern}

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.PlainTree
import ua.org.wikimedia.mediawiki4s.wikitext.html.files.PageFiles

/** The links of a page that wait until all of them are asked about at once (`LinkHolderArray`). A
  * comment stands for each in the text: a page cannot write one.
  */
final private[html] class LinkHolders(
    site: ExpansionSite,
    rules: LinkRules,
    titles: Titles,
    source: PageSource,
    page: PageTitle
):

  import LinkHolders.*

  val notices: Notices = Notices(site.messages)
  private val html = LinkHtml(site, rules, titles, notices)
  private val named = mutable.LinkedHashSet.empty[PageTitle]
  private val elsewhere = mutable.LinkedHashSet.empty[WikiLink]
  private val held = mutable.ArrayBuffer.empty[Held]
  private var isApart = false // scalafix:ok DisableSyntax.var
  private val problems = mutable.LinkedHashSet.empty[Met]
  private val asked = mutable.Set.empty[PageTitle]
  private val notKnown = mutable.Set.empty[PageTitle]
  private val notListed = mutable.LinkedHashSet.empty[Kind]

  /** What stands for a link to `title` with `inside` in it, the page's one of number `number`. */
  def add(title: Title, inside: String, number: Int): String =
    record(title)
    held += Held(title, inside, number, isApart)
    s"<!--LINK'\" ${held.size - 1}-->"

  /** Counts `title` among the pages that the page leads to, of this wiki or of another. */
  def record(title: Title): Unit =
    title.interwiki.foreach(prefix => elsewhere += WikiLink(prefix, title.text))
    if isHere(title) && title.text.value.nonEmpty then
      // `[[Media:A.jpg]]` leads to a file.
      val page = if title.ns == Namespace.Media then title.copy(ns = Namespace.File) else title
      named += titles.pageTitle(page): Unit

  /** The same for the link of a picture, which no later step asks about: see [[takeNotListed]]. */
  def recordOfPicture(title: Title): Unit =
    record(title)
    notListedPage(title).foreach(notListed += _)

  /** The special pages that pictures lead to since this was last called and that the wiki does not
    * list.
    */
  def takeNotListed(): Vector[Kind] =
    val all = notListed.toVector
    notListed.clear()
    all

  /** What `read` gives, whose links do not count among those of the page. */
  def apart[A](read: => A): A =
    val before = named.size
    val others = elsewhere.size
    isApart = true
    val made =
      try read
      finally isApart = false
    named.drop(before).foreach(named.remove)
    elsewhere.drop(others).foreach(elsewhere.remove)
    made

  /** The pages of this wiki that the links lead to. */
  def pages: Vector[PageTitle] = named.toVector

  /** The pages of other wikis that they lead to. */
  def wikis: Vector[WikiLink] = elsewhere.toVector

  /** `text` with the words of each link in its place. */
  def words(text: String): String = replaced(text)(_.inside)

  /** `text` for an attribute, where a link is no more than its words. `putBack` puts in what is
    * kept aside, of which MediaWiki leaves the links out, but for those of a text that it parses
    * apart from the page.
    */
  def wordsWith(text: String)(putBack: String => String): String =
    val whole = replaced(putBack(words(text))): link =>
      if link.isApart then link.inside else ""
    openings(whole)(_ => "<a>")

  /** `html` with each link as a tag that has the link's number alone, for what reads the HTML and
    * writes it again (see [[PlainTree]]).
    */
  def asTags(html: String): String =
    if !html.contains(Start) then html
    else
      Holder
        .matcher(html)
        .replaceAll: found =>
          val link = held(found.group(1).toInt)
          Matcher.quoteReplacement(s"<a $Number=\"${found.group(1)}\">${link.inside}</a>")

  /** `html` with the opening tags that wait in it as tags too, those of an image map in another. */
  def openedAsTags(html: String): String =
    if !html.contains(Opened) then html
    else Opening.matcher(html).replaceAll(s"<a $Number=\"$$1\">")

  /** `html` with the links that [[asTags]] has made waiting again, but for their words. */
  def asComments(html: String): String =
    if !html.contains(Number) then html
    else Numbered.matcher(html).replaceAll(s"$Opened$$1-->")

  /** `text` with its links and with what `putBack` puts in, and what could not be told of the links
    * filled in so far. A link that comes back so is one only when its text was parsed apart from
    * the page. The first call asks about the pages of all links, so all texts are read before it.
    */
  def filled(text: String)(putBack: String => String): (String, Vector[Met]) =
    if held.isEmpty then (putBack(text), Vector.empty)
    else
      def written(link: Held): String =
        link.title.interwiki match
          case Some(prefix) => html.toWiki(prefix, link.title, link.inside)
          case None         =>
            val look = known.look(link)
            val scan = known.ofScan(link)
            // The class of a scan takes the place of the one that a redirect has.
            val shown = if scan.nonEmpty && look == Look.Redirect then Look.Plain else look
            val more = scan ++ Option.when(known.isDisambiguation(link))(LinkHtml.Disambiguation)
            html.toPage(link.title, link.inside, shown, more)
      val whole = replaced(putBack(replaced(text)(written))): link =>
        if link.isApart then written(link) else ""
      (openings(whole)(link => openingOf(written(link))), problems.toVector)

  /** The opening tag of `link`, HTML, as [[PlainTree]] writes one. */
  private def openingOf(link: String): String =
    PlainTree
      .elements(PlainTree.of(link))
      .nextOption()
      .fold("")(one => PlainTree.opening(one.tag.name, PlainTree.attributes(one)))

  /** `text` with what `write` gives for each link of which only the opening tag waits. */
  private def openings(text: String)(write: Held => String): String =
    if !text.contains(Opened) then text
    else
      Opening
        .matcher(text)
        .replaceAll: found =>
          Matcher.quoteReplacement(write(held(found.group(1).toInt)))

  /** `used` and what the source was asked for the links. */
  def withUsed(used: Used): Used =
    used.copy(askedFor = used.askedFor ++ asked, notKnown = used.notKnown ++ notKnown)

  private def replaced(text: String)(write: Held => String): String =
    if !text.contains(Start) then text
    else
      Holder
        .matcher(text)
        .replaceAll: found =>
          Matcher.quoteReplacement(write(held(found.group(1).toInt)))

  private def ofFile(file: FileName): PageTitle = PageFiles.titleOf(file, titles)

  private def notListedPage(title: Title): Option[Kind] =
    Option.when(LinkHtml.isSpecial(title) && site.specialPage(title).isEmpty):
      Kind.SpecialPage(title.text.value)

  private def isHere(title: Title): Boolean =
    title.interwiki.isEmpty && !LinkHtml.isSpecial(title)

  /** What the source knows about the pages of the links. */
  final private class Known(
      linked: Map[PageTitle, LinkedPage],
      files: Map[FileName, Boolean],
      messages: Map[String, MessageAnswer],
      mayBeDisambiguations: Set[PageTitle],
      disambiguations: Map[PageTitle, Boolean],
      scans: Map[PageTitle, Int]
  ):

    /** The classes of a link to a scan, by how far it is proofread. */
    def ofScan(link: Held): Vector[String] =
      scans
        .get(titles.pageTitle(link.title))
        .toVector
        .flatMap: level =>
          s"$OfScan$level" +: Option.when(isOfWork)(s"$OfScanInWork$level").toVector

    /** That nobody knows it is told once: it may be so of all links of a page. */
    def isDisambiguation(link: Held): Boolean =
      val name = titles.pageTitle(link.title)
      mayBeDisambiguations(name) && disambiguations.getOrElse(
        name, {
          if !problems.exists(_.kind == Kind.DisambiguationNotKnown) then
            problems += Met(Kind.DisambiguationNotKnown, link.number)
          false
        }
      )

    /** A page that nobody knows about is never shown as a missing one. */
    def look(link: Held): Look =
      val title = link.title
      if LinkHtml.isSpecial(title) then notListedPage(title).fold(Look.Plain)(plain(_, link))
      else
        val name = titles.pageTitle(title)
        linked.get(name) match
          case Some(LinkedPage.Page)     => Look.Plain
          case Some(LinkedPage.Redirect) => Look.Redirect
          case None                      => notKnownPage(name, name, link)
          case Some(LinkedPage.Missing)  => missing(link, name)

    /** A file of another wiki and a text of the software are shown without a page here. */
    private def missing(link: Held, name: PageTitle): Look =
      val title = link.title
      if title.ns == Namespace.File then
        files.get(FileName(title.text.value)) match
          case Some(true)  => Look.Plain
          case Some(false) => red(link)
          case None        => notKnownPage(name, ofFile(FileName(title.text.value)), link)
      else if title.ns == Namespace.MediaWiki then
        val key = Messages.keyOf(title.text.value)
        messages.get(key) match
          case _ if site.messages.contains(key)                              => Look.Plain
          case Some(MessageAnswer.Found(_))                                  => Look.Plain
          case Some(MessageAnswer.Missing) if !Messages.mayBeOfLanguage(key) => red(link)
          case _ => plain(Kind.MessageNotKnown(key), link)
      else red(link)

    private def red(link: Held): Look =
      if !notices.isKnown(LinkHtml.NotThere) then
        problems += Met(Kind.MessageNotKnown(LinkHtml.NotThere), link.number): Unit
      Look.Missing

    /** The source told nothing about `asked`, so nobody knows the page called `name`. */
    private def notKnownPage(name: PageTitle, asked: PageTitle, link: Held): Look =
      notKnown += asked
      plain(Kind.PageNotKnown(name), link)

    private def plain(problem: Kind, link: Held): Look =
      problems += Met(problem, link.number)
      Look.Plain

  /** Whether the page is the index of a work, where links to scans have a class more. */
  private lazy val isOfWork =
    site.scanSpaces.exists(spaces => titles.parsed(page).exists(_.ns == spaces.works))

  /** How far those of `linked` that are scans are proofread; the texts tell it where the source
    * does not.
    */
  private def levelsOf(linked: Vector[PageTitle]): Map[PageTitle, Int] =
    if linked.isEmpty then Map.empty
    else
      val told = source.scanLevels(linked)
      val left = linked.filterNot(told.contains)
      val texts = if left.isEmpty then Map.empty else source.pages(left)
      val read = texts.collect { case (title, PageAnswer.Found(text, _)) =>
        title -> ScanText.levelOf(text, site.syntax)
      }
      (told ++ read).collect { case (title, Some(level)) => title -> level }

  private def isThere(page: LinkedPage): Boolean = page != LinkedPage.Missing

  private lazy val known: Known = Known.ask()

  private object Known:
    def ask(): Known =
      val linked =
        held.iterator.map(_.title).filter(isHere).map(titles.pageTitle).toVector.distinct
      val files = held.iterator
        .map(_.title)
        .filter(title => title.interwiki.isEmpty && title.ns == Namespace.File)
        .map(title => FileName(title.text.value))
        .toVector
        .distinct
      asked ++= linked
      asked ++= files.map(ofFile)
      val shown = if linked.isEmpty then Map.empty else source.linkedFrom(page, linked)
      val keys = held.iterator
        .map(_.title)
        .filter(title => title.ns == Namespace.MediaWiki && isHere(title))
        .filter(title => shown.get(titles.pageTitle(title)).contains(LinkedPage.Missing))
        .map(title => Messages.keyOf(title.text.value))
        .filterNot(site.messages.contains)
        .toVector
        .distinct
      val filesThere = if files.isEmpty then Map.empty else source.filesExist(files)
      // MediaWiki asks nothing about a file or a message that it has (`Title::isAlwaysKnown`).
      val hasClasses = held.iterator
        .map(_.title)
        .filter(title => site.hasDisambiguation && isHere(title))
        .filterNot: title =>
          title.ns == Namespace.File && filesThere.getOrElse(FileName(title.text.value), false) ||
            title.ns == Namespace.MediaWiki &&
            site.messages.contains(Messages.keyOf(title.text.value))
        .map(titles.pageTitle)
        .filter(shown.get(_).exists(isThere))
        .toVector
        .distinct
      val scans = held.iterator
        .map(_.title)
        .filter(title => isHere(title) && site.scanSpaces.exists(_.scans == title.ns))
        .map(titles.pageTitle)
        .filter(shown.get(_).exists(isThere))
        .toVector
        .distinct
      Known(
        shown,
        filesThere,
        if keys.isEmpty then Map.empty else source.messages(keys),
        hasClasses.toSet,
        if hasClasses.isEmpty then Map.empty else source.disambiguations(hasClasses),
        levelsOf(scans)
      )

private[html] object LinkHolders:

  final private case class Held(title: Title, inside: String, number: Int, isApart: Boolean)

  private val OfScan = "prp-pagequality-"
  private val OfScanInWork = "quality"

  private val Start = "<!--LINK'\" "
  private val Holder = Pattern.compile(s"$Start([0-9]++)-->")

  /** The attribute of a tag that stands for a link: no tag of a page may be an `<a>`. */
  private val Number = "data-mw4s-link"
  private val Numbered = Pattern.compile(s"<a $Number=\"([0-9]++)\">")
  private val Opened = "<!--OPEN'\" "
  private val Opening = Pattern.compile(s"$Opened([0-9]++)-->")
