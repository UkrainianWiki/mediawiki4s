package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.{ApiError, DecodeError, Wiki}
import ua.org.wikimedia.mediawiki4s.api.{ApiCall, ApiRequest, ApiResponse}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.{ParsedCategory, ParsedLink}
import ua.org.wikimedia.mediawiki4s.testkit.*

import scala.compiletime.testing.typeCheckErrors

/** The page-content actions, each a selection: `parse`. */
class PageContentSpec extends AnyFlatSpec with Matchers:

  private def fixture(name: String) = Reply.fixture("/content", name)

  private def response(json: String): ApiResponse = ApiResponse(ujson.read(json), Nil, None, true)

  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"main"}]}""")

  /** `call` sent through a wiki with a one-step script of `params`, answered with `reply`. */
  private def run[R](call: ApiCall[R], params: (String, String)*)(reply: Reply): R =
    val backend = ScriptedBackend.sync(Step.api(params*)(reply))
    val result = Wiki(TestWiki.config, backend).call(call)
    backend.assertExhausted()
    result

  /** `call` sent through a wiki whose script expects no request: it must fail before sending. */
  private def refused[R](call: ApiCall[R]): IllegalArgumentException =
    val backend = ScriptedBackend.sync()
    val thrown = intercept[IllegalArgumentException](Wiki(TestWiki.config, backend).call(call))
    backend.assertExhausted()
    thrown

  private val text = "[[Example one]] [[Example two]] [[Category:Example category]] " +
    "[[Category:Example hidden category|Example]] [[Category:Example known category]] " +
    "{{Example template}} [https://example.org x]"

  private val everyParseField = Parse.title ++ Parse.revid ++ Parse.text ++ Parse.wikitext ++
    Parse.displaytitle ++ Parse.categories ++ Parse.links ++ Parse.templates ++ Parse.images ++
    Parse.externallinks ++ Parse.parsewarnings ++ Parse.visibility

  private val everyParseProp =
    "categories|displaytitle|externallinks|images|links|parsewarnings|revid|templates|text|wikitext"

  "Parse" should "decode every selected prop of a parsed text" in {
    val r = run(
      Parse.fromWikitext(text, "Example page", everyParseField),
      "action" -> "parse",
      "prop" -> everyParseProp,
      "text" -> text,
      "title" -> "Example page",
      "contentmodel" -> "wikitext"
    )(fixture("parse"))
    (r.title, r.pageid, r.revid) shouldBe (("Example page", None, None))
    r.text should include("mw-parser-output")
    (r.wikitext, r.displaytitle) shouldBe ((text, "Example page"))
    r.categories shouldBe Vector(
      ParsedCategory("Example_category", None, hidden = false, missing = true, known = false),
      ParsedCategory(
        "Example_hidden_category",
        Some("Example"),
        hidden = true,
        missing = false,
        known = false
      ),
      ParsedCategory("Example_known_category", None, hidden = false, missing = true, known = true)
    )
    r.links shouldBe Vector(
      ParsedLink(0, "Example one", exists = false),
      ParsedLink(0, "Example two", exists = true)
    )
    r.templates shouldBe Vector(ParsedLink(10, "Template:Example template", exists = false))
    (r.images, r.externallinks, r.parsewarnings) shouldBe
      ((Vector.empty, Vector("https://example.org"), Vector.empty))
    (r.textdeleted, r.textsuppressed) shouldBe ((false, false))
  }

  it should "read a page's id and revision, and a deleted revision's flags" in {
    val page = run(
      Parse.page("Example page", Parse.title ++ Parse.revid ++ Parse.text),
      "action" -> "parse",
      "prop" -> "revid|text",
      "page" -> "Example page"
    )(
      Reply.json(
        """{"parse":{"title":"Example page","pageid":101,"revid":5001,"text":"<p>x</p>"}}"""
      )
    )
    (page.title, page.pageid, page.revid, page.text) shouldBe
      (("Example page", Some(101L), Some(5001L), "<p>x</p>"))
    val deleted = run(
      Parse(Parse.revid ++ Parse.text ++ Parse.visibility, ParseParams().oldid(5001L)),
      "action" -> "parse",
      "prop" -> "revid|text",
      "oldid" -> "5001"
    )(
      Reply.json(
        """{"parse":{"title":"Example page","pageid":101,"textdeleted":true,""" +
          """"textsuppressed":true,"revid":5001,"text":"<p>x</p>"}}"""
      )
    )
    (deleted.revid, deleted.textdeleted, deleted.textsuppressed) shouldBe
      ((Some(5001L), true, true))
  }

  it should "send the selection's props first, and ignore a prop set in the params" in {
    Parse.page("Example page", Parse.text).request shouldBe
      ApiRequest("parse", Vector("prop" -> Multi(Seq("text")), "page" -> Single("Example page")))
    Parse.fromWikitext("x", "Example page", Parse.text).request.params shouldBe Vector(
      "prop" -> Multi(Seq("text")),
      "text" -> Single("x"),
      "title" -> Single("Example page"),
      "contentmodel" -> Single("wikitext")
    )
    Parse(Parse.links, ParseParams().page("A").prop(ParseParams.Prop.Text)).request.params shouldBe
      Vector("prop" -> Multi(Seq("links")), "page" -> Single("A"))
  }

  it should "leave a missing page and a missing revision to ApiError" in {
    intercept[ApiError](
      run(
        Parse.page("Example page", Parse.text),
        "action" -> "parse",
        "prop" -> "text",
        "page" -> "Example page"
      )(err("missingtitle"))
    ).code shouldBe "missingtitle"
    intercept[ApiError](
      run(
        Parse(Parse.text, ParseParams().oldid(5001L)),
        "action" -> "parse",
        "prop" -> "text",
        "oldid" -> "5001"
      )(err("nosuchrevid"))
    ).code shouldBe "nosuchrevid"
  }

  it should "refuse onlypst, whose answer has no title, before sending anything" in {
    refused(Parse(Parse.text, ParseParams().text("x").onlypst())).getMessage should
      startWith("onlypst")
  }

  it should "fail loudly, naming the field, for an answer without a selected field or without parse" in {
    val call = Parse.page("Example page", Parse.text)
    val params = Seq("action" -> "parse", "prop" -> "text", "page" -> "Example page")
    val missing = intercept[DecodeError](
      run(call, params*)(Reply.json("""{"parse":{"title":"Example page","pageid":101}}"""))
    )
    missing.getMessage should include("field text")
    intercept[DecodeError](
      run(call, params*)(Reply.json("""{"batchcomplete":true}"""))
    ).getMessage should include("parse")
    the[NoSuchElementException] thrownBy
      Parse.page("Example page", Parse.title).decode(response("""{"parse":{"pageid":0}}""")) should
      have message "field title: key title is absent"
  }

  it should "not compile a read of a field that was not selected or a duplicate selection" in {
    typeCheckErrors(
      """Parse.page("A", Parse.text).decode(response("{}")).wikitext"""
    ).head.message should include("value wikitext is not a member of")
    typeCheckErrors("Parse.text ++ Parse.text").head.message should include("selected twice")
    typeCheckErrors("Parse.title ++ Parse.visibility ++ Parse.title").head.message should
      include("selected twice")
  }
