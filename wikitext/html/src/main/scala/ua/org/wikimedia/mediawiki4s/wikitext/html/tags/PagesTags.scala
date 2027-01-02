package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, Attributes, HtmlAttributes}
import ua.org.wikimedia.mediawiki4s.wikitext.html.LanguageTags
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.{Part, Passage}

/** `<pages>` of ProofreadPage, which puts the scans of a work into a page, without the header that
  * the work may have. `spaces` are the namespaces of scans and works, and `joins` is what stands
  * between two scans.
  */
final private[html] class PagesTags(spaces: ScanNamespaces, joins: ScanJoins, titles: Titles)
    extends TagExtension:
  import PagesTags.*

  def names: Set[String] = Set(Name)

  def onPage(page: PageOfTags): TagsOnPage = new TagsOnPage:
    private val isIn = page.cell(false)
    private val isOfWork = titles
      .parsed(page.facts.title)
      .exists(title => title.ns == spaces.scans || title.ns == spaces.works)

    def read(tag: Tag, place: TagPlace): ReadTag =
      // One in a scan that another puts in shows nothing.
      if isIn.value then ReadTag(Vector.empty, Print.Source)
      else
        isIn.set(true)
        val made = shown(tag, place)
        isIn.set(false)
        made

    private def shown(tag: Tag, place: TagPlace): ReadTag =
      val attributes = Attributes
        .of(tag.copy(attributes = place.attributes))
        .map(one => one.name -> one.value)
        .toMap
      chosen(attributes) match
        case Left(key) =>
          val message = Escaping.htmlWithApostrophe(page.message(key))
          ReadTag(Vector(Part.Html(s"<strong class=\"error\">$message</strong>")), Print.Source)
        case Right(work) =>
          page.expectPutIn(
            work.scans.map(_.title) ++ ofNumbers,
            Vector(titles.pageTitle(work.index), stylesOf(work.index))
          )
          val text = wikitext(work, Parts.of(attributes.get))
          page.holdBeside(text.length.toLong)
          val inside = page.text(tag, text)
          page.holdBeside(inside.expanded.text.length.toLong)
          val made = PagesMade(inside, languageOf(work), joins)
          ReadTag(Vector(page.keep(made)), Print.Shown(made.around(""), inside))

    /** The language of all scans of `work`, `None` when they have several. */
    private def languageOf(work: Chosen): Option[String] =
      val scans = work.scans.map(_.title)
      val asked = if work.isFile then someOf(scans) else scans
      val told = page.scanLanguages(asked).values.map(LanguageTags.html).toSet
      if asked.isEmpty || told.size > 1 then None
      else Some(told.headOption.getOrElse(LanguageTags.html(page.facts.ofWiki)))

    /** Those of `scans`, all of one file, that tell its language: each that is there has that of
      * the index page.
      */
    private def someOf(scans: Vector[PageTitle]): Vector[PageTitle] =
      val first = scans.take(AskedAtOnce)
      if first.exists(isSaved) then first
      else
        val saved = scans.filter(isSaved).take(AskedAtOnce)
        if saved.isEmpty then first else saved

    private def isSaved(scan: PageTitle): Boolean =
      titles.parsed(scan).flatMap(page.source).exists(_ != PageAnswer.Missing)

    /** The scans that the tag asks for, or the key of the message that says what is wrong. */
    private def chosen(attributes: Map[String, String]): Either[String, Chosen] =
      def has(name: String) = attributes.get(name).exists(ScanRanges.isTrue)
      for
        _ <- Either.cond(!isOfWork, (), ScanMessages.NotAllowed)
        name <- attributes.get("index").filter(ScanRanges.isTrue).toRight(ScanMessages.NoIndex)
        index <- titles.inNamespace(spaces.works, name).toRight(ScanMessages.NoSuchIndex)
        work = known(index)
        _ <- Either.cond(work.scans.nonEmpty || isThere(index), (), ScanMessages.NoSuchIndex)
        isNamed = Choosing.exists(has)
        scans <- if isNamed then ranges.chosen(attributes.get, work) else Right(Vector.empty)
      yield
        if has("header") || !isNamed then
          throw Unsupported(Kind.NoScansHeader(titles.pageTitle(index)))
        Chosen(index, scans, work.isFile)

    private def known(index: Title): ScansOf =
      page.scans(index).getOrElse(throw Unsupported(Kind.ScansNotKnown(titles.pageTitle(index))))

    private def isThere(index: Title): Boolean = page.source(index) match
      case Some(answer) => answer != PageAnswer.Missing
      case None         => throw Unsupported(Kind.PageNotKnown(titles.pageTitle(index)))

    /** What a wiki shows for the number of a scan, by its name there. */
    private lazy val ofNumbers = titles.parsed(PageTitle(OfNumbers)).map(titles.pageTitle)

    private val ranges = ScanRanges(
      page.number,
      titles.inNamespace(spaces.scans, _).map(titles.pageTitle),
      page.holdBeside
    )

    /** What the extension writes for `work`, and the page reads. */
    private def wikitext(work: Chosen, parts: Parts): String =
      val (first, last) = (work.scans.headOption, work.scans.lastOption)
      val scans = work.scans.map: scan =>
        val name = scan.title.value
        val put =
          parts.of(name, first.exists(_.title == scan.title), last.exists(_.title == scan.title))
        levelOf(scan.title) match
          case Some(ScanText.Empty) => put
          case level                => s"${numberOf(scan, work.isFile, level)}$put$Separator"
      styles(work.index) + scans.mkString

    /** How far a scan is proofread, `None` for one that is not there or only leads to another. */
    private def levelOf(scan: PageTitle): Option[Int] =
      titles.parsed(scan).flatMap(page.source) match
        case Some(PageAnswer.Found(text, _)) => page.scanLevel(text)
        case _                               => None

    private def numberOf(scan: Scan, isFile: Boolean, level: Option[Int]): String =
      // The number of a leaf of a book has its side above the line only where it is shown.
      val plain = if isFile then Side.replaceFirstIn(scan.number, "$1") else scan.number
      s"<span>{{:$OfNumbers|page=${scan.title.value}|num=$plain" +
        s"|formatted=${scan.number}|quality=${level.fold("")(_.toString)}}}</span>"

    /** The style sheet of the work `index`, which lies beside it. */
    private def styles(index: Title): String =
      val sheet = stylesOf(index)
      titles.parsed(sheet).flatMap(page.source) match
        case Some(PageAnswer.Found(_, _)) =>
          val attributes = Vector(
            Attribute("src", sheet.value),
            Attribute("wrapper", s".$Class")
          )
          s"<templatestyles${HtmlAttributes.written(attributes)}></templatestyles>"
        case _ => ""

    private def stylesOf(index: Title): PageTitle =
      val work = titles.pageTitle(index).value
      val name = work.lastIndexOf('/')
      PageTitle(s"${if name > work.indexOf(':') + 1 then work.substring(0, name) else work}$Sheet")

    def ask(): Unit = ()

private[html] object PagesTags:

  /** Nothing for a wiki without scans. */
  def of(site: ExpansionSite): Option[PagesTags] =
    site.scanSpaces.map(PagesTags(_, site.scanJoins, Titles.of(site)))

  private val Name = "pages"
  private val Class = "prp-pages-output"

  /** One of these has to name the scans. */
  private val Choosing = Vector("from", "to", "include")

  private val OfNumbers = "MediaWiki:Proofreadpage_pagenum_template"

  private val Sheet = "/styles.css"

  /** The side of a leaf, at the end of its number. */
  private val Side = "(?<=.)<sup>([rv])</sup>$".r

  /** Of how many scans a wiki tells in one answer what they are, which the links to them need too.
    */
  private val AskedAtOnce = 50

  /** Stands between two scans until the page's text is read. */
  private val Separator = "__PAGESEPARATOR__"

  final private case class Chosen(index: Title, scans: Vector[Scan], isFile: Boolean)

  /** The parts of scans that a tag asks for, by their names. */
  final private case class Parts(from: Option[String], to: Option[String], only: Option[String]):

    /** What puts in the scan `name`. */
    def of(name: String, isFirst: Boolean, isLast: Boolean): String =
      from
        .filter(_ => isFirst)
        .map(begin => s"{{#lst:$name|$begin|${to.filter(_ => isLast).getOrElse("")}}}")
        .orElse(to.filter(_ => isLast).map(end => s"{{#lst:$name||$end}}"))
        .orElse(only.map(part => s"{{#lst:$name|$part}}"))
        .getOrElse(s"{{:$name}}")

  private object Parts:
    def of(value: String => Option[String]): Parts =
      value("onlysection") match
        case None => Parts(value("fromsection"), value("tosection"), None)
        case only => Parts(None, None, only)

  /** The scans in the page. `language` is that of their text. */
  final private class PagesMade(inside: Passage, language: Option[String], joins: ScanJoins)
      extends OwnMade:

    def files(writing: PageWriting): Vector[FileName] = Vector.empty

    def html(writing: PageWriting): MadeHtml =
      val text = writing.html(Vector(Part.Of(inside)))
      MadeHtml(
        around(text.replace(joins.joiner + Separator, "").replace(Separator, joins.separator)),
        Vector.empty
      )

    def around(text: String): String =
      val attributes = Attribute("class", Class) +: language.map(Attribute("lang", _)).toVector
      s"<div${HtmlAttributes.written(attributes)}>\n$text\n</div>"
