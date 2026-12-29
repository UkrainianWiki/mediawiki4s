package ua.org.wikimedia.mediawiki4s.id

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import scala.compiletime.testing.typeCheckErrors

/** The cases are Wikibase's answers (REL1_47) to `mw.wikibase.isValidEntityId`, but for lexemes. */
class EntityIdSpec extends AnyFlatSpec with Matchers:

  "EntityId" should "read the ids of items and properties" in {
    val read =
      Vector("Q42", "q42", "P31", "p31", "Q2147483647").flatMap(EntityId.parse).map(_.value)
    read shouldBe Vector("Q42", "Q42", "P31", "P31", "Q2147483647")
    EntityId.parse("P31").map(_.isProperty) shouldBe Some(true)
    EntityId.parse("Q31").map(_.isProperty) shouldBe Some(false)
  }

  it should "refuse what Wikibase refuses" in {
    val none =
      Vector("", "Q", "42", "Q0", "P0", "Q042", " Q42 ", "Q42 ", "\tQ42", "Q42\n", "Q4 2") ++
        Vector("Q2147483648", "P2147483648", "Q21474836470", "Q-1", "Q4a", "L7", "M5", "E1") ++
        Vector("Item:Q42", "Property:P31", ":Q42", "foo:Q42", "\uff3142", "Q\uff142")
    none.filter(EntityId.parse(_).isDefined) shouldBe empty
  }

  it should "not be taken for a text" in {
    typeCheckErrors("val id: EntityId = \"Q42\"") should not be empty
    typeCheckErrors("EntityId.parse(\"Q42\").exists(_ == \"Q42\")") should not be empty
  }
