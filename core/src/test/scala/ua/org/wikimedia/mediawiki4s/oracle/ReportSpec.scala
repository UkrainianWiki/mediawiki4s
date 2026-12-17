package ua.org.wikimedia.mediawiki4s.oracle

import java.nio.file.Files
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
    users = Map.empty,
    targets = Map.empty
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
    ProbeResult(unit, Set(userPath), Set.empty, Set(userPath), Set.empty, Vector.empty, 1)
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
    note("kind").str shouldBe "OmissionNotSeeded"
    note("reason").str shouldBe "the php says so"
  }

  private val timings = Timings(1500.millis, 2.seconds, 250.millis)

  "Report.write" should "write the summary with the timings first" in {
    val dir = Files.createTempDirectory("oracle-report")
    val verdict = Verdict(
      Vector(
        Finding.NeverSent("query+users", "b", userPath),
        Finding.NeverSent("query+revisions", "z", userPath),
        Finding.NeverSent("query+revisions", "a", userPath)
      ),
      Vector.empty
    )
    Report.write(dir, Seq(observed), Seq(probe), verdict, timings)
    val summary = Files.readString(dir.resolve("summary.md"))
    summary should startWith("# Response oracle")
    summary should include("seeding: 1.5 s")
    summary.indexOf("seeding") should be < summary.indexOf("query+users")
    val lines = summary.linesIterator.filter(_.startsWith("- query+")).toVector
    lines.map(_.split(": ")(1)) shouldBe Vector("a", "z", "b")
    Files.exists(dir.resolve("query+revisions.json")) shouldBe true
    Files.exists(dir.resolve("schema").resolve("query+revisions.schema.json")) shouldBe true
    ujson
      .read(Files.readString(dir.resolve("query+revisions.json")))("keys")
      .arr should not be empty
  }

  it should "replace an earlier run's files" in {
    val dir = Files.createTempDirectory("oracle-report")
    Files.writeString(dir.resolve("old.json"), "{}")
    Report.write(dir, Seq(observed), Seq(probe), Verdict(Vector.empty, Vector.empty), timings)
    Files.exists(dir.resolve("old.json")) shouldBe false
    Files.exists(dir.resolve("summary.md")) shouldBe true
  }

  "Report.directory" should "end in target/response-oracle under a folder holding build.sbt" in {
    val dir = Report.directory
    dir.endsWith(Paths.get("target", "response-oracle")) shouldBe true
    Files.exists(dir.getParent.getParent.resolve("build.sbt")) shouldBe true
  }
