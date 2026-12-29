package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.{MatchResult, Pattern}

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.{Blanks, CharacterReferences}

/** Writes the links that stand outside the text of a page: those of its categories, and of the
  * summaries of its edits (`CommentParser`).
  */
final private[wikitext] class LooseLinks(site: ExpansionSite, rules: LinkRules, source: PageSource):

  import LooseLinks.*

  private val titles = Titles(site.syntax.titles)
  private val html = LinkHtml(site, rules, titles, Notices(site.messages))

  /** `ltr` or `rtl`, the way that the wiki's language goes. */
  val direction: String = Direction.of(site.general.lang)

  /** Links to `all`, pages of this wiki, each with its words in HTML. */
  def toPages(all: Vector[(Title, String)]): Vector[String] =
    val looks = looksOf(all.map((title, _) => title))
    all.map((title, words) => html.toPage(title, words, looks(title)))

  /** The link that a redirect to `target` shows, of this wiki or of another. */
  def redirect(target: Title, words: String): String = target.interwiki match
    case Some(prefix) => html.toWiki(prefix, target, words)
    case None         => toPages(Vector(target.copy(fragment = None) -> words)).mkString

  /** The address of `title`, of this wiki or of another, as links have it. */
  def addressOf(title: Title): String =
    val (address, _) = html.target(title)
    address

  /** Words that go the way that the wiki's language does. */
  def isolated(words: String): String = s"""<bdi dir="$direction">$words</bdi>"""

  /** The HTML of `text`, the summary of an edit of `page`. With `isNew` the edit adds the section
    * that the summary names, so that a link to it leads to the page shown. `top` stands for the
    * part of a page before its first section.
    */
  def summary(text: String, page: Title, isNew: Boolean, top: String): String =
    val plain = text.replace('\n', ' ').replace('\u001b', ' ')
    val escaped = Escaping.htmlWithApostrophe(CharacterReferences.decoded(plain))
    withLinks(
      withSections(escaped, (name, hasMore) => section(name, hasMore, page, isNew, top)),
      page,
      isNew
    )

  private def section(
      name: String,
      hasMore: Boolean,
      page: Title,
      isNew: Boolean,
      top: String
  ): String =
    val words = name.replace("[[:", "").replace("[[", "").replace("]]", "")
    val anchor = Anchors.id(Anchors.section(CharacterReferences.decoded(words)))
    val arrow = if direction == "rtl" then "←" else "→"
    val inside = arrow + isolated(if name.isEmpty then Escaping.htmlWithApostrophe(top) else name)
    val linked =
      if anchor.isEmpty && name.nonEmpty then name
      else if isNew && anchor.isEmpty then s"""<a href="#">$inside</a>"""
      else
        val part = Option.when(anchor.nonEmpty)(anchor)
        val title = if isNew then Nowhere else page
        html.toPage(title.copy(fragment = part), inside, Look.Plain)
    val colon = if hasMore then ": " else ""
    // No bracket in it begins a link.
    s"""<span class="autocomment">$linked$colon</span>"""
      .replace("[", "&#91;")
      .replace("]", "&#93;")

  /** `text` with its links. None begins after the last `]]`, and to look for one there would take
    * the longer the more of them do not end.
    */
  private def withLinks(text: String, page: Title, isNew: Boolean): String =
    val last = text.lastIndexOf("]]")
    if last < 0 then text
    else
      val next = text.indexOf('[', last)
      val end = if next < 0 then text.length else next
      linked(text.substring(0, end), page, isNew) + text.substring(end)

  private def linked(escaped: String, page: Title, isNew: Boolean): String =
    val found =
      Link.matcher(escaped).results.toArray(new Array[MatchResult](_)).toVector
    val links = found.map: one =>
      val target = one.group("target")
      val decoded =
        if target.contains('%') then CharacterReferences.decodedInTarget(target) else target
      val named = titles.linkOnPage(page, CharacterReferences.decoded(decoded))
      val trail = one.group("trail")
      val letters = trail.substring(0, rules.trailOf(trail))
      val shown = Option(one.group("words"))
        .filter(_.nonEmpty)
        .getOrElse:
          if decoded == target then target else Escaping.html(decoded)
      titles
        .read(named.name)
        .filter(title => title.ns != Namespace.Media || title.interwiki.isDefined)
        .map: title =>
          val isPart = title.interwiki.isEmpty && title.text.value.isEmpty
          val whole = if isPart && !isNew then page.copy(fragment = title.fragment) else title
          Written(
            whole,
            named.words.fold(shown)(Escaping.html) + letters,
            trail.substring(letters.length)
          )
    val looks = looksOf(links.flatten.map(_.title))
    val texts = found
      .zip(links)
      .map: (one, link) =>
        link.fold(one.group()): link =>
          val written = link.title.interwiki match
            case Some(prefix) => html.toWiki(prefix, link.title, link.words)
            case None         => html.toPage(link.title, link.words, looks(link.title))
          written + link.rest
    val ends = 0 +: found.map(_.end)
    val between = ends.zip(found.map(_.start) :+ escaped.length).map(escaped.substring(_, _))
    between.zipAll(texts, "", "").map(_ + _).mkString

  /** How links to pages of this wiki look; one that nobody knows about is not shown as missing. */
  private def looksOf(all: Vector[Title]): Title => Look =
    val here = all.distinct.filter: title =>
      title.interwiki.isEmpty && !LinkHtml.isSpecial(title) && title.text.value.nonEmpty
    val linked =
      if here.isEmpty then Map.empty else source.linked(here.map(titles.pageTitle).distinct)
    val files =
      here.filter(_.ns == Namespace.File).map(title => FileName(title.text.value)).distinct
    val shown = if files.isEmpty then Map.empty else source.filesExist(files)
    title =>
      if !here.contains(title) then Look.Plain
      else
        linked.get(titles.pageTitle(title)) match
          case Some(LinkedPage.Redirect)    => Look.Redirect
          case Some(LinkedPage.Page) | None => Look.Plain
          case Some(LinkedPage.Missing)     =>
            val isFile = title.ns == Namespace.File
            if isFile && shown.getOrElse(FileName(title.text.value), true) then Look.Plain
            else Look.Missing

private[wikitext] object LooseLinks:

  final private case class Written(title: Title, words: String, rest: String)

  private val Opening = "/*"
  private val Closing = "*/"

  /** `text` with each `/* name */` in it as `written` has it, which is told whether more follows.
    * Read once from its start to its end, however many of them do not close.
    */
  private def withSections(text: String, written: (String, Boolean) => String): String =
    val out = StringBuilder()
    @tailrec def go(from: Int): Unit =
      val start = text.indexOf(Opening, from)
      val end = if start < 0 then -1 else text.indexOf(Closing, start + Opening.length)
      if end < 0 then out ++= text.substring(from)
      else
        val name = text.substring(start + Opening.length, end)
        val after = end + Closing.length
        out ++= text.substring(from, start)
        out ++= written(Blanks.trimmed(name), after < text.length)
        go(after)
    go(0)
    out.toString

  private val Link =
    Pattern.compile(
      """\[\[\s*+:?(?<target>[^\[\]|]+)(?:\|(?<words>(?:]?[^\]])*+))?\]\](?<trail>[^\[]*)"""
    )

  /** The page on which a link stands. */
  private val Nowhere = Title(Namespace.Main, TitleText(""), None, None)
