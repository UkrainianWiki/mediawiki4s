package ua.org.wikimedia.mediawiki4s.oracle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.modules.Revisions
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Gate

class LookupsSpec extends AnyFlatSpec with Matchers:

  private def path(text: String) = KeyPath.parse(text)

  private val body = ujson.read(
    """{"query":{"pages":[{"title":"A","revisions":[{"revid":5,"slots":{"main":{"size":3}}},
      |{"revid":6}]}]}}""".stripMargin
  )

  /** Every revision of every page through `fields`, as the query engine reads a prop module. */
  private def revisions(fields: Fields[?, ?]): ujson.Value => Any = answer =>
    answer("query")("pages").arr.toVector.flatMap(page =>
      fields.decodeArray(page, "revisions").map(_.toString)
    )

  "Lookups.of" should "record the keys a field looks up, found or not, with their paths" in {
    val misspelt = Fields.optional[Long]("revid", Gate.Always, "revidd")
    Lookups.of(revisions(misspelt), body) shouldBe Set(
      path("query"),
      path("query.pages"),
      path("query.pages[].revisions"),
      path("query.pages[].revisions[].revidd")
    )
  }

  it should "record each key a computed field reads, nested ones included" in {
    val size = Fields.computed("slotsize", Gate.Always)(revision =>
      revision.value.get("slots").flatMap(_.obj.get("main")).flatMap(_.obj.get("size"))
    )
    Lookups.of(revisions(size), body) should contain allOf (
      path("query.pages[].revisions[].slots"),
      path("query.pages[].revisions[].slots.main"),
      path("query.pages[].revisions[].slots.main.size")
    )
  }

  it should "record no key under an object a model reader walks" in {
    // Revisions.content reads the slots through upickle, which walks the object.
    val looked = Lookups.of(revisions(Revisions.content), body)
    looked should contain(path("query.pages[].revisions[].slots"))
    looked.filter(path("query.pages[].revisions[].slots.main").isPrefixOf) shouldBe empty
  }

  it should "record nothing of a decoder that fails" in {
    val required = Fields.required[Long]("revid", Gate.Always, "absent")
    Lookups.of(revisions(required), body) shouldBe empty
  }
