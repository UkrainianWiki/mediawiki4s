package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import scala.collection.immutable.VectorMap
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.Wikitext
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, Attributes, HtmlAttributes}
import ua.org.wikimedia.mediawiki4s.wikitext.html.LanguageTags
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.{Part, Passage}

/** `<pages>` of ProofreadPage, which puts the scans of a work into a page, and above them the
  * header of the work. `spaces` are the namespaces of scans and works, and `joins` is what stands
  * between two scans.
  */
final private[html] class PagesTags(spaces: ScanNamespaces, joins: ScanJoins, titles: Titles)
    extends TagExtension:
  import IndexPage.Chapter
  import PagesTags.*

  def names: Set[String] = Set(Name)

  def onPage(page: PageOfTags): TagsOnPage = new TagsOnPage:
    private val isIn = page.cell(false)
    private val ownTitle = titles.parsed(page.facts.title)
    private val isOfWork = ownTitle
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
          expect(work)
          // MediaWiki counts it among the templates of the page.
          if !work.isNamed then work.first.flatMap(titles.parsed).foreach(page.source)
          val head = work.header.fold("")(header(work, _, attributes))
          val scans = if work.isNamed then wikitext(work, Parts.of(attributes.get)) else ""
          val text = head + scans
          page.holdBeside(text.length.toLong)
          val inside = page.text(tag, text)
          page.holdBeside(inside.expanded.text.length.toLong)
          val made = PagesMade(inside, languageOf(work), joins)
          ReadTag(Vector(page.keep(made)), Print.Shown(made.around(""), inside))

    /** Asks at once about all that `work` puts in. */
    private def expect(work: Chosen): Unit =
      val index = titles.pageTitle(work.index)
      val ofWork = if work.header.isEmpty then Vector.empty else ofHeader.toVector :+ index
      val scans = if work.isNamed then work.scans.map(_.title) ++ ofNumbers else Vector.empty
      val beside =
        if work.isNamed then Vector(index, stylesOf(work.index)) else work.first.toVector
      page.expectPutIn(ofWork ++ scans, beside ++ work.header.flatMap(_ => named(Settings)))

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
        isNamed = Choosing.exists(has)
        work = known(index, isNamed)
        _ <- Either.cond(work.scans.nonEmpty || isThere(index), (), ScanMessages.NoSuchIndex)
        scans <- if isNamed then ranges.chosen(attributes.get, work) else Right(Vector.empty)
      yield
        val header =
          if isNamed then attributes.get("header").filter(ScanRanges.isTrue) else Some(Toc)
        Chosen(index, scans, work.isFile, isNamed, header, work.scans.headOption.map(_.title))

    /** The scans of the work `index`; only a tag that names some needs to know them. */
    private def known(index: Title, isNamed: Boolean): ScansOf =
      page
        .scans(index)
        .getOrElse:
          if isNamed then throw Unsupported(Kind.ScansNotKnown(titles.pageTitle(index)))
          ScansOf(Vector.empty, isFile = false)

    private def isThere(index: Title): Boolean = page.source(index) match
      case Some(answer) => answer != PageAnswer.Missing
      case None         => throw Unsupported(Kind.PageNotKnown(titles.pageTitle(index)))

    /** What a wiki shows for the number of a scan, by its name there. */
    private lazy val ofNumbers = named(OfNumbers)

    /** The header of a work, by its name there. */
    private lazy val ofHeader = named(OfHeader)

    private def named(page: String): Option[PageTitle] =
      titles.parsed(PageTitle(page)).map(titles.pageTitle)

    private val ranges = ScanRanges(
      page.number,
      titles.inNamespace(spaces.scans, _).map(titles.pageTitle),
      page.holdBeside
    )

    /** What the extension writes above the scans of `work`: a call with `value`, the chapters, the
      * first and the last number, and the fields of the index page, each of which the tag may give
      * itself.
      */
    private def header(work: Chosen, value: String, attributes: Map[String, String]): String =
      tellOfWiki()
      val own = Neighbours.map(name => name -> attributes.get(name))
      // Reading the table of contents may take long.
      val found =
        if own.forall((_, text) => text.isDefined) then Map.empty
        else neighboursOf(work.index)
      val places = own.flatMap((name, text) => text.orElse(found.get(name)).map(name -> _))
      val numbers = work.scans.headOption.map("from" -> _.number) ++
        work.scans.lastOption.map("to" -> _.number)
      val fields = headerOf(work.index)
        .map((name, text) => name -> attributes.getOrElse(name, text))
      val arguments = ("value" -> value) +: (places ++ numbers ++ fields)
      arguments.map((name, text) => s"|$name=$text").mkString(s"{{:$OfHeader", "", "}}")

    /** The chapter that the page is, and those before and after it, as links. */
    private def neighbours(chapters: Vector[Chapter]): Map[String, String] =
      val place = chapters.indexWhere(one => isPage(one.title))
      if place < 0 then Map.empty
      else
        Map("current" -> place, "prev" -> (place - 1), "next" -> (place + 1))
          .flatMap((name, at) => chapters.lift(at).map(name -> linkTo(_)))

    private def isPage(title: Title): Boolean =
      ownTitle.map(titles.pageTitle).contains(titles.pageTitle(title))

    private def linkTo(chapter: Chapter): String =
      val section = chapter.title.fragment.fold("")(name => s"#$name")
      s"[[${titles.format(chapter.title)}$section|${chapter.label}]]"

    /** What `read` gives for the index page of a work, read once for all tags of the page, since
      * the time grows with the length of that page. It stays when the call with the tag is given
      * up, and only its problems are told again.
      */
    final private class OfWork[A](read: Title => Known[A]):
      private val known = mutable.HashMap.empty[PageTitle, Known[A]]
      private val told = page.cell(Set.empty[PageTitle])

      def apply(index: Title): A =
        val name = titles.pageTitle(index)
        val found = known.getOrElseUpdate(name, read(index))
        if !told.value(name) then
          found.problems.foreach(page.tell)
          told.set(told.value + name)
        found.value

    /** The fields of an index page as it is written. */
    private val fieldsOf = OfWork: index =>
      val text = textOf(index)
      Known(text.fold(VectorMap.empty)(IndexPage.fields(_, page.syntax)), Vector.empty)

    /** The fields that the header of a work gets. */
    private val headerOf = OfWork: index =>
      Known(fieldsOfWiki.value.ofHeader(fieldsOf(index)), Vector.empty)

    /** The chapter that the page is in a work, and those beside it. */
    private val neighboursOf = OfWork: index =>
      val chapters = chaptersOf(index)
      Known(neighbours(chapters.value), chapters.problems)

    /** The chapters of the work `index`: the links in its table of contents, or without a field for
      * that those in all fields but the first one, which is taken for the title.
      */
    private def chaptersOf(index: Title): Known[Vector[Chapter]] =
      val fields = fieldsOf(index)
      val contents = fieldsOfWiki.value.contents(fields)
      val texts =
        contents.fold(fields.values.toVector)(Vector(_)).map(page.expandedOn(index, _))
      val links = texts.flatMap(one => IndexPage.chapters(one.text, titles))
      Known(
        if contents.isEmpty then links.drop(1) else links,
        texts.flatMap(_.problems)
      )

    /** The fields that index pages have here, read once. */
    private lazy val fieldsOfWiki: Known[IndexFields] = readFields()
    private val isWikiTold = page.cell(false)

    /** Tells once what is not known of these fields, and again when that call was given up. */
    private def tellOfWiki(): Unit =
      if !isWikiTold.value then
        fieldsOfWiki.problems.foreach(page.tell)
        isWikiTold.set(true)

    private def readFields(): Known[IndexFields] =
      val (above, below) = (page.message(ScanMessages.Above), page.message(ScanMessages.Below))
      // MediaWiki looks for the older page only when there is no newer one.
      val settings =
        settingsIn(Settings).orElse(settingsIn(OlderSettings).filter(ScanRanges.isTrue))
      settings.filter(ScanRanges.isTrue) match
        case Some(json) =>
          Known(
            IndexFields.ofJson(json, above, below),
            notKnown(ScanMessages.Above, ScanMessages.Below)
          )
        case None =>
          val (fields, ofHeader) =
            (filledIn(ScanMessages.Fields), filledIn(ScanMessages.FieldsOfHeader))
          Known(
            IndexFields.ofMessages(fields.text, ofHeader.text, above, below),
            notKnown(
              ScanMessages.Above,
              ScanMessages.Below,
              ScanMessages.Fields,
              ScanMessages.FieldsOfHeader
            ) ++ fields.problems ++ ofHeader.problems
          )

    private def notKnown(messages: String*): Vector[Kind] =
      messages.filter(page.ofSite(_).isEmpty).map(Kind.MessageNotKnown(_)).toVector

    private def settingsIn(name: String): Option[String] =
      titles.parsed(PageTitle(name)).flatMap(textOf)

    /** The message `key` with its calls expanded. */
    private def filledIn(key: String): TagPage.Apart =
      val text = page.message(key)
      ownTitle
        .filter(_ => text.contains("{{"))
        .fold(TagPage.Apart(text, Vector.empty))(page.expandedOn(_, text))

    /** The text of the page `title`, `None` when it is missing. */
    private def textOf(title: Title): Option[String] = page.source(title) match
      case Some(PageAnswer.Found(text, _)) => Some(text)
      case Some(PageAnswer.Missing)        => None
      case None => throw Unsupported(Kind.PageNotKnown(titles.pageTitle(title)))

    /** What the extension writes for the scans of `work`, and the page reads. */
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

    /** The style sheet of the work `index`, which lies beside it, or the page to which that leads:
      * `<templatestyles>` itself follows none.
      */
    private def styles(index: Title): String =
      val sheet = stylesOf(index)
      titles.parsed(sheet).flatMap(page.source) match
        case Some(PageAnswer.Found(text, _)) =>
          val target = Wikitext.redirect(text, page.syntax).getOrElse(sheet)
          val attributes = Vector(
            Attribute("src", target.value),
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

  private val OfHeader = "MediaWiki:Proofreadpage_header_template"

  /** What the header gets for a tag that names no scans. */
  private val Toc = "toc"

  /** The attributes for the chapter that the page is, and for those beside it. */
  private val Neighbours = Vector("current", "prev", "next")

  /** Where a wiki says in JSON which fields its index pages have, and where it did before. */
  private val Settings = "MediaWiki:Proofreadpage index data config.json"
  private val OlderSettings = "MediaWiki:Proofreadpage index data config"

  private val Sheet = "/styles.css"

  /** The side of a leaf, at the end of its number. */
  private val Side = "(?<=.)<sup>([rv])</sup>$".r

  /** Of how many scans a wiki tells in one answer what they are, which the links to them need too.
    */
  private val AskedAtOnce = 50

  /** Stands between two scans until the page's text is read. */
  private val Separator = "__PAGESEPARATOR__"

  /** What was read, with what was not known for it. */
  final private case class Known[A](value: A, problems: Vector[Kind])

  /** @param isNamed
    *   whether the tag names scans at all
    * @param header
    *   what the tag asks the header for, `None` without one
    * @param first
    *   the first scan of the work
    */
  final private case class Chosen(
      index: Title,
      scans: Vector[Scan],
      isFile: Boolean,
      isNamed: Boolean,
      header: Option[String],
      first: Option[PageTitle]
  )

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
