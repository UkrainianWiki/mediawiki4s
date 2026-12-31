package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}

class FieldReaderSpec extends AnyFlatSpec with Matchers:

  private def read[A](text: String)(using reader: FieldReader[A]): Either[String, A] =
    reader.read(Some(FieldValue.of(text)))

  private def absent[A](using reader: FieldReader[A]): Either[String, A] = reader.read(None)

  /** The one cell of a table, which holds `text`. */
  private def cell(text: String): TableCell =
    val files = NamespaceInfo(Namespace.File, "File", None, NamespaceInfo.Case.FirstLetter)
    val syntax = WikiSyntax.wikimedia(TitleCodec(Vector(files)))
    val page = Wikitext.parse(s"{|\n| $text\n|}", syntax)
    page.tables.head.rows.head.cells.head

  "A whole number" should "be digits with a sign or without" in {
    read[Int]("5") shouldBe Right(5)
    read[Int]("+5") shouldBe Right(5)
    read[Int]("-5") shouldBe Right(-5)
    read[Int]("-0") shouldBe Right(0)
    read[Int]("007") shouldBe Right(7)
    read[Long]("99999999999") shouldBe Right(99999999999L)
  }

  it should "be nothing else" in {
    for text <- Vector("1 200", "12,5", "12.5", "about 5", "٣", "1e9", "+", "- 5", "5.", "0x5") do
      withClue(text) {
        read[Int](text) shouldBe Left("not a whole number")
        read[Long](text) shouldBe Left("not a whole number")
      }
  }

  it should "be told when the type has no room for it" in {
    read[Int]("2147483647") shouldBe Right(Int.MaxValue)
    read[Int]("-2147483648") shouldBe Right(Int.MinValue)
    read[Int]("99999999999") shouldBe Left("too large a number")
    read[Long]("9223372036854775808") shouldBe Left("too large a number")
  }

  "A number" should "keep its digits after the point" in {
    read[BigDecimal]("12.50").map(_.toString) shouldBe Right("12.50")
    read[BigDecimal]("+0.5") shouldBe Right(BigDecimal("0.5"))
    read[BigDecimal]("-12") shouldBe Right(BigDecimal(-12))
    val long = "1." + "3" * 60
    read[BigDecimal](long).map(_.toString) shouldBe Right(long)
  }

  it should "be nothing else" in {
    val others =
      Vector("1 200", "12,5", "about 5", "٣", "1e9", "1e1000000000", ".5", "5.", "1.2.3", "NaN")
    for text <- others do withClue(text)(read[BigDecimal](text) shouldBe Left("not a number"))
  }

  it should "have the mark that the wiki writes" in {
    val comma = FieldReader.decimal(',')
    def readWith(text: String) = comma.read(Some(FieldValue.of(text)))
    readWith("12,50").map(_.toString) shouldBe Right("12.50")
    readWith("-3") shouldBe Right(BigDecimal(-3))
    readWith("1,200").map(_.toString) shouldBe Right("1.200")
    val long = "0," + "3" * 60
    readWith(long).map(_.toString) shouldBe Right(long.replace(',', '.'))
    for text <- Vector("12.5", "1.200,5", "1,2,3", "NaN", "1e400", "5d", "0x1p3", ",5", "") do
      withClue(text)(readWith(text) shouldBe Left("not a number"))
    comma.read(None) shouldBe Left("no value")
    readWith("1" * 1001) shouldBe Left("too long a number")
  }

  it should "not have a mark that is a part of a number without it" in {
    for mark <- Vector('5', '+', '-', ' ', '\n') do
      withClue(mark)(an[IllegalArgumentException] should be thrownBy FieldReader.decimal(mark))
  }

  it should "refuse every blank as the mark, also those that Java has for none" in {
    Vector('\u0000', '\u00a0', '\u2007', '\u202f').foreach: mark =>
      withClue(mark.toInt)(
        an[IllegalArgumentException] should be thrownBy FieldReader.decimal(mark)
      )
  }

  it should "not be of any length" in {
    read[BigDecimal]("1" * 1000).map(_.precision) shouldBe Right(1000)
    read[BigDecimal]("1" * 1001) shouldBe Left("too long a number")
    read[Int]("1" * 1001) shouldBe Left("too long a number")
  }

  it should "have no heed of blanks around it, as a parameter without a name keeps them" in {
    read[Int](" 5\n") shouldBe Right(5)
    read[BigDecimal](" 5.0 ") shouldBe Right(BigDecimal("5.0"))
    // blanks for Java, but not for MediaWiki
    read[Int]("\f5") shouldBe Left("not a whole number")
    read[Int]("5\u0001") shouldBe Left("not a whole number")
    read[Int]("\u00a05") shouldBe Left("not a whole number")
  }

  "What is absent" should "be told, but for an Option" in {
    absent[String] shouldBe Left("no value")
    absent[Int] shouldBe Left("no value")
    absent[Long] shouldBe Left("no value")
    absent[BigDecimal] shouldBe Left("no value")
    absent[TableCell] shouldBe Left("no value")
    absent[Option[String]] shouldBe Right(None)
    absent[Option[TableCell]] shouldBe Right(None)
  }

  "An Option" should "be no way around a wrong value" in {
    read[Option[Int]]("5") shouldBe Right(Some(5))
    read[Option[Int]]("about 5") shouldBe Left("not a whole number")
  }

  "A reader of one's own" should "be made of another" in {
    final case class Year(number: Int)
    given FieldReader[Year] = FieldReader.text.emap: text =>
      text.stripPrefix("in ").toIntOption.map(Year(_)).toRight("not a year")
    read[Year]("in 1900") shouldBe Right(Year(1900))
    read[Year]("long ago") shouldBe Left("not a year")
    absent[Year] shouldBe Left("no value")
    read[Option[Year]]("long ago") shouldBe Left("not a year")
    read[String]("a")(using FieldReader.text.map(_ * 2)) shouldBe Right("aa")
  }

  "A cell" should "be of a table's row only" in {
    read[TableCell]("a") shouldBe Left("not a cell of a table")
    val one = cell("[[A|b]]")
    val value = Some(FieldValue.of(one))
    summon[FieldReader[TableCell]].read(value) shouldBe Right(one)
    FieldReader.text.read(value) shouldBe Right("b")
  }

  it should "be told when it has no words but a picture" in {
    val picture = Some(FieldValue.of(cell("[[File:Example.jpg]]")))
    FieldReader.text.read(picture) shouldBe
      Left("no words in the cell, but a picture or something else")
    summon[FieldReader[Option[String]]].read(picture).isLeft shouldBe true
    summon[FieldReader[Option[Int]]].read(picture).isLeft shouldBe true
    summon[FieldReader[TableCell]].read(picture).isRight shouldBe true
  }

  "A number in a cell" should "have its digits together in the source" in {
    val reader = summon[FieldReader[Int]]
    val decimal = summon[FieldReader[Option[BigDecimal]]]
    val joined = Vector(
      "10<sup>6</sup>",
      "<s>12</s>15",
      "<span style=\"display:none\">0005</span>5",
      "5<ref>a note</ref>6",
      "[[A|5]]6",
      "[[1215|12]]15",
      "[https://example.org/1215 12]15",
      "1''2''",
      "<nowiki>1</nowiki>2",
      "1<poem>2</poem>",
      "5[[File:Example.jpg]]6"
    )
    for text <- joined do
      withClue(text) {
        val value = FieldValue.of(cell(text))
        value.text should fullyMatch regex "[0-9]+"
        reader.read(Some(value)) shouldBe Left("a number with markup in it")
        decimal.read(Some(value)) shouldBe Left("a number with markup in it")
        value.told shouldBe text
      }
  }

  it should "be read without the markup around it" in {
    val whole = Vector(
      "'''12'''",
      "[[A|12]]",
      "12<ref>a note</ref>",
      "<b>12</b>",
      "<small>''12''</small>",
      "[https://example.org 12]",
      "<nowiki>12</nowiki>",
      "1<!-- a note -->2",
      "&#49;2",
      "[[File:Example.jpg]] 12",
      "&nbsp;12<br>"
    )
    for text <- whole do
      withClue(text) {
        val value = Some(FieldValue.of(cell(text)))
        summon[FieldReader[Int]].read(value) shouldBe Right(12)
        summon[FieldReader[BigDecimal]].read(value) shouldBe Right(BigDecimal(12))
      }
  }

  "Names" should "be a field's own where none is told" in {
    val names = FieldNames("id" -> "ID", "photo" -> "фото")
    names.checked(Vector("id", "name", "photo")) shouldBe Vector(Some("ID"), None, Some("фото"))
    FieldNames.of(Map("id" -> "ID")).checked(Vector("id")) shouldBe Vector(Some("ID"))
    FieldNames.Same.checked(Vector("id")) shouldBe Vector(None)
  }

  they should "be refused when used, for a field told twice or one that is not there" in {
    val twice = FieldNames("id" -> "ID", "id" -> "id")
    (the[IllegalArgumentException] thrownBy {
      twice.checked(Vector("id"))
    }).getMessage should include("more than one name is given for the field: id")
    val other = FieldNames("ID" -> "ID", "name" -> "назва")
    (the[IllegalArgumentException] thrownBy {
      other.checked(Vector("id", "name"))
    }).getMessage should include("a name is given for what is no field: ID")
  }

  they should "let two fields read one parameter" in {
    val names = FieldNames("a" -> "x", "b" -> "x")
    names.checked(Vector("a", "b")) shouldBe Vector(Some("x"), Some("x"))
  }

  "Errors" should "have a line each" in {
    val errors = FieldErrors(
      Vector(
        FieldError("назва", None, "no value"),
        FieldError("площа", Some("12,5\nor more"), "not a number"),
        FieldError("note", Some("a" * 200), "too long")
      )
    )
    errors.message shouldBe
      s"назва: no value\nплоща: not a number: 12,5 or more\nnote: too long: ${"a" * 100}…"
  }

  they should "keep to that line whatever the name and the reason are" in {
    FieldError("a\nb", None, "too long,\r\nor too short").message shouldBe
      "a b: too long, or too short"
  }

  they should "not be none" in {
    an[IllegalArgumentException] should be thrownBy FieldErrors(Vector.empty)
  }
