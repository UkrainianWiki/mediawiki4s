package ua.org.wikimedia.mediawiki4s.wikitext.math

/** The font of a part, as the attributes that a letter in it gets.
  *
  * @param variant
  *   the font of MathML, whose letters the text is written with
  * @param mathJax
  *   the font that MathJax is told, for two that MathML does not have
  */
private[math] final case class Font(variant: Option[String], mathJax: Option[String]):

  def attributes: Attributes =
    Attributes((mathJax.map(Font.MathJaxTag -> _) ++ variant.map(Font.VariantTag -> _)).toSeq*)

private[math] object Font:
  val Empty: Font = Font(None, None)
  val MathJaxTag: String = "data-mjx-variant"
  val VariantTag: String = "mathvariant"

  def of(variant: String): Font = Font(Some(variant), None)

/** What the other parts of its group do to a part (the `links` of `TexArray::linkArgs`). */
private[math] final case class Links(
    isNegated: Boolean = false,
    hasFunctionArgument: Boolean = false,
    dots: Option[String] = None,
    limitsBase: Option[Tex] = None,
    sidesetOperator: Option[Tex] = None
)

private[math] object Links:
  val Empty: Links = Links()

/** What is around a part of a formula while it is written (`RenderContext`).
  *
  * @param squashes
  *   whether letters side by side become one name, as in `\operatorname{ab}`
  * @param colors
  *   the colours that the formula has defined so far
  * @param isBeforeRight
  *   whether a `\right` follows the group
  */
private[math] final case class Context(
    style: MathStyle = MathStyle.Display,
    font: Font = Font.Empty,
    isInMatrix: Boolean = false,
    isInText: Boolean = false,
    squashes: Boolean = false,
    isInSideset: Boolean = false,
    colors: Map[String, String] = Map.empty,
    links: Links = Links.Empty,
    isBeforeRight: Boolean = false
):

  /** Of an argument: what holds for the group alone does not go on (`forArgument`). */
  def forArgument: Context =
    copy(squashes = false, links = Links.Empty, isBeforeRight = false)

  /** Of a part of the group that this is the context of (`TexArray::argContext`). */
  def forMember(links: Links = Links.Empty, colors: Map[String, String] = colors): Context =
    copy(links = links, colors = colors, isBeforeRight = false)
