package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.EntityId

/** The decisions file, on made-up items. */
class DecisionsSpec extends AnyFlatSpec with Matchers:

  private val Header = "item\tkind\tvalue\tsource"
  private val Link = "https://example.org/source"

  private def item(number: Int): EntityId = EntityId.parse(s"Q$number").get

  private def file(rows: String*): String = (Header +: rows).mkString("", "\n", "\n")

  "Decisions.read" should "read each kind" in {
    val text = file(
      s"Q101\trehabilitated\t1989\t$Link",
      "Q102\tdied\t1945\thttp://example.org/death",
      s"Q103\tinclude\t\t$Link",
      "Q104\texclude\tanother person of the same name\t",
      "Q105\tnote\tasked at the archive"
    )

    Decisions.read(text) shouldBe Right(
      Vector(
        Decision.Rehabilitated(item(101), 1989, Link),
        Decision.Died(item(102), 1945, "http://example.org/death"),
        Decision.Include(item(103), Link),
        Decision.Exclude(item(104), "another person of the same name"),
        Decision.Remark(item(105), "asked at the archive")
      )
    )
  }

  it should "report every bad line" in {
    val text = file(
      s"101\tdied\t1945\t$Link",
      s"Q102\tborn\t1900\t$Link",
      s"Q103\tdied\tabout 1945\t$Link",
      "Q104\trehabilitated\t1989\t"
    )

    val errors = Decisions.read(text).left.getOrElse(fail("read"))

    errors.map(_.line) shouldBe Vector(2, 3, 4, 5)
    errors.map(_.message) shouldBe Vector(
      "'101' is not an item id",
      "unknown kind 'born'",
      "'about 1945' is not a year",
      "'rehabilitated' needs a source that starts with http:// or https://"
    )
  }

  it should "refuse a property, an empty reason or note, and a fifth column" in {
    val text = file(
      s"P31\tinclude\t\t$Link",
      "Q102\texclude\t\t",
      "Q103\tnote",
      s"Q104\tdied\t1945\t$Link\tmore"
    )

    Decisions.read(text).left.map(_.map(_.line)) shouldBe Left(Vector(2, 3, 4, 5))
  }

  it should "refuse a file without the header" in {
    val missing = Left(Vector(DecisionError(1, "the first line must be the header " + Header)))

    Decisions.read(s"Q101\tdied\t1945\t$Link\n") shouldBe missing
    Decisions.read("") shouldBe missing
  }

  it should "skip comments and empty lines" in {
    val text = file("# a comment", "", "\t\t\t", "Q101\texclude\tno works\t", "Q102\tborn")

    Decisions.read(text).left.map(_.map(_.line)) shouldBe Left(Vector(6))
    Decisions.read(file("# a comment", "")) shouldBe Right(Vector.empty)
  }

  it should "take a byte order mark and Windows line ends" in {
    val text = "\uFEFF" + Header + "\r\nQ101\tinclude\t\t" + Link + "\r\n"

    Decisions.read(text) shouldBe Right(Vector(Decision.Include(item(101), Link)))
  }
