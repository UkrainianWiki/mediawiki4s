package ua.org.wikimedia.mediawiki4s.oracle

import java.time.{Duration as JavaDuration, Instant}

import java.nio.file.Files
import java.nio.file.Path
import java.util.Comparator
import java.nio.file.Paths
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.api.ApiRequest

class ReportSpec extends AnyFlatSpec with Matchers:

  private val Visible = StateId("user visible")
  private val Hidden = StateId("user hidden")
  private val seeded = Seeded(
    run = "1",
    prefix = "Oracle 1/",
    titles = Map("Oracle 1/A" -> Visible),
    revisions = Map(5L -> Visible, 6L -> Hidden),
    logs = Map.empty,
    changes = Map.empty,
    users = Map.empty,
    targets = Map.empty,
    started = Instant.EPOCH
  )
  private val RevisionRows = KeyPath.parse("query.pages[].revisions[]")
  private val body = ujson.read(
    """{"query":{"pages":[{"title":"Oracle 1/A","revisions":[
      |{"revid":5,"user":"ExampleOracle","size":7},{"revid":6,"size":"8"}]}]}}""".stripMargin
  )
  private val request = ApiRequest("query")
  private def answer(props: Set[String], b: ujson.Value, shape: Shape = Shape.Unit("user")) =
    Answer("query+revisions", Reader.Anonymous, shape, request, props, b)
  private val extra = ujson.read(
    """{"query":{"pages":[{"title":"Oracle 1/A","revisions":[{"revid":5,"size":"9"}]}]}}"""
  )
  private val exampleBody = ujson.read(
    """{"query":{"pages":[{"title":"Oracle 1/A","revisions":[{"revid":5,"comment":"c"}]}]}}"""
  )
  private val observed = Observed(
    "query+revisions",
    Some(RevisionRows),
    Seq(
      answer(Set("user"), body),
      answer(Set("size"), extra),
      answer(Set("comment"), exampleBody, Shape.Example(0))
    ),
    seeded
  )
  private val unit = ClaimUnit("query+revisions", "user", None, request, _ => ())
  private val userPath = KeyPath.parse("query.pages[].revisions[].user")
  private val probe =
    ProbeResult(
      unit,
      Set(userPath),
      Set.empty,
      Set(userPath),
      Set.empty,
      Vector.empty,
      1,
      Set.empty
    )
  private val schema = SchemaRenderer(observed, Seq(probe), Seq.empty)
  private val revisions =
    schema("properties")("query")("properties")("pages")("items")("properties")("revisions")
  private val rowProps = revisions("items")("properties")

  "SchemaRenderer" should "describe types, nesting and required keys" in {
    schema("$schema").str shouldBe SchemaRenderer.Draft
    schema("title").str shouldBe "query+revisions"
    revisions("items")("required").arr.map(_.str) should contain("revid")
  }

  it should "carry the gate, the none values and the absences as annotations" in {
    val user = rowProps("user")
    user("x-gate").arr.map(_.str) shouldBe Seq("user")
    user("x-none").arr.map(_.str) shouldBe Seq("absent")
    user("x-absent-in").arr.head("reader").str shouldBe "Anonymous"
    user("x-absent-in").arr.head("state").str shouldBe "user hidden"
  }

  it should "give both types of a number sent as a string" in {
    rowProps("size")("type").arr.map(_.str).toSet shouldBe Set("integer", "string")
    rowProps("revid")("type").str shouldBe "integer"
  }

  it should "mark keys seen only in examples" in {
    rowProps("comment")("x-examples-only").bool shouldBe true
    rowProps("revid").obj.contains("x-examples-only") shouldBe false
  }

  it should "annotate an accepted key" in {
    val entry = Accepted.OmissionNotSeeded(
      "query+revisions",
      "user",
      "query.pages[].revisions[].user",
      "x",
      "the php says so"
    )
    val finding = Finding.OptionNeverAbsent("query+revisions", "user", userPath)
    val out = SchemaRenderer(observed, Seq(probe), Seq(Acceptance(finding, entry)))
    val note =
      out("properties")("query")("properties")("pages")("items")("properties")("revisions")(
        "items"
      )("properties")("user")("x-accepted")
    note.arr.head("kind").str shouldBe "OmissionNotSeeded"
    note.arr.head("reason").str shouldBe "the php says so"
    note.arr.head("state").str shouldBe "x"
  }

  it should "not require a key accepted as omitted in a state the run did not seed" in {
    val revid = KeyPath.parse("query.pages[].revisions[].revid")
    val entry =
      Accepted.OmissionNotSeeded("query+revisions", "ids", revid.show, "a state", "a method")
    val finding = Finding.OptionNeverAbsent("query+revisions", "ids", revid)
    val out = SchemaRenderer(observed, Seq(probe), Seq(Acceptance(finding, entry)))
    val revision =
      out("properties")("query")("properties")("pages")("items")("properties")("revisions")(
        "items"
      )
    revision("required").arr.map(_.str) should not contain "revid"
  }

  it should "annotate a key accepted as none by value with the method that always sends it" in {
    val entry = Accepted.NoneByValue(
      "query+revisions",
      "user",
      "query.pages[].revisions[].user",
      "ApiQueryRevisionsBase::extractRevisionInfo"
    )
    val finding = Finding.OptionNeverAbsent("query+revisions", "user", userPath)
    val out = SchemaRenderer(observed, Seq(probe), Seq(Acceptance(finding, entry)))
    val note =
      out("properties")("query")("properties")("pages")("items")("properties")("revisions")(
        "items"
      )("properties")("user")("x-accepted")
    note.arr.head("kind").str shouldBe "NoneByValue"
    note.arr.head("reason").str shouldBe "ApiQueryRevisionsBase::extractRevisionInfo"
  }

  it should "annotate a key accepted as lenient with the reason of the choice" in {
    val entry = Accepted.Lenient(
      "query+revisions",
      "user",
      "query.pages[].revisions[].user",
      "the reader drops it on purpose"
    )
    val finding = Finding.OptionNeverAbsent("query+revisions", "user", userPath)
    val out = SchemaRenderer(observed, Seq(probe), Seq(Acceptance(finding, entry)))
    val note =
      out("properties")("query")("properties")("pages")("items")("properties")("revisions")(
        "items"
      )("properties")("user")("x-accepted")
    note.arr.head("kind").str shouldBe "Lenient"
    note.arr.head("reason").str shouldBe "the reader drops it on purpose"
  }

  it should "list every acceptance of a key as a sorted array" in {
    val second = Acceptance(
      acceptance.finding,
      Accepted.PresenceNotSeeded("query+revisions", "user", userPath.show, "user hidden")
    )
    val out = SchemaRenderer(observed, Seq(probe), Seq(acceptance, second))
    val note =
      out("properties")("query")("properties")("pages")("items")("properties")("revisions")(
        "items"
      )("properties")("user")("x-accepted")
    note.arr.map(_("kind").str) shouldBe Seq("OmissionNotSeeded", "PresenceNotSeeded")
    note.arr.last("reason").str shouldBe "user hidden"
  }

  it should "omit required when every key of an object can be absent" in {
    val out = SchemaRenderer(
      Observed(
        "m",
        None,
        Seq(
          answer(Set("p"), ujson.read("""{"a":{"b":1}}""")),
          answer(Set("p"), ujson.read("""{"a":{}}"""))
        ),
        seeded
      ),
      Seq.empty,
      Seq.empty
    )
    out("properties")("a").obj.contains("required") shouldBe false
  }

  it should "omit x-gate for a fixed row's empty value and name 0-or-empty" in {
    val o = single(ujson.read("""{"a":0}"""), props = Set(""))
    val k = KeyPath.parse("a")
    val zeroProbe =
      ProbeResult(unit, Set(k), Set.empty, Set.empty, Set(k), Vector.empty, 1, Set.empty)
    val out = SchemaRenderer(o, Seq(zeroProbe), Seq.empty)
    out("properties")("a").obj.contains("x-gate") shouldBe false
    out("properties")("a")("x-none").arr.map(_.str) shouldBe Seq("0-or-empty")
  }

  it should "describe nested arrays" in {
    val out = SchemaRenderer(single(ujson.read("""{"a":[[1]]}""")), Seq.empty, Seq.empty)
    val inner = out("properties")("a")("items")
    out("properties")("a")("type").str shouldBe "array"
    inner("type").str shouldBe "array"
    inner("items")("type").str shouldBe "integer"
  }

  it should "describe the values of a map as additionalProperties" in {
    val maps = Observed(
      "m",
      None,
      Seq(answer(Set("p"), ujson.read("""{"a":{"x":{"b":1},"y":{"b":2,"c":"z"}}}"""))),
      seeded,
      Set(KeyPath.parse("a"))
    )
    val out = SchemaRenderer(maps, Seq.empty, Seq.empty)
    val values = out("properties")("a")("additionalProperties")
    out("properties")("a").obj.contains("properties") shouldBe false
    values("properties")("b")("type").str shouldBe "integer"
    values("required").arr.map(_.str) shouldBe Seq("b")
  }

  private val timings = Timings(1500.millis, 2.seconds, 250.millis)

  private def withDir(test: Path => Unit): Unit =
    val temp = Files.createTempDirectory("oracle-report")
    try
      val dir = Files.createDirectory(temp.resolve("response-oracle"))
      test(dir)
    finally
      val stream = Files.walk(temp)
      try
        stream
          .sorted(Comparator.reverseOrder[Path]())
          .forEach(Files.delete(_))
      finally stream.close()

  private def single(
      keysBody: ujson.Value,
      props: Set[String] = Set("p"),
      shape: Shape = Shape.Unit("p")
  ): Observed = Observed("m", None, Seq(answer(props, keysBody, shape)), seeded)

  private val acceptance = Acceptance(
    Finding.OptionNeverAbsent("query+revisions", "user", userPath),
    Accepted.OmissionNotSeeded("query+revisions", "user", userPath.show, "x", "the php says so")
  )

  "Report.write" should "write the summary with the timings first" in withDir { dir =>
    val verdict = Verdict(
      Vector(
        Finding.NeverSent("query+users", "b", userPath),
        Finding.NeverSent("query+revisions", "z", userPath),
        Finding.NeverSent("query+revisions", "a", userPath)
      ),
      Vector.empty
    )
    Report.write(dir, Seq(observed), Seq(probe), verdict, timings, Seq.empty, Seq.empty)
    val summary = Files.readString(dir.resolve("summary.md"))
    summary should startWith("# Response oracle")
    summary should include("seeding: 1.5 s")
    summary.indexOf("seeding") should be < summary.indexOf("query+users")
    val lines = summary.linesIterator.filter(_.startsWith("- query+")).toVector
    lines.map(_.split(": ")(1)) shouldBe Vector("a", "z", "b")
    Files.exists(dir.resolve("query+revisions.json")) shouldBe true
    Files.exists(dir.resolve("schema").resolve("query+revisions.schema.json")) shouldBe true
  }

  private def written(dir: Path, facts: Observed): ujson.Value =
    Report.write(
      dir,
      Seq(facts),
      Seq.empty,
      Verdict(Vector.empty, Vector.empty),
      timings,
      Seq.empty,
      Seq.empty
    )
    ujson.read(Files.readString(dir.resolve(s"${facts.module}.json")))

  /** The member `name` of each key of a module's file, by the key's path. */
  private def member(json: ujson.Value, name: String): Map[String, ujson.Value] =
    json("keys").arr.map(key => key("path").str -> key(name)).toMap

  it should "write where the rows are and how many were kept" in withDir { dir =>
    val json = written(dir, observed)
    json("rows").str shouldBe "query.pages[].revisions[]"
    // Two rows and one; the example's row is not counted.
    json("keptRows").num shouldBe 3
  }

  it should "write each reader's kept rows, and the prop values that only others' answers had" in
    withDir { dir =>
      val sysop = answer(Set("user"), body).copy(reader = Reader.Sysop)
      val comment = answer(Set("comment"), body).copy(reader = Reader.Sysop)
      val anonymous = answer(Set("user"), extra).copy(reader = Reader.Anonymous)
      val facts =
        Observed("query+revisions", Some(RevisionRows), Seq(sysop, comment, anonymous), seeded)
      val json = written(dir, facts)
      json("keptByReader") shouldBe ujson.Obj("Anonymous" -> 1, "Sysop" -> 4, "Suppressor" -> 0)
      json("notAnswered") shouldBe ujson.Obj(
        "Anonymous" -> ujson.Arr("comment"),
        "Suppressor" -> ujson.Arr("comment", "user")
      )
    }

  it should "write no rows for an answer that is one row" in withDir { dir =>
    val json = written(dir, single(ujson.read("""{"a":1}""")))
    json("rows") shouldBe ujson.Null
    json("keptRows").num shouldBe 0
  }

  it should "write whether a key's prop values were asked alone" in withDir { dir =>
    val together = Observed(
      "query+revisions",
      Some(RevisionRows),
      Seq(answer(Set("user"), body), answer(Set("user", "size"), extra)),
      seeded
    )
    val singles = member(written(dir, together), "singleValued")
    singles("query.pages[].revisions[].user").bool shouldBe true
    val fallback = Observed(
      "query+revisions",
      Some(RevisionRows),
      Seq(answer(Set("user", "size"), body)),
      seeded
    )
    member(written(dir, fallback), "singleValued")("query.pages[].revisions[].user").bool shouldBe
      false
  }

  it should "write whether a false was seen" in withDir { dir =>
    val flags = ujson.read(
      """{"query":{"blocks":[{"id":5,"hidden":true,"partial":false}]}}"""
    )
    val facts = Observed(
      "query+blocks",
      Some(KeyPath.parse("query.blocks[]")),
      Seq(answer(Set("flags"), flags)),
      seeded
    )
    val seen = member(written(dir, facts), "falseSeen")
    seen("query.blocks[].partial").bool shouldBe true
    seen("query.blocks[].hidden").bool shouldBe false
    seen("query.blocks[].id").bool shouldBe false
  }

  it should "write whether a key's values were times, and the kinds that some of them were of" in
    withDir { dir =>
      val known = seeded.copy(accounts = Set("ExampleOracle"))
      val rows = ujson.read(
        """{"query":{"blocks":[
          |{"id":5,"at":"2027-01-02T03:04:05Z","until":"infinity","by":"ExampleOracle","who":"ExampleOracle"},
          |{"id":6,"at":"","until":"2027-01-02T03:04:05Z","by":"ExampleUser","who":"ExampleOracle"}
          |]}}""".stripMargin
      )
      val list = KeyPath.parse("query.blocks[]")
      val facts =
        Observed("query+blocks", Some(list), Seq(answer(Set("p"), rows, Shape.AllValues)), known)
      val json = written(dir, facts)
      def flags(name: String) = member(json, name).collect { case (path, ujson.True) =>
        path.stripPrefix("query.blocks[].")
      }.toSet
      flags("timesSeen") shouldBe Set("at", "until")
      flags("timesOnly") shouldBe Set("at")
      val some = member(json, "someMatches").map((path, value) =>
        path.stripPrefix("query.blocks[].") -> value.arr.map(_.str).toVector
      )
      some("by") shouldBe Vector("UserName")
      // All of them were: that is `matches`.
      some("who") shouldBe empty
      some("id") shouldBe empty
      ujson.write(json) should not include "2027-01-02T"
    }

  it should "write the kinds whose seeded ids or names a key's values were, and no value" in
    withDir { dir =>
      val page = 7654321L
      val known = seeded.copy(
        titles = Map("Oracle 1/A" -> Visible, "File:Oracle 1-B c.png" -> Visible),
        ids = Map("PageId" -> Set(page), "UserId" -> Set(4L)),
        accounts = Set("ExampleOracle")
      )
      val rows = ujson.read(
        s"""{"query":{"blocks":[
           |{"revid":5,"page":$page,"user":"ExampleOracle","title":"Oracle 1/A","other":5},
           |{"revid":6,"page":0,"user":"ExampleOracle","title":"Oracle 1/A","other":8765432,
           | "name":"Oracle_1-B_c.png","empty":"","flag":true}]}}""".stripMargin
      )
      val list = KeyPath.parse("query.blocks[]")
      val facts =
        Observed("query+blocks", Some(list), Seq(answer(Set("p"), rows, Shape.AllValues)), known)
      val kinds = member(written(dir, facts), "matches").map((path, value) =>
        path.stripPrefix("query.blocks[].") -> value.arr.map(_.str).toVector
      )
      kinds("revid") shouldBe Vector("RevisionId")
      // 0 stands for none and says nothing against the kind.
      kinds("page") shouldBe Vector("PageId")
      kinds("user") shouldBe Vector("UserName")
      kinds("title") shouldBe Vector("PageTitle")
      kinds("name") shouldBe Vector("FileName")
      kinds("other") shouldBe empty
      kinds("empty") shouldBe empty
      kinds("flag") shouldBe empty
      val file = Files.readString(dir.resolve("query+blocks.json"))
      Vector("7654321", "8765432", "ExampleOracle", "Oracle 1", "Oracle_1").filter(
        file.contains(_)
      ) shouldBe
        empty
    }

  it should "write the accepted section with the entries" in withDir { dir =>
    Report.write(
      dir,
      Seq(observed),
      Seq(probe),
      Verdict(Vector.empty, Vector(acceptance)),
      timings,
      Seq.empty,
      Seq.empty
    )
    val summary = Files.readString(dir.resolve("summary.md"))
    val accepted = summary.substring(summary.indexOf("## Accepted"))
    accepted should include("query+revisions: user")
    accepted should include("the php says so")
    summary.indexOf("## Failing") should be < summary.indexOf("## Accepted")
  }

  it should "write an entry of a none by value in the accepted section" in withDir { dir =>
    val byValue = Acceptance(
      Finding.OptionNeverAbsent("query+revisions", "user", userPath),
      Accepted.NoneByValue("query+revisions", "user", userPath.show, "the method that sends it")
    )
    Report.write(
      dir,
      Seq(observed),
      Seq(probe),
      Verdict(Vector.empty, Vector(byValue)),
      timings,
      Seq.empty,
      Seq.empty
    )
    val summary = Files.readString(dir.resolve("summary.md"))
    val accepted = summary.substring(summary.indexOf("## Accepted"))
    accepted should include("NoneByValue")
    accepted should include("the method that sends it")
  }

  it should "write a lenient entry in the accepted section" in withDir { dir =>
    val lenient = Acceptance(
      Finding.OptionNeverAbsent("query+revisions", "user", userPath),
      Accepted.Lenient("query+revisions", "user", userPath.show, "the reader drops it on purpose")
    )
    Report.write(
      dir,
      Seq(observed),
      Seq(probe),
      Verdict(Vector.empty, Vector(lenient)),
      timings,
      Seq.empty,
      Seq.empty
    )
    val summary = Files.readString(dir.resolve("summary.md"))
    val accepted = summary.substring(summary.indexOf("## Accepted"))
    accepted should include("Lenient")
    accepted should include("the reader drops it on purpose")
  }

  it should "describe a gate mismatch and a stale entry" in withDir { dir =>
    val verdict = Verdict(
      Vector(
        Finding.GateMismatch("query+revisions", "user", userPath, Set("b", "a"), Set("c")),
        Finding.Stale(acceptance.entry)
      ),
      Vector.empty
    )
    Report.write(dir, Seq(observed), Seq(probe), verdict, timings, Seq.empty, Seq.empty)
    val summary = Files.readString(dir.resolve("summary.md"))
    summary should include("sends with [a, b] but was seen with [c]")
    summary should include("table entry accepts nothing")
  }

  it should "list the refusals in their own section, after the findings" in withDir { dir =>
    val refusals = Seq(
      Refusal("query+info", Reader.Sysop, Shape.PropValue("editintro"), request, "invalidparammix"),
      Refusal("query+info", Reader.Anonymous, Shape.AllValues, request, "permissiondenied")
    )
    val verdict = Verdict(Vector(Finding.NeverSent("query+users", "b", userPath)), Vector.empty)
    Report.write(dir, Seq(observed), Seq(probe), verdict, timings, refusals, Seq.empty)
    val summary = Files.readString(dir.resolve(Report.Summary))
    val section =
      summary.substring(summary.indexOf("## Refusals (2)"), summary.indexOf("## Rows per state"))
    section.linesIterator.filter(_.startsWith("- ")).toVector shouldBe Vector(
      "- query+info: Anonymous, AllValues: permissiondenied",
      "- query+info: Sysop, PropValue(editintro): invalidparammix"
    )
    summary.indexOf("## Accepted") should be < summary.indexOf("## Refusals")
    summary.substring(summary.indexOf("## Failing"), summary.indexOf("## Accepted")) should not
    include("query+info")
  }

  it should "list the tolerated findings with their samples, and the unevidenced gates" in withDir {
    dir =>
      val omitted =
        Finding.PlainOmitted("query+users", "editcount", userPath, Hidden, Reader.Anonymous)
      val verdict = Verdict(
        Vector.empty,
        Vector.empty,
        Vector(
          Note.Tolerated(omitted, "Anonymous, Unit(editcount), a request"),
          Note.GateWithoutSingleValue("query+revisions", "user", userPath, Set("user", "ids"))
        )
      )
      Report.write(dir, Seq(observed), Seq(probe), verdict, timings, Seq.empty, Seq.empty)
      val summary = Files.readString(dir.resolve(Report.Summary))
      def section(title: String): Vector[String] =
        summary
          .substring(summary.indexOf(title))
          .linesIterator
          .drop(2)
          .takeWhile(!_.startsWith("## "))
          .filter(_.startsWith("- "))
          .toVector
      section("## Tolerated (1)") shouldBe Vector(
        s"- query+users: editcount: ${userPath.show} is required but a row of 'user hidden' " +
          "lacked it for Anonymous (decoded: Anonymous, Unit(editcount), a request)"
      )
      section("## Gates checked without single-value evidence (1)") shouldBe Vector(
        s"- query+revisions: user: ${userPath.show} seen with [ids, user] only together"
      )
      summary.substring(summary.indexOf("## Failing"), summary.indexOf("## Accepted")) should
        not include "editcount"
  }

  it should "describe an unexpected refusal and an expected one that never came" in withDir { dir =>
    val entry =
      ExpectedRefusal("query+info", Reader.Sysop, Shape.AllValues, "permissiondenied", "why")
    val verdict = Verdict(
      Vector(
        Finding.Refused("query+info", Reader.Anonymous, Shape.AllValues, Observer.Unaligned),
        Finding.StaleRefusal(entry)
      ),
      Vector.empty
    )
    Report.write(dir, Seq(observed), Seq(probe), verdict, timings, Seq.empty, Seq.empty)
    val summary = Files.readString(dir.resolve(Report.Summary))
    summary should include("query+info: Anonymous, AllValues: refused (unaligned)")
    summary should include("expected refusal never came")
  }

  it should "write the module's keys and probes as JSON" in withDir { dir =>
    Report.write(
      dir,
      Seq(observed),
      Seq(probe),
      Verdict(Vector.empty, Vector.empty),
      timings,
      Seq.empty,
      Seq.empty
    )
    val json = ujson.read(Files.readString(dir.resolve("query+revisions.json")))
    json("keys").arr should not be empty
    val unitJson = json("probes").arr.head
    unitJson("label").str shouldBe "user"
    unitJson("gate") shouldBe ujson.Null
    unitJson("reads").arr.map(_.str) shouldBe Seq(userPath.show)
    unitJson("absentAsNone").arr.map(_.str) shouldBe Seq(userPath.show)
    unitJson("requires").arr shouldBe empty
    unitJson("failures").arr shouldBe empty
    unitJson("samples").num shouldBe 1
  }

  it should "replace an earlier run's files" in withDir { dir =>
    Files.writeString(dir.resolve("old.json"), "{}")
    Report.write(
      dir,
      Seq(observed),
      Seq(probe),
      Verdict(Vector.empty, Vector.empty),
      timings,
      Seq.empty,
      Seq.empty
    )
    Files.exists(dir.resolve("old.json")) shouldBe false
    Files.exists(dir.resolve("summary.md")) shouldBe true
  }

  it should "refuse a folder not named response-oracle and keep its files" in {
    val temp = Files.createTempDirectory("oracle-report")
    try
      val keep = Files.writeString(temp.resolve("keep.txt"), "x")
      an[IllegalArgumentException] should be thrownBy
        Report.write(
          temp,
          Seq(observed),
          Seq(probe),
          Verdict(Vector.empty, Vector.empty),
          timings,
          Seq.empty,
          Seq.empty
        )
      Files.exists(keep) shouldBe true
    finally
      Files
        .walk(temp)
        .sorted(Comparator.reverseOrder[Path]())
        .forEach(Files.delete(_))
  }

  it should "refuse a module path with a slash or .. and keep the files" in withDir { dir =>
    val keep = Files.writeString(dir.resolve("keep.txt"), "x")
    List("a/b", "..", "x..y").foreach { name =>
      val bad = Observed(name, None, Seq.empty, seeded)
      an[IllegalArgumentException] should be thrownBy
        Report.write(
          dir,
          Seq(bad),
          Seq.empty,
          Verdict(Vector.empty, Vector.empty),
          timings,
          Seq.empty,
          Seq.empty
        )
    }
    Files.exists(keep) shouldBe true
  }

  "Report.directory" should "end in target/response-oracle under a folder holding build.sbt" in {
    val dir = Report.directory
    dir.endsWith(Paths.get("target", "response-oracle")) shouldBe true
    Files.exists(dir.getParent.getParent.resolve("build.sbt")) shouldBe true
  }

  it should "end with the kept rows of each state" in withDir { dir =>
    val states = Seq(StateId("ordinary page") -> 12, StateId("missing user") -> 0)
    Report.write(
      dir,
      Seq(observed),
      Seq(probe),
      Verdict(Vector.empty, Vector.empty),
      timings,
      Seq.empty,
      states
    )
    val summary = Files.readString(dir.resolve(Report.Summary))
    summary
      .substring(summary.indexOf("## Rows per state (2)"))
      .linesIterator
      .filter(_.startsWith("- "))
      .toVector shouldBe Vector("- ordinary page: 12", "- missing user: 0")
  }

  it should "sum the seeding's waits by kind after the timings" in withDir { dir =>
    val waits = Seq(
      Waited("recentchanges", JavaDuration.ofMillis(300)),
      Waited("search", JavaDuration.ofMillis(2000)),
      Waited("recentchanges", JavaDuration.ofMillis(900))
    )
    Report.write(
      dir,
      Seq(observed),
      Seq(probe),
      Verdict(Vector.empty, Vector.empty),
      timings.copy(waits = waits),
      Seq.empty,
      Seq.empty
    )
    val summary = Files.readString(dir.resolve(Report.Summary))
    val section = summary.substring(
      summary.indexOf("## Seeding waits (2)"),
      summary.indexOf("## Failing")
    )
    section.linesIterator.filter(_.startsWith("- ")).toVector shouldBe Vector(
      "- recentchanges: 2 waits, 1.2 s in all, the longest 0.9 s",
      "- search: 1 waits, 2.0 s in all, the longest 2.0 s"
    )
  }
