package ua.org.wikimedia.mediawiki4s.wikitext.html.text

import java.util.Locale
import java.util.regex.Pattern

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.{Element, PlainTree}

/** Writes the text of a page. */
private[html] object TextWriter:

  /** That of the HTML in `root`, by `rules`. */
  def written(root: Element, rules: TextRules): ArticleText =
    val form =
      if rules.isForReading then ReadingForm(rules.headings) else SourceForm(rules.headings)
    PlainTree.read(root, Selection(rules, form))
    form.result

/** How what is read of a page becomes its text. */
private[text] trait TextForm:
  def opened(element: Element): Unit
  def closed(element: Element): Unit
  def read(text: String): Unit

  /** `element` stands here and is not read.
    *
    * @param isShown
    *   whether a reader of the page sees it
    */
  def leftOut(element: Element, isShown: Boolean): Unit = ()
  def result: ArticleText

/** Tells `form` of what `rules` do not leave out. */
final private[text] class Selection(rules: TextRules, form: TextForm) extends PlainTree.Reader:

  import Selection.*

  // scalafix:off DisableSyntax.var
  /** The picture or the gallery that is being read, and the words of it. */
  private var picture: Option[Element] = None
  private var caption: Option[Element] = None
  // scalafix:on DisableSyntax.var

  /** The usual rules leave out what is around a caption, such as any `<div>`. */
  private val named = rules.named

  private def isSilent: Boolean = picture.nonEmpty && caption.isEmpty

  def opened(element: Element): Boolean =
    val isRead =
      if isSilent && (hasNoCaption(element) || named.matches(element) || isHiddenHere(element)) then
        false
      else if isSilent then
        if Captions.matches(element) then caption = Some(element)
        true
      else if isAroundHeading(element) then true
      else if Unsupported.matches(element) || isHiddenHere(element) then false
      else if !rules.selection.matches(element) then true
      else
        val isPicture =
          rules.hasCaptions && picture.isEmpty && Pictures.matches(element) && !hasNoCaption(
            element
          )
        if isPicture then picture = Some(element)
        isPicture
    if !isSilent then
      if isRead then form.opened(element) else form.leftOut(element, !isGone(element))
    isRead

  private def isHiddenHere(element: Element): Boolean = rules.isForReading && isHidden(element)

  def closed(element: Element): Unit =
    if !isSilent then form.closed(element)
    if caption.exists(_ eq element) then caption = None
    if picture.exists(_ eq element) then picture = None

  def read(text: String): Unit = if !isSilent then form.read(text)

private[text] object Selection:

  /** What the renderer shows as it is written. */
  private val Unsupported = selectors(".mw4s-unsupported")

  /** Holds a picture or several. */
  private val Pictures = selectors("figure", ".gallery", ".thumb")
  private val Captions = selectors("figcaption", ".gallerytext", ".gallerycaption", ".thumbcaption")

  private def selectors(all: String*): Selectors = Selectors(all.toVector.map(TextSelector.read))

  /** Whether `element` is the `<div>` that MediaWiki puts around a heading of wikitext after an
    * extension has seen the page (`HandleSectionLinks`), and not one that the page has.
    */
  private def isAroundHeading(element: Element): Boolean =
    element.tag.name == "div" && element.children
      .nextOption()
      .exists:
        case heading: Element =>
          Heading.levelOf(heading).exists(level => isOf(element, level)) &&
          !Selectors.classesOf(heading).contains(HtmlHeading)
        case _ => false

  private def isOf(element: Element, level: Int): Boolean =
    PlainTree.attribute(element, "class").contains(s"mw-heading mw-heading$level")

  /** Whether `element` is a picture whose caption, if it has one, MediaWiki's styles do not show
    * (`content.media-common.less`).
    */
  private def hasNoCaption(element: Element): Boolean =
    element.tag.name == "figure" &&
      !Selectors.wordsOf(element, "typeof").exists(WithCaption)

  private val WithCaption = Set("mw:File/Thumb", "mw:File/Frame")

  /** Whether the page's own style shows nothing of `element`. */
  private def isHidden(element: Element): Boolean =
    isGone(element) || Styles.Visibility.of(element).contains("hidden")

  /** Whether `element` has not even a place in the page. */
  def isGone(element: Element): Boolean = Styles.Display.of(element).contains("none")

  /** The class of headings that a page has as HTML. */
  private val HtmlHeading = "mw-html-heading"

/** What the `style` of an element itself says. */
private[text] object Styles:

  /** `values` are all that it may have: a browser passes over a declaration with another one. */
  final class Property(name: String, values: String*):

    private val declaration = Pattern.compile(
      s"(?i)(?:^|;)\\s*+$name\\s*+:\\s*+(${values.mkString("|")})\\s*+(!\\s*+important\\s*+)?(?=;|$$)"
    )

    /** The value that holds, in small letters: the last one, or the last important one. */
    def of(element: Element): Option[String] =
      PlainTree
        .attribute(element, "style")
        .flatMap: style =>
          val all = declaration.matcher(style).results.toList.asScala
          all.findLast(_.start(Important) >= 0).orElse(all.lastOption)
        .map(_.group(1).toLowerCase(Locale.ROOT))

  /** The group of a declaration that is there when it is important. */
  private val Important = 2

  private val ForAll = Vector("inherit", "initial", "unset", "revert", "revert-layer")

  val Display: Property = Property(
    "display",
    Vector("none", "contents", "block", "flex", "grid", "table", "flow-root", "list-item") ++
      Vector("inline", "inline-block", "inline-flex", "inline-grid", "inline-table", "run-in") ++
      Vector("table-row", "table-cell", "table-caption", "table-column", "table-column-group") ++
      Vector("table-row-group", "table-header-group", "table-footer-group") ++
      Vector("ruby", "ruby-base", "ruby-text", "ruby-base-container", "ruby-text-container") ++
      ForAll*
  )

  val Visibility: Property =
    Property("visibility", Vector("visible", "hidden", "collapse") ++ ForAll*)

private[text] object Heading:

  private val Levels = (1 to 6).map(level => s"h$level" -> level).toMap // scalafix:ok NoMagicNumber

  def levelOf(element: Element): Option[Int] = Levels.get(element.tag.name)
