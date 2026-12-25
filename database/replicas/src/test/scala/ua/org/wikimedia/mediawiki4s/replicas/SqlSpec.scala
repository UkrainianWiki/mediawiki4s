package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleText

class SqlSpec extends AnyFlatSpec with Matchers:

  "a query" should "keep its values apart from its text" in:
    val query = Sql("a = ") ++ Sql.value("x'y") ++ Sql(" AND b IN (") ++
      Sql.list(Vector(1L, 2L)) ++ Sql(")")

    query shouldBe Sql("a = ? AND b IN (?, ?)", Vector("x'y", 1L, 2L))

  it should "show only how many values it has" in:
    Sql.value("secret").toString shouldBe "Sql(1 values)"
    (Sql("SELECT ") ++ Sql.list(Vector("secret", 7001L, "s2"))).toString shouldBe "Sql(3 values)"

  it should "refuse an empty list" in:
    an[IllegalArgumentException] should be thrownBy Sql.list(Vector.empty)

  it should "take a part only when asked to" in:
    Sql.when(true)(Sql.value(1L)) shouldBe Sql("?", Vector(1L))
    Sql.when(false)(fail("built")) shouldBe Sql("")

  "in" should "be a condition on a list, which cannot be empty" in:
    Sql.in("p.page_id", Vector(1L, 2L)) shouldBe Sql("p.page_id IN (?, ?)", Vector(1L, 2L))
    an[IllegalArgumentException] should be thrownBy Sql.in("page_id", Vector.empty)

  it should "refuse what is not a column with an optional alias, without showing it" in:
    Sql.in("page_id", Vector(1L)) shouldBe Sql("page_id IN (?)", Vector(1L))
    for name <- Vector("", "a b", "a.", ".b", "a.b.c", "`a`", "secret;", "є") do
      val refused = the[IllegalArgumentException] thrownBy Sql.in(name, Vector(1L))
      refused.getMessage should not include "secret"

  "a title" should "have _ for each space, as the tables do" in:
    Sql.title(TitleText("Приклад з_ 'лапками'")) shouldBe "Приклад_з__'лапками'"

  "like" should "escape what a pattern reads as itself" in:
    Sql.like("50%_\\") shouldBe "50\\%\\_\\\\"
    Sql.like("Example") shouldBe "Example"

  "columns" should "be written in backticks" in:
    Sql.columns(Vector("rev_id", "page_title2")) shouldBe Sql("`rev_id`, `page_title2`")

  it should "refuse to be none" in:
    an[IllegalArgumentException] should be thrownBy Sql.columns(Vector.empty)

  it should "refuse a name that is not a column's, without showing it" in:
    for name <- Vector("", "a b", "a`b", "a.b", "secret;", "є") do
      val refused = the[IllegalArgumentException] thrownBy Sql.columns(Vector("rev_id", name))
      refused.getMessage should not include "secret"
