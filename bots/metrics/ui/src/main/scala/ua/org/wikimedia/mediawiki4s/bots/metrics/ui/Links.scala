package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import scala.util.matching.Regex

/** The addresses that the page links to: that of the grant request, and those of the reports by
  * year. In `project.json` they are `links`, an object with `grant` and `reports`.
  */
final case class Links(grant: Option[String], reports: Map[Int, String]):

  /** Why the addresses cannot be saved. The text does not repeat what was typed. */
  def problem: Option[String] =
    val years = reports.toVector.sortBy((year, _) => year)
    val named = grant.map("the grant request" -> _).toVector ++
      years.map((year, address) => s"the report of $year" -> address)
    named.collectFirst {
      case (name, address) if !Links.isAddress(address) =>
        s"the address of $name is not one that begins with https:// and names a site, " +
          "as in https://example.org/page"
    }

object Links:
  val Empty: Links = Links(None, Map.empty)

  private val LinksKey = "links"
  private val GrantKey = "grant"
  private val ReportsKey = "reports"

  private val MaxPort = 65535

  /** `https://`, a site's name of two parts or more, perhaps a port, and a path without spaces,
    * characters that are not seen, and those that no address has. The page asks for the same form
    * (`links.ts`), and the sample `addresses` holds both to it. It is the stricter of the two, as
    * it also asks the browser: `https://256.1.1.1/` may be saved here and makes no link there.
    */
  private val Address: Regex =
    val label = """[\p{L}\p{N}](?:[\p{L}\p{M}\p{N}-]*[\p{L}\p{M}\p{N}])?"""
    s"""https://$label(?:\\.$label)+(?::(\\d{1,5}))?(?:[/?#][^\\p{Z}\\p{C}\\\\"<>]*)?""".r

  /** Whether the page may make a link of `text`. */
  def isAddress(text: String): Boolean = text match
    case Address(port) => Option(port).forall(_.toInt <= MaxPort)
    case _             => false

  /** The addresses that the settings hold, as they stand: one that is no address too, which the
    * page shows in its field and makes no link of. What is no text, or of no year, is passed over,
    * since no count depends on it.
    */
  def in(settings: ujson.Value): Links =
    val held = objectAt(settings, LinksKey)
    val reports =
      for
        (key, value) <- objectAt(held, ReportsKey).value
        year <- yearOf(key)
        address <- value.strOpt
      yield year -> address
    Links(held.value.get(GrantKey).flatMap(_.strOpt), reports.toMap)

  /** Writes `links` into the settings in place of the addresses they hold; whatever else is there
    * stays, and nothing is left of an address taken out.
    */
  def put(links: Links, settings: ujson.Value): Unit =
    val before = in(settings)
    if links != before then
      val held = objectAt(settings, LinksKey)
      val reports = objectAt(held, ReportsKey)
      before.reports.keys.foreach(year => reports.value.remove(year.toString))
      write(links.reports, reports)
      if before.grant.isDefined then held.value.remove(GrantKey): Unit
      links.grant.foreach(address => held(GrantKey) = address)
      place(held, ReportsKey, reports)
      place(settings, LinksKey, held)

  /** The addresses as the API gives them: both keys always there. */
  def json(links: Links): ujson.Value =
    val reports = ujson.Obj()
    write(links.reports, reports)
    ujson.Obj(GrantKey -> links.grant.fold(ujson.Null)(ujson.Str(_)), ReportsKey -> reports)

  /** The addresses that a request asks to save; it fails for any other form than that of `json`. */
  def asked(json: ujson.Value): Links =
    val grant = json(GrantKey)
    val reports = json(ReportsKey).obj.toVector.map((year, address) => year.toInt -> address.str)
    Links(Option.unless(grant.isNull)(grant.str), reports.toMap)

  private def write(reports: Map[Int, String], to: ujson.Obj): Unit =
    for (year, address) <- reports.toVector.sortBy((year, _) => year) do to(year.toString) = address

  /** The object under `key`; an empty one, not yet in its place, when there is none. */
  private def objectAt(json: ujson.Value, key: String): ujson.Obj =
    json.objOpt.flatMap(_.get(key)) match
      case Some(held: ujson.Obj) => held
      case _                     => ujson.Obj()

  private def place(json: ujson.Value, key: String, held: ujson.Obj): Unit =
    if held.value.isEmpty then json.obj.remove(key): Unit
    else json(key) = held

  private def yearOf(key: String): Option[Int] = key.toIntOption.filter(_.toString == key)
