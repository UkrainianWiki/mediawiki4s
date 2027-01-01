package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale
import java.util.regex.Matcher

import scala.annotation.tailrec
import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.user.UserTarget
import ua.org.wikimedia.mediawiki4s.wikitext.CharacterReferences

/** The addresses of links to the web. */
private[html] object WebAddress:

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

  private val Six =
    ("(?is)(?:[a-z][a-z0-9+.-]*:)?//(?:(?:[a-z0-9\\-._~!$&'()*+,;=:]|%[0-9a-f]{2})*+@)?" +
      "\\[((?:[0-9a-f:]|%3[0-A]|%[46][1-6])+)\\](?:[:/?#].*)?").r
  private val NotAsIs = "[^!#-;=?-Z_a-z~]+".r
  private val Code = "%[0-9A-Fa-f]{2}".r

  /** `address` in the one way in which MediaWiki records it (`Parser::normalizeLinkUrl`). */
  def normal(address: String): String =
    val whole = percentCoded(address)
    val double = whole.indexOf("//")
    val slash = whole.indexOf('/', if double < 0 then 0 else double + "//".length)
    val (beforeSection, section) = cut(whole, whole.indexOf('#'))
    val (beforeQuery, query) = cut(beforeSection, beforeSection.indexOf('?'))
    val (host, path) = cut(beforeQuery, if slash < beforeQuery.length then slash else -1)
    val plainHost = withPlain(host, s"$Reserved/?")
    withSix(address, plainHost) + withoutDots(withPlain(path, s"$Reserved/?")) +
      withPlain(query, s"$Reserved&=+;") + withPlain(section, Reserved)

  private val Reserved = "\"#%<>[\\]^`{|}"

  private def percentCoded(text: String): String =
    NotAsIs.replaceAllIn(
      text,
      found => Matcher.quoteReplacement(URLEncoder.encode(found.matched, UTF_8).replace("+", "%20"))
    )

  private def cut(text: String, at: Int): (String, String) =
    if at < 0 then (text, "") else text.splitAt(at)

  /** `part` with the codes of characters that may stand there by themselves read. */
  private def withPlain(part: String, unsafe: String): String =
    val out = StringBuilder()
    // An address of an upload has a thousand codes, so no pattern is tried at each.
    @tailrec def from(at: Int): String =
      val next = part.indexOf('%', at)
      out ++= part.substring(at, if next < 0 then part.length else next)
      if next < 0 then out.toString
      else
        val end = next + CodeLength
        if end > part.length || !isHex(part.charAt(next + 1)) || !isHex(part.charAt(end - 1)) then
          out += '%'
          from(next + 1)
        else
          val char = Integer.parseInt(part, next + 1, end, Hexadecimal).toChar
          if char > ' ' && char < Delete && unsafe.indexOf(char) < 0 then out += char
          else out ++= part.substring(next, end).toUpperCase(Locale.ROOT)
          from(end)
    from(0)

  private def isHex(char: Char): Boolean = char < Delete && Character.digit(char, Hexadecimal) >= 0

  /** An address of the sixth version keeps its brackets. */
  private def withSix(address: String, host: String): String = address match
    case Six(written) if UserTarget.Ip.parse(percentRead(written)).isDefined =>
      val ip = percentRead(written)
      val coded = s"%5B$ip%5D"
      val at = host.toLowerCase(Locale.ROOT).indexOf(coded.toLowerCase(Locale.ROOT))
      if at < 0 then host
      else s"${host.substring(0, at)}[$ip]${host.substring(at + coded.length)}"
    case _ => host

  private def percentRead(text: String): String =
    Code.replaceAllIn(
      text,
      found =>
        Matcher.quoteReplacement(
          Integer.parseInt(found.matched.substring(1), Hexadecimal).toChar.toString
        )
    )

  private val Hexadecimal = 16

  /** That of `%41`. */
  private val CodeLength = 3
  private val Delete = '\u007f'

  /** `path` without its `.` and `..`. */
  private def withoutDots(path: String): String =
    if !path.contains("/.") then path
    else
      val steps = path.substring(1).split("/", -1).toVector
      val kept = steps.foldLeft(Vector.empty[String]): (before, step) =>
        step match
          case "."  => before
          case ".." => before.dropRight(1)
          case _    => before :+ step
      val isFolder = steps.lastOption.exists(step => step == "." || step == "..")
      (if isFolder then kept :+ "" else kept).mkString("/", "/", "")

  private val Host =
    "(?i)(?:[a-z][a-z0-9+.-]*:)?//(?:[^/?#]*@)?([^/?#]*?)(?::[0-9]*)?(?:[/?#].*)?".r
  private val OtherDots: Regex = "[\u3002\uff0e\uff61]".r

  /** Whether the host of `address` is one of `domains` or below one
    * (`UrlUtils::matchesDomainList`).
    */
  def isIn(address: String, domains: Vector[String]): Boolean = address match
    case Host(host) if host.nonEmpty =>
      val dotted = s".${withDots(host)}"
      domains.exists(domain => dotted.endsWith(s".${withDots(domain)}"))
    case _ => false

  private def withDots(host: String): String = OtherDots.replaceAllIn(host, ".")

  /** Whether `address` is of the wiki at `server` itself (`ParserOutput::isLinkInternal`). */
  def isOf(server: String, address: String): Boolean =
    val here =
      if server.startsWith("//") then "(?i)https?:".r.replaceFirstIn(address, "") else address
    here.regionMatches(true, 0, server, 0, server.length) &&
    (here.length == server.length || "?/#".indexOf(here.charAt(server.length)) >= 0)
