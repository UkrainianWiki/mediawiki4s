package ua.org.wikimedia.mediawiki4s.wikibase.model

import org.scalatest.OptionValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{Calendar, TimePrecision, TimeValue}

class StatementsSpec extends AnyFlatSpec with Matchers with OptionValues:

  private def id(text: String): EntityId = EntityId.parse(text).value

  private def read(claims: String): Either[StatementsError, Map[EntityId, Vector[Statement]]] =
    Statements.read(ujson.read(claims))

  private def snak(property: String, datatype: String, value: String): String =
    s"""{"snaktype":"value","property":"$property",
       |"datavalue":{"type":"$datatype","value":$value}}""".stripMargin

  private def time(
      text: String,
      precision: Int,
      calendar: String = Calendar.Gregorian.model
  ): String =
    s"""{"time":"$text","precision":$precision,"calendarmodel":"$calendar"}"""

  private def claim(property: String, mainsnak: String, rank: String = "normal"): String =
    s"""{"$property":[{"mainsnak":$mainsnak,"rank":"$rank"}]}"""

  private def only(claims: String): Statement =
    read(claims).map(_.values.flatten.toVector) match
      case Right(Vector(statement)) => statement
      case other                    => fail(s"not one statement: ${other.toString}")

  private def valueOf(time: String): StatementValue =
    only(claim("P570", snak("P570", "time", time))).value

  private def timed(text: String, precision: Int): TimeValue = valueOf(time(text, precision)) match
    case StatementValue.Time(value) => value
    case other                      => fail(s"not a time: ${other.toString}")

  "Statements.read" should "read an item value" in {
    val claims = claim("P106", snak("P106", "wikibase-entityid", """{"id":"Q101"}"""))
    read(claims) shouldBe Right(
      Map(
        id("P106") -> Vector(
          Statement(id("P106"), StatementValue.Item(id("Q101")), Rank.Normal, Map.empty)
        )
      )
    )
  }

  it should "read a time with its precision" in {
    timed("+1956-11-25T00:00:00Z", TimePrecision.Day) shouldBe
      TimeValue(1956, 11, 25, TimePrecision.Day, Calendar.Gregorian)
  }

  it should "know no year of a decade" in {
    timed("+1950-00-00T00:00:00Z", TimePrecision.Decade).yearKnown shouldBe false
    timed("+1950-00-00T00:00:00Z", TimePrecision.Year).yearKnown shouldBe true
  }

  it should "read a BCE year" in {
    timed("-0044-03-15T00:00:00Z", TimePrecision.Day).year shouldBe -44
  }

  it should "call a time it cannot read Other" in {
    val date = "+1956-11-25T00:00:00Z"
    for value <- Vector(
        time("soon", TimePrecision.Day),
        time(date, TimePrecision.Day, "http://www.wikidata.org/entity/Q12138"),
        time(date, TimePrecision.Day + 1)
      )
    do withClue(s"$value: ")(valueOf(value) shouldBe StatementValue.Other("time"))
  }

  it should "read a string value as text" in {
    val claims = claim("P214", snak("P214", "string", "\"101\""))
    only(claims).value shouldBe StatementValue.Text("101")
  }

  it should "name the type of a value it has no case for" in {
    val quantity = claim("P1104", snak("P1104", "quantity", """{"amount":"+1","unit":"1"}"""))
    only(quantity).value shouldBe StatementValue.Other("quantity")
    val lexeme = claim("P5137", snak("P5137", "wikibase-entityid", """{"id":"L101"}"""))
    only(lexeme).value shouldBe StatementValue.Other("wikibase-entityid")
  }

  it should "read novalue and somevalue" in {
    val none = claim("P570", """{"snaktype":"novalue","property":"P570"}""")
    val some = claim("P570", """{"snaktype":"somevalue","property":"P570"}""")
    only(none).value shouldBe StatementValue.NoValue
    only(some).value shouldBe StatementValue.SomeValue
  }

  it should "read qualifiers" in {
    val mainsnak = snak("P793", "wikibase-entityid", """{"id":"Q102"}""")
    val when = snak("P585", "time", time("+1937-00-00T00:00:00Z", TimePrecision.Year))
    val claims =
      s"""{"P793":[{"mainsnak":$mainsnak,"rank":"preferred","qualifiers":{"P585":[$when]}}]}"""
    val statement = only(claims)
    statement.rank shouldBe Rank.Preferred
    statement.qualifiers shouldBe Map(
      id("P585") -> Vector(
        StatementValue.Time(TimeValue(1937, 0, 0, TimePrecision.Year, Calendar.Gregorian))
      )
    )
  }

  it should "read no claims from an empty object or array" in {
    read("{}") shouldBe Right(Map.empty)
    read("[]") shouldBe Right(Map.empty)
  }

  it should "refuse a statement without a mainsnak" in {
    read("""{"P570":[{"rank":"normal"}]}""") shouldBe
      Left(StatementsError("P570", "no mainsnak"))
  }

  it should "refuse what is not statements" in {
    val value = snak("P570", "time", """{"precision":11}""")
    read(claim("P570", value)) shouldBe
      Left(StatementsError("P570", "a snak that cannot be read"))
    read(claim("P570", """{"snaktype":"other"}""")) shouldBe
      Left(StatementsError("P570", "a snak that cannot be read"))
    read(claim("P570", """{"snaktype":"novalue"}""", "best")) shouldBe
      Left(StatementsError("P570", "no known rank"))
    read("""{"name":[]}""") shouldBe Left(StatementsError("name", "not a property id"))
    read("""{"P570":{}}""") shouldBe Left(StatementsError("P570", "not an array"))
    read("1") shouldBe Left(StatementsError("", "claims are not an object"))
  }

  it should "name the claim's property when its qualifiers cannot be read" in {
    val mainsnak = snak("P793", "wikibase-entityid", """{"id":"Q102"}""")
    def claimWith(qualifiers: String): String =
      s"""{"P793":[{"mainsnak":$mainsnak,"rank":"normal","qualifiers":$qualifiers}]}"""
    read(claimWith("1")) shouldBe
      Left(StatementsError("P793", "qualifiers are not an object"))
    read(claimWith("""{"P585":[{"snaktype":"other"}]}""")) shouldBe
      Left(StatementsError("P793", "qualifier P585: a snak that cannot be read"))
    only(claimWith("[]")).qualifiers shouldBe empty
  }

  "Statements.best" should "keep the preferred statements" in {
    def of(rank: Rank): Statement =
      Statement(id("P570"), StatementValue.SomeValue, rank, Map.empty)
    val preferred = of(Rank.Preferred)
    val normal = of(Rank.Normal)
    val deprecated = of(Rank.Deprecated)
    Statements.best(Vector(normal, preferred, deprecated)) shouldBe Vector(preferred)
    Statements.best(Vector(normal, deprecated)) shouldBe Vector(normal)
    Statements.best(Vector(deprecated)) shouldBe empty
  }
