package ua.org.wikimedia.mediawiki4s.bots.topics

import java.nio.file.{Files, Path}
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.dumps.wikidata.MadeClaims.{link, statement, without, withClaims}
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{ItemDump, ItemLinks, MadeItems}

/** A folder of the links of a made-up dump of Wikidata, for the wiki `xx.wikipedia`. */
object MadeLinks:

  /** The day of the dump. */
  val Day: LocalDate = LocalDate.of(2026, 12, 21)

  private val Mine = Vector("xxwiki")

  private val Items = Vector(
    withClaims(1, Vector(31 -> Vector(link(5)), 361 -> Vector(link(2))), Mine),
    withClaims(2, Vector(31 -> Vector(link(5)), 279 -> Vector(link(3))), Vector("yywiki")),
    withClaims(3, Vector(279 -> Vector(link(4), link(5, "deprecated")), 425 -> Vector(link(9)))),
    // Categories: of this wiki, and of another
    withClaims(
      10,
      Vector(
        31 -> Vector(link(100)),
        301 -> Vector(link(2), link(1, "preferred")),
        971 -> Vector(link(3)),
        4224 -> Vector(link(6))
      ),
      Mine
    ),
    withClaims(11, Vector(301 -> Vector(link(7))), Vector("yywiki")),
    withClaims(
      6,
      Vector(31 -> Vector(link(5), statement(without("somevalue"))), 361 -> Vector(link(8)))
    ),
    withClaims(7, Vector(31 -> Vector(link(5))))
  )

  /** The folder, made anew in `root`; of a dump without its last items when it is `cut`. */
  def in(root: Path, cut: Boolean = false): Path = in(root, cut, Items)

  /** The folder of the links between `items`, made by [[MadeClaims]]. */
  def of(root: Path, items: Vector[String]): Path = in(root, false, items)

  private def in(root: Path, cut: Boolean, items: Vector[String]): Path =
    val bytes =
      if cut then MadeItems.dump(items.take(4)).dropRight("]\n".length) else MadeItems.dump(items)
    val file = Files.write(root.resolve("wikidata-20261221-all.json"), bytes)
    val folder = root.resolve(if cut then "links-cut" else "links")
    ItemLinks.make(ItemDump(file), folder, 1, _ => ()): Unit
    Files.delete(file)
    folder
