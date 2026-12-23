package ua.org.wikimedia.mediawiki4s.tables

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class TsvSpec extends AnyFlatSpec with Matchers:

  private final case class Ranked(rank: Int, readers: Long, mobile: String, title: String)

  private val columns = Columns[Ranked](
    Column.int("#")(_.rank),
    Column.long("readers")(_.readers),
    Column.text("mobile")(_.mobile),
    Column.text("article")(_.title)
  )

  "Tsv" should "write a header and a line per row, breaks and tabs as spaces" in {
    Tsv.text(columns, Vector(Ranked(1, 100, "70%", "Example\tPage\r\nTwo"))) shouldBe
      "#\treaders\tmobile\tarticle\n1\t100\t70%\tExample Page  Two\n"
  }

  it should "write an empty cell as nothing" in {
    Tsv.text(
      Columns[Ranked](Column.optionalLong("all")(_ => None), Column.text("t")(_.title)),
      Vector(Ranked(1, 1, "", "A"))
    ) shouldBe "all\tt\n\tA\n"
  }
