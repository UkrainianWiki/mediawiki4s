package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import scala.collection.immutable.VectorMap
import scala.io.Source
import scala.util.Using

import java.nio.charset.StandardCharsets.UTF_8

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Answer, Answers, Compared}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

/** What `scripts/wikitext-truth.sh save-wikidata` saved: a wiki, its items, and pages with modules
  * that read them, each with what it gives and what it took of which item.
  */
object SavedWikidata:

  private val lines: Vector[String] =
    Using.resource(getClass.getResourceAsStream("/wikidata/mediawiki-1.47.jsonl")): in =>
      Source.fromInputStream(in, UTF_8.name).getLines().toVector

  private val first = ujson.read(lines(1))

  /** The items and properties. */
  val entities: Vector[String] = first("entities").arr.map(ujson.write(_)).toVector

  private val own = "MediaWiki:Wikibase-SortedProperties" -> first("order").str

  /** The pages, each with the wiki's own order of properties. */
  val answers: Answers =
    val read = Answers.read((lines.take(1) ++ lines.drop(2)).iterator)
    read.copy(pages = read.pages.map: answer =>
      answer.copy(page = answer.page.copy(pages = VectorMap.from(answer.page.pages) + own)))

  private val usage: Map[String, Set[String]] = lines
    .drop(2)
    .map(ujson.read(_))
    .map(page => page("id").str -> page("usage").arr.map(_.str).toSet)
    .toMap

  /** The settings of the wiki that answered. */
  val Settings: WikidataSettings =
    WikidataSettings("ukwiki", 20, "https://wiki.example.org", "ExampleWiki")

  val source: EntitySource = EntitySource.of(entities, Settings.site)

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
        s"""${answer.page.id}: ${answer.page.pages.values.head}
           |  only ours:   ${(ours -- theirs).toVector.sorted}
           |  only theirs: ${(theirs -- ours).toVector.sorted}""".stripMargin

/** Compares what modules take from items with MediaWiki's own answers. */
class SavedWikidataSpec extends AnyFlatSpec with Matchers:

  /** Answers that we do not give, with the reason. */
  private val Others = Map(
    "label by language-29" -> "a label in another script of Chinese is converted",
    "plain wrong snak-6" -> "a statement's own datatype is believed, where Wikibase asks its property"
  )

  private val byGroup =
    SavedWikidata.answers.pages.groupBy(_.page.id.replaceFirst("-\\d+$", ""))

  /** The rich form of values, wikitext with links, is not here yet. */
  private def isRich(group: String): Boolean = group.startsWith("rich ") || group == "text"

  for group <- byGroup.keySet.filterNot(isRich).toVector.sorted do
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

  "A value in the rich form" should "never be given otherwise than MediaWiki gives it" in {
    val waiting = Set[Kind](
      Kind.NoFunction("statements"),
      Kind.NoLuaFunction("mw.wikibase.formatValue"),
      Kind.NoLuaFunction("mw.wikibase.formatValues"),
      Kind.NoLuaFunction("mw.wikibase.entity:formatStatements")
    )
    val silent = byGroup.keySet
      .filter(isRich)
      .toVector
      .flatMap(byGroup)
      .filter: answer =>
        val told = SavedWikidata.compared(answer).ours.problems.map(_.kind)
        !told.exists(waiting) && SavedWikidata.difference(answer).isDefined
    silent.map(_.page.id) shouldBe empty
  }
