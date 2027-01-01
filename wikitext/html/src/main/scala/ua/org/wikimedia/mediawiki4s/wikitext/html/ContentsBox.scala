package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, HtmlAttributes}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.Tidy
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Escaping, Notices}

/** Writes the contents box of a page in a wiki of the language `code` (`HandleTOCMarkersText`).
  */
final private[html] class ContentsBox(code: String, notices: Notices):

  import ContentsBox.*

  /** `html` with the box in its place; without `sections` nothing is put there. */
  def written(html: String, sections: Vector[Section]): String =
    val at = html.indexOf(Switches.PlaceOfContents)
    if at < 0 then html
    else
      val box =
        if sections.isEmpty then "" else Tidy.tidied(boxOf(sections), FrenchSpaces.armoured)
      val (before, after) = (html.substring(0, at), html.substring(at))
      s"${writtenAnew(before)}$box${without(writtenAnew(after))}"

  private def boxOf(sections: Vector[Section]): String =
    val title = Escaping.htmlOnce(notices.text("toc"))
    """<div id="toc" class="toc" role="navigation" aria-labelledby="mw-toc-heading">""" +
      """<input type="checkbox" role="button" id="toctogglecheckbox" """ +
      """class="toctogglecheckbox" style="display:none">""" +
      s"""<div class="toctitle" lang="$code" dir="${Direction.of(code)}">""" +
      s"""<h2 id="mw-toc-heading">$title</h2><span class="toctogglespan">""" +
      """<label class="toctogglelabel" for="toctogglecheckbox"></label></span></div>""" +
      s"${listOf(sections)}</ul>\n</div>\n"

  private def listOf(sections: Vector[Section]): String =
    val depths = sections.map(_.tocLevel)
    val lines = sections
      .zip(0 +: depths)
      .map: (one, before) =>
        val between =
          if one.tocLevel > before then "\n<ul>\n"
          else s"</li>\n${"</ul>\n</li>\n" * (before - one.tocLevel)}"
        between + line(one)
    val open = depths.last - 1
    s"${lines.mkString}</li>\n${"</ul>\n</li>\n" * open}"

  private def line(one: Section): String =
    val own =
      if one.index.isEmpty || one.index.startsWith("T-") then "" else s" tocsection-${one.index}"
    s"""<li class="toclevel-${one.tocLevel}$own"><a""" +
      s"${HtmlAttributes.written(Vector(Attribute("href", s"#${one.linkAnchor}")))}>" +
      s"""<span class="tocnumber">${one.number}</span> """ +
      s"""<span class="toctext">${one.line}</span></a>"""

private[html] object ContentsBox:

  /** `html` without the place of a box. */
  def without(html: String): String = html.replace(Switches.PlaceOfContents, "")

  /** The same as MediaWiki leaves it. */
  def removed(html: String): String =
    if html.contains(Switches.PlaceOfContents) then writtenAnew(without(html)) else html

  /** Where MediaWiki looks for the place it writes the whole page once more
    * (`Parser::replaceTableOfContentsMarker`), and so some characters in another way. A link for
    * editing may have them.
    */
  private def writtenAnew(html: String): String =
    html.replace("&#039;", "&#39;").replace("\u00a0", "&#160;")
