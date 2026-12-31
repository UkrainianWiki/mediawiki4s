package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.Pattern

import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{
  Attribute,
  AttributeFilter,
  Attributes,
  HtmlAttributes
}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.cite.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.files.{Gallery, ImageMap, ImageMapHtml}
import ua.org.wikimedia.mediawiki4s.wikitext.html.maps.{MapError, MapFault, MapTags, PageMap}
import ua.org.wikimedia.mediawiki4s.wikitext.html.math.{FormulaTags, Formulas}
import ua.org.wikimedia.mediawiki4s.wikitext.html.styles.{StyleSheets, TemplateStyles}
import ua.org.wikimedia.mediawiki4s.wikitext.html.tags.*
import ua.org.wikimedia.mediawiki4s.wikitext.math.Formula

/** Reads the footnotes of a page, `<ref>` and `<references>`, while it is expanded, as MediaWiki's
  * extension Cite does, its galleries, its maps, its formulas, its indicators and the styles of its
  * templates. What it makes is wikitext again, which [[PageRun]] turns into HTML. The page is in
  * `language`.
  */
final private[html] class PageTags(
    page: TagPage,
    site: ExpansionSite,
    rules: ReferenceRules,
    mapRules: Option[MapRules],
    formulaMode: Formula.Mode,
    language: String,
    sheets: StyleSheets,
    extensions: Vector[TagExtension]
) extends TagsOfPage:

  private val filter = AttributeFilter(site.syntax.words.protocols)
  private val core = CoreTags(
    filter,
    page.unmarked(_)(_ => Some("")),
    page.source
  )
  private val texts = ReferenceTexts(page, site)
  private val titles = Titles.of(site)
  private val styles = TemplateStyles(page, titles, sheets)
  private val arguments = CiteArguments(texts.encoded, rules.inParts)

  private val imageMaps = ImageMap.Reader(
    titles,
    site.syntax.words.protocols.toSet,
    page.message(ImageMapMessages.Places)
  )

  /** Those that the page shows once it is whole. */
  val formulas: Formulas = Formulas(page.mostBeside, Notices(site.messages))
  private val formulaTags = FormulaTags(page, formulaMode, filter, formulas)

  private val maps = mapRules.map(MapTags(page, site, _, language))

  /** Whether the tag `name` is read here. */
  def isRead(name: String): Boolean = Always(name) || isMap(name) || byName.contains(name)

  private def isMap(name: String): Boolean = maps.isDefined && MapTags.Names(name)

  /** What stands for each tag in the page. */
  private val results = ByIdentity[Vector[Part]]

  /** What tells the tags of the extensions from others, none for one that is left as written. */
  private val printsBy = ByIdentity[Print]

  /** The prints of what tags and items show. */
  private val prints = ByIdentity[TextPrint]

  // One thread expands one page.
  // scalafix:off DisableSyntax.var
  private var state = State.Empty
  private var ofPage = 0
  private var last = Vector.empty[Part]
  // scalafix:on DisableSyntax.var

  private val open = PageOfTags(page, one => state = state.copy(made = state.made :+ one))

  /** The extensions as they read this page, and each by the names of its tags. */
  private val (reading, byName) =
    val all = extensions.map(one => one.names -> one.onPage(open))
    val named = for
      (names, reader) <- all
      name <- names
    yield name -> reader
    (all.map((_, reader) => reader), named.toMap)

  /** Lets the extensions ask the source about what they have read. */
  def ask(): Unit = reading.foreach(_.ask())

  /** What was made while the page was expanded, in the order of the steps after that. */
  def before: Vector[Made] = state.made.take(ofPage)

  /** Those of the lists that the page does not have itself, which come after the page's own text.
    */
  def after: Vector[Made] = state.made.drop(ofPage)

  /** What is put after the page's text. */
  def atEnd: Vector[Part] = last

  /** The indicators, each with its name, in the order in which they were read. */
  def indicators: Vector[(String, Passage)] = state.indicators

  /** What stands for `tag`, if it was read here. */
  def partsOf(tag: Tag): Option[Vector[Part]] = results.get(tag)

  def nowiki(tag: Tag): Option[String] = Some(core.html(tag).html)

  def undo(): () => Unit =
    val (known, read, printed) = (state, results.size, prints.size)
    val printedBy = printsBy.size
    val setBack = open.undo()
    val forgetStyles = styles.undo()
    () =>
      state = known
      results.cutTo(read)
      prints.cutTo(printed)
      printsBy.cutTo(printedBy)
      setBack()
      forgetStyles()

  def read(tag: Tag, place: TagPlace): Boolean = Attributes.lowered(tag.name) match
    case Ref =>
      if state.isInRef then asText(tag, s"<$Ref>${tag.content.getOrElse("")}</$Ref>")
      else
        state = state.copy(isInRef = true)
        results.put(tag, ref(tag))
        state = state.copy(isInRef = false)
        true
    case List =>
      if state.isInRef || state.list.isDefined then
        asText(tag, tag.content.fold(s"<$List/>")(text => s"<$List>$text</$List>"))
      else
        results.put(tag, list(tag))
        true
    case Shown =>
      val gallery = Gallery.of(tag, place, titles)(text => made(TagText.of(tag, text)))
      state = state.copy(made = state.made :+ gallery)
      results.put(tag, Vector(Part.Of(gallery)))
      false
    case Parted =>
      results.put(tag, orWritten(tag)(tag.content.fold(Vector.empty)(imageMap(tag, _))))
      false
    case Drawn =>
      results.put(tag, orWritten(tag)(timeline(tag)))
      false
    case Styles =>
      results.put(tag, styled(tag))
      false
    case Beside =>
      results.put(tag, orWritten(tag)(beside(tag, place)))
      false
    case name if FormulaTags.Names(name) =>
      results.put(tag, orWritten(tag)(Vector(Part.Html(formulaTags.read(tag)))))
      false
    case name if MapTags.Names(name) =>
      maps.foreach(reader => results.put(tag, orWritten(tag)(map(tag, place, reader))))
      false
    case name =>
      byName.get(name).foreach(reader => results.put(tag, orWritten(tag)(read(tag, place, reader))))
      false

  private def read(tag: Tag, place: TagPlace, reader: TagsOnPage): Vector[Part] =
    val ReadTag(parts, print) = reader.read(tag, place)
    printsBy.put(tag, print)
    parts

  /** What `read` gives for `tag`, or the tag as it is written when it has too much text and no call
    * that could be left so.
    */
  private def orWritten(tag: Tag)(read: => Vector[Part]): Vector[Part] =
    val forget = undo()
    try read
    catch
      case tooMuch: Unsupported if !page.isInCall =>
        forget()
        page.tell(tooMuch.kind)
        Vector(Part.Html(Escaping.htmlWithApostrophe(page.source(tag))))

  private def imageMap(tag: Tag, text: String): Vector[Part] =
    page.holdBeside(text.length.toLong)
    imageMaps.read(text) match
      case None =>
        val message = page.message(ImageMapMessages.NoImage)
        // MediaWiki parses the message apart from the page, whose links have none of its.
        val inside = passage(TagText.of(tag, message), isOfPage = false)
        Vector(Part.Html(ImageMapHtml.Opening), inside, Part.Html(ImageMapHtml.Closing))
      case Some(lines) =>
        def ofMessage(text: String) = made(TagText.of(tag, text), isOfPage = false)
        val options = lines.options.map: written =>
          val one = made(TagText.of(tag, written))
          page.holdBeside(one.expanded.text.length.toLong)
          one
        val areas =
          lines.areas.left.map(fault => ofMessage(page.message(fault.key, fault.value)))
        // Whether it is needed is known only when the files are.
        val noPicture = ofMessage(
          page
            .ofSite(ImageMapMessages.InvalidImage)
            .getOrElse(ImageMapMessages.English(ImageMapMessages.InvalidImage))
        )
        val map = ImageMap(lines.title, options, areas, noPicture, page.source(tag))
        state = state.copy(made = state.made :+ map)
        Vector(Part.Of(map))

  private def timeline(tag: Tag): Vector[Part] =
    val text = tag.content.getOrElse("")
    page.holdBeside(text.length.toLong)
    val one = Timelines.of(text, page.source(tag))
    state = state.copy(made = state.made :+ one)
    Vector(Part.Of(one))

  private def map(tag: Tag, place: TagPlace, reader: MapTags): Vector[Part] =
    reader.read(tag, place) match
      case Left(MapFault(errors, titles)) =>
        titles.foreach(inPlace(tag, place, _))
        // The wiki lists there each rule that the data do not follow.
        if errors.contains(MapError.NotGeoJson) then page.tell(Problem.Kind.MapErrors)
        reader.told(errors, tag)(text => passage(TagText.of(tag, text), isOfPage = false))
      case Right((arguments, data)) =>
        val titles = data.titles.map(inPlace(tag, place, _))
        // The maps in the titles are counted before.
        val (numbered, counters, marker) = data.numbered(state.counters)
        state = state.copy(counters = counters)
        val map = reader.map(arguments, numbered, titles, marker)(inPlace(tag, place, _))
        state = state.copy(made = state.made :+ map)
        Vector(Part.Of(map))

  /** Keeps what an indicator has for the skin; in the page it shows nothing but an error. */
  private def beside(tag: Tag, place: TagPlace): Vector[Part] =
    Attributes.wikitext(tag, place, "name").filterNot(CiteArguments.isBlank) match
      case None =>
        val message = page.message(IndicatorMessages.NoName)
        // MediaWiki parses the message apart from the page, whose links have none of its.
        val inside = passage(TagText.of(tag, message), isOfPage = false)
        Vector(Part.Html("<span class=\"error\">"), inside, Part.Html("</span>"))
      case Some(name) =>
        val text = inPlace(tag, place, tag.content.getOrElse(""))
        state =
          state.copy(indicators = state.indicators :+ (Php.trimmed(Marks.removed(name)), text))
        Vector.empty

  /** `text` of `tag`, which may ask for the arguments of the template in which the tag stands. */
  private def inPlace(tag: Tag, place: TagPlace, text: String): Passage =
    val expanded = place.expanded(text, _ => Some(tag))
    page.holdBeside(expanded.text.length.toLong)
    kept(Passage(expanded, isShown = true, isOfPage = true))

  private def styled(tag: Tag): Vector[Part] = styles.read(tag) match
    case TemplateStyles.Shown.Style(opening, css) =>
      Vector(Part.Html(s"$opening${page.aside(css)}</style>"))
    case TemplateStyles.Shown.Error(message) =>
      // MediaWiki parses the message apart from the page, whose links have none of its.
      val inside = passage(TagText.of(tag, message), isOfPage = false)
      Vector(Part.Html("<strong class=\"error\">"), inside, Part.Html("</strong>"))
    case TemplateStyles.Shown.NotKnown(title) =>
      page.tell(Problem.Kind.PageNotKnown(title))
      Vector.empty

  /** Shows a tag that stands in another one of Cite, where it means nothing. */
  private def asText(tag: Tag, written: String): Boolean =
    results.put(tag, Vector(Part.Html(Escaping.htmlWithApostrophe(written))))
    false

  private def ref(tag: Tag): Vector[Part] =
    val used = arguments.ofRef(tag, tag.content, state.list)
    if used.isPart then page.tell(Problem.Kind.NoTag(Ref))
    val text = tag.content.filterNot(CiteArguments.isBlank).map(TagText.of(tag, _))
    if state.list.isDefined then
      defined(used, text)
      Vector.empty
    else if used.errors.exists(_.isFatal) then
      state = state.copy(references = state.references.withInvalid)
      errorOf(used.errors, Some(tag))
    else
      val (references, one) = state.references.used(tag, used, text)(isSame)
      state = state.copy(references = references)
      one.toVector.map: known =>
        if known.group.isEmpty then passage(TagText.of(tag, texts.mark(known)))
        else
          state = state.copy(groups = state.groups :+ known.group)
          Part.Of(kept(Passage(ofGroup(tag, known), isShown = true, isOfPage = true)))

  /** The number of a footnote in a group, which waits until all groups are known: the wiki is asked
    * about their labels at once.
    */
  private def ofGroup(tag: Tag, one: Reference): TagPage.Expanded = page.at(tag):
    val mark = TagText.of(tag, texts.mark(one))
    page.expanded(mark.text, mark.tagAt)

  /** Makes the numbers that wait, all of them among what was made from the place `first` on. */
  private def numbered(first: Int): Unit = if state.groups.nonEmpty then
    page.ask(state.groups.distinct.map(CiteMessages.ofGroup))
    val waiting = state.made.drop(first)
    // A `<ref>` in a number means nothing, as in the number of a footnote without a group.
    state = state.copy(made = state.made.take(first), groups = Vector.empty, isInRef = true)
    waiting.foreach: one =>
      one match
        case passage: Passage => passage.expanded: Unit
        case _                => ()
      // What it has made itself is read before it.
      state = state.copy(made = state.made :+ one)
    state = state.copy(isInRef = false)

  /** Takes in a `<ref>` of a list. What is wrong with it is told after the list. */
  private def defined(used: RefArguments, text: Option[TagText]): Unit =
    val isUnused = used.usedName.exists(!state.references.isKnown(used.group, _))
    val missing =
      Option.when(isUnused)(CiteError.warning("references_missing_key", used.encodedName))
    val errors = CiteError.joined(used.errors, missing.toVector)
    if errors.exists(_.isFatal) then
      state = state.copy(errors = CiteError.joined(state.errors, errors.take(1)))
    else
      val references = state.references.defined(used.copy(errors = errors), text)
      state = state.copy(references = references)

  private def list(tag: Tag): Vector[Part] =
    val used = arguments.ofList(tag)
    state = state.copy(list = Some(used.group))
    tag.content.filterNot(CiteArguments.isBlank).foreach(inList(tag, _))
    val parts =
      if used.errors.nonEmpty then errorOf(used.errors, Some(tag))
      else
        val made = listOf(used.group, used.responsive)
        val errors = state.errors
        state = state.copy(errors = Vector.empty)
        val told = errors.zipWithIndex.flatMap: (error, n) =>
          Part.Html(if n == 0 then "\n" else "<br />\n") +: errorOf(Vector(error), Some(tag))
        made ++ told
    state = state.copy(list = None)
    parts

  /** Reads what stands in the list `tag`. The `<ref>`s that `#tag` has put there were read before,
    * as if they stood in the page: the last ones that were read are taken for them.
    */
  private def inList(tag: Tag, text: String): Unit =
    val marks = RefMark.matcher(text)
    val (references, again) =
      state.references.rolledBack(Iterator.continually(marks.find()).takeWhile(identity).size)
    state = state.copy(references = references)
    again.foreach(ref)
    passage(TagText.of(tag, text), isShown = false): Unit

  private def listOf(group: String, responsive: Option[Boolean]): Vector[Part] =
    val (references, all) = state.references.taken(group)
    state = state.copy(references = references)
    if all.isEmpty then Vector.empty
    else
      // The oldest one decides, which may have no group of its own.
      val named = Some(all.minBy(_.id).group).filter(_.nonEmpty)
      val attributes =
        Attribute("class", "references") +: named.map(Attribute("data-mw-group", _)).toVector
      val (opening, closing) =
        if responsive.getOrElse(rules.responsive) then
          val columns = if all.size > MostInColumn then " mw-references-columns" else ""
          (s"<div class=\"mw-references-wrap$columns\">", "</div>")
        else ("", "")
      val inside = passage(texts.list(all))
      Vector(
        Part.Html(s"$opening<ol${HtmlAttributes.written(attributes)}>"),
        inside,
        Part.Html(s"</ol>$closing")
      )

  /** What the page shows for `errors`: the first of them. */
  private def errorOf(errors: Vector[CiteError], tag: Option[Tag]): Vector[Part] =
    val (opening, closing) = texts.around
    errors
      .take(1)
      .flatMap: error =>
        val text = texts.wikitext(error)
        val inside = passage(tag.fold(TagText(text))(TagText.of(_, text)))
        Vector(Part.Html(opening), inside, Part.Html(closing))

  /** Expands `text`, whose HTML is made later. */
  private def passage(text: TagText, isShown: Boolean = true, isOfPage: Boolean = true): Part =
    Part.Of(made(text, isShown, isOfPage))

  private def made(text: TagText, isShown: Boolean = true, isOfPage: Boolean = true): Passage =
    val expanded = page.expanded(text.text, text.tagAt)
    kept(Passage(expanded, isShown, isOfPage))

  private def kept(one: Passage): Passage =
    state = state.copy(made = state.made :+ one)
    one

  /** Whether two texts show the same, though the marks of their tags differ. */
  private def isSame(one: TagText, other: TagText): Boolean =
    one.text == other.text ||
      (one.hasMarks || other.hasMarks) && printOf(one) == printOf(other)

  /** That of `text` with what its tags show. They may show far more than the page has: a template
    * may put one tag in many places.
    */
  private def printOf(text: TagText): TextPrint =
    // Kept in the text itself: one that stays may be compared in many calls that are given up.
    text.printed(printOf(text.text))

  private def printOf(text: String): TextPrint =
    page
      .partsOf(text)
      .foldLeft(TextPrint.Empty): (before, part) =>
        before ++ part.fold(TextPrint.of, printOf(_, _))

  private def printOf(mark: String, held: Marks.Held): TextPrint = held match
    case Marks.Held.OfItem(html, _) => kept(html)(TextPrint.of(html))
    case Marks.Held.OfHeading(_)    => TextPrint.Empty
    case Marks.Held.OfTag(tag) if byName.contains(Attributes.lowered(tag.name)) =>
      printsBy.get(tag) match
        case Some(Print.Never) => TextPrint.of(mark)
        case known             => kept(tag)(printBy(tag, known))
    case Marks.Held.OfTag(tag) if BySource(Attributes.lowered(tag.name)) =>
      kept(tag)(TextPrint.of(page.source(tag)))
    case Marks.Held.OfTag(tag) if isMap(Attributes.lowered(tag.name)) =>
      kept(tag)(TextPrint.of(page.source(tag) + idsOf(tag)))
    case Marks.Held.OfTag(tag) if isRead(Attributes.lowered(tag.name)) => TextPrint.of(mark)
    case Marks.Held.OfTag(tag) => kept(tag)(TextPrint.of(core.html(tag).html))

  private def printBy(tag: Tag, known: Option[Print]): TextPrint = known match
    case Some(Print.Shown(html, inside)) => TextPrint.of(html) ++ printOf(inside.expanded.text)
    case Some(Print.SourceAnd(more))     => TextPrint.of(page.source(tag) + more())
    case _                               => TextPrint.of(page.source(tag))

  /** Markers that are counted make two maps differ that are written the same. */
  private def idsOf(tag: Tag): String =
    results
      .get(tag)
      .getOrElse(Vector.empty)
      .collect { case Part.Of(map: PageMap) => map.data.id }
      .mkString

  private def kept(what: AnyRef)(print: => TextPrint): TextPrint =
    prints
      .get(what)
      .getOrElse:
        val made = print
        prints.put(what, made)
        made

  /** Writes the numbers that wait, and makes the lists of the groups that have none. */
  def ended(): Unit =
    numbered(0)
    ofPage = state.made.size
    val parts = state.references.names.flatMap: group =>
      if group.isEmpty then listOf(group, None)
      else
        val error = CiteError.fatal("group_refs_without_references", texts.encoded(group))
        Part.Html("<br />") +: errorOf(Vector(error), None)
    // The texts of these lists were read only now, and may have footnotes of their own.
    numbered(ofPage)
    last = if parts.isEmpty then parts else Part.Html("\n") +: parts
    open.ended()

private[html] object PageTags:

  private val Ref = "ref"
  private val List = "references"
  private val Shown = "gallery"
  private val Parted = "imagemap"
  private val Drawn = Timelines.Tag
  private val Styles = "templatestyles"
  private val Beside = "indicator"

  /** Tags that show the same when they are written so. */
  private val BySource = Set(Shown, Parted, Drawn, Styles, Beside) ++ FormulaTags.Names

  /** The tags that are read whatever the wiki has. */
  private val Always = BySource ++ Set(Ref, List)

  /** The tags that no extension may have. */
  val OwnNames: Set[String] = Always ++ MapTags.Names ++ Set("nowiki", "pre")

  /** What a tag has made, read after what was made before it. */
  type Made = Passage | Gallery | ImageMap | Timeline | PageMap | OwnMade

  /** A text. One that is not shown still counts for its links, and one that is not of the page, a
    * message, does not.
    */
  final class Passage(
      expansion: => TagPage.Expanded,
      val isShown: Boolean,
      val isOfPage: Boolean
  ):
    /** Made when it is first asked for. */
    lazy val expanded: TagPage.Expanded = expansion

  /** A part of what stands for a tag. */
  enum Part:
    case Html(html: String)
    case Of(made: Made)

  /** What was read so far.
    *
    * @param groups
    *   those of the footnotes whose numbers wait
    * @param isInRef
    *   whether what is read now stands in the text that a `<ref>` has made
    * @param list
    *   the group of the `<references>` that is read now
    * @param errors
    *   what is wrong with the `<ref>`s in it
    * @param counters
    *   the last number of the markers of maps, by the names that they ask by
    */
  final private case class State(
      references: References,
      made: Vector[Made],
      groups: Vector[String],
      indicators: Vector[(String, Passage)],
      isInRef: Boolean,
      list: Option[String],
      errors: Vector[CiteError],
      counters: Map[String, Int]
  )

  private object State:
    val Empty: State =
      State(
        References.empty,
        Vector.empty,
        Vector.empty,
        Vector.empty,
        isInRef = false,
        None,
        Vector.empty,
        Map.empty
      )

  /** A longer list stands in columns. */
  private val MostInColumn = 10

  private val RefMark = Pattern.compile(s"${Pattern.quote(Marks.Prefix)}-(?:ext-)?(?i:ref\\b)")
