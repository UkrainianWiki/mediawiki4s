package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.nio.file.Files

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.oracle.{
  Answer,
  JsonType,
  KeyFacts,
  KeyPath,
  Observation,
  Observed,
  Reader,
  Refusal,
  Shape
}

class NewerValuesSpec extends AnyFlatSpec with Matchers:

  private val Path = "query+revisions"
  private val Request = ApiRequest("query")
  private val Unrecognized = "badvalue"
  private val Denied = "permissiondenied"

  private def refusal(reader: Reader, shape: Shape, code: String): Refusal =
    Refusal(Path, reader, shape, Request, code)

  private def answer(shape: Shape, props: Set[String]): Answer =
    Answer(Path, Reader.Anonymous, shape, Request, props, ujson.Obj())

  private def facts(path: String, presentWith: Set[String]): (KeyPath, KeyFacts) =
    val at = KeyPath.parse(path)
    at -> KeyFacts(at, Set(JsonType.Text), presentWith, Set.empty, false, false, true)

  "split" should "take out only the newer values' refusals" in {
    val known = refusal(Reader.Anonymous, Shape.PropValue("a"), Denied)
    val newer = refusal(Reader.Anonymous, Shape.NewerPropValue("b"), Unrecognized)
    val split = NewerValues.split(Observation(Vector.empty, Vector(known, newer)))
    split.rated shouldBe Observation(Vector.empty, Vector(known))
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
    NewerValues.of(Vector("b", "gone", "roles"), refusals, observed) shouldBe Vector(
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
