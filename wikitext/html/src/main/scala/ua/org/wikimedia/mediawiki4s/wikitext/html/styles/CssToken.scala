package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

/** What a token of a style sheet is (CSS Syntax Module Level 3). */
private[styles] enum CssKind:
  case Ident, Function, AtKeyword, Hash, Text, BadText, Url, BadUrl, Delim, Number, Percentage,
    Dimension, Space, CommentOpen, CommentClose, Colon, Semicolon, Comma, SquareOpen, SquareClose,
    RoundOpen, RoundClose, CurlyOpen, CurlyClose, End

  /** A number that is too large. */
  case BadNumber

/** Where something stands in a style sheet: its line and its character there, both from 1. */
final private[styles] case class CssPlace(line: Int, column: Int)

private[styles] object CssPlace:
  /** That of what stands nowhere in the sheet, as MediaWiki tells it. */
  val Nowhere: CssPlace = CssPlace(-1, -1)

/** A token of a style sheet.
  *
  * @param value
  *   the name or the text with its escapes read, the unit of a dimension
  * @param number
  *   the number as it is written, empty for what has none
  * @param isId
  *   whether the name after a `#` may be that of an element
  * @param at
  *   its number in the sheet, by which it is told from others; -1 for one that was put in
  * @param isSignificant
  *   whether a white space must stay
  * @param rangeLength
  *   how many components of a range of characters begin here, which may have no comment between
  *   them
  */
final private[styles] case class CssToken(
    kind: CssKind,
    value: String = "",
    number: String = "",
    isId: Boolean = false,
    place: CssPlace = CssPlace.Nowhere,
    at: Int = -1,
    isSignificant: Boolean = true,
    rangeLength: Int = 0
):

  def is(mark: String): Boolean = kind == CssKind.Delim && value == mark

  /** Whether a number has no point and no exponent. */
  def isInteger: Boolean = number.nonEmpty && !number.exists(".eE".contains(_))

  /** The token as MediaWiki writes it (`Token::__toString`): nothing that it holds ends a string, a
    * comment or the element that the sheet stands in.
    */
  def text: String = kind match
    case CssKind.Ident     => CssEscapes.ident(value)
    case CssKind.Function  => s"${CssEscapes.ident(value)}("
    case CssKind.AtKeyword => s"@${CssEscapes.ident(value)}"
    case CssKind.Hash      =>
      if isId then s"#${CssEscapes.ident(value)}" else s"#${CssEscapes.name(value)}"
    case CssKind.Text                       => s"\"${CssEscapes.quoted(value)}\""
    case CssKind.Url                        => s"url(\"${CssEscapes.quoted(value)}\")"
    case CssKind.BadText                    => "'badstring\n"
    case CssKind.BadUrl                     => "url(badurl'')"
    case CssKind.Delim                      => if value == "\\" then "\\\n" else value
    case CssKind.Number | CssKind.BadNumber => number
    case CssKind.Percentage                 => s"$number%"
    case CssKind.Dimension                  => s"$number${CssEscapes.unit(number, value)}"
    case CssKind.Space                      => " "
    case CssKind.CommentOpen                => "<!--"
    case CssKind.CommentClose               => "-->"
    case CssKind.Colon                      => ":"
    case CssKind.Semicolon                  => ";"
    case CssKind.Comma                      => ","
    case CssKind.SquareOpen                 => "["
    case CssKind.SquareClose                => "]"
    case CssKind.RoundOpen                  => "("
    case CssKind.RoundClose                 => ")"
    case CssKind.CurlyOpen                  => "{"
    case CssKind.CurlyClose                 => "}"
    case CssKind.End                        => ""

private[styles] object CssToken:

  import CssKind.*

  /** `tokens` as text without the white space that means nothing (`Util::stringify`). */
  def minified(tokens: Vector[CssToken]): String =
    val last = tokens.length - 1
    val kept = tokens.iterator.zipWithIndex
      .filter: (token, n) =>
        token.isSignificant || (token.kind == Space && n > 0 && n < last &&
          mustPart(tokens(n - 1), tokens(n + 1)))
      .map((token, _) => token)
      .toVector
    val out = StringBuilder()
    // How many of the tokens from each on belong to a range of characters that began before it.
    val left = kept.scanLeft(0)((left, token) => math.max(left, token.rangeLength) - 1)
    kept.indices.foreach: n =>
      if n > 0 && left(n) <= 0 && mustPart(kept(n - 1), kept(n)) then out ++= "/**/"
      out ++= kept(n).text
    out.result()

  /** Whether two tokens beside each other would be read as others (`Token::separate`). */
  def mustPart(first: CssToken, second: CssToken): Boolean =
    Parted.get(sign(first)).exists(_.contains(sign(second)))

  private def sign(token: CssToken): CssKind | String =
    if token.kind == Delim then token.value else token.kind

  private val Words = Set[CssKind | String](Ident, Function, Url, BadUrl)
  private val Numbers = Set[CssKind | String](Number, Percentage, Dimension)
  private val AfterName = Words ++ Numbers + "-"

  private val Parted = Map[CssKind | String, Set[CssKind | String]](
    Ident -> (AfterName + CommentClose + RoundOpen + Hash),
    AtKeyword -> (AfterName + CommentClose),
    Hash -> (AfterName + CommentClose + Hash),
    Dimension -> (AfterName + CommentClose + Hash),
    "#" -> AfterName,
    "-" -> AfterName,
    Number -> (Words ++ Numbers + "%" + Hash),
    "@" -> (Words + "-"),
    "." -> Numbers,
    "+" -> Numbers,
    "/" -> Set("*"),
    "<" -> (Words + "!" + "/")
  )
