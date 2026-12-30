package ua.org.wikimedia.mediawiki4s.wikitext.html.text

import java.util.regex.Pattern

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

  /** `element` stands here and is not read. */
  def leftOut(element: Element): Unit = ()
  def result: ArticleText

/** Tells `form` of what `rules` do not leave out. */
final private[text] class Selection(rules: TextRules, form: TextForm) extends PlainTree.Reader:

  import Selection.*

  // scalafix:off DisableSyntax.var
  /** The picture or the gallery that is being read, and the words of it. */
  private var picture: Option[Element] = None
  private var caption: Option[Element] = None
  // scalafix:on DisableSyntax.var

  private def isSilent: Boolean = picture.nonEmpty && caption.isEmpty

  def opened(element: Element): Boolean =
    val isRead =
      if isSilent then
        if Captions.matches(element) then caption = Some(element)
        true
      else if isAroundHeading(element) then true
      else if Unsupported.matches(element) || (rules.isForReading && isHidden(element)) then false
      else if !rules.leftOut.matches(element) then true
      else
        val isPicture = rules.hasCaptions && picture.isEmpty && Pictures.matches(element)
        if isPicture then picture = Some(element)
        isPicture
    if !isRead then form.leftOut(element) else if !isSilent then form.opened(element)
    isRead

  def closed(element: Element): Unit =
    if !isSilent then form.closed(element)
    if caption.exists(_ eq element) then caption = None
    if picture.exists(_ eq element) then picture = None

  def read(text: String): Unit = if !isSilent then form.read(text)

private object Selection:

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

  /** Whether the page's own style shows nothing of `element`. */
  private def isHidden(element: Element): Boolean =
    PlainTree.attribute(element, "style").exists(Hiding.matcher(_).find())

  private val Hiding =
    Pattern.compile("(?i)(?:^|;)\\s*+(?:display\\s*+:\\s*+none|visibility\\s*+:\\s*+hidden)")

  /** The class of headings that a page has as HTML. */
  private val HtmlHeading = "mw-html-heading"

private[text] object Heading:

  private val Levels = (1 to 6).map(level => s"h$level" -> level).toMap // scalafix:ok NoMagicNumber

  def levelOf(element: Element): Option[Int] = Levels.get(element.tag.name)
