package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.ZoneOffset.UTC
import java.time.format.DateTimeFormatter
import java.time.{Instant, LocalDateTime}

import scala.collection.immutable.VectorMap

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle, SiteInfo, TitleText}
import ua.org.wikimedia.mediawiki4s.user.UserTarget
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax

/** A page to expand, the texts of the other pages of its wiki in their order, and the wiki's files:
  * a line of what `scripts/wikitext-truth.sh` reads. Any other file is missing. `messages` has
  * texts of the interface, `None` for one that the wiki lacks. It lacks the labels of a group of
  * footnotes that are not among them; of any other nothing is known. `models` has the content
  * models of pages whose titles do not tell them; without one a page holds wikitext. `isSaved`
  * tells whether the page is the one of its title in `pages`. `disambiguations` has the pages with
  * the switch of Disambiguator, there or not, and `categories` how many pages are in the categories
  * of these names; any other is empty. `works` has the scans of each index page, by its title, and
  * is `None` where nobody knows them. `scanLanguages` has the languages of scans.
  */
final case class PageCase(
    id: String,
    title: String,
    text: String,
    pages: Map[String, String],
    files: Map[FileName, FileFacts] = Map.empty,
    messages: Map[String, Option[String]] = Map.empty,
    models: Map[String, String] = Map.empty,
    protections: Map[PageTitle, Vector[OwnProtection]] = Map.empty,
    revisions: Map[PageTitle, LastRevision] = Map.empty,
    numbers: Option[SiteInfo.Numbers] = None,
    isSaved: Boolean = false,
    disambiguations: Set[PageTitle] = Set.empty,
    categories: Map[String, CategorySize] = Map.empty,
    works: Option[Map[PageTitle, ScansOf]] = None,
    scanLanguages: Map[PageTitle, String] = Map.empty,
    scanJoins: ScanJoins = ScanJoins.Default
):

  /** The page as the revision that its wiki has of it, or as one that nobody has saved. */
  def state: PageState =
    if !isSaved then PageState.Unsaved
    else
      val number = RevisionId(pages.keys.toVector.indexOf(title) + 1L)
      PageState.Saved(
        number,
        own = OwnRevision.Newest,
        made = revisions.get(PageTitle(title))
      )

  /** Its pages, which have their numbers and those of their revisions in their order, as
    * `Truth.php` gives them.
    */
  def source: PageSource = sourceOf(PageSource.of(_))

  /** The same, which knows the redirects of a wiki with `syntax`. */
  def source(syntax: WikiSyntax): PageSource = sourceOf(PageSource.of(_, syntax))

  private def sourceOf(make: Map[PageTitle, String] => PageSource): PageSource =
    // The tables of Commons are not pages of this wiki
    val texts = pages.collect:
      case (name, text) if !name.startsWith("Data:") => PageTitle(name) -> text
    val idsOf = texts.keys.zipWithIndex.map((title, n) => title -> PageId(n + 1L)).toMap
    val source = make(texts)
    new PageSource:
      export source.exist
      override def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
        source
          .pages(titles)
          .map:
            case (title, PageAnswer.Found(text, _)) =>
              title -> PageAnswer.Found(text, idsOf.get(title).map(id => RevisionId(id.value)))
            case other => other
      override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
        source.linked(titles)
      override def ids(titles: Vector[PageTitle]): Map[PageTitle, PageId] =
        idsOf.view.filterKeys(titles.contains).toMap
      override def models(titles: Vector[PageTitle]): Map[PageTitle, String] =
        titles
          .map(title => title -> PageCase.this.models.getOrElse(title.value, "wikitext"))
          .toMap
      override def protections(
          titles: Vector[PageTitle]
      ): Map[PageTitle, Vector[OwnProtection]] =
        titles
          .map(title => title -> PageCase.this.protections.getOrElse(title, Vector.empty))
          .toMap
      override def revisions(titles: Vector[PageTitle]): Map[PageTitle, LastRevision] =
        PageCase.this.revisions.view.filterKeys(titles.contains).toMap
      override def disambiguations(titles: Vector[PageTitle]): Map[PageTitle, Boolean] =
        titles.map(title => title -> isDisambiguation(title)).toMap
      override def numbers: Option[SiteInfo.Numbers] = PageCase.this.numbers
      override def scans(index: PageTitle): Option[ScansOf] =
        works.map(_.getOrElse(index, ScansOf(Vector.empty, isFile = false)))
      override def scanLanguages(titles: Vector[PageTitle]): Map[PageTitle, String] =
        PageCase.this.scanLanguages.view.filterKeys(titles.contains).toMap
      override def categorySizes(titles: Vector[PageTitle]): Map[PageTitle, CategorySize] =
        titles
          .map: title =>
            val name = title.value.substring(title.value.indexOf(':') + 1)
            title -> categories.getOrElse(name, CategorySize.Empty)
          .toMap
      override def filesExist(names: Vector[FileName]): Map[FileName, Boolean] =
        names.map(name => name -> PageCase.this.files.contains(name)).toMap
      override def data(titles: Vector[TitleText]): Map[TitleText, PageAnswer] =
        titles
          .map: title =>
            title -> PageCase.this.pages
              .get(s"Data:${title.value}")
              .fold(PageAnswer.Missing)(PageAnswer.Found(_, None))
          .toMap
      override def messages(keys: Vector[String]): Map[String, MessageAnswer] =
        val told = PageCase.this.messages ++ keys
          .filter(_.startsWith(CiteMessages.ofGroup("")))
          .filterNot(PageCase.this.messages.contains)
          .map(_ -> None)
        told.view
          .filterKeys(keys.contains)
          .mapValues(_.fold(MessageAnswer.Missing)(MessageAnswer.Found(_)))
          .toMap
      override def files(names: Vector[FileName]): Map[FileName, FileAnswer] =
        names
          .map(name => name -> PageCase.this.files.get(name))
          .map((name, facts) => name -> facts.fold(FileAnswer.Missing)(FileAnswer.Found(_)))
          .toMap

  private def isDisambiguation(title: PageTitle): Boolean =
    pages
      .get(title.value)
      .exists: text =>
        val target =
          PageCase.Redirect.findFirstMatchIn(text).map(found => PageTitle(found.group(1)))
        val shown = target.filter(page => pages.contains(page.value)).getOrElse(title)
        disambiguations(shown)

  /** Without `files` when there are none: PHP would write them back as an empty list. */
  def toJson: ujson.Obj =
    val page = ujson.Obj(
      "id" -> id,
      "title" -> title,
      "text" -> text,
      "pages" -> ujson.Obj.from(
        pages.toVector.sortBy((name, _) => name).map((name, text) => name -> ujson.Str(text))
      )
    )
    if files.nonEmpty then
      val sorted = files.toVector.sortBy((name, _) => name.value)
      page("files") = ujson.Obj.from(sorted.map((name, facts) => name.value -> json(facts)))
    page

  private def json(facts: FileFacts): ujson.Obj = ujson.Obj(
    "name" -> facts.name.value,
    "width" -> facts.width,
    "height" -> facts.height,
    "mime" -> facts.mime,
    "repository" -> facts.repository,
    "languages" -> facts.languages.toVector.sorted
  )

object PageCase:

  /** The page of a line that `scripts/wikitext-truth.sh` read or wrote. */
  def of(json: ujson.Value): PageCase = PageCase(
    json("id").str,
    json("title").str,
    json("text").str,
    VectorMap.from(json("pages").obj.view.mapValues(_.str)),
    json.obj
      .get("files")
      .fold(Map.empty): files =>
        files.obj.map((name, one) => FileName(name) -> facts(name, one)).toMap,
    // MediaWiki writes `[]` when there are none.
    json.obj.get("messages").flatMap(_.objOpt).fold(Map.empty)(_.view.mapValues(_.strOpt).toMap),
    json.obj.get("models").flatMap(_.objOpt).fold(Map.empty)(_.view.mapValues(_.str).toMap),
    json.obj
      .get("protections")
      .fold(Map.empty): all =>
        all.obj.map((name, some) => PageTitle(name) -> some.arr.map(protection).toVector).toMap,
    json.obj
      .get("revisions")
      .fold(Map.empty): all =>
        all.obj.map((name, one) => PageTitle(name) -> revision(one)).toMap,
    json.obj.get("numbers").map(numbers),
    json.obj.get("saved").exists(_.bool),
    json.obj
      .get("disambiguations")
      .fold(Set.empty)(_.arr.map(title => PageTitle(title.str)).toSet),
    // MediaWiki writes `[]` when there are none.
    json.obj
      .get("categories")
      .flatMap(_.objOpt)
      .fold(Map.empty)(_.view.mapValues(categorySize).toMap),
    json.obj
      .get("works")
      .map(_.obj.map((name, one) => PageTitle(name) -> scans(one)).toMap),
    json.obj
      .get("works")
      .fold(Map.empty): works =>
        val scans = works.obj.values.flatMap(_("scans").arr)
        scans.map(one => PageTitle(one(0).str) -> one(LanguageOfScan).str).toMap
    ,
    json.obj
      .get("scanJoins")
      .fold(ScanJoins.Default): joins =>
        def of(name: String, usual: String) = joins.obj.get(name).fold(usual)(_.str)
        val usual = ScanJoins.Default
        ScanJoins(of("separator", usual.separator), of("joiner", usual.joiner))
  )

  /** Where the language stands beside the title and the number of a scan. */
  private val LanguageOfScan = 2

  private def scans(json: ujson.Value): ScansOf =
    ScansOf(
      json("scans").arr.map(one => Scan(PageTitle(one(0).str), one(1).str)).toVector,
      json("isFile").bool
    )

  private def categorySize(json: ujson.Value): CategorySize =
    def of(name: String) = json(name).num.toLong
    CategorySize(of("all"), of("subcategories"), of("files"))

  private val Redirect = "^#[^ ]+ \\[\\[([^\\]#]+)".r

  private def protection(json: ujson.Value): OwnProtection =
    OwnProtection(
      json("action").str,
      json("level").str,
      json.obj.get("expiry").map(time => at(time.str))
    )

  private def revision(json: ujson.Value): LastRevision =
    LastRevision(at(json("time").str), json("user").strOpt.flatMap(UserTarget.Actor.parse))

  private def at(stamp: String): Instant = LocalDateTime.parse(stamp, Stamp).toInstant(UTC)

  private val Stamp = DateTimeFormatter.ofPattern("uuuuMMddHHmmss")

  private def numbers(json: ujson.Value): SiteInfo.Numbers =
    def of(name: String) = json(name).num.toLong
    val inGroups = json("inGroups").obj.view.mapValues(_.num.toLong).toMap
    SiteInfo.Numbers(
      of("pages"),
      of("articles"),
      of("edits"),
      of("files"),
      of("users"),
      of("activeUsers"),
      inGroups("sysop"),
      inGroups
    )

  private def facts(asked: String, json: ujson.Value): FileFacts = FileFacts(
    FileName(json.obj.get("name").fold(asked)(_.str)),
    json("repository").str,
    json("width").num.toInt,
    json("height").num.toInt,
    json("mime").str,
    json.obj.get("size").fold(1000L)(_.num.toLong),
    json.obj.get("length").fold(0.0)(_.num),
    json.obj.get("pages").map(_.num.toInt),
    json.obj.get("languages").fold(Set.empty)(_.arr.map(_.str).toSet)
  )
