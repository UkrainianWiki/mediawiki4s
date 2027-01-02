package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.regex.Pattern

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo}
import ua.org.wikimedia.mediawiki4s.wikitext.{WikiSyntax, Wikitext}

/** The namespaces of the extension ProofreadPage: of scanned pages (`Page:`) and of the works that
  * they belong to (`Index:`).
  */
final private[wikitext] case class ScanNamespaces(scans: Namespace, works: Namespace)

private[wikitext] object ScanNamespaces:

  /** Those of a wiki with `namespaces`. Wikimedia's wikis have given them many numbers, and the
    * same number means something else on others, so they are known by their English names. A wiki
    * that has not set them has the extension's own, without English names.
    */
  def of(namespaces: Vector[NamespaceInfo]): Option[ScanNamespaces] =
    def called(name: String) = namespaces.find(_.canonical.contains(name)).map(_.id)
    def numbered(id: Int) = namespaces.map(_.id).find(_.value == id)
    def both(scans: Option[Namespace], works: Option[Namespace]) =
      scans.zip(works).map(ScanNamespaces(_, _))
    both(called("Page"), called("Index")).orElse(both(numbered(OwnScans), numbered(OwnWorks)))

  private val OwnScans = 250
  private val OwnWorks = 252

/** A scanned page as ProofreadPage reads it (`PageContentHandler::unserializeContentInWikitext`).
  *
  * @param level
  *   how far it is proofread, from 0, a page without text, to 4
  * @param body
  *   what it puts into other pages: its text without what stands above and below it
  */
final private[wikitext] case class ScanText(level: Int, body: String)

private[wikitext] object ScanText:

  /** The level of a page without a text. */
  val Empty: Int = 0

  /** The level of the scan with `text`, in a wiki with `syntax`; the extension tells none of one
    * that only leads to another page.
    */
  def levelOf(text: String, syntax: WikiSyntax): Option[Int] =
    val scan = of(text)
    Option.when(Wikitext.redirect(scan.body, syntax).isEmpty)(scan.level)

  def of(text: String): ScanText =
    if !text.startsWith(Opening) || !text.contains(Closing) then ScanText(Unmarked, text)
    else
      val closed = text.indexOf(Closing)
      // What ends with a line break ends before it, for a pattern of PHP.
      val end = if text.endsWith("\n") then text.length - 1 else text.length
      val header = withoutLastBreaks(text.substring(Opening.length, closed))
      val (level, rest) = qualityOf(header)
      val from = closed + Closing.length
      val footer =
        if end - Closing.length >= from && text.startsWith(Closing, end - Closing.length) then
          text.lastIndexOf(Opening, end - Closing.length - Opening.length)
        else -1
      if footer >= from then ScanText(level.getOrElse(Unmarked), text.substring(from, footer))
      else
        val body = text.substring(from, end.max(from))
        val isInDiv = level.isDefined && Wrappers.exists(rest.contains)
        ScanText(
          level.getOrElse(Unmarked),
          if isInDiv then withoutLastDiv(body) else body
        )

  private val Opening = "<noinclude>"
  private val Closing = "</noinclude>"

  /** The level of a page that tells none. */
  private val Unmarked = 1

  /** What stood around the text of older pages. */
  private val Wrappers = Vector("<div class=\"pagetext\">", "<div>")

  private val Quality = Pattern.compile(
    "(?s)<pagequality level=\"([0-4])\" user=\".*?\" *(?:/>|> *</pagequality>)"
  )
  private val Template = Pattern.compile("(?is)\\{\\{PageQuality\\|([0-4])(?:\\|.*?)?\\}\\}")

  /** The level that `header` begins with, and what stands after that. */
  private def qualityOf(header: String): (Option[Int], String) =
    Iterator(Quality, Template)
      .map(_.matcher(header))
      .find(_.lookingAt())
      .fold((None, header))(found => (Some(found.group(1).toInt), header.substring(found.end)))

  private def withoutLastBreaks(text: String): String =
    text.substring(0, text.lastIndexWhere(_ != '\n') + 1)

  private def withoutLastDiv(body: String): String =
    val end = if body.endsWith("\n") then body.length - 1 else body.length
    if body.startsWith(EndOfDiv, end - EndOfDiv.length) then
      body.substring(0, end - EndOfDiv.length)
    else body

  private val EndOfDiv = "</div>"
