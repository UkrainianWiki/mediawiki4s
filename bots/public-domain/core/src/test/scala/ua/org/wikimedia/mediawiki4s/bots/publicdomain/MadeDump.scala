package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import java.nio.file.{Files, Path}

import ua.org.wikimedia.mediawiki4s.dumps.wikidata.MadeClaims.{link, statement, time, withClaims}
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{ItemDump, ItemLinks, MadeItems}
import ua.org.wikimedia.mediawiki4s.item.TimePrecision

/** Made-up dead of 1956 in a folder of links and dates, as `ItemLinks.make` writes it. */
object MadeDump:

  private val Human = 5
  private val Ukraine = 212
  private val SovietUkraine = 133356
  private val Ukrainian = 8798
  private val CrimeanTatar = 33357

  /** A town in Ukraine, one elsewhere. */
  private val (here, elsewhere) = (901, 902)

  private def dead(
      number: Int,
      claims: Seq[(Int, Seq[String])],
      sites: Seq[String] = Vector.empty,
      kind: Int = Human,
      died: String = "+1956-05-06T00:00:00Z",
      precision: Int = TimePrecision.Day,
      rank: String = "normal"
  ): String =
    val death = statement(time(died, precision), rank)
    withClaims(number, Vector(31 -> Vector(link(kind)), 570 -> Vector(death)) ++ claims, sites)

  private val Items = Vector(
    withClaims(here, Vector(17 -> Vector(link(Ukraine)))),
    withClaims(elsewhere, Vector(17 -> Vector(link(36)))),
    dead(101, Vector(19 -> Vector(link(here))), Vector("ukwiki")),
    dead(110, Vector(19 -> Vector(link(here)), 20 -> Vector(link(here)))),
    dead(111, Vector(20 -> Vector(link(Ukraine)))),
    dead(112, Vector(27 -> Vector(link(SovietUkraine)))),
    dead(113, Vector(1412 -> Vector(link(Ukrainian), link(CrimeanTatar)))),
    dead(114, Vector(27 -> Vector(link(Ukraine))), died = "+1956-00-00T00:00:00Z", precision = 9),
    // Not candidates: no tie, no human, another year, a decade, a deprecated date.
    dead(120, Vector(19 -> Vector(link(elsewhere))), Vector("enwiki")),
    dead(121, Vector(19 -> Vector(link(here))), Vector("ukwiki"), kind = 6),
    dead(122, Vector(19 -> Vector(link(here))), Vector("ukwiki"), died = "+1957-01-01T00:00:00Z"),
    dead(123, Vector(19 -> Vector(link(here))), Vector("ukwiki"), precision = 8),
    dead(124, Vector(19 -> Vector(link(here))), Vector("ukwiki"), rank = "deprecated")
  )

  /** The folder, made in `root`; of a dump without its end when it is `cut`. */
  def in(root: Path, cut: Boolean = false): Path =
    val whole = MadeItems.dump(Items)
    val bytes = if cut then whole.dropRight("]\n".length) else whole
    val file = Files.write(root.resolve("wikidata-20261221-all.json"), bytes)
    val folder = root.resolve("links")
    ItemLinks.make(ItemDump(file), folder, 1, _ => ()): Unit
    folder
