package ua.org.wikimedia.caller

import scala.compiletime.testing.typeCheckErrors

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.{
  FieldError,
  FieldErrors,
  FieldNames,
  FieldReader,
  TemplateCall,
  WikiSyntax,
  Wikitext
}

/** What code outside the library reads from the parameters of a template. */
class ReadFieldsSpec extends AnyFlatSpec with Matchers:

  import ReadFieldsSpec.*

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  private def call(text: String): TemplateCall = Wikitext.parse(text, syntax).templates.head

  private val names = FieldNames("id" -> "ID", "name" -> "назва", "photo" -> "фото")

  private def errors(all: FieldError*) = Left(FieldErrors(all.toVector))

  "A named tuple" should "be read where it is needed" in {
    val row = call("{{Row|назва = Old [[mill]] <!-- a note --> |площа=12.50|фото=}}")
    val read =
      for site <- row.as[(назва: String, площа: Option[BigDecimal], фото: Option[String])]
      yield (site.назва, site.площа, site.фото)
    read shouldBe Right(("Old [[mill]]", Some(BigDecimal("12.50")), None))
  }

  it should "take other names, names with blanks and a parameter's number" in {
    val row = call("{{Row|first|Took office=1 May|назва=Mill}}")
    row.as[(`1`: String, `Took office`: String)].map(_.`Took office`) shouldBe Right("1 May")
    row.as[(name: String)](FieldNames("name" -> "назва")).map(_.name) shouldBe Right("Mill")
    row.as[(first: String)](FieldNames("first" -> "1")).map(_.first) shouldBe Right("first")
  }

  it should "not have a field that is not told" in {
    val row = call("{{Row|name=Mill}}")
    row.as[(name: String)].map(_.name) shouldBe Right("Mill")
    assertDoesNotCompile("row.as[(name: String)].map(_.nmae)")
    typeCheckErrors("row.as[(name: String)].map(_.nmae)").map(_.message) shouldBe
      List("value nmae is not a member of (name : String)")
  }

  "A class" should "be read by the wiki's names" in {
    val row = call("{{Row|ID=101|назва=Mill|фото=Example.jpg}}")
    row.to[Site](names) shouldBe Right(Site(101, "Mill", Some("Example.jpg")))
    call("{{Row|id=101|name=Mill}}").to[Site] shouldBe Right(Site(101, "Mill", None))
  }

  it should "tell all that cannot be read, by the wiki's names and in the order of the fields" in {
    call("{{Row|назва= |ID=about 5}}").to[Site](names) shouldBe errors(
      FieldError("ID", Some("about 5"), "not a whole number"),
      FieldError("назва", None, "no value")
    )
  }

  it should "need a reader for the type of each field" in {
    val row = call("{{Row|id=101}}")
    assertDoesNotCompile("row.to[Unread]")
    typeCheckErrors("row.to[Unread]").map(_.message) shouldBe
      List("There is no FieldReader for Thread, the type of a field.")
    assertDoesNotCompile("row.as[(id: Thread)]")
    assertDoesNotCompile("row.to[Option[String]]")
  }

  it should "be read with a reader of one's own" in {
    given FieldReader[Year] =
      FieldReader.text.emap(_.toIntOption.map(Year(_)).toRight("not a year"))
    call("{{Row|built=1900}}").to[Dated] shouldBe Right(Dated(Year(1900), None))
    call("{{Row|built=1900|mended=soon}}").to[Dated] shouldBe
      errors(FieldError("mended", Some("soon"), "not a year"))
  }

  it should "have a type parameter, default values and names that are words of Scala" in {
    val row = call("{{Row|type=mill|city-type=town|value=5}}")
    row.to[Kind[Int]] shouldBe Right(Kind("mill", "town", 5))
    row.to[Kind[String]] shouldBe Right(Kind("mill", "town", "5"))
    row.to[WithDefault] shouldBe errors(FieldError("note", None, "no value"))
  }

  it should "stand in a class or in a method" in {
    final case class Local(name: String)
    call("{{Row|name=Mill}}").to[Local] shouldBe Right(Local("Mill"))
    val outer = Outer()
    call("{{Row|name=Mill}}").to[outer.Inner] shouldBe Right(outer.Inner("Mill"))
  }

  it should "have forty fields" in {
    val row = call("{{Row|f1=1|f22=22|f23=23|f40=40}}")
    row.to[Forty].map(big => (big.f1, big.f2, big.f22, big.f23, big.f40)) shouldBe
      Right((Some(1), None, Some(22), Some(23), Some(40)))
    val before = Forty(f2 = Some(2))
    row.over(before, FieldNames("f1" -> "f40")) shouldBe Right(before.copy(f1 = Some(40)))
  }

  "A parameter written twice" should "count as for value" in {
    call("{{Row|name=A|name=B}}").as[(name: String)].map(_.name) shouldBe Right("B")
    call("{{Row|name=A|name=}}").as[(name: Option[String])].map(_.name) shouldBe Right(None)
    call("{{Row|x|1=y}}").as[(`1`: String)].map(_.`1`) shouldBe Right("y")
    call("{{Row|1=y|x}}").as[(`1`: String)].map(_.`1`) shouldBe Right("x")
  }

  "Names" should "tell capitals apart" in {
    call("{{Row|Name=A}}").as[(name: Option[String])].map(_.name) shouldBe Right(None)
  }

  they should "be refused for what is no field, and for a field told twice" in {
    val row = call("{{Row|ID=101|назва=Mill}}")
    val wrong = FieldNames("ID" -> "ID")
    an[IllegalArgumentException] should be thrownBy row.to[Site](wrong)
    an[IllegalArgumentException] should be thrownBy row.as[(id: String)](wrong)
    an[IllegalArgumentException] should be thrownBy row.over(Site(1, "", None), wrong)
    val twice = FieldNames("id" -> "ID", "id" -> "id")
    an[IllegalArgumentException] should be thrownBy row.to[Site](twice)
    an[IllegalArgumentException] should be thrownBy row.others(twice)
  }

  "A value from before" should "keep what the page does not tell" in {
    val before = Placed("Example page", "1", None, Thread.currentThread)
    val named = FieldNames("id" -> "ID", "area" -> "площа")
    call("{{Row|ID=5|площа=2.5|page=another}}").over(before, named) shouldBe
      Right(before.copy(id = "5", area = Some(BigDecimal("2.5"))))
    call("{{Row|ID= |page=another}}").over(before.copy(area = Some(1)), named) shouldBe
      Right(before.copy(area = Some(1)))
    call("{{Row|ID=5|площа=2,5}}").over(before, named) shouldBe
      errors(FieldError("площа", Some("2,5"), "not a number"))
    call("{{Row|ID=5}}").over(before, FieldNames.Same) shouldBe Right(before)
  }

  it should "not be told a name for a field that has no reader" in {
    val before = Placed("Example page", "1", None, Thread.currentThread)
    val refused = the[IllegalArgumentException] thrownBy
      call("{{Row|ID=5}}").over(before, FieldNames("thread" -> "ID"))
    refused.getMessage should include("no FieldReader for the type of the field: thread")
  }

  "The others" should "be the parameters that no field is named for" in {
    val row = call("{{Row|x|ID=5|назва=Mill|note= a |empty=|blank= }}")
    row.others(names) shouldBe Map("1" -> "x", "note" -> "a")
    row.others(FieldNames.Same).keys.toVector shouldBe Vector("1", "ID", "назва", "note")
  }

  "What the inlined code needs" should "be hidden from a caller" in {
    typeCheckErrors("ua.org.wikimedia.mediawiki4s.wikitext.FieldPlan.ofClass[Site]") should
      not be empty
    typeCheckErrors("""call("{{t}}").field("a")""") should not be empty
  }

object ReadFieldsSpec:

  final case class Site(id: Int, name: String, photo: Option[String])

  final case class Unread(id: String, thread: Thread)

  final case class Year(number: Int)
  final case class Dated(built: Year, mended: Option[Year])

  final case class Kind[A](`type`: String, `city-type`: String, value: A)
  final case class WithDefault(`type`: String, note: String = "none")

  final class Outer:
    final case class Inner(name: String)

  final case class Placed(page: String, id: String, area: Option[BigDecimal], thread: Thread)

  final case class Forty(
      f1: Option[Int] = None,
      f2: Option[Int] = None,
      f3: Option[Int] = None,
      f4: Option[Int] = None,
      f5: Option[Int] = None,
      f6: Option[Int] = None,
      f7: Option[Int] = None,
      f8: Option[Int] = None,
      f9: Option[Int] = None,
      f10: Option[Int] = None,
      f11: Option[Int] = None,
      f12: Option[Int] = None,
      f13: Option[Int] = None,
      f14: Option[Int] = None,
      f15: Option[Int] = None,
      f16: Option[Int] = None,
      f17: Option[Int] = None,
      f18: Option[Int] = None,
      f19: Option[Int] = None,
      f20: Option[Int] = None,
      f21: Option[Int] = None,
      f22: Option[Int] = None,
      f23: Option[Int] = None,
      f24: Option[Int] = None,
      f25: Option[Int] = None,
      f26: Option[Int] = None,
      f27: Option[Int] = None,
      f28: Option[Int] = None,
      f29: Option[Int] = None,
      f30: Option[Int] = None,
      f31: Option[Int] = None,
      f32: Option[Int] = None,
      f33: Option[Int] = None,
      f34: Option[Int] = None,
      f35: Option[Int] = None,
      f36: Option[Int] = None,
      f37: Option[Int] = None,
      f38: Option[Int] = None,
      f39: Option[Int] = None,
      f40: Option[Int] = None
  )
