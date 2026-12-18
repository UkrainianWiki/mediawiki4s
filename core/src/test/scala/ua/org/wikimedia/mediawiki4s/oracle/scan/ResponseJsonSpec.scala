package ua.org.wikimedia.mediawiki4s.oracle.scan

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.oracle.{
  Acceptance,
  Accepted,
  Answer,
  Catalogue,
  ExpectedRefusal,
  Finding,
  KeyPath,
  ModuleRun,
  Observation,
  Observed as ObservedKeys,
  OracleModules,
  Reader,
  Refusal,
  Shape,
  Verdict
}

class ResponseJsonSpec extends AnyFlatSpec with Matchers:

  private val Run = "1766052900-ab12"
  private val Ok = 200
  private val Path = "query+revisions"
  private val module = OracleModules.all.find(_.path == Path).get

  private def exchange(body: String, params: (String, String)*): Exchange =
    Exchange("POST", params.toVector, Some(Ok), Some(body))

  private def answer(body: ujson.Value): Answer =
    Answer(Path, Reader.Anonymous, Shape.Unit("ids"), ApiRequest("query"), Set("ids"), body)

  private def run(
      answers: Vector[Answer],
      failing: Vector[Finding],
      accepted: Vector[Acceptance] = Vector.empty,
      refusals: Vector[Refusal] = Vector.empty
  ): ModuleRun =
    ModuleRun(
      module,
      Observation(answers, refusals),
      ObservedKeys(Path, Map.empty, Set.empty),
      Vector.empty,
      Verdict(failing, accepted)
    )

  private def json(
      blocked: Option[Blocked] = None,
      gaps: Vector[SeedGap] = Vector.empty,
      modules: Vector[ModuleOutcome] = Vector.empty,
      stale: Vector[Finding] = Vector.empty,
      stateGaps: Vector[String] = Vector.empty
  ): ujson.Obj =
    ResponseJson("1.43", "1.43.13", blocked, gaps, modules, stale, stateGaps, Some(Run))

  private val decodeFailed = Finding.DecodeFailed(Path, "ids", "missing key revid")
  private val neverSent = Finding.NeverSent(Path, "ids", KeyPath.parse("query.pages[].revisions"))
  private val unread = Finding.Unread(Path, KeyPath.parse("query.pages[].title"))
  private val omitted = Finding.PlainOmitted(
    Path,
    "user",
    KeyPath.parse("query.pages[].revisions[].user"),
    Catalogue.UserHidden,
    Reader.Anonymous
  )
  private val presence = Accepted.PresenceNotSeeded(Path, "user", "query.x", "text hidden")

  "ResponseJson" should "write the run's id as a placeholder, in a title, a file name and a name" in {
    ResponseJson.placeholder(s"Oracle $Run/Ordinary", Some(Run)) shouldBe "Oracle {run}/Ordinary"
    ResponseJson.placeholder(s"File:Oracle $Run-Two versions.png", Some(Run)) shouldBe
      "File:Oracle {run}-Two versions.png"
    ResponseJson.placeholder(s"Oracle $Run nobody", Some(Run)) shouldBe "Oracle {run} nobody"
    ResponseJson.placeholder(s"Oracle $Run/Ordinary", None) shouldBe s"Oracle $Run/Ordinary"
  }

  it should "write a blocked run with no modules" in {
    val blocked = Blocked(
      Layer.Session,
      ScanOracle.ReadersStep,
      Some("Failed"),
      "LoginFailed: Failed",
      Some(exchange("""{"login":{"result":"Failed"}}""", "action" -> "login"))
    )
    val written = json(blocked = Some(blocked))
    written("blocked")("layer").str shouldBe "session"
    written("blocked")("step").str shouldBe ScanOracle.ReadersStep
    written("blocked")("code").str shouldBe "Failed"
    written("blocked")("exchange")("params").arr.map(_.arr.map(_.str)) shouldBe
      Vector(Vector("action", "login"))
    written("blocked")("exchange")("status").num shouldBe Ok
    written("modules").arr shouldBe empty
    written("gaps").arr shouldBe empty
    written("version").str shouldBe "1.43"
    written("mediawiki").str shouldBe "1.43.13"
    json()("blocked") shouldBe ujson.Null
  }

  it should "mark a decode failure on an older-form answer" in {
    val older = answer(ujson.read("""{"query":{"pages":{"1":{"revisions":[{"*":"text"}]}}}}"""))
    val written = json(modules =
      Vector(ModuleOutcome.Observed(run(Vector(older), Vector(decodeFailed, neverSent))))
    )
    val findings = written("modules")(0)("findings").arr
    findings.find(_("kind").str == "DecodeFailed").map(_("legacyForm").bool) shouldBe Some(true)
    findings.find(_("kind").str == "NeverSent").map(_("legacyForm").bool) shouldBe Some(false)
    val current = json(modules =
      Vector(ModuleOutcome.Observed(run(Vector(answer(ujson.Obj())), Vector(decodeFailed))))
    )
    current("modules")(0)("findings")(0)("legacyForm").bool shouldBe false
  }

  it should "write a decode failure's error apart from the sample that met it" in {
    val sample = s"sample 1 (Anonymous, Unit(ids,main), ApiRequest(query,Vector((titles," +
      s"Multi(Vector(Oracle $Run/Ordinary (a))))),Vector(),false,false,None))"
    val located = Finding.DecodeFailed(
      Path,
      "ids",
      s"$sample: java.util.NoSuchElementException: key not found: revid"
    )
    def written(found: Finding) = json(modules =
      Vector(ModuleOutcome.Observed(run(Vector(answer(ujson.Obj())), Vector(found))))
    )("modules")(0)("findings")(0)

    written(located)("error").str shouldBe
      "java.util.NoSuchElementException: key not found: revid"
    written(located)("sample").str shouldBe sample.replace(Run, "{run}")
    written(decodeFailed)("error").str shouldBe "missing key revid"
    written(decodeFailed)("sample") shouldBe ujson.Null
  }

  it should "tell the older forms of an answer" in {
    ResponseJson.legacyForm(
      ujson.read("""{"query":{"pages":[{"revisions":[{"*":"x"}]}]}}""")
    ) shouldBe
      true
    ResponseJson.legacyForm(ujson.read("""{"warnings":{"main":{"*":"x"}}}""")) shouldBe true
    ResponseJson.legacyForm(ujson.read("""{"warnings":{"query":{"warnings":"x"}}}""")) shouldBe
      true
    ResponseJson.legacyForm(ujson.read("""{"error":{"code":"x","info":"y"}}""")) shouldBe true
    ResponseJson.legacyForm(
      ujson.read("""{"warnings":[{"code":"x","text":"y","module":"main"}],"query":{}}""")
    ) shouldBe false
  }

  it should "write each finding with its kind, label, path, state, reader and detail" in {
    val written =
      json(modules = Vector(ModuleOutcome.Observed(run(Vector.empty, Vector(omitted, unread)))))
    val module = written("modules")(0)
    module("path").str shouldBe Path
    module("observed").bool shouldBe true
    val findings = module("findings").arr
    findings.map(_("kind").str) shouldBe Vector("PlainOmitted", "Unread")
    findings(0)("label").str shouldBe "user"
    findings(0)("path").str shouldBe "query.pages[].revisions[].user"
    findings(0)("state").str shouldBe "user hidden"
    findings(0)("reader").str shouldBe "Anonymous"
    findings(0)("detail").str should include("lacked it for Anonymous")
    findings(0)("accepted") shouldBe ujson.Null
    findings(1)("label") shouldBe ujson.Null
    findings(1)("state") shouldBe ujson.Null
  }

  it should "write an accepted finding with the entry that accepts it" in {
    val written = json(modules =
      Vector(
        ModuleOutcome.Observed(
          run(Vector.empty, Vector(unread), Vector(Acceptance(neverSent, presence)))
        )
      )
    )
    val findings = written("modules")(0)("findings").arr
    findings.find(_("kind").str == "NeverSent").map(_("accepted").str) shouldBe
      Some(presence.toString)
    findings.find(_("kind").str == "Unread").map(_("accepted")) shouldBe Some(ujson.Null)
  }

  it should "write the refusals, each saying whether an entry expects it" in {
    val refused =
      Refusal(Path, Reader.Anonymous, Shape.PropValue("parsetree"), ApiRequest("query"), "x")
    val written = json(modules =
      Vector(ModuleOutcome.Observed(run(Vector.empty, Vector.empty, refusals = Vector(refused))))
    )
    val refusal = written("modules")(0)("refusals")(0)
    refusal("reader").str shouldBe "Anonymous"
    refusal("shape").str shouldBe "PropValue(parsetree)"
    refusal("code").str shouldBe "x"
    refusal("expected").bool shouldBe false
  }

  it should "write a module not observed with its layer, its reason and its exchange" in {
    val written = json(modules =
      Vector(
        ModuleOutcome.NotObserved(
          Path,
          Layer.Pipeline,
          "DecodeError: not JSON",
          Some(exchange("<html>", "action" -> "query"))
        )
      )
    )
    val module = written("modules")(0)
    module("observed").bool shouldBe false
    module("layer").str shouldBe "pipeline"
    module("reason").str shouldBe "DecodeError: not JSON"
    module("exchange")("body").str shouldBe "<html>"
    module("findings").arr shouldBe empty
  }

  it should "keep the state of a stale entry that names one" in {
    val expected =
      ExpectedRefusal(Path, Reader.Anonymous, Shape.PropValue("parsetree"), "x", "a reason")
    val written = json(stale =
      Vector(Finding.Stale(presence), Finding.StaleRefusal(expected), Finding.Stale(unreadEntry))
    )
    val stale = written("stale").arr
    stale.map(_("kind").str) shouldBe Vector("Stale", "Stale", "StaleRefusal")
    stale.find(_("entry").str == presence.toString).map(_("state").str) shouldBe
      Some("text hidden")
    stale.find(_("kind").str == "StaleRefusal").map(_("state")) shouldBe Some(ujson.Null)
    stale.foreach(_("module").str shouldBe Path)
  }

  private val unreadEntry = Accepted.Unread(Path, "query.pages[].title", "a reason")

  it should "redact a token in an exchange's body and parameters" in {
    val gap = SeedGap(
      Vector(Catalogue.TextHidden),
      "text hidden",
      Layer.Write,
      Some("badtoken"),
      "ApiError: badtoken",
      Some(
        exchange("""{"query":{"tokens":{"csrftoken":"abc+\\"}}}""", "token" -> "abc+\\")
      )
    )
    val text = ScanJson.render(json(gaps = Vector(gap)))
    text should not include "abc+"
    text should include(Evidence.Redacted)
  }

  it should "mask the run, a time in a request and a private address in a body" in {
    val gap = SeedGap(
      Vector(Catalogue.OrdinaryPage),
      "ordinary page",
      Layer.Write,
      Some("protectedpage"),
      s"EditError: Oracle $Run/Ordinary is protected",
      Some(
        exchange(
          """{"edit":{"user":"172.18.0.1","title":"x"}}""",
          "title" -> s"Oracle $Run/Ordinary",
          "rcend" -> "2026-12-18T10:15:00Z"
        )
      )
    )
    val written = json(gaps = Vector(gap))("gaps")(0)
    written("detail").str shouldBe "EditError: Oracle {run}/Ordinary is protected"
    written("states").arr.map(_.str) shouldBe Vector("ordinary page")
    written("layer").str shouldBe "write"
    val params = written("exchange")("params").arr.map(_.arr.map(_.str))
    params shouldBe Vector(Vector("title", "Oracle {run}/Ordinary"), Vector("rcend", "{time}"))
    written("exchange")("body").str should include("{ip}")
    written("exchange")("body").str should not include "172.18"
  }

  it should "mask a private address in a failure's text and a request's parameters" in {
    val gap = SeedGap(
      Vector(Catalogue.OrdinaryPage),
      "ordinary page",
      Layer.Seeding,
      None,
      "InvalidData: expected a string (data: {\"user\":\"10.0.2.15\"})",
      Some(exchange("{}", "user" -> "192.168.1.20"))
    )
    val other = ModuleOutcome.NotObserved("query+users", Layer.Pipeline, "user 172.18.0.1", None)
    val text = ScanJson.render(json(gaps = Vector(gap), modules = Vector(other)))
    Vector("10.0.2.15", "192.168.1.20", "172.18.0.1").foreach(text should not include _)
    text should include("user {ip}")
  }

  it should "write a blocked run with the gaps the seeding recorded before it" in {
    val gap = SeedGap(Vector(Catalogue.Creation), "creation", Layer.Write, None, "a", None)
    val blocked = Blocked(Layer.Seeding, ScanOracle.SeedingStep, None, "b", None)
    val written = json(blocked = Some(blocked), gaps = Vector(gap))
    written("blocked")("step").str shouldBe ScanOracle.SeedingStep
    written("gaps").arr.map(_("step").str) shouldBe Vector("creation")
  }

  it should "give the same text for the same input in any order" in {
    val gaps = Vector(
      SeedGap(Vector(Catalogue.Creation), "creation", Layer.Write, None, "a", None),
      SeedGap(Vector(Catalogue.Creation), "creation logs", Layer.Seeding, None, "b", None)
    )
    val other = ModuleOutcome.NotObserved("query+users", Layer.Pipeline, "c", None)
    def outcome(findings: Vector[Finding]) =
      ModuleOutcome.Observed(run(Vector.empty, findings))
    val first = ResponseJson(
      "1.43",
      "1.43.13",
      None,
      gaps,
      Vector(outcome(Vector(omitted, unread, neverSent)), other),
      Vector(Finding.Stale(presence), Finding.Stale(unreadEntry)),
      Vector("no kept row of 'creation'"),
      Some(Run)
    )
    val second = ResponseJson(
      "1.43",
      "1.43.13",
      None,
      gaps.reverse,
      Vector(other, outcome(Vector(neverSent, unread, omitted))),
      Vector(Finding.Stale(unreadEntry), Finding.Stale(presence)),
      Vector("no kept row of 'creation'"),
      Some(Run)
    )
    ScanJson.render(first) shouldBe ScanJson.render(second)
    first("modules").arr.map(_("path").str) shouldBe Vector(Path, "query+users")
    first("gaps").arr.map(_("step").str) shouldBe Vector("creation", "creation logs")
  }
