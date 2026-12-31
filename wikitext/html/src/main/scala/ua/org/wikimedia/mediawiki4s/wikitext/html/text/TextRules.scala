package ua.org.wikimedia.mediawiki4s.wikitext.html.text

/** What of a page is in its text, and how it is written there: [[TextRules.Extract]] or
  * [[TextRules.Reading]], or one of them with changes. Each change gives new rules and leaves these
  * as they are.
  */
final class TextRules private (
    selectors: Vector[TextSelector],
    private[text] val headings: HeadingForm,
    private[text] val hasCaptions: Boolean,
    private[text] val isForReading: Boolean
):

  private[text] val selection: Selectors = Selectors(selectors)

  /** What the caller named beside what [[TextRules.Extract]] or [[TextRules.Reading]] leave out. */
  private[text] def named: Selectors =
    val usual = if isForReading then TextRules.ByReading else TextRules.ByExtension
    Selectors(selectors.diff(usual))

  /** The selectors of what is left out, each in the form that [[without]] and [[keeping]] take.
    * What the renderer does not support and, in [[TextRules.Reading]], what the page's own style
    * hides are left out beside them.
    */
  def leftOut: Vector[String] = selectors.map(_.toString)

  /** Leaves out the elements that `selectors` name, with all that is in them.
    *
    * A selector is a tag (`table`), a class (`.navbox`), an id (`#coordinates`) or a tag with a
    * class (`span.geo`), and nothing else of CSS.
    *
    * @throws java.lang.IllegalArgumentException
    *   for one that is none of these
    */
  def without(selectors: String*): TextRules =
    changed(selectors = (this.selectors ++ selectors.map(TextSelector.read)).distinct)

  /** Takes `selectors` from [[leftOut]], each as it is there: after `keeping("div")` a
    * `<div class="noprint">` is still left out, by its class.
    *
    * @throws java.lang.IllegalArgumentException
    *   for one that is not there, or is no selector
    */
  def keeping(selectors: String*): TextRules =
    val kept = selectors.map(TextSelector.read)
    val unknown = kept.filterNot(this.selectors.contains)
    if unknown.nonEmpty then
      val names = unknown.map(one => s"\"$one\"").mkString(", ")
      throw IllegalArgumentException(s"$names: not left out by these rules, see leftOut")
    changed(selectors = this.selectors.diff(kept))

  /** With what the tables of the page say.
    *
    * By [[TextRules.Reading]] each row is a line with a tab between its cells. A cell over several
    * columns or rows stands in the first of its places and leaves the others empty, so that what is
    * under a heading in the page has as many tabs before it as the heading. Empty cells at the end
    * of a row are not written, nor is a row of nothing else, and after 100,000 covered places in a
    * page cells cover no more. The words of a cell are on one line, those of a table in it too.
    *
    * By [[TextRules.Extract]] the lines are those of the HTML. Tables that are boxes beside the
    * article stay left out by their classes.
    */
  def withTables: TextRules = changed(selectors = selectors.filterNot(_ == TextRules.Tables))

  /** With the words under pictures and in galleries that a reader sees, while the pictures
    * themselves say nothing: a picture without a frame has a caption that no page shows.
    */
  def withCaptions: TextRules = changed(hasCaptions = true)

  def headings(form: HeadingForm): TextRules = changed(headings = form)

  private def changed(
      selectors: Vector[TextSelector] = selectors,
      headings: HeadingForm = headings,
      hasCaptions: Boolean = hasCaptions
  ): TextRules = TextRules(selectors, headings, hasCaptions, isForReading)

object TextRules:

  private val Tables = TextSelector.OfTag("table")

  /** What an extract goes without, though it is a part of the article: the sound of a word, a
    * legend.
    */
  private val OnlyInArticle =
    Set("div", ".noexcerpt", ".nomobile").map(TextSelector.read)

  /** What the extension TextExtracts leaves out (`ExtractFormatter`, `ExtractsRemoveClasses`), and
    * what Wikimedia's wikis add.
    */
  private val ByExtension = Vector(
    "img",
    "audio",
    "video",
    "table",
    "div",
    "figure",
    "script",
    "input",
    "style",
    "ul.gallery",
    "mw\\:editsection",
    "editsection",
    "meta",
    "sup.reference",
    "ol.references",
    ".error",
    ".nomobile",
    ".noprint",
    ".noexcerpt",
    ".sortkey",
    ".metadata",
    "span.coordinates",
    "span.geo-multi-punct",
    "span.geo-nondefault",
    "#coordinates"
  ).map(TextSelector.read)

  private val ByReading = ByExtension.filterNot(OnlyInArticle) ++
    (NotText.selectors ++ Vector(".mw-broken-media", "math")).map(TextSelector.read)

  /** The text that MediaWiki's extension TextExtracts gives for a page (`prop=extracts` with
    * `explaintext`) on Wikimedia's wikis, to the character: without tables, any `<div>`, pictures
    * and footnotes. The line breaks are those of the HTML, so what stands beside each other there
    * without one runs together, and an item of a list looks like a paragraph.
    */
  val Extract: TextRules =
    TextRules(ByExtension, HeadingForm.Wiki, hasCaptions = false, isForReading = false)

  /** The text for reading and analysis, laid out as a browser does it. Paragraphs, lists and
    * quotations have an empty line between them; items have `- ` or their number, two blanks for
    * each list around them, and definitions two blanks; `<br>` begins a line; blanks are one. A
    * power has raised characters (`10⁶`, `m²`), and how a word is read stands in brackets after it.
    *
    * A `<div>` is read, but for the boxes that wikis put beside their articles, by their classes:
    * of navigation, of facts, of notices. A wiki that has others needs them named
    * ([[TextRules.without]]). Tables, footnotes and pictures are left out as in [[Extract]], and
    * what the page's own style hides, and so are formulas, whose signs without their places say
    * something else. A heading with nothing under it is left out.
    */
  val Reading: TextRules =
    TextRules(ByReading, HeadingForm.Wiki, hasCaptions = false, isForReading = true)
