package ua.org.wikimedia.mediawiki4s.wikitext

import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8
import java.util.regex.Matcher

/** Where the address of a link to the web ends, and what the link leads to. */
private[wikitext] object AddressRules:

  /** The characters that no address has as it is written on a page. */
  val NotInside: String = "\\]\\[<>\"\\x00-\\x20\\x7F\\p{Zs}\\x{FFFD}"

  /** What an address has at least after its protocol, and what else follows it. */
  val Rest: String =
    s"(?:[0-9.]++|\\[[0-9A-Fa-f:.]++\\]|[^$NotInside])[^$NotInside]*+"

  private val Unsafe = "[\\]\\[<>\"\\x00-\\x20\\x7F|]+".r
  private val Parts = "(?ds)([^:]+:)(//[^/]+)?(.*)".r

  /** Characters of the name of a host that nobody sees. */
  private val Unseen =
    ("[\\s\\p{Z}\\u0085\\u00AD\\u034F\\u061C\\u115F\\u1160\\u17B4\\u17B5\\u180B-\\u180E\\u200B-\\u200F" +
      "\\u202A-\\u202E\\u2060-\\u206F\\u3164\\uFE00-\\uFE0F\\uFEFF\\uFFA0\\uFFF0-\\uFFF8" +
      "\\x{1BCA0}-\\x{1BCA3}\\x{1D173}-\\x{1D17A}\\x{E0000}-\\x{E0FFF}]").r
  private val SixInCodes = "//%5B([0-9A-Fa-f:.]+)%5D((?::[0-9]+)?)".r

  /** The address that a link to `written` has (`Sanitizer::cleanUrl`). */
  def clean(written: String): String =
    val decoded = CharacterReferences.decoded(written)
    val safe = Unsafe.replaceAllIn(
      decoded,
      found => Matcher.quoteReplacement(URLEncoder.encode(found.matched, UTF_8))
    )
    safe match
      case Parts(protocol, host, rest) =>
        val seen = Option(host).fold("")(Unseen.replaceAllIn(_, "")) match
          case SixInCodes(address, port) => s"//[$address]$port"
          case other                     => other
        protocol + seen + rest
      case _ => safe

  /** How many characters of `written`, an address that stands by itself from its protocol on,
    * belong to it: none of what ends a sentence, and no code of an angle or a blank
    * (`Parser::makeFreeExternalLink`).
    */
  def freeEnd(written: String): Int =
    val whole = EndingCode.findFirstMatchIn(written).fold(written.length)(_.start)
    val marks = if written.lastIndexOf('(', whole - 1) >= 0 then EndMarks else s"$EndMarks)"
    val end = written.lastIndexWhere(marks.indexOf(_) < 0, whole - 1) + 1
    val isCode = end < whole && written.charAt(end) == ';' &&
      OpenCode.findFirstIn(written.substring(0, end)).isDefined
    if isCode then end + 1 else end

  /** How many characters of `address`, one in brackets, belong to it: the label begins with the
    * code of an angle.
    */
  def bracketEnd(address: String): Int =
    Angle.findFirstMatchIn(address).fold(address.length)(_.start)

  private val EndMarks = ",;\\.:!?"
  private val EndingCode =
    "&(?:lt|gt|nbsp|#x0*(?:3[CcEe]|[Aa]0)|#0*(?:60|62|160));".r

  /** A code before its `;`. */
  private val OpenCode = "(?i)&(?:[a-z]++|#x[0-9a-f]++|#[0-9]++)$".r
  private val Angle = "&(?:lt|gt);".r
