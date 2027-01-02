package ua.org.wikimedia.mediawiki4s.oracle

import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.Comparator

import scala.concurrent.duration.DurationInt

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.query.Gate

class OracleRunSpec extends AnyFlatSpec with Matchers:

  private val Module = "query+users"
  private val Other = "query+allusers"
  private val Rows = KeyPath.parse("query.users[]")
  private val Visible = StateId("visible")
  private val seeded = Seeded(
    run = "1",
    prefix = "Oracle 1/",
    titles = Map.empty,
    revisions = Map.empty,
    logs = Map.empty,
    changes = Map.empty,
    users = Map("ExampleOracle" -> Visible),
    targets = Map.empty,
    started = Instant.EPOCH
  )

  private def request(prop: String): ApiRequest =
    ApiRequest("query", "list" -> Multi(Seq("users")), "usprop" -> Multi(Seq(prop)))

  private val groupsRequest = request("groups")
  private val editsRequest = request("editcount")
  private val allRequest = request("groups|editcount")

  /** Reads `editcount` of every row, failing when a row lacks it. */
  private val decodeEdits: ujson.Value => Any =
    body => body("query")("users").arr.toVector.map(_("editcount").num.toLong)

  private val edits =
    ClaimUnit(Module, "editcount", Some(Gate.anyOf("editcount")), editsRequest, decodeEdits)

  /** The same label as `edits` under another request (Ruling 7): its own answers are not edits'. */
  private val editsElsewhere = edits.copy(request = groupsRequest)

  private def body(rows: ujson.Value*): ujson.Value =
    ujson.Obj("query" -> ujson.Obj("users" -> ujson.Arr.from(rows)))

  private def row(edits: Option[Long]): ujson.Value =
    ujson.Obj.from(
      Vector[(String, ujson.Value)]("name" -> ujson.Str("ExampleOracle")) ++
        edits.map(count => "editcount" -> ujson.Num(count.toDouble))
    )

  private def answer(
      reader: Reader,
      shape: Shape,
      sent: ApiRequest,
      props: Set[String],
      content: ujson.Value,
      module: String = Module
  ): Answer = Answer(module, reader, shape, sent, props, content)

  private val withEdits = body(row(Some(3)))
  private val withoutEdits = body(row(None))

  private val sysopUnit =
    answer(Reader.Sysop, Shape.Unit("editcount"), editsRequest, Set("editcount"), withEdits)
  private val anonymousUnit =
    answer(Reader.Anonymous, Shape.Unit("editcount"), editsRequest, Set("editcount"), withEdits)
  private val anonymousAll =
    answer(Reader.Anonymous, Shape.AllValues, allRequest, Set("groups", "editcount"), withEdits)
  private val sysopAll =
    answer(Reader.Sysop, Shape.AllValues, allRequest, Set("groups", "editcount"), withEdits)
  private val otherLabel =
    answer(Reader.Anonymous, Shape.Unit("groups"), groupsRequest, Set("groups"), withoutEdits)
  private val sameLabelOtherRequest =
    answer(Reader.Anonymous, Shape.Unit("editcount"), groupsRequest, Set("groups"), withoutEdits)
  private val alone =
    answer(
      Reader.Anonymous,
      Shape.PropValue("editcount"),
      editsRequest,
      Set("editcount"),
      withEdits
    )
  private val baseline =
    answer(Reader.Anonymous, Shape.Baseline, ApiRequest("query"), Set.empty, body())
  private val example =
    answer(Reader.Anonymous, Shape.Example(0), editsRequest, Set("editcount"), withoutEdits)
  private val otherModule =
    answer(Reader.Anonymous, Shape.AllValues, allRequest, Set("editcount"), withoutEdits, Other)

  private val answers = Vector(
    sysopUnit,
    otherLabel,
    alone,
    anonymousAll,
    baseline,
    sameLabelOtherRequest,
    example,
    sysopAll,
    otherModule,
    anonymousUnit
  )

  "OracleRun.samples" should "take the unit's own answers and the AllValues ones, by reader" in {
    OracleRun
      .samples(edits, answers) shouldBe Vector(anonymousAll, anonymousUnit, sysopUnit, sysopAll)
  }

  it should "take only its own answers for a unit of another entry point" in {
    OracleRun.samples(edits.copy(withAllValues = false), answers) shouldBe
      Vector(anonymousUnit, sysopUnit)
  }

  it should "tell units of one label apart by their request" in {
    OracleRun.samples(editsElsewhere, answers) shouldBe
      Vector(anonymousAll, sameLabelOtherRequest, sysopAll)
  }

  "OracleRun.probe" should "probe the server's bodies, without the observer's state key" in {
    val labelled = body(
      ujson.Obj(
        "name" -> ujson.Str("ExampleOracle"),
        "editcount" -> ujson.Num(1),
        Seeded.StateKey -> ujson.Str(Visible.name)
      )
    )
    val strict = edits.copy(decode =
      sample =>
        sample("query")("users").arr.toVector.map { found =>
          require(!found.obj.contains(Seeded.StateKey), "the state key reached the decoder")
          found("editcount").num.toLong
        }
    )
    val result =
      OracleRun.probe(strict, Vector(sysopUnit.copy(body = labelled)), Set.empty, Set.empty)
    result.failures shouldBe empty
    result.samples shouldBe 1
  }

  it should "name the reader, shape and request of a failing sample" in {
    val result = OracleRun.probe(editsElsewhere, answers, Set.empty, Set.empty)
    result.samples shouldBe 3
    result.failures should have size 1
    val failure = result.failures.head
    failure should startWith(s"sample 1 (Anonymous, Unit(editcount,main), $groupsRequest): ")
  }

  "OracleRun.located" should "leave a failure without a known sample as it is" in {
    OracleRun.located("sample 7: boom", Vector(sysopUnit)) shouldBe "sample 7: boom"
    OracleRun.located("boom", Vector(sysopUnit)) shouldBe "boom"
  }

  private val module = OracleModule(
    path = Module,
    rows = Some(Rows),
    propParameter = Some("usprop"),
    units = _ => Vector(edits),
    baseline = _ => None,
    allValues = (_, _) => None,
    restrictedValues = Set.empty,
    excludedValues = Set.empty,
    identityValues = Set.empty,
    propDefaults = Vector.empty,
    targets = _ => Vector.empty,
    targetParams = Set.empty,
    exampleTarget = _ => "",
    maps = Set.empty
  )

  private val editsPath = KeyPath.parse("query.users[].editcount")

  "OracleRun.rowsPerState" should "count the kept rows of each state, not an example's" in {
    val other = StateId("other")
    val run = OracleRun.judge(
      module,
      Vector(edits),
      Observation(Vector(anonymousUnit, alone, example, baseline), Vector.empty),
      seeded,
      Seq.empty,
      Seq.empty
    )
    OracleRun.rowsPerState(Vector(run), seeded, Seq(other, Visible)) shouldBe
      Vector(other -> 0, Visible -> 2)
  }

  "OracleRun.stateGaps" should "name a state without rows, and an unobserved one with rows" in {
    val counts = Seq(Visible -> 2, StateId("lost") -> 0, StateId("excused") -> 0)
    OracleRun.stateGaps(counts, Map(StateId("excused") -> "a fixed row")) shouldBe
      Vector("no kept row of 'lost'")
    OracleRun.stateGaps(counts, Map(Visible -> "never in rows")) shouldBe Vector(
      "'visible' labels 2 kept rows but is listed as unobserved",
      "no kept row of 'lost'",
      "no kept row of 'excused'"
    )
  }

  "OracleRun.judge" should "probe each unit over the module's observed paths" in {
    val unitAnswers = Vector(anonymousUnit, anonymousAll)
    val run = OracleRun.judge(
      module,
      Vector(edits),
      Observation(unitAnswers, Vector.empty),
      seeded,
      Seq.empty,
      Seq.empty
    )
    run.observed.module shouldBe Module
    run.probes.map(_.unit) shouldBe Vector(edits)
    run.probes.head.samples shouldBe 2
    run.probes.head.requires should contain(editsPath)
    // Every finding but the row's name, which no unit of this module reads.
    run.verdict.failing shouldBe Vector(Finding.Unread(Module, KeyPath.parse("query.users[].name")))
  }

  it should "fail a plain field the server omitted, and report a unit without samples" in {
    // The unit's own answer decodes; the value alone shows a row without the key.
    val omitted = answer(
      Reader.Anonymous,
      Shape.PropValue("editcount"),
      editsRequest,
      Set("editcount"),
      body(row(Some(2)), row(None))
    )
    val lonely = ClaimUnit(Module, "groups", Some(Gate.anyOf("groups")), groupsRequest, _ => ())
    val run = OracleRun.judge(
      module,
      Vector(edits, lonely),
      Observation(Vector(anonymousUnit, omitted), Vector.empty),
      seeded,
      Seq.empty,
      Seq.empty
    )
    run.verdict.failing should contain(
      Finding.PlainOmitted(Module, "editcount", editsPath, Visible, Reader.Anonymous)
    )
    run.verdict.failing should contain(Finding.NoSample(Module, "groups"))
  }

  it should "not fail a key the decoder did without in the very rows that lacked it" in {
    // A missing user's row carries `missing` and no `editcount`: a lookup's other variant, which
    // the decoder reads without the key. Its unaltered answer decoded, so no plain field was
    // omitted there; removing `editcount` from a found row still fails the decode.
    val Gone = StateId("gone")
    val variants = seeded.copy(users = seeded.users + ("ExampleGone" -> Gone))
    val missingRow = ujson.Obj("name" -> ujson.Str("ExampleGone"), "missing" -> ujson.True)
    val lookup: ujson.Value => Any = body =>
      body("query")("users").arr.toVector.map(found =>
        if found.obj.contains("missing") then None else Some(found("editcount").num.toLong)
      )
    val unit = edits.copy(decode = lookup)
    val both = body(row(Some(3)), missingRow)
    val run = OracleRun.judge(
      module,
      Vector(unit),
      Observation(
        Vector(
          answer(Reader.Anonymous, Shape.Unit("editcount"), editsRequest, Set("editcount"), both),
          answer(Reader.Anonymous, Shape.AllValues, allRequest, Set("groups", "editcount"), both)
        ),
        Vector.empty
      ),
      variants,
      Seq.empty,
      Seq.empty
    )
    run.probes.head.requires should contain(editsPath)
    run.verdict.failing.collect { case omitted: Finding.PlainOmitted => omitted } shouldBe empty
    val omitted = Finding.PlainOmitted(Module, "editcount", editsPath, Gone, Reader.Anonymous)
    run.verdict.notes.collect { case Note.Tolerated(`omitted`, sample) => sample } match
      case Vector(sample) => sample should startWith(s"${Reader.Anonymous}, Unit(editcount,main), ")
      case other          => fail(s"not one tolerated finding of editcount: $other")
  }

  "OracleRun.unexpected" should "fail a refusal no entry expects, and never expect an unaligned pair" in {
    val permission =
      Refusal(Module, Reader.Anonymous, Shape.AllValues, allRequest, "permissiondenied")
    val unaligned = permission.copy(code = Observer.Unaligned)
    val shadow = permission.copy(code = s"${Observer.ShadowPrefix}permissiondenied")
    val expected = Vector(
      ExpectedRefusal(Module, Reader.Anonymous, Shape.AllValues, "permissiondenied", "a reason"),
      ExpectedRefusal(Module, Reader.Anonymous, Shape.AllValues, Observer.Unaligned, "never"),
      ExpectedRefusal(Module, Reader.Anonymous, Shape.AllValues, shadow.code, "never")
    )
    OracleRun.unexpected(Seq(permission, unaligned, shadow), expected) shouldBe Vector(
      Finding.Refused(Module, Reader.Anonymous, Shape.AllValues, Observer.Unaligned),
      Finding.Refused(Module, Reader.Anonymous, Shape.AllValues, shadow.code)
    )
    OracleRun.unexpected(Seq(permission.copy(reader = Reader.Sysop)), expected) shouldBe
      Vector(Finding.Refused(Module, Reader.Sysop, Shape.AllValues, "permissiondenied"))
  }

  it should "fail the refusal of a label in another form than the entry's" in {
    val textForm = Shape.Unit("editcount", "text")
    val entry = ExpectedRefusal(Module, Reader.Anonymous, textForm, "missingcontent", "a reason")
    val inForm = Refusal(Module, Reader.Anonymous, textForm, editsRequest, "missingcontent")
    val inMain = inForm.copy(shape = Shape.Unit("editcount"))
    OracleRun.unexpected(Seq(inForm, inMain), Seq(entry)) shouldBe Vector(
      Finding.Refused(
        Module,
        Reader.Anonymous,
        Shape.Unit("editcount", Shape.MainForm),
        "missingcontent"
      )
    )
  }

  "OracleRun.samples" should "tell the units of one label and request apart by their form" in {
    val other = edits.copy(form = "other")
    val otherAnswer = anonymousUnit.copy(shape = Shape.Unit("editcount", "other"))
    OracleRun.samples(other, Vector(anonymousUnit, otherAnswer, anonymousAll)) shouldBe
      Vector(otherAnswer, anonymousAll)
  }

  "OracleRun.judge" should "fail the module of a refusal no entry expects" in {
    val refusal = Refusal(Module, Reader.Sysop, Shape.Unit("editcount"), editsRequest, "badvalue")
    val run = OracleRun.judge(
      module,
      Vector(edits),
      Observation(Vector(anonymousUnit), Vector(refusal)),
      seeded,
      Seq.empty,
      Seq.empty
    )
    run.verdict.failing should contain(
      Finding.Refused(Module, Reader.Sysop, Shape.Unit("editcount"), "badvalue")
    )
  }

  "OracleRun.staleRefusals" should "fail an expected refusal that never came" in {
    val came = ExpectedRefusal(Module, Reader.Sysop, Shape.AllValues, "permissiondenied", "a")
    val never = came.copy(reader = Reader.Suppressor)
    val run = OracleRun.judge(
      module,
      Vector(edits),
      Observation(
        Vector(anonymousUnit),
        Vector(Refusal(Module, Reader.Sysop, Shape.AllValues, allRequest, "permissiondenied"))
      ),
      seeded,
      Seq.empty,
      Seq(came, never)
    )
    run.verdict.failing.collect { case refused: Finding.Refused => refused } shouldBe empty
    OracleRun.staleRefusals(Seq(came, never), Seq(run)) shouldBe Vector(Finding.StaleRefusal(never))
  }

  "OracleRun.stale" should "fail an entry no module used, beside the modules' findings" in {
    val entry = Accepted.Unread(Module, "query.users[].gone", "a reason")
    val run = OracleRun.judge(
      module,
      Vector(edits),
      Observation(Vector(anonymousUnit), Vector.empty),
      seeded,
      Seq(entry),
      Seq.empty
    )
    val stale = OracleRun.stale(Seq(entry), Seq(run))
    stale shouldBe Vector(Finding.Stale(entry))
    OracleRun.verdict(Seq(run), stale).failing should contain(Finding.Stale(entry))
  }

  "OracleRun.outcome" should "judge each module, then find the stale entries of both tables and count the rows per state" in {
    val entry = Accepted.Unread(Module, "query.users[].gone", "a reason")
    val came = ExpectedRefusal(Module, Reader.Sysop, Shape.AllValues, "permissiondenied", "a")
    val never = came.copy(reader = Reader.Suppressor)
    val refusal = Refusal(Module, Reader.Sysop, Shape.AllValues, allRequest, "permissiondenied")
    val observation = Observation(Vector(anonymousUnit, anonymousAll), Vector(refusal))
    val states = Vector(Visible, StateId("lost"))
    val outcome = OracleRun.outcome(
      Vector(module -> observation),
      seeded,
      Seq(entry),
      Seq(came, never),
      states
    )
    val run =
      OracleRun.judge(module, Vector(edits), observation, seeded, Seq(entry), Seq(came, never))
    outcome shouldBe OracleRun.Outcome(
      Vector(run),
      Vector(Finding.Stale(entry), Finding.StaleRefusal(never)),
      Vector(Visible -> 2, StateId("lost") -> 0)
    )
  }

  private val recordedOnly: OracleModule =
    module.copy(path = "query+recorded", units = _ => Vector.empty)

  private val Lost = StateId("lost")
  private val Shown = StateId("shown")

  private def withRecorded(
      observation: Observation,
      expected: ExpectedRefusal*
  ): OracleRun.Outcome =
    OracleRun.withRecorded(
      OracleRun.conclude(Seq.empty, seeded, Seq.empty, Seq.empty, Seq(Visible)),
      Vector(recordedOnly -> observation),
      seeded,
      expected,
      Map(Visible -> "query+recorded", Shown -> "query+recorded", Lost -> "query+other")
    )

  "OracleRun.withRecorded" should "keep a recorded module's facts, count its rows and judge nothing" in {
    val outcome = withRecorded(Observation(Vector(anonymousAll), Vector.empty))
    outcome.runs shouldBe empty
    outcome.stale shouldBe empty
    outcome.recorded.map(_.observed.module) shouldBe Vector("query+recorded")
    outcome.recorded.flatMap(_.problems) shouldBe empty
    outcome.recorded.map(_.observed.keptByReader) shouldBe
      Vector(Map(Reader.Anonymous -> 1, Reader.Sysop -> 0, Reader.Suppressor -> 0))
  }

  it should "count a bound module's state in the bound modules only" in {
    withRecorded(Observation(Vector(anonymousAll), Vector.empty)).states should contain(
      Visible -> 0
    )
  }

  it should "count a state in the module that must show it, and in no other" in {
    val outcome = withRecorded(Observation(Vector(anonymousAll), Vector.empty))
    val byModule = Map(Visible -> "query+recorded", Lost -> "query+other")
    OracleRun.shown(outcome.recorded, seeded, byModule) shouldBe Vector(Lost -> 0, Visible -> 1)
    // The row is there, but not in the module the state is made for.
    OracleRun.shown(outcome.recorded, seeded, Map(Visible -> "query+other")) shouldBe
      Vector(Visible -> 0)
    outcome.states.map((state, _) => state) shouldBe Vector(Visible, Lost, Shown)
  }

  it should "report a module without a kept row" in {
    val outcome = withRecorded(Observation(Vector.empty, Vector.empty))
    outcome.recorded.flatMap(_.problems) shouldBe Vector("query+recorded: no kept row")
  }

  it should "report a refusal no entry expects, and an entry that no refusal used" in {
    val refusal =
      Refusal("query+recorded", Reader.Sysop, Shape.AllValues, allRequest, "permissiondenied")
    val came =
      ExpectedRefusal("query+recorded", Reader.Sysop, Shape.AllValues, "permissiondenied", "a")
    val seen = Observation(Vector(anonymousAll), Vector(refusal))
    withRecorded(seen).recorded.flatMap(_.problems) should have size 1
    withRecorded(seen, came).recorded.flatMap(_.problems) shouldBe empty
    val never = came.copy(reader = Reader.Suppressor)
    withRecorded(seen, came, never).stale shouldBe Vector(Finding.StaleRefusal(never))
  }

  "OracleRun.report" should "write the runs' facts, verdict, refusals and rows per state" in {
    val temp = Files.createTempDirectory("oracle-run")
    try
      val dir = Files.createDirectory(temp.resolve("response-oracle"))
      val refusal = Refusal(Module, Reader.Sysop, Shape.AllValues, allRequest, "permissiondenied")
      val outcome = OracleRun.outcome(
        Vector(module -> Observation(Vector(anonymousUnit), Vector(refusal))),
        seeded,
        Seq.empty,
        Seq.empty,
        Vector(Visible)
      )
      OracleRun.report(dir, outcome, Timings(1.second, 2.seconds, 3.seconds))
      val summary = Files.readString(dir.resolve(Report.Summary))
      val failing = OracleRun.verdict(outcome.runs, outcome.stale).failing
      summary should include(s"## Failing findings (${failing.size})")
      summary should include("## Refusals (1)")
      summary should include("## Rows per state (1)")
      summary should include(s"- ${Visible.name}: 1")
    finally
      val stream = Files.walk(temp)
      try stream.sorted(Comparator.reverseOrder[Path]()).forEach(Files.delete(_))
      finally stream.close()
  }
