package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import scala.collection.immutable.VectorMap
import scala.io.Source
import scala.util.Using

import java.nio.charset.StandardCharsets.UTF_8

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.item.EntitySource
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Answer, Answers, Compared}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

/** What `scripts/wikitext-truth.sh save-wikidata` saved. */
object SavedWikidata extends SavedWikidata("mediawiki-1.47.jsonl", "ukwiki")

/** What `scripts/wikitext-truth.sh` saved in `file`: a wiki, its items, and pages that read them,
  * each with what it gives and what it took of which item.
  */
class SavedWikidata(file: String, site: String):

  private val lines: Vector[String] =
    Using.resource(classOf[SavedWikidata].getResourceAsStream(s"/wikidata/$file")): in =>
      Source.fromInputStream(in, UTF_8.name).getLines().toVector

  private val first = ujson.read(lines(1))

  /** The items and properties. */
  val entities: Vector[String] = first("entities").arr.map(ujson.write(_)).toVector

  private val own =
    first.obj.get("order").map("MediaWiki:Wikibase-SortedProperties" -> _.str)

  /** The pages, each with the wiki's own order of properties. */
  val answers: Answers =
    val read = Answers.read((lines.take(1) ++ lines.drop(2)).iterator)
    val titles = read.site.syntax.titles
    // The wiki's own name of a namespace, where a case has the English one
    def named(title: String): String =
      titles.read(title).fold(_ => title, titles.format)
    def pagesOf(answer: Answer): Map[String, String] =
      VectorMap.from(answer.page.pages.map((title, text) => named(title) -> text)) ++ own
    read.copy(pages = read.pages.map: answer =>
      answer.copy(page = answer.page.copy(pages = pagesOf(answer))))

  private val usage: Map[String, Set[String]] = lines
    .drop(2)
    .map(ujson.read(_))
    .map(page => page("id").str -> page("usage").arr.map(_.str).toSet)
    .toMap

  /** The settings of the wiki that answered. */
  val Settings: WikidataSettings =
    WikidataSettings(site, 20, "https://wiki.example.org", "ExampleWiki", hasMaps = false)

  val source: EntitySource = EntityTexts.of(entities, Settings.site)

  private val lua = LuaModules().having(Wikidata(source, Settings))

  def compared(answer: Answer): Compared = Compared
    .of(answer, answers, lua)
    .copy(alike = _.replaceAll("mw-scribunto-error-[0-9a-f]{8}", "mw-scribunto-error-"))

  /** What is not the same, `None` when all is. */
  def difference(answer: Answer): Option[String] =
    val made = compared(answer)
    val ours = made.ours.used.entities.map(use => s"${use.entity.value}#${use.aspect}")
    val theirs = usage(answer.page.id)
    made.difference.orElse:
      Option.unless(ours == theirs):
        s"""${answer.page.id}: ${answer.page.text}
           |  only ours:   ${(ours -- theirs).toVector.sorted}
           |  only theirs: ${(theirs -- ours).toVector.sorted}""".stripMargin

/** Compares what modules take from items with MediaWiki's own answers. */
class SavedWikidataSpec extends AnyFlatSpec with Matchers:

  /** Answers that we do not give, with the reason. */
  private val Others = Map(
    "plain wrong snak-6" -> "a statement's own datatype is believed, where Wikibase asks its property",
    "rich wrong snak-6" -> "the same"
  )

  private val byGroup =
    SavedWikidata.answers.pages.groupBy(_.page.id.replaceFirst("-\\d+$", ""))

  for group <- byGroup.keySet.toVector.sorted do
    s"The pages $group" should "be as MediaWiki has them" in {
      val wrong = byGroup(group).flatMap: answer =>
        SavedWikidata.difference(answer).map(answer.page.id -> _)
      val (known, others) = wrong.partition((id, _) => Others.contains(id))
      withClue(others.map((_, text) => text).take(5).mkString("\n", "\n", "\n")):
        others.map((id, _) => id) shouldBe empty
      known.map((id, _) => id).toSet shouldBe Others.keySet.filter(
        _.replaceFirst("-\\d+$", "") == group
      )
    }
