package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.item.{Calendar, TimePrecision, TimeValue}

import ItemLinks.{DateCounts, LeftOut}
import MadeClaims.*
import MadeItems.item

class LineLinksSpec extends AnyFlatSpec with Matchers:

  private type Link = (Int, Int, Boolean)

  /** The property, the date, whether it is one of the best, and whether it is uncertain. */
  private type Dated = (Int, TimeValue, Boolean, Boolean)

  private final class Seen extends LineFound:
    val links = Vector.newBuilder[Link]
    val dates = Vector.newBuilder[Dated]
    val leftOut = Vector.newBuilder[(Int, DateCounts)]
    def link(property: Int, value: Int, isBest: Boolean): Unit =
      links += ((property, value, isBest))
    def date(property: Int, value: TimeValue, isBest: Boolean, isUncertain: Boolean): Unit =
      dates += ((property, value, isBest, isUncertain))
    def datesLeftOut(property: Int, counts: DateCounts): Unit = leftOut += property -> counts

  private def line(text: String): ItemLine =
    val bytes = s"$text,\nafter".getBytes(UTF_8)
    ItemLine.of(bytes, 0, bytes.length - "\nafter".length).get

  private def read(text: String): (Vector[Link], LeftOut) =
    val seen = Seen()
    val left = LineLinks.of(line(text), seen)
    (seen.links.result(), left)

  /** The dates of an item with these statements, and what of them was left out. */
  private def datesOf(claims: (Int, Seq[String])*): (Vector[Dated], Map[Int, DateCounts]) =
    datesIn(withClaims(1, claims))

  private def datesIn(text: String): (Vector[Dated], Map[Int, DateCounts]) =
    val seen = Seen()
    LineLinks.of(line(text), seen): Unit
    val left = seen.leftOut.result()
    left.map(_(0)).distinct.size shouldBe left.size
    (seen.dates.result(), left.toMap)

  private def year(number: Long, month: Int = 0, day: Int = 0): TimeValue =
    TimeValue(number, month, day, TimePrecision.Year, Calendar.Gregorian)

  private def linksOf(claims: (Int, Seq[String])*): Vector[Link] =
    read(withClaims(1, claims))(0)

  "The links of an item" should "be its values that are items, by property" in {
    linksOf(31 -> Seq(link(5)), 279 -> Seq(link(7), link(6)), 18 -> Seq(statement(text("x"))))
      .shouldBe(Vector((31, 5, true), (279, 7, true), (279, 6, true)))
    linksOf() shouldBe Vector.empty
    read(withClaims(1, Vector.empty).replace(""""claims":{}""", """"claims":[]"""))(0) shouldBe
      Vector.empty
  }

  they should "be the best where they are preferred, or where none is" in {
    val one = Seq(link(5), link(6, "preferred"), link(7), link(8, "preferred"))
    linksOf(31 -> one, 279 -> Seq(link(5))).toSet shouldBe
      Set((31, 6, true), (31, 8, true), (31, 5, false), (31, 7, false), (279, 5, true))
  }

  they should "be there once, as the best of their ranks" in {
    linksOf(31 -> Seq(link(5), link(5))) shouldBe Vector((31, 5, true))
    linksOf(31 -> Seq(link(5), link(5, "preferred"), link(6), link(6))).toSet shouldBe
      Set((31, 5, true), (31, 6, false))
  }

  they should "have no best one beside a preferred value that is unknown or none" in {
    for kind <- Vector("somevalue", "novalue") do
      linksOf(31 -> Seq(link(5), statement(without(kind), "preferred"))) shouldBe
        Vector((31, 5, false))
    linksOf(31 -> Seq(link(5), statement(text("x"), "preferred"))) shouldBe Vector((31, 5, false))
  }

  "What is no link" should "be counted by its reason" in {
    val claims = Vector(
      31 -> Seq(link(5, "deprecated"), link(6)),
      279 -> Seq(statement(without("somevalue")), statement(without("novalue"))),
      361 -> Seq(
        statement(without("somevalue"), "deprecated"),
        statement(entity(""""entity-type":"property","numeric-id":5,"id":"P5"""")),
        statement(entity(""""entity-type":"lexeme","id":"L5"""")),
        statement(entity(""""entity-type":"sense","id":"L5-S1"""")),
        statement(entity(""""entity-type":"entity-schema","id":"E5""""))
      ),
      18 -> Seq(statement(text("x")), statement(text("y"), "deprecated"))
    )
    val (links, left) = read(withClaims(1, claims))
    links shouldBe Vector((31, 6, true))
    left shouldBe LeftOut(deprecated = 2, unknown = 1, noValue = 1, otherEntities = 4)
  }

  "A value" should "be read by its id or by its number, whichever it has" in {
    val values = Vector(
      """"entity-type":"item","id":"Q5"""",
      """"entity-type":"item","numeric-id":5""",
      """"id":"Q5"""",
      """"numeric-id":5,"entity-type":"item"""",
      """"id":"Q5","other":{"a":[1,"}"]},"entity-type":"item""""
    )
    for value <- values do
      withClue(s"$value: ")(
        linksOf(31 -> Seq(statement(entity(value)))) shouldBe Vector((31, 5, true))
      )
    linksOf(31 -> Seq(link(Int.MaxValue))) shouldBe Vector((31, Int.MaxValue, true))
  }

  it should "be passed over when it is of a kind that is not known, whatever is in it" in {
    val values = Vector(
      """{"id":7,"numeric-id":"x","entity-type":[]}""",
      """{"id":"Q5","numeric-id":5,"entity-type":"item"}""",
      """["Q5"]"""
    )
    for value <- values do
      val snak = s"""{"snaktype":"value","datavalue":{"value":$value,"type":"new"}}"""
      withClue(s"$value: ")(
        linksOf(31 -> Seq(statement(snak), link(6))) shouldBe Vector((31, 6, true))
      )
    // The type may come first
    linksOf(
      31 -> Seq(
        statement(
          """{"snaktype":"value","datavalue":{"type":"wikibase-entityid",""" +
            """"value":{"id":"Q5"}}}"""
        )
      )
    ) shouldBe Vector((31, 5, true))
  }

  "A rank" should "not be one in a text, a qualifier or a reference" in {
    val preferred = """"rank":"preferred""""
    val qualifiers =
      s""","qualifiers":{"P1":[{$preferred,"snaktype":"value"}]},"qualifiers-order":["P1"]"""
    val references = s""","references":[{"hash":"a","snaks":{"P2":[{$preferred}]}}]"""
    val rank = Seq(link(5, "deprecated", qualifiers + references), link(6, more = qualifiers))
    linksOf(31 -> rank, 1 -> Seq(statement(text(s"\\$preferred}],{\"")), link(7))) shouldBe
      Vector((31, 6, true), (1, 7, true))
  }

  it should "be read before the value too" in {
    val turned = s"""{"rank":"deprecated","mainsnak":${without("somevalue")}}"""
    val other = """{"rank":"preferred","mainsnak":{"datavalue":{"value":{"id":"Q9"},""" +
      """"type":"wikibase-entityid"},"datatype":"wikibase-item","snaktype":"value"}}"""
    val (links, left) = read(withClaims(1, Vector(31 -> Seq(link(5), other, turned))))
    links.toSet shouldBe Set((31, 5, false), (31, 9, true))
    left shouldBe LeftOut(deprecated = 1)
  }

  "Texts that look like claims" should "mislead nobody" in {
    val text = """"claims":{"P31":[]},"sitelinks":{"xwiki":{}}"""
    val made = withClaims(1, Vector(31 -> Seq(link(5))), Vector("ukwiki"))
      .replace("Зразок 1", ujson.write(text).drop(1).dropRight(1))
    read(made)(0) shouldBe Vector((31, 5, true))
    sitesOf(made) shouldBe Vector("ukwiki")
  }

  /** Reads the whole JSON as a tree, and says what [[LineLinks]] should. */
  private def byTree(text: String): Set[Link] =
    val found =
      for
        (name, statements) <- ujson.read(text)("claims").obj.toVector
        ranks = statements.arr.map(_("rank").str)
        best = if ranks.contains("preferred") then "preferred" else "normal"
        one <- statements.arr
        if one("rank").str != "deprecated" && one("mainsnak")("snaktype").str == "value"
        value = one("mainsnak")("datavalue")
        if value("type").str == "wikibase-entityid" && value("value")("id").str.startsWith("Q")
      yield (name.drop(1).toInt, value("value")("id").str.drop(1).toInt, one("rank").str == best)
    found.toSet.filterNot((property, value, isBest) =>
      !isBest && found.contains((property, value, true))
    )

  "The links of 1,000 items" should "be those of a reader of the whole JSON" in {
    val random = Random(1)
    def one(): String =
      val rank = Vector("normal", "normal", "normal", "preferred", "deprecated")(random.nextInt(5))
      val more = if random.nextBoolean() then s""","references":[${link(3)}]""" else ""
      random.nextInt(8) match
        case 0 => statement(without("somevalue"), rank, more)
        case 1 => statement(text("""\"{[ "rank":"preferred" ]}\\"""), rank, more)
        case 2 => statement(entity(""""entity-type":"lexeme","id":"L5""""), rank, more)
        case _ => link(1 + random.nextInt(6), rank, more)
    for number <- 1 to 1000 do
      val claims = (1 to random.nextInt(5)).map(at => at -> Seq.fill(1 + random.nextInt(5))(one()))
      val made = withClaims(number, claims)
      val (links, _) = read(made)
      withClue(s"$made: "):
        links.toSet shouldBe byTree(made)
        links.distinct shouldBe links
  }

  private val In1956 = time("+1956-00-00T00:00:00Z", TimePrecision.Year)
  private val In1955 = time("+1955-00-00T00:00:00Z", TimePrecision.Year)

  "The dates of an item" should "be the best where they are preferred, or where none is" in {
    datesOf(570 -> Seq(statement(In1955), statement(In1956, "preferred")))(0).toSet shouldBe
      Set((570, year(1956), true, false), (570, year(1955), false, false))
    datesOf(570 -> Seq(statement(In1955, "preferred"), statement(In1956, "preferred")))(0) shouldBe
      Vector((570, year(1955), true, false), (570, year(1956), true, false))
    datesOf(569 -> Seq(statement(In1955)), 570 -> Seq(statement(In1956)))(0) shouldBe
      Vector((569, year(1955), true, false), (570, year(1956), true, false))
  }

  they should "be there once" in {
    datesOf(570 -> Seq(statement(In1956), statement(In1956)))(0) shouldBe
      Vector((570, year(1956), true, false))
    datesOf(570 -> Seq(statement(In1956), statement(In1956, "preferred")))(0) shouldBe
      Vector((570, year(1956), true, false))
    val first = time("+1956-01-01T00:00:00Z", TimePrecision.Year)
    datesOf(570 -> Seq(statement(first), statement(In1956)))(0) shouldBe
      Vector((570, year(1956, 1, 1), true, false))
    val day = Calendar.values.toVector.map(time("+1956-11-25T00:00:00Z", TimePrecision.Day, _))
    datesOf(570 -> day.map(statement(_)))(0).map(_(1).calendar) shouldBe
      Vector(Calendar.Gregorian, Calendar.Julian)
  }

  they should "have no best one beside a preferred unknown value" in {
    val unknown = statement(without("somevalue", "time"), "preferred")
    datesOf(570 -> Seq(statement(In1956), unknown)) shouldBe
      (Vector((570, year(1956), false, false)), Map(570 -> DateCounts(unknown = 1)))
  }

  they should "say whether a P1480 makes them uncertain" in {
    def isUncertain(statements: String*): Vector[Boolean] =
      datesOf(570 -> statements)(0).map(_(3))
    val inReference = s""","references":[{"snaks":{"P1480":[${text("x")}]}}]"""
    val inText = s""","qualifiers":{"P1":[${text(""""P1480":[]""")}]}"""
    isUncertain(statement(In1956, more = Uncertain)) shouldBe Vector(true)
    isUncertain(statement(In1956, more = inReference)) shouldBe Vector(false)
    isUncertain(statement(In1956, more = inText)) shouldBe Vector(false)
    isUncertain(statement(In1956, more = ""","qualifiers":[]""")) shouldBe Vector(false)
    isUncertain(statement(In1956, more = Uncertain), statement(In1955)) shouldBe
      Vector(true, false)
    // Of one date it is enough that one statement says it
    isUncertain(statement(In1956), statement(In1956, more = Uncertain)) shouldBe Vector(true)
    // The qualifiers may come first
    isUncertain(s"""{${Uncertain.drop(1)},"rank":"normal","mainsnak":$In1956}""") shouldBe
      Vector(true)
  }

  "What is no date" should "be counted by property" in {
    val lacking = """{"snaktype":"value","property":"P1","datatype":"time"}"""
    val otherCalendar = In1956.replace("Q1985727", "Q12138")
    val claims = Vector(
      statement(In1956, "deprecated"),
      statement(without("somevalue", "time")),
      statement(without("novalue", "time")),
      statement(otherCalendar),
      statement(time("+1956-00-00T00:00:00Z", 12)),
      statement(time("soon", TimePrecision.Year)),
      statement(lacking),
      statement(timeOf(""""soon"""")),
      statement(timeOf("""{"time":1956,"precision":"9"}""")),
      statement(text("x").replace(""""datatype":"string"""", """"datatype":"time""""))
    )
    val (dates, left) = datesOf(570 -> claims)
    dates shouldBe Vector.empty
    left shouldBe Map(
      570 -> DateCounts(
        deprecated = 1,
        unknown = 1,
        noValue = 1,
        otherCalendar = 1,
        unreadable = 6
      )
    )
    read(withClaims(1, Vector(570 -> claims))) shouldBe (Vector.empty, LeftOut())
  }

  it should "be counted whatever whole JSON stands in its place" in {
    val value = """{"time":"+1956-00-00T00:00:00Z","precision":9}"""
    val data = Vector(
      "null",
      "[]",
      "[1]",
      """"x"""",
      "7",
      "{}",
      s"""{"value":$value}""",
      s"""{"value":$value,"type":7}""",
      """{"value":null,"type":"time"}""",
      """{"type":"time"}"""
    )
    for one <- data do
      val snak = s"""{"snaktype":"value","datavalue":$one,"datatype":"time"}"""
      withClue(s"$one: "):
        datesOf(570 -> Seq(statement(snak), statement(In1956))) shouldBe
          (Vector((570, year(1956), true, false)), Map(570 -> DateCounts(unreadable = 1)))
      // A link without its data or its type is damage
      if !one.contains(""""type":"time"""") then
        val link = snak.replace(""""datatype":"time"""", """"datatype":"wikibase-item"""")
        a[DamagedLine] should be thrownBy read(withClaims(1, Vector(31 -> Seq(statement(link)))))
    for one <- Vector("null", "[]", "7") do
      withClue(s"qualifiers $one: "):
        datesOf(570 -> Seq(statement(In1956, more = s""","qualifiers":$one""")))(0) shouldBe
          Vector((570, year(1956), true, false))
  }

  "Fields of a date that Wikibase does not use" should "be counted, and the date kept" in {
    val used = In1956
      .replace(""""before":0""", """"before":1""")
      .replace(""""after":0""", """"after":2""")
      .replace(""""timezone":0""", """"timezone":-60""")
    datesOf(570 -> Seq(statement(used)), 569 -> Seq(statement(In1955))) shouldBe (
      Vector((570, year(1956), true, false), (569, year(1955), true, false)),
      Map(570 -> DateCounts(before = 1, after = 1, timezone = 1))
    )
  }

  "A calendar" should "be known with its slashes escaped or not" in {
    for calendar <- Calendar.values do
      val escaped = time("+1956-00-00T00:00:00Z", TimePrecision.Year, calendar)
      escaped should include("\\/")
      for snak <- Vector(escaped, escaped.replace("\\/", "/")) do
        datesOf(570 -> Seq(statement(snak)))(0).map(_(1).calendar) shouldBe Vector(calendar)
  }

  "A datatype of time" should "mislead nobody inside a text or a reference" in {
    val inReference = s""","references":[{"snaks":{"P2":[$In1956]}}]"""
    val made = withClaims(1, Vector(31 -> Seq(link(5, more = inReference))))
      .replace("Зразок 1", """\"datatype\":\"time\"""")
    datesIn(made) shouldBe (Vector.empty, Map.empty)
    read(made)(0) shouldBe Vector((31, 5, true))
  }

  /** The dates that a reader of the whole JSON finds, as [[LineLinks]] should. */
  private def datesByTree(text: String): Set[Dated] =
    val found =
      for
        (name, all) <- ujson.read(text)("claims").obj.toVector
        kept = all.arr.toVector.filter(_("rank").str != "deprecated")
        isAnyPreferred = kept.exists(_("rank").str == "preferred")
        dated =
          for
            one <- kept
            snak = one("mainsnak")
            if snak("datatype").str == "time" && snak("snaktype").str == "value"
            value = snak("datavalue")("value")
            date <- TimeValue.parse(
              value("time").str,
              value("precision").num.toInt,
              value("calendarmodel").str
            )
          yield (
            date,
            !isAnyPreferred || one("rank").str == "preferred",
            one.obj.get("qualifiers").exists(_.obj.contains("P1480"))
          )
        (first, _, _) <- dated.filter((date, _, _) =>
          dated.find(_(0).sameDate(date)).exists(_(0) eq date)
        )
        same = dated.filter(_(0).sameDate(first))
      yield (name.drop(1).toInt, first, same.exists(_(1)), same.exists(_(2)))
    found.toSet

  "The dates of 1,000 items" should "be those of a reader of the whole JSON" in {
    val random = Random(3)
    def one(): String =
      val rank = Vector("normal", "normal", "normal", "preferred", "deprecated")(random.nextInt(5))
      val year = f"${random.nextInt(4) - 2}%+05d"
      val precision = TimePrecision.Century + random.nextInt(5)
      val calendar = Calendar.fromOrdinal(random.nextInt(2))
      val more = if random.nextInt(4) == 0 then Uncertain else ""
      random.nextInt(8) match
        case 0 => statement(without("somevalue", "time"), rank, more)
        case 1 => link(3, rank, more)
        case _ =>
          val day = f"$year-${1 + random.nextInt(2)}%02d-${1 + random.nextInt(2)}%02dT00:00:00Z"
          statement(time(day, precision, calendar), rank, more)
    for number <- 1 to 1000 do
      val claims = (1 to random.nextInt(5)).map(at => at -> Seq.fill(1 + random.nextInt(8))(one()))
      val made = withClaims(number, claims)
      val (dates, _) = datesIn(made)
      withClue(s"$made: "):
        dates.toSet shouldBe datesByTree(made)
        dates.distinct shouldBe dates
        read(made)(0).toSet shouldBe byTree(made)
  }

  "A date that is no JSON" should "be damaged, and no value of it be told" in {
    val whole = withClaims(1, Vector(570 -> Seq(statement(In1956, more = Uncertain))))
    val from = whole.indexOf(""""claims":""") + 9
    val until = whole.indexOf(""","sitelinks":""")
    for cut <- from + 2 until until by 7 do
      withClue(s"cut at $cut: "):
        the[DamagedLine].thrownBy(datesIn(whole.take(cut) + "}")).what shouldBe ItemDump.NoJson
  }

  "A line that is no JSON" should "be damaged, and no value of it be told" in {
    val whole = withClaims(1, Vector(31 -> Seq(link(5), link(6))), Vector("ukwiki"))
    val from = whole.indexOf(""""claims":""") + 9
    val until = whole.indexOf(""","sitelinks":""")
    val broken = Vector(
      whole.patch(from + 1, "x", 0),
      whole.replace("[{", "{["),
      whole.replace("P31", "Q31"),
      whole.replace("P31", "P0"),
      whole.replace("\"Q5\"", "\"Q0\""),
      whole.replace("\"Q5\"", "\"Q99999999999\""),
      whole.replace(""""rank":"normal"""", """"rank":7"""),
      whole.replace(""""rank":"normal"""", """"rank":"other""""),
      whole.replace(""""snaktype":"value",""", ""),
      whole.replace(""""id":"Q5"}""", """"id":"Q5""""),
      whole.replace("}]", "},]")
    ) ++ (from + 2 until until by 7).map(cut => whole.take(cut) + "}")
    for made <- broken do
      withClue(s"$made: "):
        the[DamagedLine].thrownBy(read(made)).what shouldBe ItemDump.NoJson
  }

  "A value without its data or its type" should "be damage, and no link that is missed unnoticed" in {
    val whole = withClaims(1, Vector(31 -> Seq(link(5))))
    val data =
      """"datavalue":{"value":{"entity-type":"item","numeric-id":5,"id":"Q5"},"type":"wikibase-entityid"},"""
    for lacking <- Vector(data -> "", ""","type":"wikibase-entityid"""" -> "") do
      val made = whole.replace(lacking(0), lacking(1))
      made should not be whole
      withClue(s"$made: "):
        the[DamagedLine].thrownBy(read(made)).what shouldBe ItemDump.NoJson
  }

  private def sitesOf(text: String): Vector[String] =
    val found = Vector.newBuilder[String]
    LineLinks.sites(line(text))(found += _)
    found.result()

  "An item without statements or pages" should "say so, else it is damaged" in {
    val whole = withClaims(1, Vector.empty)
    read(whole)(0) shouldBe Vector.empty
    a[DamagedLine] should be thrownBy read(whole.replace(""""claims":{},""", ""))
    a[DamagedLine] should be thrownBy sitesOf(whole.replace(""","sitelinks":{}""", ""))
  }

  "The wikis of an item" should "be those on which it has a page" in {
    sitesOf(withClaims(1, Vector.empty, Vector("ukwiki", "enwikiquote"))).toSet shouldBe
      Set("ukwiki", "enwikiquote")
    sitesOf(item("Q1")) shouldBe Vector.empty
    sitesOf(item("Q1").replace(""""sitelinks":{}""", """"sitelinks":[]""")) shouldBe Vector.empty
    a[DamagedLine] should be thrownBy
      sitesOf(withClaims(1, Vector.empty, Vector("ukwiki")).replace("[]}}}", "[]}"))
  }
