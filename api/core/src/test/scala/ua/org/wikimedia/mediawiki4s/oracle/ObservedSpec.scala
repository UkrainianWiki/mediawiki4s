package ua.org.wikimedia.mediawiki4s.oracle

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiRequest

class ObservedSpec extends AnyFlatSpec with Matchers:

  private val Visible = StateId("user visible")
  private val Hidden = StateId("user hidden")
  private val Rows = KeyPath.parse("query.pages[]")
  private val seeded = Seeded(
    run = "1",
    prefix = "Oracle 1/",
    titles = Map("Oracle 1/A" -> Visible),
    revisions = Map(5L -> Visible, 6L -> Hidden),
    logs = Map(9L -> Hidden),
    changes = Map(12L -> Hidden),
    users = Map("ExampleOracle" -> Visible),
    targets = Map(Visible -> Vector("Oracle 1/A")),
    started = Instant.EPOCH
  )

  private def path(text: String) = KeyPath.parse(text)

  private def answer(
      body: ujson.Value,
      shape: Shape = Shape.Unit("user"),
      reader: Reader = Reader.Anonymous,
      props: Set[String] = Set("user")
  ) = Answer("query+revisions", reader, shape, ApiRequest("query"), props, body)

  private val hiddenUser = ujson.read(
    """{"query":{"pages":[{"title":"Oracle 1/A","touched":"t","revisions":[
      |{"revid":5,"user":"ExampleOracle","tags":[]},{"revid":6,"tags":[]}]}]}}""".stripMargin
  )

  private val RevisionRows = KeyPath.parse("query.pages[].revisions[]")

  private def facts(answers: Answer*) = Observed("query+revisions", Some(Rows), answers, seeded)

  private def revisionFacts(answers: Answer*) =
    Observed("query+revisions", Some(RevisionRows), answers, seeded)

  "Observed" should "record an absence with the row's state and the reader" in {
    revisionFacts(answer(hiddenUser)).keys(path("query.pages[].revisions[].user")).absentIn shouldBe
      Set(Hidden -> Reader.Anonymous)
  }

  it should "count a newer value's answer as the module's own and as presence evidence" in {
    val observed = facts(
      answer(
        ujson.read("""{"query":{"pages":[{"a":{"b":1}}]}}"""),
        shape = Shape.NewerPropValue("x"),
        props = Set("x")
      )
    )
    val newer = path("query.pages[].a.b")
    observed.own should contain(newer)
    observed.keys(newer).presentWith shouldBe Set("x")
  }

  it should "merge continued fragments before facts" in {
    val f1 = ujson.read("""{"continue":{"rvcontinue":"x"},"query":{"pages":[
      |{"pageid":1,"title":"Oracle 1/A","touched":"t"}]}}""".stripMargin)
    val f2 = ujson.read(
      """{"batchcomplete":true,"query":{"pages":[
      |{"pageid":1,"title":"Oracle 1/A","revisions":[{"revid":5,"user":"ExampleOracle"}]}]}}""".stripMargin
    )
    val merged = Answer.merge(Seq(f1, f2))
    merged shouldBe ujson.read("""{"query":{"pages":[{"pageid":1,"title":"Oracle 1/A",
      |"touched":"t","revisions":[{"revid":5,"user":"ExampleOracle"}]}]}}""".stripMargin)
    facts(answer(merged)).keys(path("query.pages[].touched")).absentIn shouldBe empty
  }

  it should "count the absence of a key seen only without a prop value in answers without one" in {
    // The key comes only in answers that send no prop value (the server's defaults): an answer
    // with a value tells nothing, one without a value that lacks the key is an absence.
    val noValue = answer(hiddenUser, props = Set.empty)
    val withValue = answer(revisionsBody("""{"revid":5}"""), props = Set("ids"))
    revisionFacts(noValue, withValue).keys(path("query.pages[].revisions[].user")).absentIn shouldBe
      Set(Hidden -> Reader.Anonymous)
  }

  it should "keep apart the absences in found pages" in {
    // A missing, invalid or special page is never decoded with `decode`: its absences are kept in
    // `absentIn` and left out of `absentInFound`.
    val Missing = StateId("missing")
    val Invalid = StateId("invalid")
    val body = ujson.read(
      s"""{"query":{"pages":[{"pageid":1,"title":"Oracle 1/A","touched":"t","length":1},
        |{"title":"Oracle 1/B","missing":true,"${Seeded.StateKey}":"missing"},
        |{"title":"Oracle 1/C","invalid":true,"${Seeded.StateKey}":"invalid"},
        |{"pageid":2,"title":"Oracle 1/D","touched":"t","${Seeded.StateKey}":"user hidden"}]}}""".stripMargin
    )
    val observed = facts(answer(body, props = Set.empty))
    val touched = observed.keys(path("query.pages[].touched"))
    touched.absentIn shouldBe Set(Missing -> Reader.Anonymous, Invalid -> Reader.Anonymous)
    touched.absentInFound shouldBe empty
    val length = observed.keys(path("query.pages[].length"))
    length.absentIn shouldBe
      Set(Missing -> Reader.Anonymous, Invalid -> Reader.Anonymous, Hidden -> Reader.Anonymous)
    length.absentInFound shouldBe Set(Hidden -> Reader.Anonymous)
  }

  it should "treat an empty value as present" in {
    val tags = facts(answer(hiddenUser)).keys(path("query.pages[].revisions[].tags"))
    tags.absentIn shouldBe empty
    tags.types shouldBe Set(JsonType.List)
  }

  it should "count no absence from an example" in {
    val observed = facts(answer(hiddenUser), answer(hiddenUser, Shape.Example(0)))
    val noUnit = facts(answer(hiddenUser, Shape.Example(0)))
    noUnit.keys(path("query.pages[].revisions[].user")).absentIn shouldBe empty
    noUnit.keys(path("query.pages[].revisions[].user")).fromExamplesOnly shouldBe true
    observed.keys(path("query.pages[].revisions[].user")).fromExamplesOnly shouldBe false
  }

  it should "record no absence of a child whose parent is missing" in {
    val noRevisions = ujson.read("""{"query":{"pages":[{"title":"Oracle 1/A","touched":"t"}]}}""")
    val observed = facts(answer(hiddenUser), answer(noRevisions))
    observed.keys(path("query.pages[].revisions[].user")).absentIn shouldBe
      Set(Hidden -> Reader.Anonymous)
    observed.keys(path("query.pages[].revisions")).absentIn shouldBe
      Set(Visible -> Reader.Anonymous)
  }

  it should "give a page-row key's absence the state of the nearest seeded element" in {
    val observed = facts(answer(hiddenUser))
    observed.keys(path("query.pages[].revisions[].user")).absentIn shouldBe
      Set(Hidden -> Reader.Anonymous)
    observed.keys(path("query.pages[].revisions[].tags")).absentIn shouldBe empty
  }

  it should "count no absence in an element none of whose enclosing rows is seeded" in {
    val unseeded = ujson.read(
      """{"query":{"pages":[{"title":"Other","revisions":[{"revid":99}]}]}}"""
    )
    val observed = facts(answer(unseeded), answer(hiddenUser))
    observed.keys(path("query.pages[].revisions[].user")).absentIn shouldBe
      Set(Hidden -> Reader.Anonymous)
  }

  it should "hold facts for the ancestors of the rows, but not as own" in {
    val baseline = answer(ujson.read("""{"query":{"pages":[]}}"""), Shape.Baseline, props = Set())
    val observed = facts(answer(hiddenUser), baseline)
    observed.keys(path("query.pages")).types shouldBe Set(JsonType.List)
    observed.keys(path("query")).types shouldBe Set(JsonType.Object)
    observed.keys(path("query.pages")).absentIn shouldBe empty
    observed.own should not contain path("query.pages")
    observed.own should contain(path("query.pages[].touched"))
  }

  private def revisionsBody(rows: String*) =
    ujson.read(
      s"""{"query":{"pages":[{"title":"Oracle 1/A","revisions":[${rows.mkString(",")}]}]}}"""
    )

  private val AllProps = Set("ids", "user", "timestamp")

  private def perValue(all: ujson.Value) = Seq(
    answer(all, Shape.AllValues, props = AllProps),
    answer(revisionsBody("""{"revid":5}"""), Shape.PropValue("ids"), props = Set("ids")),
    answer(
      revisionsBody("""{"user":"ExampleOracle"}"""),
      Shape.PropValue("user"),
      props = Set("user")
    ),
    answer(
      revisionsBody("""{"timestamp":"t"}"""),
      Shape.PropValue("timestamp"),
      props = Set("timestamp")
    )
  )

  it should "take presentWith from the single-value answers, not from an all-values one" in {
    val all = revisionsBody("""{"revid":5,"user":"ExampleOracle","timestamp":"t"}""")
    val user = facts(perValue(all)*).keys(path("query.pages[].revisions[].user"))
    user.presentWith shouldBe Set("user")
    user.absentIn shouldBe empty
  }

  it should "record an absence in a row of the all-values answer" in {
    val all = revisionsBody(
      """{"revid":5,"user":"ExampleOracle","timestamp":"t"}""",
      """{"revid":6,"timestamp":"t"}"""
    )
    facts(perValue(all)*).keys(path("query.pages[].revisions[].user")).absentIn shouldBe
      Set(Hidden -> Reader.Anonymous)
  }

  it should "take the smallest prop sets when no answer sent one value" in {
    val body = revisionsBody("""{"revid":5,"user":"ExampleOracle"}""")
    val observed = facts(
      answer(body, Shape.AllValues, props = Set("a", "b", "c")),
      answer(body, Shape.AllValues, props = Set("a", "b"))
    )
    observed.keys(path("query.pages[].revisions[].user")).presentWith shouldBe Set("a", "b")
    observed.keys(path("query.pages[].revisions[].user")).singleValued shouldBe false
  }

  it should "say that presentWith came from single-value answers when it did" in {
    val all = revisionsBody("""{"revid":5,"user":"ExampleOracle","timestamp":"t"}""")
    facts(perValue(all)*).keys(path("query.pages[].revisions[].user")).singleValued shouldBe true
  }

  it should "leave baseline keys out of own" in {
    val baseline = answer(
      ujson.read("""{"query":{"pages":[{"title":"Oracle 1/A"}]}}"""),
      Shape.Baseline,
      props = Set.empty
    )
    val observed = facts(answer(hiddenUser), baseline)
    observed.own should not contain path("query.pages[].title")
    observed.own should contain(path("query.pages[].touched"))
  }

  it should "count a key that one value brings when asked alone as own" in {
    val alone = revisionsBody("""{"revid":5,"parsetree":"<root/>"}""")
    val observed = facts(answer(alone, Shape.PropValue("parsetree"), props = Set("parsetree")))
    observed.own should contain(path("query.pages[].revisions[].parsetree"))
  }

  it should "see a zero or an empty value in a seeded row, but not in a baseline or an example" in {
    val creation = revisionsBody("""{"revid":5,"parentid":0,"comment":""}""")
    val baseline = answer(
      revisionsBody("""{"revid":5,"parentid":0,"comment":"","size":0}"""),
      Shape.Baseline,
      props = Set.empty
    )
    val example = answer(revisionsBody("""{"revid":5,"sha1":""}"""), Shape.Example(0))
    val observed = revisionFacts(
      answer(creation),
      answer(revisionsBody("""{"revid":6,"parentid":5}""")),
      baseline,
      example
    )
    observed.keys(path("query.pages[].revisions[].parentid")).zeroOrEmptySeen shouldBe true
    observed.keys(path("query.pages[].revisions[].comment")).zeroOrEmptySeen shouldBe true
    observed.keys(path("query.pages[].revisions[].sha1")).zeroOrEmptySeen shouldBe false
    observed.keys(path("query.pages[].revisions[].revid")).zeroOrEmptySeen shouldBe false
    observed.keys(path("query.pages[].revisions[].size")).zeroOrEmptySeen shouldBe false
    observed.keys(path("query.pages[].title")).zeroOrEmptySeen shouldBe false
  }

  it should "see a false in any answer and any row, as it sees the types" in {
    val row = revisionsBody("""{"revid":5,"minor":false,"hidden":true,"size":0,"comment":""}""")
    val unseeded = answer(revisionsBody("""{"revid":99,"other":false}"""))
    val baseline =
      answer(revisionsBody("""{"revid":5,"base":false}"""), Shape.Baseline, props = Set.empty)
    val example = answer(revisionsBody("""{"revid":5,"example":false}"""), Shape.Example(0))
    val observed = revisionFacts(answer(row), unseeded, baseline, example)
    val seen = observed.keys.values.filter(_.falseSeen).map(_.path).toSet
    seen shouldBe Set("minor", "other", "base", "example").map(key =>
      path(s"query.pages[].revisions[].$key")
    )
  }

  it should "see no zero in a row the run did not seed" in {
    val unseeded = answer(revisionsBody("""{"revid":99,"parentid":0}"""))
    revisionFacts(unseeded)
      .keys(path("query.pages[].revisions[].parentid"))
      .zeroOrEmptySeen shouldBe false
  }

  it should "see no zero above the rows" in {
    val body = ujson.read(
      """{"query":{"count":0,"pages":[{"title":"Oracle 1/A","revisions":[{"revid":5}]}]}}"""
    )
    revisionFacts(answer(body)).keys(path("query.count")).zeroOrEmptySeen shouldBe false
  }

  "Seeded.keep" should "drop rows the run did not seed" in {
    val body = ujson.read(
      """{"query":{"recentchanges":[{"revid":5,"title":"Oracle 1/A"},{"revid":77,"title":"Other"},
        |{"logid":9},{"title":"Elsewhere"}]}}""".stripMargin
    )
    seeded.keep(body, KeyPath.parse("query.recentchanges[]")) shouldBe ujson.read(
      """{"query":{"recentchanges":[{"revid":5,"title":"Oracle 1/A"},{"logid":9}]}}"""
    )
  }

  it should "drop a page container whose rows it emptied, and keep one that had none" in {
    val body = ujson.read(
      """{"query":{"allrevisions":[{"pageid":1,"title":"Other","revisions":[{"revid":77}]},
        |{"pageid":2,"title":"Oracle 1/A","revisions":[{"revid":5},{"revid":78}]},
        |{"pageid":3,"title":"Bare"}]}}""".stripMargin
    )
    seeded.keep(body, KeyPath.parse("query.allrevisions[].revisions[]")) shouldBe ujson.read(
      """{"query":{"allrevisions":[{"pageid":2,"title":"Oracle 1/A","revisions":[{"revid":5}]},
        |{"pageid":3,"title":"Bare"}]}}""".stripMargin
    )
  }

  "Seeded.since" should "go back from the seeding's start by the clock margin" in {
    seeded.copy(started = Instant.parse("2026-12-17T10:00:00Z")).since shouldBe
      Instant.parse("2026-12-17T10:00:00Z").minus(Seeder.ClockMargin)
  }

  "Seeded.stateOf" should "look at revid, logid, title, then user or name" in {
    seeded.stateOf(ujson.Obj("revid" -> 6, "title" -> "Oracle 1/A")) shouldBe Some(Hidden)
    seeded.stateOf(ujson.Obj("name" -> "ExampleOracle")) shouldBe Some(Visible)
    seeded.stateOf(ujson.Obj("x" -> 1)) shouldBe None
  }

  it should "pass over a revid or logid of 0, which stands for none" in {
    // A log row of recentchanges: revid 0 beside its seeded logid.
    seeded.stateOf(ujson.Obj("revid" -> 0, "logid" -> 9, "title" -> "Other")) shouldBe Some(Hidden)
    seeded.stateOf(ujson.Obj("revid" -> 0, "logid" -> 0, "title" -> "Oracle 1/A")) shouldBe
      Some(Visible)
    seeded.stateOf(ujson.Obj("revid" -> 77, "logid" -> 9)) shouldBe None
  }

  it should "look at rcid after revid and logid, passing over 0" in {
    // A recentchanges log row whose action is hidden: no title, no logid, revid 0.
    seeded.stateOf(ujson.Obj("type" -> "log", "rcid" -> 12, "revid" -> 0)) shouldBe Some(Hidden)
    seeded.stateOf(ujson.Obj("revid" -> 5, "rcid" -> 12)) shouldBe Some(Visible)
    seeded.stateOf(ujson.Obj("rcid" -> 0, "title" -> "Oracle 1/A")) shouldBe Some(Visible)
    seeded.stateOf(ujson.Obj("rcid" -> 77)) shouldBe None
  }

  "Seeded.keep" should "keep a log row whose revid is 0" in {
    val body = ujson.read("""{"query":{"recentchanges":[{"revid":0,"logid":9},{"revid":0}]}}""")
    seeded.keep(body, KeyPath.parse("query.recentchanges[]")) shouldBe
      ujson.read("""{"query":{"recentchanges":[{"revid":0,"logid":9}]}}""")
  }

  "Seeded.stateOf" should "read the state written under the state key first" in {
    seeded.stateOf(ujson.Obj("revid" -> 5, Seeded.StateKey -> Hidden.name)) shouldBe Some(Hidden)
    seeded.stateOf(ujson.Obj(Seeded.StateKey -> Visible.name)) shouldBe Some(Visible)
  }

  "Seeded.strip" should "remove the state key at every depth" in {
    val labelled = ujson.read(
      s"""{"query":{"pages":[{"title":"Oracle 1/A","${Seeded.StateKey}":"x","revisions":[
         |{"user":"ExampleOracle","${Seeded.StateKey}":"y"}]}]}}""".stripMargin
    )
    Seeded.strip(labelled) shouldBe ujson.read(
      """{"query":{"pages":[{"title":"Oracle 1/A","revisions":[{"user":"ExampleOracle"}]}]}}"""
    )
  }

  "Observed" should "take a row's state from the state key and never count the key itself" in {
    val labelled = ujson.read(
      s"""{"query":{"pages":[{"title":"Oracle 1/A","revisions":[
         |{"user":"ExampleOracle","${Seeded.StateKey}":"${Visible.name}"},
         |{"userhidden":true,"${Seeded.StateKey}":"${Hidden.name}"}]}]}}""".stripMargin
    )
    val observed = revisionFacts(answer(labelled))
    observed.keys(path("query.pages[].revisions[].user")).absentIn shouldBe
      Set(Hidden -> Reader.Anonymous)
    observed.keys.keySet.filter(_.segments.contains(Seeded.StateKey)) shouldBe empty
    observed.own.filter(_.segments.contains(Seeded.StateKey)) shouldBe empty
  }

  "Observed" should "take presentWith from a multi-value answer, not from one that sent no value" in {
    val body = ujson.read(
      """{"query":{"pages":[{"title":"Oracle 1/A","revisions":[{"revid":5,"sha1":"x"}]}]}}"""
    )
    val observed = revisionFacts(
      answer(body, Shape.Example(0), props = Set.empty),
      answer(body, Shape.AllValues, props = Set("ids", "sha1"))
    )
    observed.keys(path("query.pages[].revisions[].sha1")).presentWith shouldBe Set("ids", "sha1")
  }

  it should "leave the API's envelope out of own: its warnings and the limits it echoes" in {
    val enveloped = ujson.read(
      """{"warnings":{"revisions":{"warnings":"x"}},"limits":{"revisions":500},
        |"query":{"pages":[{"title":"Oracle 1/A","touched":"t"}]}}""".stripMargin
    )
    val observed = facts(answer(enveloped, Shape.AllValues))
    observed.own.filter(own =>
      Observed.Envelope.exists(key => own.segments.headOption.contains(key))
    ) shouldBe
      empty
    observed.own should contain(path("query.pages[].touched"))
    observed.keys.keySet should contain(path("limits.revisions"))
  }

  "Observed.absencesIn" should "give the states and reader of the rows of one answer lacking a key" in {
    val absences =
      Observed.absencesIn(
        answer(hiddenUser),
        path("query.pages[].revisions[].user"),
        Some(RevisionRows),
        seeded
      )
    absences shouldBe Set(Hidden -> Reader.Anonymous)
    Observed.absencesIn(
      answer(hiddenUser),
      path("query.pages[].revisions[].revid"),
      Some(RevisionRows),
      seeded
    ) shouldBe empty
  }

  "Observed" should "take every key of a declared map as one path, with its absences" in {
    val namespaces = ujson.read(
      """{"query":{"namespaces":{"0":{"id":0,"name":""},"1":{"id":1,"name":"Talk","canonical":"Talk"}}}}"""
    )
    val observed = Observed(
      "query+siteinfo",
      None,
      Seq(answer(namespaces, Shape.Unit("row"), props = Set(""))),
      seeded,
      Set(path("query.namespaces"))
    )
    observed.keys.keySet should contain(path("query.namespaces{}.canonical"))
    observed.keys.keySet.filter(_.show.startsWith("query.namespaces.")) shouldBe empty
    observed.keys(path("query.namespaces{}.canonical")).absentIn shouldBe
      Set(StateId.Unconditional -> Reader.Anonymous)
    observed.keys(path("query.namespaces{}.id")).absentIn shouldBe empty
    observed.own should contain(path("query.namespaces{}.canonical"))
  }
