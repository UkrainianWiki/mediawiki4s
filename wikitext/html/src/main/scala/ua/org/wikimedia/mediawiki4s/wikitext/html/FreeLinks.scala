package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.Pattern

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{
  Escaping,
  ExpansionSite,
  Notices,
  Protocols,
  Urls
}

/** The addresses that stand on a page by themselves, and `RFC 1`, `PMID 1` and `ISBN …` where the
  * wiki makes links of them (`Parser::handleMagicLinks`). What stands in a tag or in a link stays.
  */
final private[html] class FreeLinks(
    protocols: Protocols,
    links: WebLinks,
    site: ExpansionSite,
    magicLinks: Set[String]
):

  import FreeLinks.*

  private val notices = Notices(site.messages)
  private val any = Pattern.compile(
    s"<|${protocols.startOf("RFC", "PMID", "ISBN")}(?<!$Letter)(?:(?<protocol>${protocols.absolute})(?<rest>${WebAddress.Rest})|" +
      s"(?<kind>RFC|PMID)$Blank++(?<number>[0-9]++)(?!$Letter)|" +
      s"ISBN$Blank++(?<isbn>(?:97[89]$Dash?)?(?:[0-9]$Dash?){9}[0-9Xx])(?!$Letter))"
  )

  def read(text: String): String =
    val out = StringBuilder()
    val found = any.matcher(text)
    val lines = Upcoming.of(text, "\n")
    val closings = Upcoming.of(text, "</a>")
    val angles = Upcoming.of(text, ">")

    /** Where the link or the tag that begins at `start` ends on its line. */
    def endOfTag(start: Int): Int =
      val line = lines.from(start + 1)
      val angle = angles.from(start + 1)
      val inside = start + LinkOpening
      val isLink = text.startsWith("<a", start) && inside <= text.length &&
        " \t\r\n>".indexOf(text.charAt(inside - 1)) >= 0
      val close = if isLink then closings.from(inside) else text.length
      if close < text.length && close < lines.from(inside) then close + "</a>".length
      else if angle < line then angle + 1
      else start + 1

    @tailrec def from(copied: Int, at: Int): Unit =
      if !found.find(at) then out ++= text.substring(copied): Unit
      else if text.charAt(found.start) == '<' then from(copied, endOfTag(found.start))
      else
        out ++= text.substring(copied, found.start)
        out ++= Option(found.group("protocol"))
          .map(free(_, found.group("rest")))
          .orElse(
            Option(found.group("kind")).filter(magicLinks).map(numbered(_, found.group("number")))
          )
          .orElse(Option(found.group("isbn")).filter(_ => magicLinks("ISBN")).map(book))
          .getOrElse(found.group)
        from(found.end, found.end)
    from(0, 0)
    out.toString

  /** What ends a sentence, and what is a code of an angle or a blank, is no part of an address. */
  private def free(protocol: String, rest: String): String =
    val written = protocol + rest
    val whole =
      EndingCode.findFirstMatchIn(written).fold(written)(code => written.substring(0, code.start))
    val marks = if whole.contains('(') then EndMarks else s"$EndMarks)"
    val end = whole.lastIndexWhere(marks.indexOf(_) < 0) + 1
    val isCode =
      whole.startsWith(";", end) && OpenCode.findFirstIn(whole.substring(0, end)).isDefined
    val address = whole.substring(0, if isCode then end + 1 else end)
    if address.length <= protocol.length then written
    else
      val clean = WebAddress.clean(address)
      links.recorded(clean, Escaping.htmlWithApostrophe(clean), "free") + written.substring(
        address.length
      )

  private def numbered(kind: String, number: String): String =
    links.ofNumber(notices.text(MessageOf(kind), number), s"$kind $number", ClassOf(kind))

  private def book(written: String): String =
    val shown = Spaces.replaceAllIn(written, " ")
    val number = shown.filterNot(char => char == '-' || char == ' ').replace('x', 'X')
    val address = Urls.local(PageTitle(s"$Books/$number").value, "", site.general)
    val attributes =
      Vector(Attribute("href", address), Attribute("class", "internal mw-magiclink-isbn"))
    s"<a${HtmlAttributes.written(attributes)}>ISBN $shown</a>"

private[html] object FreeLinks:

  /** The page of the sources of books, by the name that every wiki knows. */
  private val Books = "Special:BookSources"

  private val Letter = "[\\p{L}\\p{N}_]"
  private val Blank = "(?:\t|&nbsp;|&#0*160;|&#[Xx]0*[Aa]0;|\\p{Zs})"
  private val Dash = s"(?:-|$Blank)"
  private val Spaces = Blank.r

  /** The length of `<a ` or `<a>`. */
  private val LinkOpening = "<a>".length

  private val EndMarks = ",;\\.:!?"
  private val EndingCode =
    "&(?:lt|gt|nbsp|#x0*(?:3[CcEe]|[Aa]0)|#0*(?:60|62|160));".r

  /** A code before its `;`. */
  private val OpenCode = "(?i)&(?:[a-z]++|#x[0-9a-f]++|#[0-9]++)$".r

  private val MessageOf = Map("RFC" -> "rfcurl", "PMID" -> "pubmedurl")
  private val ClassOf = Map("RFC" -> "mw-magiclink-rfc", "PMID" -> "mw-magiclink-pmid")
