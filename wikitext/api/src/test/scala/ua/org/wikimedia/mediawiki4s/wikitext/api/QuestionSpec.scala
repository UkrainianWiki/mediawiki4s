package ua.org.wikimedia.mediawiki4s.wikitext.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.modules.generated.{ExpandTemplatesParams, ParseParams}

class QuestionSpec extends AnyFlatSpec with Matchers:

  private def read(params: (String, String)*): Read = Question.read(params.toVector)

  private def parse(params: (String, String)*): Read =
    read(("action" -> "parse") +: ("format" -> "json") +: params*)

  private def failure(read: Read): ApiFailure = read.outcome.left.toOption.get

  private def parsed(params: (String, String)*): ParseAsked = parse(params*).outcome match
    case Right(Question.Parse(asked)) => asked
    case other                        => fail(s"no question: $other")

  /** What only the wiki can tell: whether there is such a page, revision or section. */
  private val OfTheWiki = Set("invalidtitle", "nosuchrevid", "nosuchpageid", "nosuchsection")

  "Question" should "refuse what MediaWiki refuses, with its code and words" in:
    val cases = ApiCase.saved
      .of("question")
      .filter(one => one.error.exists(!OfTheWiki(_)) && !one.query.contains("errorformat=raw"))
    cases.size should be > 25
    for one <- cases do
      withClue(s"${one.id}: "):
        val read = Question.read(one.params)
        val failure = read.outcome.left.toOption.get
        failure.code shouldBe one.error.get
        one.answer.obj.get("error") match
          case Some(old) => failure.said.plain shouldBe old("info").str
          case None      =>
            val said = one.answer("errors")(0)
            failure.module shouldBe said("module").str
            for (key, form) <- Vector("html" -> failure.said.html, "text" -> failure.said.plain)
            do if !one.id.endsWith("-wikitext") then said.obj.get(key).foreach(_.str shouldBe form)

  it should "take what MediaWiki takes" in:
    for one <- ApiCase.saved.requests.filter(_.error.isEmpty) do
      withClue(s"${one.id}: "):
        Question
          .read(one.params)
          .outcome
          .left
          .toOption
          .filterNot(_.code == Unsupported.Code) shouldBe
          None

  it should "warn as MediaWiki does" in:
    val cases =
      ApiCase.saved.of("question").filter(_.answer.obj.get("warnings").exists(_.arrOpt.isDefined))
    cases.size should be > 10
    val OfTheAnswer = Set("revwrongpage")
    for one <- cases do
      withClue(s"${one.id}: "):
        val theirs = one.answer("warnings").arr.toVector.filterNot(w => OfTheAnswer(w("code").str))
        val read = Question.read(one.params)
        val warnings =
          read.warnings ++ Option.when(read.outcome.isRight)(read.later).toVector.flatten
        warnings.map(w => (w.module, w.code)) shouldBe theirs.map(w =>
          (w("module").str, w("code").str)
        )
        for (ours, w) <- warnings.zip(theirs) do
          w.obj.get("text").foreach(_.str shouldBe ours.said.plain)
          w.obj.get("html").foreach(_.str shouldBe ours.said.html)
          w.obj.get("data").foreach(_ shouldBe ours.data.get)

  it should "name what it does not support" in:
    val refused = Vector(
      "parser" -> "parsoid",
      "parsoid" -> "1",
      "contentmodel" -> "json",
      "generatexml" -> "",
      "useskin" -> "vector",
      "prop" -> "text|parsetree",
      "prop" -> "limitreportdata",
      "prop" -> "headhtml",
      "format" -> "xml",
      "callback" -> "f",
      "errorformat" -> "raw"
    )
    for (name, value) <- refused do
      val failure =
        read("action" -> "parse", "text" -> "x", name -> value).outcome.left.toOption.get
      failure.code shouldBe "mediawiki4s-unsupported"
      failure.said.plain should include(s"\"$name")

  it should "refuse another action and tell which there are" in:
    val refused = failure(read("action" -> "edit", "format" -> "json"))
    refused.code shouldBe "badvalue"
    refused.said.plain should include("\"parse\"")
    failure(read("format" -> "json")).said.plain should include("\"expandtemplates\"")

  it should "answer in JSON when no format is asked for" in:
    read("action" -> "parse", "text" -> "x").outcome.isRight shouldBe true

  it should "tell the page that is asked for" in:
    parsed("page" -> "A_b", "redirects" -> "").of shouldBe PageOf.Named("A_b", true)
    parsed("pageid" -> "2").of shouldBe PageOf.Numbered(PageId(2), false)
    parsed("oldid" -> "+3").of shouldBe PageOf.Revised(RevisionId(3))
    parsed("text" -> "x", "title" -> "T", "revid" -> "4").of shouldBe
      PageOf.Given(Some("x"), Some("T"), Some(RevisionId(4)), false)

  it should "tell what is asked of it" in:
    val asked = parsed(
      "text" -> "x",
      "prop" -> "text|links",
      "section" -> "T-1",
      "disabletoc" -> "1",
      "wrapoutputclass" -> "",
      "summary" -> "s"
    )
    asked.props shouldBe Set(ParseParams.Prop.Text, ParseParams.Prop.Links)
    asked.section shouldBe Some(SectionOf.Numbered("T-1"))
    asked.hasContents shouldBe false
    asked.hasEditLinks shouldBe true
    asked.wrapper shouldBe None
    asked.summary shouldBe Some("s")
    parsed("text" -> "x").props should have size 14
    parsed("text" -> "x").wrapper shouldBe Some("mw-parser-output")
    parsed("text" -> "x", "section" -> "new", "sectiontitle" -> "t").section shouldBe
      Some(SectionOf.New(Some("t")))

  it should "read a request for an expansion" in:
    read("action" -> "expandtemplates", "text" -> "x", "prop" -> "wikitext|ttl").outcome shouldBe
      Right(
        Question.Expand(
          ExpandAsked(
            "x",
            None,
            None,
            Some(Set(ExpandTemplatesParams.Prop.Wikitext, ExpandTemplatesParams.Prop.Ttl)),
            keepsComments = false
          )
        )
      )

  it should "have a reason for each thing it does not support, of a name that MediaWiki knows" in:
    Unsupported.parameters should not be empty
    for one <- Unsupported.parameters do
      one.reason should not be empty
      if one.module != "json" then
        Question.docs(one.module).parameter(one.name).isDefined shouldBe true
