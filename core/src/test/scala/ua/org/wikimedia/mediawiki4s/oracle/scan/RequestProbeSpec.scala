package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.ApiMessage
import ua.org.wikimedia.mediawiki4s.DecodeError
import ua.org.wikimedia.mediawiki4s.HttpError
import ua.org.wikimedia.mediawiki4s.RetriesExhausted
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.oracle.ClaimUnit
import ua.org.wikimedia.mediawiki4s.oracle.OracleModules
import ua.org.wikimedia.mediawiki4s.testkit.Reply
import ua.org.wikimedia.mediawiki4s.testkit.ScriptedBackend
import ua.org.wikimedia.mediawiki4s.testkit.Step
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki

class RequestProbeSpec extends AnyFlatSpec with Matchers:

  private def response(body: String): ApiResponse =
    val parsed = ujson.read(body)
    ApiResponse(
      parsed,
      parsed.obj
        .get("warnings")
        .collect { case ujson.Arr(items) =>
          items.map(w => ApiMessage(w("code").str, w("text").str, None, ujson.Null)).toList
        }
        .getOrElse(Nil),
      None,
      batchComplete = true
    )

  private def apiMessage(code: String): ApiMessage = ApiMessage(code, "", None, ujson.Null)

  "RequestProbe.outcome" should "accept an answer without warnings" in {
    RequestProbe.outcome(Right(response("""{"batchcomplete":true,"query":{}}"""))) shouldBe
      ProbeOutcome.Accepted
  }

  it should "record warning codes" in {
    val body =
      """{"warnings":[{"code":"unrecognizedparams","text":"Unrecognized parameter: x.",""" +
        """"module":"main"}],"query":{}}"""
    RequestProbe.outcome(Right(response(body))) shouldBe
      ProbeOutcome.Warned(Vector("unrecognizedparams"), Vector.empty)
  }

  it should "record older-form warnings as warned, legacy" in {
    val text =
      """{"warnings":{"main":{"warnings":"Unrecognized parameter: errorformat."}},"query":{}}"""
    val legacy = Vector(LegacyWarning("main", "Unrecognized parameter: errorformat."))
    RequestProbe.legacyWarnings(ujson.read(text)) shouldBe legacy
    RequestProbe.outcome(Right(response(text))) shouldBe ProbeOutcome.Warned(Vector.empty, legacy)
  }

  it should "read the text of a formatversion 1 warning" in {
    val text = """{"warnings":{"query":{"*":"Unrecognized value for parameter \"list\": x"}}}"""
    RequestProbe.legacyWarnings(ujson.read(text)) shouldBe
      Vector(LegacyWarning("query", "Unrecognized value for parameter \"list\": x"))
  }

  it should "record a refusal with every code" in {
    val error = ApiError("badvalue", "Unrecognized value.", others = List(apiMessage("paramempty")))
    RequestProbe.outcome(Left(error)) shouldBe ProbeOutcome.Refused(
      Vector("badvalue", "paramempty")
    )
  }

  it should "record a refusal the pipeline gave up on after its one attempt" in {
    RequestProbe.outcome(Left(RetriesExhausted(1, ApiError("ratelimited", "")))) shouldBe
      ProbeOutcome.Refused(Vector("ratelimited"))
  }

  it should "record an answer the pipeline cannot read without its body" in {
    val body = "<html>Fatal error: secret page</html>"
    val outcome = RequestProbe.outcome(
      Left(DecodeError("the response is not JSON", IllegalArgumentException(body)))
    )
    outcome shouldBe ProbeOutcome.Unreadable("the response is not JSON")
    RequestProbe.outcome(Left(HttpError(500, None, body))) shouldBe
      ProbeOutcome.Unreadable("HTTP 500")
  }

  it should "send each request once and record what came back" in {
    val siteinfo = ApiRequest("query", "meta" -> Multi(Seq("siteinfo")))
    val units = Vector(
      ClaimUnit("query+siteinfo", "row", None, siteinfo, identity),
      ClaimUnit("query+siteinfo", "other", None, siteinfo, identity)
    )
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "meta" -> "siteinfo")(Reply.json("""{"query":{}}""")),
      Step.api("action" -> "query", "meta" -> "siteinfo")(Reply.status(500, "oops"))
    )
    val wiki = Wiki(RequestProbe.config(TestWiki.config.endpoint), backend)
    RequestProbe.probe(wiki, units).map((unit, outcome) => unit.label -> outcome) shouldBe
      Vector("row" -> ProbeOutcome.Accepted, "other" -> ProbeOutcome.Unreadable("HTTP 500"))
    backend.assertExhausted()
  }

  "RequestProbe.json" should "write the results sorted by module, form and label" in {
    def unit(module: String, form: String, label: String) =
      ClaimUnit(module, label, None, ApiRequest("query"), identity, withAllValues = false, form)
    val results = Vector(
      unit("query+users", "main", "name") -> ProbeOutcome.Refused(Vector("badvalue")),
      unit("parse", "wikitext", "text") ->
        ProbeOutcome.Warned(Vector.empty, Vector(LegacyWarning("main", "Unrecognized."))),
      unit("parse", "main", "text") -> ProbeOutcome.Unreadable("HTTP 500"),
      unit("parse", "main", "links") -> ProbeOutcome.Accepted
    )
    val json = RequestProbe.json("1.35", "1.35.14", results)
    json("version").str shouldBe "1.35"
    json("mediawiki").str shouldBe "1.35.14"
    json("results").arr.map(r => (r("module").str, r("form").str, r("label").str)) shouldBe Vector(
      ("parse", "main", "links"),
      ("parse", "main", "text"),
      ("parse", "wikitext", "text"),
      ("query+users", "main", "name")
    )
    json("results").arr.map(_("outcome").str) shouldBe
      Vector("accepted", "unreadable", "warned", "refused")
    json("results")(1)("detail").str shouldBe "HTTP 500"
    json("results")(0)("detail") shouldBe ujson.Null
    json("results")(2)("legacyWarnings") shouldBe
      ujson.Arr(ujson.Obj("module" -> "main", "text" -> "Unrecognized."))
    json("results")(3)("codes") shouldBe ujson.Arr("badvalue")
  }

  "ExportBindingRequests" should "list every module's units with the fixed parameters" in {
    val requests = ExportBindingRequests.requests(Placeholder.seeded(Instant.EPOCH))
    requests.map(_("module").str).distinct.sorted shouldBe OracleModules.all.map(_.path).sorted
    requests.foreach(r =>
      r("pairs").arr.map(_.arr.head.str) should contain allOf (
        "format",
        "formatversion",
        "errorformat"
      )
    )
    requests.foreach(r => r("pairs").arr.head shouldBe ujson.Arr("action", r("pairs")(0)(1).str))
  }

  it should "give each unit one place, sorted by module, form and label" in {
    val keys = ExportBindingRequests
      .requests(Placeholder.seeded(Instant.EPOCH))
      .map(r => (r("module").str, r("form").str, r("label").str))
    keys.distinct shouldBe keys
    keys shouldBe keys.sorted
  }

  it should "write the writes the oracle does not ask, sorted" in {
    val json = ExportBindingRequests.json(Placeholder.seeded(Instant.EPOCH))
    json("writes").arr.map(_.str) shouldBe OracleModules.Writes.toVector.sorted
    ScanJson.render(json) shouldBe ScanJson.render(
      ExportBindingRequests.json(Placeholder.seeded(Instant.EPOCH))
    )
  }

  "Evidence.redact" should "hide a token at any depth" in {
    Evidence.redact(ujson.read("""{"query":{"tokens":{"csrftoken":"abc+\\"}}}""")) shouldBe
      ujson.read("""{"query":{"tokens":{"csrftoken":"<redacted>"}}}""")
  }

  it should "hide every value under a secret key, also in an array" in {
    Evidence.redact(
      ujson.read("""{"a":[{"password":["x",{"y":"z"}],"retype":"r","n":1}]}""")
    ) shouldBe
      ujson.read(
        """{"a":[{"password":["<redacted>",{"y":"<redacted>"}],"retype":"<redacted>","n":1}]}"""
      )
  }

  it should "keep the order of the keys it was given" in {
    ujson.write(Evidence.redact(ujson.read("""{"b":{"z":1,"lgtoken":"t","a":2},"a":3}"""))) shouldBe
      """{"b":{"z":1,"lgtoken":"<redacted>","a":2},"a":3}"""
  }

  it should "hide the value of a secret parameter" in {
    Evidence.params(Vector("action" -> "login", "lgpassword" -> "p", "lgtoken" -> "t")) shouldBe
      Vector("action" -> "login", "lgpassword" -> "<redacted>", "lgtoken" -> "<redacted>")
  }

  "ScanJson.render" should "sort the keys at every level, indent by 2 and end with a newline" in {
    ScanJson.render(ujson.read("""{"b":[{"d":1,"c":2}],"a":{"z":true,"y":null}}""")) shouldBe
      """{
        |  "a": {
        |    "y": null,
        |    "z": true
        |  },
        |  "b": [
        |    {
        |      "c": 2,
        |      "d": 1
        |    }
        |  ]
        |}
        |""".stripMargin
  }

  "ScanTarget" should "refuse to probe a wiki of another version" in {
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "meta" -> "siteinfo", "siprop" -> "general")(
        Reply.json("""{"query":{"general":{"generator":"MediaWiki 1.43.14"}}}""")
      )
    )
    val wiki = Wiki(ScanTarget.config(TestWiki.config.endpoint), backend)
    an[IllegalStateException] should be thrownBy ScanTarget.requireGenerator(wiki, "1.35")
    backend.assertExhausted()
  }

  it should "give the version a wiki of the version asked reports" in {
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "meta" -> "siteinfo", "siprop" -> "general")(
        Reply.json("""{"query":{"general":{"generator":"MediaWiki 1.35.14"}}}""")
      )
    )
    val wiki = Wiki(ScanTarget.config(TestWiki.config.endpoint), backend)
    ScanTarget.requireGenerator(wiki, "1.35") shouldBe "1.35.14"
  }

  it should "refuse a version outside the scan before anything else" in {
    for version <- Seq("1.26", "1.49", "../x", "1.3", "1.43.1", "")
    do an[IllegalArgumentException] should be thrownBy ScanTarget.requireVersion(version)
    for version <- Seq("1.27", "1.37", "1.48") do
      ScanTarget.requireVersion(version) shouldBe version
    an[IllegalArgumentException] should be thrownBy ScanTarget.directory("../x")
    ScanTarget.directory("1.39").getFileName.toString shouldBe "1.39"
    ScanTarget.directory("1.39").getParent.getFileName.toString shouldBe "version-scan"
  }

  it should "probe the scan's port, never the everyday wiki's address" in {
    val everyday = Map("MEDIAWIKI4S_CONTAINER_URL" -> "http://localhost:8080/api.php")
    ScanTarget.endpoint(None, everyday) shouldBe uri"http://localhost:8090/api.php"
    ScanTarget.endpoint(None, everyday + ("MEDIAWIKI4S_SCAN_PORT" -> "8091")) shouldBe
      uri"http://localhost:8091/api.php"
    ScanTarget.endpoint(Some("http://127.0.0.1:8092/api.php"), everyday) shouldBe
      uri"http://127.0.0.1:8092/api.php"
    an[IllegalStateException] should be thrownBy
      ScanTarget.endpoint(Some("https://example.org/w/api.php"), Map.empty)
    an[IllegalArgumentException] should be thrownBy
      ScanTarget.endpoint(None, Map("MEDIAWIKI4S_SCAN_PORT" -> "80a"))
  }
