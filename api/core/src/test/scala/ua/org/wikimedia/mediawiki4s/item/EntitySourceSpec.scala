package ua.org.wikimedia.mediawiki4s.item

import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

class EntitySourceSpec extends AnyFlatSpec with Matchers:

  import EntityAnswer.{Found, Missing, Redirect}

  private def id(text: String): EntityId = EntityId.parse(text).get
  private def named(label: String) =
    Summary(Map("uk" -> label), Map.empty, Map.empty, None, isThere = true)

  /** Answers from maps, and remembers what it was asked. */
  private final class Known(
      whole: Map[EntityId, EntityAnswer] = Map.empty,
      names: Map[EntityId, Summary] = Map.empty,
      pages: Map[String, Option[EntityId]] = Map.empty
  ) extends EntitySource:
    private val questions = ConcurrentLinkedQueue[Vector[Any]]()
    def asked: Vector[Vector[Any]] = questions.asScala.toVector

    private def answer[A, B](of: Vector[A], known: Map[A, B], more: Any*): Map[A, B] =
      questions.add(of ++ more)
      known.filter((one, _) => of.contains(one))

    def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] =
      answer(titles, pages.map((title, item) => PageTitle(title) -> item))
    def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] = answer(ids, whole)
    override def summaries(
        ids: Vector[EntityId],
        languages: Vector[String],
        sites: Vector[String]
    ) =
      answer(ids, names, languages, sites)
    override def itemsWith(site: String, titles: Vector[String]) = answer(titles, pages, site)
    override def properties(labels: Vector[String], language: String) =
      answer(labels, pages, language)

  private val (q1, q2, q3, q4) = (id("Q1"), id("Q2"), id("Q3"), id("Q4"))

  "A source before another" should "leave to it only what it does not know, in one question" in {
    val first = Known(whole = Map(q1 -> Found("first"), q2 -> Missing, q3 -> Redirect(q1)))
    val second = Known(whole = Vector(q1, q2, q3, q4).map(_ -> Found("second")).toMap)
    first.orElse(second).entities(Vector(q4, q1, q2, q3, id("Q5"))) shouldBe Map(
      q1 -> Found("first"),
      q2 -> Missing,
      q3 -> Redirect(q1),
      q4 -> Found("second")
    )
    second.asked shouldBe Vector(Vector(q4, id("Q5")))
  }

  it should "do so for names" in {
    val first = Known(names = Map(q1 -> named("first"), q2 -> Summary.Missing))
    val second = Known(names = Vector(q1, q2, q3).map(_ -> named("second")).toMap)
    first.orElse(second).summaries(Vector(q1, q2, q3), Vector("uk"), Vector("ukwiki")) shouldBe
      Map(q1 -> named("first"), q2 -> Summary.Missing, q3 -> named("second"))
    second.asked shouldBe Vector(Vector(q3, Vector("uk"), Vector("ukwiki")))
  }

  it should "do so for pages and labels, of which it may know that none has them" in {
    val questions = Vector[EntitySource => Map[String, Option[EntityId]]](
      _.itemsOf(Vector("A", "B", "C").map(PageTitle(_))).map((title, item) => title.value -> item),
      _.itemsWith("ukwiki", Vector("A", "B", "C")),
      _.properties(Vector("A", "B", "C"), "uk")
    )
    for question <- questions do
      val first = Known(pages = Map("A" -> Some(q1), "B" -> None))
      val second = Known(pages = Map("A" -> Some(q2), "B" -> Some(q2), "C" -> Some(q2)))
      question(first.orElse(second)) shouldBe Map("A" -> Some(q1), "B" -> None, "C" -> Some(q2))
    val second = Known()
    Known().orElse(second).itemsWith("ukwiki", Vector("C")) shouldBe Map.empty
    Known().orElse(second).properties(Vector("C"), "uk") shouldBe Map.empty
    second.asked shouldBe Vector(Vector("C", "ukwiki"), Vector("C", "uk"))
  }

  it should "not ask the other when nothing is left" in {
    val second = Known()
    val both = Known(Map(q1 -> Missing), Map(q1 -> named("a")), Map("A" -> None)).orElse(second)
    both.entities(Vector(q1)): Unit
    both.summaries(Vector(q1), Vector("uk"), Vector.empty): Unit
    both.itemsOf(Vector(PageTitle("A"))): Unit
    both.itemsWith("ukwiki", Vector("A")): Unit
    both.properties(Vector("A"), "uk"): Unit
    second.asked shouldBe Vector.empty
  }
