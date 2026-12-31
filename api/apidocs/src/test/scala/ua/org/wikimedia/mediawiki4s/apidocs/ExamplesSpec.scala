package ua.org.wikimedia.mediawiki4s.apidocs

import ua.org.wikimedia.mediawiki4s.title.{PageRef, PageTitle}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.Pipeline
import ua.org.wikimedia.mediawiki4s.apidocs.generated.CoreExamples
import ua.org.wikimedia.mediawiki4s.apidocs.generated.WikibaseExamples
import ua.org.wikimedia.mediawiki4s.apidocs.generated.WikimediaExamples
import ua.org.wikimedia.mediawiki4s.apidocs.generated.AssessmentsExamples
import ua.org.wikimedia.mediawiki4s.apidocs.generated.WikisourceExamples
import ua.org.wikimedia.mediawiki4s.modules.ModuleMeta
import ua.org.wikimedia.mediawiki4s.modules.generated.MergeHistoryParams
import ua.org.wikimedia.mediawiki4s.modules.generated.ModuleRegistry
import ua.org.wikimedia.mediawiki4s.wikibase.generated.WikibaseRegistry
import ua.org.wikimedia.mediawiki4s.wikimedia.generated.WikimediaRegistry
import ua.org.wikimedia.mediawiki4s.wikimedia.assessments.generated.AssessmentsRegistry
import ua.org.wikimedia.mediawiki4s.wikisource.generated.WikisourceRegistry

/** MediaWiki's own examples (`ModuleDoc.examples`), written as code by `sbt generateModules`
  * (`apidocsGen`'s `WriteExamples`, through `Snippet`) into `generated/{Set}Examples.scala`: each
  * compiles, and builds the request of its query.
  */
class ExamplesSpec extends AnyFlatSpec with Matchers:

  private val docs = ApiDocs()
  private val all =
    CoreExamples.all ++ WikibaseExamples.all ++ WikimediaExamples.all ++ WikisourceExamples.all ++
      AssessmentsExamples.all
  private val registries =
    Vector(
      ModuleRegistry,
      WikibaseRegistry,
      WikimediaRegistry,
      WikisourceRegistry,
      AssessmentsRegistry
    )

  /** Examples the typed setters cannot reproduce exactly, with the reason. Kept by hand. */
  private val Unreproducible: Map[(String, Int), String] = Map()

  /** The parameters by name, the action among them, each as the pipeline encodes its value. */
  private def wire(action: String, params: Vector[(String, ParamValue)]): Map[String, String] =
    (("action" -> action) +: params.map((name, value) => name -> Pipeline.encodeValue(value))).toMap

  private def parsed(query: String): (String, Vector[(String, ParamValue)]) =
    Query.request(query, docs).fold("" -> Vector.empty)(r => r.action -> r.params)

  private def names(params: Vector[(String, ParamValue)]): Vector[String] =
    params.map((name, _) => name)

  private def meta(action: String): Option[ModuleMeta] =
    registries.iterator.map(_.get(action)).collectFirst { case Some(m) => m }

  /** Whether the snippet builds the request of its query: the same parameters, and the same post,
    * write and token type as the action's metadata gives them.
    */
  private def reproduces(query: String, request: ApiRequest): Boolean =
    val (action, params) = parsed(query)
    val expected = meta(action).map(_.request(params))
    request.action == action &&
    wire(request.action, request.params) == wire(action, params) &&
    expected.forall(e => (e.post, e.write, e.token) == (request.post, request.write, request.token))

  "every recorded example" should "be in the generated files" in {
    all.map((p, i, _, _) => (p, i)).toSet shouldBe
      docs.modules.flatMap(m => m.examples.indices.map(i => (m.path, i))).toSet
  }

  it should "carry its recorded query" in {
    all.foreach { (path, i, query, _) =>
      docs.module(path).map(_.examples(i).query) shouldBe Some(query)
    }
  }

  it should "give back exactly its query's parameters" in {
    all.filterNot((p, i, _, _) => Unreproducible.contains((p, i))).foreach {
      (path, i, query, build) =>
        withClue(s"$path #$i: $query") {
          val request = build()
          val (action, params) = parsed(query)
          request.action shouldBe action
          names(request.params) shouldBe names(request.params).distinct
          names(request.params) should not contain "action"
          wire(request.action, request.params) shouldBe wire(action, params)
        }
    }
  }

  it should "be posted, a write and of a token type as its action's request is" in {
    all.filterNot((p, i, _, _) => Unreproducible.contains((p, i))).foreach {
      (path, i, query, build) =>
        withClue(s"$path #$i: $query") {
          val request = build()
          val (action, params) = parsed(query)
          val expected = meta(action).map(_.request(params))
          expected should not be empty
          expected.map(e => (e.post, e.write, e.token)) shouldBe
            Some((request.post, request.write, request.token))
        }
    }
  }

  it should "list no example in Unreproducible that now reproduces" in {
    val byKey = all.map((p, i, q, b) => (p, i) -> (q, b)).toMap
    Unreproducible.keys.foreach { key =>
      withClue(s"$key: ") {
        val (query, build) = byKey.getOrElse(key, fail(s"$key is not a recorded example"))
        reproduces(query, build()) shouldBe false
      }
    }
  }

  "a mergehistory timestamp" should "go out as the caller wrote it, a string since 1.47" in {
    // 1.47 records `timestamp` and the new `starttimestamp` as strings, so a value in MediaWiki's
    // own `yyyyMMddHHmmss` form is sent as written, never turned into ISO 8601.
    val query = "action=mergehistory&from=Oldpage&to=Newpage&timestamp=20261201000000" +
      "&starttimestamp=20261201000000"
    val request = Query.request(query, docs).get
    val code = Snippet.render(request, docs)
    code should (include(""".timestamp("20261201000000")""") and
      include(""".starttimestamp("20261201000000")"""))
    val built =
      MergeHistoryParams(PageRef.page(PageTitle("Oldpage")), PageRef.page(PageTitle("Newpage")))
        .timestamp("20261201000000")
        .starttimestamp("20261201000000")
        .toRequest
    reproduces(query, built) shouldBe true
    request.action shouldBe built.action
    wire(request.action, request.params) shouldBe wire(built.action, built.params)
    wire(built.action, built.params).get("starttimestamp") shouldBe Some("20261201000000")
  }
