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

  /** What is left out. */
  private[text] val leftOut: Selectors = Selectors(selectors)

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

  /** Takes `selectors` from the list of what is left out, each as it is on the list: after
    * `keeping("div")` a `<div class="noprint">` is still left out, by its class.
    *
    * @throws java.lang.IllegalArgumentException
    *   for one that is no selector
    */
  def keeping(selectors: String*): TextRules =
    val kept = selectors.map(TextSelector.read).toSet
    changed(selectors = this.selectors.filterNot(kept))

  /** With what the tables of the page say, as `keeping("table")`. By [[TextRules.Reading]] each row
    * is a line with a tab between its cells, by [[TextRules.Extract]] the lines are those of the
    * HTML. Tables that are boxes beside the article stay left out by their classes.
    */
  def withTables: TextRules = keeping("table")

  /** With the words under pictures and in galleries, while the pictures themselves say nothing. */
  def withCaptions: TextRules = changed(hasCaptions = true)

  def headings(form: HeadingForm): TextRules = changed(headings = form)

  private def changed(
      selectors: Vector[TextSelector] = selectors,
      headings: HeadingForm = headings,
      hasCaptions: Boolean = hasCaptions
  ): TextRules = TextRules(selectors, headings, hasCaptions, isForReading)

object TextRules:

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

  /** The text that MediaWiki's extension TextExtracts gives for a page (`prop=extracts` with
    * `explaintext`) on Wikimedia's wikis, to the character: without tables, any `<div>`, pictures
    * and footnotes. The line breaks are those of the HTML, so what stands beside each other there
    * without one runs together, and an item of a list looks like a paragraph.
    */
  val Extract: TextRules =
    TextRules(ByExtension, HeadingForm.Wiki, hasCaptions = false, isForReading = false)

  /** The text for reading and analysis, laid out as a browser does it. Paragraphs, lists and
    * quotations have an empty line between them; items have `- ` or their number, two blanks for
    * each list around them, and definitions two blanks; `<br>` begins a line; blanks are one.
    *
    * A `<div>` is read, but for the boxes that wikis put beside their articles, by their classes:
    * of navigation, of facts, of notices. A wiki that has others needs them named
    * ([[TextRules.without]]). Tables, footnotes and pictures are left out as in [[Extract]], and
    * what the page's own style hides. A heading with nothing under it is left out.
    */
  val Reading: TextRules = TextRules(
    ByExtension.filterNot(_ == TextSelector.OfTag("div")) ++
      (NotText.selectors :+ ".mw-broken-media").map(TextSelector.read),
    HeadingForm.Wiki,
    hasCaptions = false,
    isForReading = true
  )
