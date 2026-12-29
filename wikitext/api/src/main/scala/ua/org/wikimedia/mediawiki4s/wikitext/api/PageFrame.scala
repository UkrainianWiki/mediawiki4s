package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Escaping, Titles}
import ua.org.wikimedia.mediawiki4s.wikitext.html.LooseLinks

/** Writes the HTML that MediaWiki has around the text of a page. */
final private[api] class PageFrame(titles: Titles, links: LooseLinks, messages: ApiMessages):

  /** What the page of a redirect to `target` shows above its text. */
  def redirect(target: Title): String =
    val words = titles.format(target) + target.fragment.filter(_.nonEmpty).fold("")("#" + _)
    val link = links.toPages(Vector(target.copy(fragment = None) -> Escaping.html(words))).mkString
    s"""<div class="redirectMsg"><p>${messageHtml("redirectto")}</p>""" +
      s"""<ul class="redirectText"><li>$link</li></ul></div>""" +
      s"""<link rel="mw:PageProp/redirect" href="${Escaping.html(links.addressOf(target))}">"""

  /** The title that a page shows when it sets none. */
  def displayTitle(title: Title, language: String): String =
    def part(name: String, text: String) =
      s"""<span class="mw-page-title-$name">${Escaping.html(text)}</span>"""
    val prefix = titles.nameOf(title.ns).filter(_.nonEmpty)
    val before = prefix.fold("")(name => part("namespace", name) + part("separator", ":"))
    s"""<span lang="$language" dir="${links.direction}">$before${part(
        "main",
        title.text.value
      )}</span>"""

  /** The links from a subpage to the pages above it (`Skin::subPageSubtitle`). */
  def subtitle(title: Title, exists: Title => Boolean): String =
    if titles.firstPart(title) == title.text.value then ""
    else
      val parts = title.text.value.split("/", -1).toVector
      val above = (1 until parts.size).toVector
        .map(count => title.copy(text = TitleText(parts.take(count).mkString("/"))))
        .filter(page => page.text.value.nonEmpty && exists(page))
      val names = above
        .zip("" +: above.map(_.text.value + "/"))
        .map: (page, before) =>
          page.text.value.stripPrefix(before)
      val written = links.toPages(above.zip(names.map(Escaping.html))).map(links.isolated)
      if written.isEmpty then ""
      else s"""<div class="subpages">&lt; ${written.mkString(" | ")}</div>"""

  /** The box with the categories of a page, `hidden` those that readers do not see. */
  def categories(shown: Vector[TitleText], hidden: Vector[TitleText]): String =
    val ofAll = titles.read(messages.text("pagecategorieslink"))
    def list(names: Vector[TitleText]) =
      val written =
        links.toPages(names.map(n => Title(Namespace.Category, n) -> Escaping.html(n.value)))
      written.map(link => s"<li>$link</li>").mkString("<ul>", "", "</ul>")
    val normal =
      if shown.isEmpty then ""
      else
        val words = messageHtml("pagecategories", shown.size.toString)
        val heading = ofAll.fold(words)(title => links.toPages(Vector(title -> words)).mkString)
        s"""<div id="mw-normal-catlinks" class="mw-normal-catlinks">$heading: ${list(
            shown
          )}</div>"""
    val others =
      if hidden.isEmpty then ""
      else
        val heading = messageHtml("hidden-categories", hidden.size.toString)
        """<div id="mw-hidden-catlinks" class="mw-hidden-catlinks mw-hidden-cats-hidden">""" +
          s"$heading: ${list(hidden)}</div>"
    val kind = if shown.isEmpty then "catlinks catlinks-allhidden" else "catlinks"
    s"""<div id="catlinks" class="$kind" data-mw-interface="">$normal$others</div>"""

  private def messageHtml(key: String, values: String*): String =
    Escaping.htmlOnce(messages.text(key, values*))
