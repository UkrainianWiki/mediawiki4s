package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.{Matcher, Pattern}

import ua.org.wikimedia.mediawiki4s.title.{PageTitle, SiteInfo}
import ua.org.wikimedia.mediawiki4s.wikitext.CharacterReferences
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Marks.HeadingMark
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, HtmlAttributes}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Escaping, Notices, Urls}

/** Writes the links for editing the sections of a page in their places (`Skin::doEditSectionLink`).
  */
final private[html] class EditLinks(general: SiteInfo.General, notices: Notices):

  import EditLinks.*

  def written(html: String): String =
    replaced(html): place =>
      val page = CharacterReferences.decoded(place.group("page"))
      val section = CharacterReferences.decoded(place.group("section"))
      val name = CharacterReferences.decoded(place.group("name"))
      val attributes = Vector(
        Attribute("href", Urls.local(page, s"action=edit&section=$section", general)),
        Attribute("title", notices.text("editsectionhint", name))
      )
      val word = Escaping.htmlWithApostrophe(notices.text("editsection"))
      s"""<span class="mw-editsection">${bracket("[")}""" +
        s"<a${HtmlAttributes.written(attributes)}><span>$word</span></a>${bracket("]")}</span>"

  private def bracket(text: String): String =
    s"""<span class="mw-editsection-bracket">$text</span>"""

private[html] object EditLinks:

  /** The places of the links on `page`: tags that no page can write, as MediaWiki has them. */
  final case class Places(page: PageTitle):

    /** That for the section of `mark`, whose heading has the text `name`. */
    def of(mark: HeadingMark, name: String): String =
      val title = Escaping.html(mark.page.value)
      val section = Sections.indexOf(mark, page)
      s"""<$Tag page="$title" section="$section">${Escaping.htmlWithApostrophe(name)}</$Tag>"""

  private val Tag = "mw:editsection"

  /** The name has tags when a line in it was read as one of a list. */
  private val Place = Pattern.compile(
    s"""(?s)<$Tag page="(?<page>[^"]*+)" section="(?<section>[^"]*+)">(?<name>.*?)</$Tag>"""
  )

  def removed(html: String): String = replaced(html)(_ => "")

  /** The `inside` of a heading without the place of its link, and that. */
  def apart(inside: String): (String, String) =
    val place = Place.matcher(inside)
    if !inside.contains(Tag) then (inside, "")
    else
      val found = Iterator.continually(place).takeWhile(_.find()).map(_.group).toVector
      (removed(inside), found.lastOption.getOrElse(""))

  private def replaced(html: String)(put: Matcher => String): String =
    if !html.contains(Tag) then html
    else
      val place = Place.matcher(html)
      place.replaceAll(_ => Matcher.quoteReplacement(put(place)))
