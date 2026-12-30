package ua.org.wikimedia.mediawiki4s.cli

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class SuggestSpec extends AnyFlatSpec with Matchers:

  "Suggest.nearest" should "find a transposed name" in {
    Suggest.nearest("cmtitel", Seq("cmtitle", "cmtype", "cmsort")) shouldBe Vector("cmtitle")
  }

  it should "offer the names that start with a short word" in {
    Suggest.nearest("cm", Seq("cmtitle", "cmtype", "rvprop")) shouldBe Vector("cmtitle", "cmtype")
  }

  it should "give nothing when nothing is near" in {
    Suggest.nearest("zzzzzz", Seq("cmtitle", "rvprop")) shouldBe Vector.empty
  }

  it should "ignore case, order by distance then name and give at most three" in {
    Suggest.nearest("QUERY", Seq("queru", "query", "quer", "quary", "quert")) shouldBe
      Vector("query", "quary", "quer")
  }

  "UsageError" should "render its suggestions" in {
    UsageError("unknown parameter cmtitel", Vector("cmtitle")).render shouldBe
      "unknown parameter cmtitel, did you mean cmtitle?"
    UsageError("unknown action", Vector("query", "parse")).render shouldBe
      "unknown action, did you mean query, parse?"
  }

  it should "render the message alone without suggestions and keep getMessage" in {
    val e = UsageError("no console")
    e.render shouldBe "no console"
    e.getMessage shouldBe "no console"
    UsageError("x", Vector("y")).getMessage shouldBe "x"
  }
