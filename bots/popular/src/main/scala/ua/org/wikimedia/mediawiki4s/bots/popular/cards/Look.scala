package ua.org.wikimedia.mediawiki4s.bots.popular.cards

/** The size of a card: a square for the blog, a tall story for social media. */
enum Shape(val width: Int, val height: Int):
  case Square extends Shape(1080, 1080)
  case Story extends Shape(1080, 1920)

  /** The name a card's file takes. */
  def fileName: String = toString.toLowerCase

/** How a card is coloured and set.
  *
  * @param barRadius
  *   the bars' corners; `None` for round ends
  * @param logoFiles
  *   the logos' file names on Commons, the Wikipedia globe first
  */
final case class Look(
    name: String,
    background: String,
    grid: Boolean,
    titleFill: String,
    periodFill: String,
    barFill: String,
    barText: String,
    footerFill: String,
    footerOpacity: Double,
    barRadius: Option[Double],
    uppercase: Boolean,
    regular: Face,
    bold: Face,
    italic: Face,
    logoFiles: Vector[String]
)

object Look:
  private val Montserrat = "Montserrat"
  private val NotoSans = "Noto Sans"
  private val White = "#ffffff"
  private val FooterOpacity = 0.75
  private val Opaque = 1.0
  private val CodexRadius = 2.0

  /** Wikimedia Ukraine's blue, sampled from its 2025 cards. */
  val Blue: Look = Look(
    name = "blue",
    background = "#004aad",
    grid = true,
    titleFill = White,
    periodFill = White,
    barFill = White,
    barText = "#101418",
    footerFill = White,
    footerOpacity = FooterOpacity,
    barRadius = None,
    uppercase = true,
    regular = Face(Montserrat, Weight.Medium),
    bold = Face(Montserrat, Weight.Bold),
    italic = Face(Montserrat, Weight.MediumItalic),
    logoFiles = Vector("Wikipedia-logo-v2.svg", "Wikimedia Ukraine logo horiz W.svg")
  )

  /** Codex's tokens (`@wikimedia/codex-design-tokens` 2.9.0): `background-color-base`,
    * `color-base`, `color-progressive`, `background-color-progressive`, `color-inverted`,
    * `color-subtle` and `border-radius-base`; Noto Sans stands for the system typeface.
    */
  val Codex: Look = Look(
    name = "codex",
    background = "#fff",
    grid = false,
    titleFill = "#202122",
    periodFill = "#36c",
    barFill = "#36c",
    barText = "#fff",
    footerFill = "#54595d",
    footerOpacity = Opaque,
    barRadius = Some(CodexRadius),
    uppercase = false,
    regular = Face(NotoSans, Weight.Regular),
    bold = Face(NotoSans, Weight.Bold),
    italic = Face(NotoSans, Weight.Italic),
    logoFiles = Vector("Wikipedia-logo-v2-uk.svg", "Wikimedia Ukraine logo horiz pms.svg")
  )

  val All: Vector[Look] = Vector(Blue, Codex)
