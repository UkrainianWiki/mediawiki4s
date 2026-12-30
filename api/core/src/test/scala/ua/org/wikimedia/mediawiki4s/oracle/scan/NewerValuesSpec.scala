package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.nio.file.Files
import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.oracle.{
  Answer,
  ClaimUnit,
  Finding,
  JsonType,
  KeyFacts,
  KeyPath,
  Observation,
  Observed,
  OracleModule,
  OracleRun,
  Reader,
  Refusal,
  Seeded,
  Shape,
  StateId
}
import ua.org.wikimedia.mediawiki4s.query.Gate

class NewerValuesSpec extends AnyFlatSpec with Matchers:

  private val Path = "query+revisions"
  private val Request = ApiRequest("query")
  private val Unrecognized = "badvalue"
  private val Denied = "permissiondenied"
  private val Warned = "unrecognizedvalues"

  private def refusal(reader: Reader, shape: Shape, code: String): Refusal =
    Refusal(Path, reader, shape, Request, code)

  private def answer(shape: Shape, props: Set[String]): Answer =
    Answer(Path, Reader.Anonymous, shape, Request, props, ujson.Obj())

  private def facts(path: String, presentWith: Set[String]): (KeyPath, KeyFacts) =
    val at = KeyPath.parse(path)
    at -> KeyFacts(at, Set(JsonType.Text), presentWith, Set.empty, Set.empty, false, false, true)

  "split" should "take out only the newer values' refusals" in {
    val known = refusal(Reader.Anonymous, Shape.PropValue("a"), Denied)
    val newer = refusal(Reader.Anonymous, Shape.NewerPropValue("b"), Unrecognized)
    val split = NewerValues.split(Observation(Vector.empty, Vector(known, newer)))
    split.rated shouldBe Observation(Vector.empty, Vector(known))
    split.newerAnswers shouldBe empty
    split.newerRefusals shouldBe Vector(newer)
  }

  it should "take out the newer values' answers too, so the rated observation is what it was " +
    "without them" in {
      val unit = answer(Shape.Unit("ids"), Set("ids"))
      val all = answer(Shape.AllValues, Set("ids", "user"))
      val known = answer(Shape.PropValue("ids"), Set("ids"))
      val newer = answer(Shape.NewerPropValue("b"), Set("b"))
      val split = NewerValues.split(Observation(Vector(unit, newer, all, known), Vector.empty))
      split.rated shouldBe Observation(Vector(unit, all, known), Vector.empty)
      split.newerAnswers shouldBe Vector(newer)
      split.newerRefusals shouldBe empty
    }

  "of" should "give each value's refusal codes by reader and the keys it brought" in {
    val observed = Observed(
      Path,
      Map(
        facts("query.pages[].revisions[].roles", Set("roles")),
        facts("query.pages[].revisions[].b", Set("b", "user")),
        facts("query.pages[].revisions[].a", Set("b")),
        facts("query.pages[].revisions[].user", Set("user"))
      ),
      Set.empty
    )
    val refusals = Vector(
      refusal(Reader.Anonymous, Shape.NewerPropValue("b"), Denied),
      refusal(Reader.Anonymous, Shape.NewerPropValue("gone"), Unrecognized),
      refusal(Reader.Sysop, Shape.NewerPropValue("gone"), Unrecognized),
      refusal(Reader.Suppressor, Shape.NewerPropValue("gone"), Denied)
    )
    val answers = Vector(answer(Shape.NewerPropValue("roles"), Set("roles")))
    NewerValues.of(Vector("b", "gone", "roles"), answers, refusals, observed) shouldBe Vector(
      NewerValue(
        "b",
        Map(Reader.Anonymous -> Denied),
        Vector("query.pages[].revisions[].a", "query.pages[].revisions[].b")
      ),
      NewerValue(
        "gone",
        Map(
          Reader.Anonymous -> Unrecognized,
          Reader.Sysop -> Unrecognized,
          Reader.Suppressor -> Denied
        ),
        Vector.empty
      ),
      NewerValue("roles", Map.empty, Vector("query.pages[].revisions[].roles"))
    )
  }

  it should "not record a value that was never asked: neither answered nor refused" in {
    val observed = Observed(Path, Map(facts("query.general.sbom", Set("sbom"))), Set.empty)
    val answers = Vector(answer(Shape.NewerPropValue("asked"), Set("asked")))
    NewerValues.of(Vector("asked", "sbom"), answers, Vector.empty, observed) shouldBe Vector(
      NewerValue("asked", Map.empty, Vector.empty)
    )
  }

  /** A body whose `warnings` hold one message of `code`, as `errorformat=plaintext` writes it. */
  private def warned(code: String): ujson.Value =
    ujson.Obj(
      "warnings" -> ujson.Arr(
        ujson.Obj("code" -> code, "module" -> Path, "text" -> "Not read.")
      ),
      "query" -> ujson.Obj()
    )

  it should "record an answer carrying an unrecognizedvalues warning by its code" in {
    val answers = Vector(
      answer(Shape.NewerPropValue("gone"), Set("gone")).copy(body = warned(Warned)),
      answer(Shape.NewerPropValue("b"), Set("b")).copy(body = warned("deprecation")),
      answer(Shape.NewerPropValue("b"), Set("b")).copy(reader = Reader.Sysop)
    )
    val refusals = Vector(refusal(Reader.Sysop, Shape.NewerPropValue("gone"), Unrecognized))
    NewerValues.of(
      Vector("b", "gone"),
      answers,
      refusals,
      Observed(Path, Map.empty, Set.empty)
    ) shouldBe Vector(
      NewerValue("b", Map.empty, Vector.empty),
      NewerValue(
        "gone",
        Map(Reader.Anonymous -> Warned, Reader.Sysop -> Unrecognized),
        Vector.empty
      )
    )
  }

  private val Users = "query+users"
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

  private def usersRequest(prop: String): ApiRequest =
    ApiRequest("query", "list" -> Multi(Seq("users")), "usprop" -> Multi(Seq(prop)))

  private val edits = ClaimUnit(
    Users,
    "editcount",
    Some(Gate.anyOf("editcount")),
    usersRequest("editcount"),
    body => body("query")("users").arr.toVector.map(_("editcount").num.toLong)
  )

  private val usersModule = OracleModule(
    path = Users,
    rows = Some(KeyPath.parse("query.users[]")),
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

  private def users(row: (String, ujson.Value)*): ujson.Value =
    ujson.Obj(
      "query" -> ujson.Obj(
        "users" -> ujson.Arr(ujson.Obj.from(("name" -> ujson.Str("ExampleOracle")) +: row))
      )
    )

  "rate" should "judge the module as without its newer values, and keep their keys and codes" in {
    val unit = Answer(
      Users,
      Reader.Anonymous,
      Shape.Unit("editcount"),
      edits.request,
      Set("editcount"),
      users("editcount" -> ujson.Num(3))
    )
    val roles = Answer(
      Users,
      Reader.Anonymous,
      Shape.NewerPropValue("roles"),
      usersRequest("roles"),
      Set("roles"),
      users("roles" -> ujson.Arr(ujson.Str("main")))
    )
    // Not an entry of OracleRefusals: rated, it would be a Finding.Refused.
    val gone = Refusal(
      Users,
      Reader.Sysop,
      Shape.NewerPropValue("gone"),
      usersRequest("gone"),
      Unrecognized
    )
    val without = Observation(Vector(unit), Vector.empty)
    val rated = NewerValues.rate(
      usersModule,
      Vector(edits),
      Observation(Vector(unit, roles), Vector(gone)),
      Vector("roles", "gone"),
      seeded,
      Seq.empty,
      Seq.empty
    )
    val plain = OracleRun.judge(usersModule, Vector(edits), without, seeded, Seq.empty, Seq.empty)
    rated.run.verdict shouldBe plain.verdict
    rated.run.verdict.failing.collect { case refused: Finding.Refused => refused } shouldBe empty
    rated.run.observation shouldBe without
    rated.run.observed.keys.keySet should contain(KeyPath.parse("query.users[].roles"))
    plain.observed.keys.keySet should not contain KeyPath.parse("query.users[].roles")
    rated.newer shouldBe Vector(
      // Every key of the answer it was asked alone in, the containers and the row's name too.
      NewerValue(
        "roles",
        Map.empty,
        Vector(
          "query",
          "query.users",
          "query.users[]",
          "query.users[].name",
          "query.users[].roles",
          "query.users[].roles[]"
        )
      ),
      NewerValue("gone", Map(Reader.Sysop -> Unrecognized), Vector.empty)
    )
  }

  it should "leave the verdict as it is when a newer value's request failed" in {
    val unit = Answer(
      Users,
      Reader.Anonymous,
      Shape.Unit("editcount"),
      edits.request,
      Set("editcount"),
      users("editcount" -> ujson.Num(3))
    )
    // What the observer makes of a newer value's internal error and of an unreadable answer.
    val failed = Vector("internal_api_error_DBQueryError", "DecodeError", "IllegalStateException")
      .map(code =>
        Refusal(Users, Reader.Sysop, Shape.NewerPropValue(code), usersRequest(code), code)
      )
    val without = Observation(Vector(unit), Vector.empty)
    val rated = NewerValues.rate(
      usersModule,
      Vector(edits),
      Observation(Vector(unit), failed),
      failed.map(_.code),
      seeded,
      Seq.empty,
      Seq.empty
    )
    val plain = OracleRun.judge(usersModule, Vector(edits), without, seeded, Seq.empty, Seq.empty)
    rated.run.verdict shouldBe plain.verdict
    rated.run.observation shouldBe without
    rated.newer.map(_.refused) shouldBe failed.map(refusal => Map(refusal.reader -> refusal.code))
  }

  "reported" should "keep the rated run and record no newer values when building them throws" in {
    val unit = Answer(
      Users,
      Reader.Anonymous,
      Shape.Unit("editcount"),
      edits.request,
      Set("editcount"),
      users("editcount" -> ujson.Num(3))
    )
    val plain = OracleRun.judge(
      usersModule,
      Vector(edits),
      Observation(Vector(unit), Vector.empty),
      seeded,
      Seq.empty,
      Seq.empty
    )
    val reported = NewerValues.reported(plain)(throw IllegalStateException("malformed answer"))
    reported.run shouldBe plain
    reported.newer shouldBe empty
  }

  "write" should "write sorted modules and values, and the paraminfo flag" in {
    val dir = Files.createTempDirectory("newer-values")
    val file = dir.resolve(NewerValues.FileName)
    try
      NewerValues.write(
        file,
        true,
        Map(
          "query+userinfo" -> Vector(NewerValue("cancreateaccount2", Map.empty, Vector("query.x"))),
          "query+revisions" -> Vector(
            NewerValue("roles", Map.empty, Vector("query.pages[].revisions[].roles")),
            NewerValue(
              "gone",
              Map(Reader.Sysop -> Unrecognized, Reader.Anonymous -> Denied),
              Vector.empty
            )
          )
        )
      )
      Files.readString(file) shouldBe
        """{
          |  "modules": {
          |    "query+revisions": [
          |      {
          |        "keys": [],
          |        "refused": {
          |          "Anonymous": "permissiondenied",
          |          "Sysop": "badvalue"
          |        },
          |        "value": "gone"
          |      },
          |      {
          |        "keys": [
          |          "query.pages[].revisions[].roles"
          |        ],
          |        "refused": {},
          |        "value": "roles"
          |      }
          |    ],
          |    "query+userinfo": [
          |      {
          |        "keys": [
          |          "query.x"
          |        ],
          |        "refused": {},
          |        "value": "cancreateaccount2"
          |      }
          |    ]
          |  },
          |  "paraminfo": true
          |}
          |""".stripMargin
    finally
      Files.deleteIfExists(file)
      Files.delete(dir)
  }
