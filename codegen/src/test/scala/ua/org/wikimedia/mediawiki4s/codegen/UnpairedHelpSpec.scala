package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Pins the `unpairedHelp` of every set of `snapshots/` against a table kept by hand: a text the
  * crawl could not split into its messages is known, with the reason read in its help file, or the
  * spec fails. A recording that leaves a new text unpaired (a pairing rule that a new MediaWiki
  * breaks) is found here, before its scaladoc and docs lose the text's parts.
  */
class UnpairedHelpSpec extends AnyFlatSpec with Matchers:
  import UnpairedHelpSpec.*

  /** The folder of the sets: the forked tests run in the repository root. */
  private val Snapshots = Path.of("snapshots")

  /** The sets of `snapshots/`: each folder with a `set.json`, sorted. */
  private val sets: Vector[String] =
    Using.resource(Files.list(Snapshots)) { folders =>
      folders.iterator.asScala
        .filter(folder => Files.isRegularFile(folder.resolve("set.json")))
        .map(_.getFileName.toString)
        .toVector
        .sorted
    }

  private def manifest(set: String): ujson.Value =
    ujson.read(
      Files.readString(Snapshots.resolve(set).resolve("manifest.json"), StandardCharsets.UTF_8)
    )

  /** A set's `unpairedHelp`; empty for a set recorded before help was kept (no key). */
  private def recorded(set: String): Vector[String] =
    manifest(set).obj
      .get("unpairedHelp")
      .map(_.arr.toVector.map(_.str))
      .getOrElse(Vector.empty)

  private def known(set: String): Vector[String] =
    Table.getOrElse(set, Vector.empty).map(_.entry)

  "the snapshots" should "hold the core set, with help" in {
    sets should contain("core")
    manifest("core").obj.get("help") shouldBe Some(ujson.True)
    manifest("core").obj.keySet should contain("unpairedHelp")
  }

  "unpairedHelp" should "list only the texts the table gives a reason for" in {
    val unknown = for
      set <- sets
      entry <- recorded(set)
      if !known(set).contains(entry)
    yield s"$set: $entry is a text the crawl could not pair: fix the pairing in Help.scala, or " +
      "add it to UnpairedHelpSpec.Table with its reason, read in " +
      s"snapshots/$set/help/${entry.takeWhile(_ != ':')}.json"
    if unknown.nonEmpty then fail(unknown.mkString("\n"))
  }

  it should "still list every entry of the table" in {
    val stale = for
      set <- Table.keys.toVector.sorted
      entry <- known(set)
      if !recorded(set).contains(entry)
    yield s"$set: $entry is stale: snapshots/$set/manifest.json no longer lists it as unpaired; " +
      "remove it from UnpairedHelpSpec"
    if stale.nonEmpty then fail(stale.mkString("\n"))
  }

  "the table" should "name each entry once, of a set of snapshots/, with a reason" in {
    Table.keySet.diff(sets.toSet) shouldBe empty
    Table.foreach { (set, entries) =>
      withClue(set) {
        entries.map(_.entry).distinct shouldBe entries.map(_.entry)
        entries.filter(_.reason.isBlank) shouldBe empty
      }
    }
  }

object UnpairedHelpSpec:

  /** A text left unpaired: `{path}` (the module's description or examples) or `{path}:{param}`, and
    * why, as its help file shows it.
    */
  final case class Unpaired(entry: String, reason: String)

  /** One message, without value messages, whose own text has `n` paragraphs. Recorded before a text
    * of one message was paired whatever its paragraphs: the next recording pairs it.
    */
  private def oneMessage(entry: String, paragraphs: String): Unpaired =
    Unpaired(
      entry,
      s"one message whose own text has $paragraphs paragraphs (paired by the next recording)"
    )

  /** A parameter that selects submodules: MediaWiki's `ApiBase::getFinalParamDescription` gives
    * each submodule a value message whose `forvalue` is a link,
    * `[[Special:ApiHelp/{path}|{name}]]`, not a value of the type list, so the text is not kept and
    * the help file holds the plain message alone, with an empty text.
    */
  private def submodules(entry: String): Unpaired =
    Unpaired(entry, "selects submodules: each value message names a help link, not a value")

  /** The value block of the imageinfo `prop` message, where `extmetadata`'s text has a second
    * paragraph (its note) since MediaWiki 1.45. Recorded before a value's text could continue over
    * paragraphs: the next recording pairs it.
    */
  private def extmetadata(entry: String): Unpaired =
    Unpaired(
      entry,
      "extmetadata's text continues in a second paragraph inside the value block (paired by the " +
        "next recording)"
    )

  /** Two messages, the summary and the extended description, in three paragraphs. */
  private def extendedDescription(entry: String): Unpaired =
    Unpaired(entry, "two messages in three paragraphs: the extended description has two")

  /** The unpaired texts of each set by its folder name; a set without help has none. */
  val Table: Map[String, Vector[Unpaired]] = Map(
    "core" -> Vector(
      oneMessage("clientlogin:returnurl", "two"),
      oneMessage("compare:fromslots", "two"),
      oneMessage("compare:toslots", "two"),
      oneMessage("createaccount:returnurl", "two"),
      oneMessage("edit:summary", "three"),
      oneMessage("edit:appendtext", "two"),
      Unpaired(
        "expandtemplates:prop",
        "the plain message has two paragraphs (its note on selecting no value) before the value " +
          "block"
      ),
      submodules("imagerotate:generator"),
      oneMessage("linkaccount:returnurl", "two"),
      submodules("main:action"),
      submodules("main:format"),
      oneMessage("main:origin", "three"),
      oneMessage("main:crossorigin", "two"),
      Unpaired(
        "opensearch:redirects",
        "a plain message (apihelp-opensearch-param-redirects-append) follows the value messages, " +
          "its paragraph after the value block"
      ),
      oneMessage("options:global", "two"),
      extendedDescription("parse"),
      oneMessage("parse:section", "three"),
      oneMessage("parse:sectiontitle", "two"),
      oneMessage("protect:protections", "two"),
      submodules("purge:generator"),
      submodules("query:prop"),
      submodules("query:list"),
      submodules("query:meta"),
      submodules("query:generator"),
      extmetadata("query+allimages:prop"),
      extendedDescription("query+deletedrevs"),
      extmetadata("query+imageinfo:prop"),
      extendedDescription("query+langbacklinks"),
      extmetadata("query+stashimageinfo:prop"),
      oneMessage("query+usercontribs:show", "two"),
      submodules("setnotificationtimestamp:generator"),
      Unpaired(
        "setpagelanguage",
        "two messages in three paragraphs: the extended description (its disabled form) has two"
      ),
      submodules("watch:generator")
    )
  )
