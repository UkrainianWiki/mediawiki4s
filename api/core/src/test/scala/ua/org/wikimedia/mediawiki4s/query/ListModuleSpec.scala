package ua.org.wikimedia.mediawiki4s.query

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiResponse}

class ListModuleSpec extends AnyFlatSpec with Matchers:

  private val m =
    ListModule.generator("embeddedin", Vector("eititle" -> Single("Template:Example")))(
      _("title").str
    )

  private def response(json: String) = ApiResponse(ujson.read(json), Nil, None, true)

  "ListModule.generator" should "serve as a list and as a generator" in {
    m.request shouldBe ApiRequest(
      "query",
      "list" -> Single("embeddedin"),
      "eititle" -> Single("Template:Example")
    )
    m.generatorParams shouldBe Vector(
      "generator" -> Single("embeddedin"),
      "geititle" -> Single("Template:Example")
    )
  }

  "decodeBatch" should "read the module's array and treat its absence as no items" in {
    m.decodeBatch(response("""{"query":{"embeddedin":[{"title":"A"}]}}""")) shouldBe Vector("A")
    m.decodeBatch(response("""{"batchcomplete":true}""")) shouldBe Vector.empty
    m.decodeBatch(response("""{"query":{}}""")) shouldBe Vector.empty
  }

  it should "fail when `query` is no object, null included" in {
    val below = ListModule.below("reports", Vector("results"), Vector.empty)(_("title").str)
    Vector(m, below).foreach { list =>
      Vector("null", "[]", "\"x\"").foreach { query =>
        withClue(query)(
          intercept[Exception](list.decodeBatch(response(s"""{"query":$query}""")))
        )
      }
    }
    below.decodeBatch(response("""{"query":{"reports":null}}""")) shouldBe Vector.empty
  }

  it should "fail when the module's key is present but is not an array, and read null as no items" in {
    val e = intercept[IllegalArgumentException](
      m.decodeBatch(response("""{"query":{"embeddedin":{"title":"A"}}}"""))
    )
    e.getMessage should include("embeddedin")
    m.decodeBatch(response("""{"query":{"embeddedin":null}}""")) shouldBe Vector.empty
  }

  "params" should "be read on access" in {
    val lazyModule =
      ListModule[Int]("x", throw new IllegalArgumentException("no"))(_ => 1)
    intercept[IllegalArgumentException](lazyModule.request)
  }
