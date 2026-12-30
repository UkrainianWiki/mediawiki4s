package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.testkit.*
import QueryTestKit.*

class QueryBuilderSpec extends AnyFlatSpec with Matchers:

  private val wiki = Wiki(TestWiki.config, ScriptedBackend.sync())

  /** The number of values of the `Multi` parameter `key` in each request. */
  private def sizes(rs: Vector[ApiRequest], key: String): Vector[Int] =
    rs.map(_.params.collectFirst { case (`key`, Multi(values)) => values.size }.getOrElse(0))

  "requests" should "name props in call order and carry their parameters" in {
    wiki.query
      .titles(Seq(PageTitle("A"), PageTitle("B")))
      .prop(counter("alpha"))
      .prop(counter("beta"))
      .redirects()
      .requests(50) shouldBe Vector(
      ApiRequest(
        "query",
        "prop" -> Multi(Seq("alpha", "beta")),
        "titles" -> Multi(Seq("A", "B")),
        "redirects" -> Flag,
        "alphax" -> Single("1"),
        "betax" -> Single("1")
      )
    )
  }

  it should "split titles, page ids and revision ids by the limit" in {
    sizes(wiki.query.titles((1 to 120).map(i => PageTitle(s"T$i"))).requests(50), "titles") shouldBe
      Vector(50, 50, 20)
    wiki.query
      .pageIds((1L to 51L).map(PageId(_)))
      .requests(50)
      .map(_.params.head)
      .map((name, _) => name) shouldBe
      Vector("pageids", "pageids")
    wiki.query.revIds(Seq(RevisionId(7))).requests(50).head.params shouldBe
      Vector("revids" -> Multi(Seq("7")))
  }

  it should "send a typed revision set as its numbers, and refuse plain numbers" in {
    wiki.query.revIds(Seq(RevisionId(7), RevisionId(8))).requests(50).head.params shouldBe
      Vector("revids" -> Multi(Seq("7", "8")))
    typeCheckErrors("wiki.query.revIds(Seq(7L))") should not be empty
  }

  it should "send a typed page set as its numbers" in {
    wiki.query.pageIds(Seq(PageId(1), PageId(2))).requests(50).head.params shouldBe
      Vector("pageids" -> Multi(Seq("1", "2")))
  }

  it should "refuse plain numbers as a page set" in {
    typeCheckErrors("wiki.query.pageIds(Seq(1L))") should not be empty
  }

  it should "send a repeated value once" in {
    wiki.query
      .titles(Seq(PageTitle("A"), PageTitle("B"), PageTitle("A")))
      .requests(50)
      .head
      .params shouldBe
      Vector("titles" -> Multi(Seq("A", "B")))
  }

  it should "take the smallest page limit of the modules" in {
    sizes(
      wiki.query
        .titles((1 to 45).map(i => PageTitle(i.toString)))
        .prop(counter("alpha", Some(20)))
        .requests(500),
      "titles"
    ) shouldBe Vector(20, 20, 5)
  }

  it should "send a generator's parameters in one request" in {
    wiki.query.generator(links).requests(50).map(_.params) shouldBe Vector(links.generatorParams)
  }

  it should "keep only the last page set" in {
    wiki.query
      .titles(Seq(PageTitle("A")))
      .pageIds(Seq(PageId(1)))
      .requests(50)
      .head
      .params
      .map((name, _) => name) shouldBe
      Vector("pageids")
  }

  it should "fail without a page set and send nothing for an empty one" in {
    an[IllegalArgumentException] should be thrownBy wiki.query.requests(50)
    wiki.query.titles(Seq.empty[PageTitle]).requests(50) shouldBe empty
  }

  "prop" should "append the module's name and result to the row type" in {
    val b = wiki.query.prop(counter("alpha")).prop(counter("beta"))
    summon[b.Row =:= (alpha: Vector[Int], beta: Vector[Int])]
    val c = b.prop(counter("gamma"))
    summon[c.Row =:= (alpha: Vector[Int], beta: Vector[Int], gamma: Vector[Int])]
    val row: c.Row = (alpha = Vector(1), beta = Vector(2), gamma = Vector(3))
    (row.alpha, row.beta, row.gamma) shouldBe (Vector(1), Vector(2), Vector(3))
  }

  it should "not compile for the same prop twice" in {
    typeCheckErrors("""wiki.query.prop(counter("alpha")).prop(counter("alpha"))""")
      .map(_.message) shouldBe List("selected twice: alpha. A field or prop may be selected once.")
  }

  "multiValueLimit" should "be 50" in {
    wiki.multiValueLimit shouldBe 50
  }
