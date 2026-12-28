package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.Pattern

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Protocols

/** The links to the web in brackets, `[https://example.org words]` (`Parser::handleExternalLinks`).
  * `numberOf` writes the number of one without words.
  */
final private[html] class ExternalLinks(
    protocols: Protocols,
    links: WebLinks,
    numberOf: Int => String
):

  import ExternalLinks.*

  private val opening = Pattern.compile(s"\\[(${protocols.pattern}${WebAddress.Rest})\\p{Zs}*+")

  def read(text: String): String =
    val out = StringBuilder()
    val link = opening.matcher(text)
    val ends = Upcoming.of(text, AfterWords)

    @tailrec def from(copied: Int, at: Int, numbered: Int): Unit =
      if !link.find(at) then out ++= text.substring(copied): Unit
      else
        val close = ends.from(link.end)
        if close == text.length || text.charAt(close) != ']' then from(copied, link.end, numbered)
        else
          val (address, words) = parted(link.group(1), text.substring(link.end, close))
          val number = if words.isEmpty then numbered + 1 else numbered
          out ++= text.substring(copied, link.start)
          out ++= (
            if words.isEmpty then
              links.recorded(WebAddress.clean(address), s"[${numberOf(number)}]", "autonumber")
            else links.recorded(WebAddress.clean(address), words, "text")
          )
          from(close + 1, close + 1, number)
    from(0, 0, 0)
    out.toString

  /** An address ends before a `<` or `>` written as a code, and the words begin with it. */
  private def parted(address: String, words: String): (String, String) =
    Angle
      .findFirstMatchIn(address)
      .fold((address, words)): angle =>
        (address.substring(0, angle.start), s"${address.substring(angle.start)} $words")

private[html] object ExternalLinks:

  /** What ends the words: the bracket, or what no words have. */
  private val AfterWords = "[\\]\\x00-\\x08\\x0A-\\x1F\\x{FFFD}]"
  private val Angle = "&(?:lt|gt);".r
