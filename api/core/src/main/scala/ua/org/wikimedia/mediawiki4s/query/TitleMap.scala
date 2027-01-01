package ua.org.wikimedia.mediawiki4s.query

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** How the titles a request named map to the titles of its result pages. */
final case class TitleMap(
    normalized: Map[PageTitle, PageTitle],
    converted: Map[PageTitle, PageTitle],
    redirects: Map[PageTitle, TitleMap.Redirect]
):

  /** Applies `normalized`, then `converted`, then `redirects` until a title repeats. Local titles
    * only: a redirect to another wiki is not followed, see `redirects(title).interwiki`.
    */
  def resolve(title: PageTitle): PageTitle = path(title).last

  /** Every title [[resolve]] passes through, from `title` to the one it gives: the normalized and
    * converted forms that differ from the title before them, then each redirect's target; so a
    * change to any page of the path can change where the title leads.
    */
  def path(title: PageTitle): Vector[PageTitle] =
    val named = normalized.getOrElse(title, title)
    val start = converted.getOrElse(named, named)
    @tailrec
    def follow(
        current: PageTitle,
        seen: Set[PageTitle],
        passed: Vector[PageTitle]
    ): Vector[PageTitle] =
      redirects.get(current) match
        case Some(r) if r.interwiki.isEmpty && !seen.contains(r.to) =>
          follow(r.to, seen + r.to, passed :+ r.to)
        case _ => passed
    // A step that changes nothing is dropped; one that comes back to an earlier title is kept, so
    // the last title is the one the steps give.
    val steps = Vector(title, named, start).foldLeft(Vector.empty[PageTitle]) { (kept, next) =>
      if kept.lastOption.contains(next) then kept else kept :+ next
    }
    follow(start, Set(start), steps)

  /** Where both name the same key, `that` (the later batch) wins. */
  def ++(that: TitleMap): TitleMap =
    TitleMap(
      normalized ++ that.normalized,
      converted ++ that.converted,
      redirects ++ that.redirects
    )

object TitleMap:
  final case class Redirect(to: PageTitle, fragment: Option[String], interwiki: Option[String])

  val empty: TitleMap = TitleMap(Map.empty, Map.empty, Map.empty)

  private[mediawiki4s] def fromQuery(query: ujson.Obj): TitleMap =
    def entries(key: String): Vector[ujson.Value] =
      query.value
        .get(key)
        .collect { case ujson.Arr(items) => items.toVector }
        .getOrElse(Vector.empty)
    def opt(entry: ujson.Value, key: String): Option[String] =
      entry.obj.get(key).collect { case ujson.Str(s) => s }
    // `fromencoded: true` marks a `from` the server percent-encoded (it held invalid or
    // non-normalised data, such as a title not in NFC)
    def from(entry: ujson.Value): PageTitle =
      val raw = entry("from").str
      PageTitle(
        if entry.obj.get("fromencoded").contains(ujson.Bool(true)) then
          URLDecoder.decode(raw, StandardCharsets.UTF_8)
        else raw
      )
    // the page set's own lists, the answer of no module that id-keys.tsv could name
    def to(entry: ujson.Value): PageTitle =
      PageTitle(entry("to").str) // scalafix:ok NoHandReadId
    def pairs(key: String): Map[PageTitle, PageTitle] =
      entries(key).map(e => from(e) -> to(e)).toMap
    TitleMap(
      pairs("normalized"),
      pairs("converted"),
      entries("redirects")
        .map(e => from(e) -> Redirect(to(e), opt(e, "tofragment"), opt(e, "tointerwiki")))
        .toMap
    )
