package ua.org.wikimedia.mediawiki4s.bots.popular

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.dumps.{PageIndex, PageRow, RedirectRow}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, TitleText}

class DumpedTitlesSpec extends AnyFlatSpec with Matchers:

  private val MainPage = PageTitle("Головна сторінка")

  private def page(id: Long, title: String, redirect: Boolean) =
    PageRow(PageId(id), Namespace.Main, TitleText(title), redirect)

  private def to(from: Long, title: String) =
    RedirectRow(PageId(from), Namespace.Main, TitleText(title), None, None)

  /** The article namespace of a run: an article, a chain of two redirects to it, the main page and
    * a redirect to it, and redirects whose way the tables do not finish.
    */
  private val index =
    val builder = PageIndex.builder()
    Seq(
      page(1, "Стаття", false),
      page(2, "Перше_ім'я", true),
      page(3, "Друге_ім'я", true),
      page(4, "Головна_сторінка", false),
      page(5, "Головна", true),
      page(6, "Без_рядка", true),
      page(7, "До_нікуди", true),
      page(8, "Петля", true)
    ).foreach(builder.addPage)
    Seq(
      to(2, "Друге_ім'я"),
      to(3, "Стаття"),
      to(5, "Головна_сторінка"),
      to(7, "Немає_такої"),
      to(8, "Петля")
    ).foreach(builder.addRedirect)
    builder.result()

  private def titles(changes: RedirectChanges) = DumpedTitles(index, changes, MainPage)

  private val unchanged = titles(RedirectChanges.None)

  "DumpedTitles" should "resolve an article, and a chain of redirects to it with the titles passed" in {
    unchanged.resolve(PageTitle("Стаття")) shouldBe Some(
      Resolution(Some(Article(PageId(1), PageTitle("Стаття"))), Vector())
    )
    unchanged.resolve(PageTitle("Перше ім'я")) shouldBe
      Some(
        Resolution(
          Some(Article(PageId(1), PageTitle("Стаття"))),
          Vector(PageTitle("Друге ім'я"), PageTitle("Стаття"))
        )
      )
  }

  it should "lead the main page, and a redirect to it, to no article" in {
    unchanged.resolve(MainPage) shouldBe Some(Resolution(None, Vector()))
    unchanged.resolve(PageTitle("Головна")) shouldBe Some(Resolution(None, Vector(MainPage)))
  }

  it should "leave to the wiki a title without a page, and a way the tables do not finish" in {
    Seq("Немає такої", "Без рядка", "До нікуди", "Петля").map(title =>
      unchanged.resolve(PageTitle(title))
    ) shouldBe
      Seq(None, None, None, None)
  }

  it should "leave to the wiki a title whose way a change since touched" in {
    def touched(title: String) =
      titles(RedirectChanges(Set.empty, Vector.empty, Set(PageTitle(title)), 0))
        .resolve(PageTitle("Перше ім'я"))
    Seq("Перше ім'я", "Друге ім'я", "Стаття").map(touched) shouldBe Seq(None, None, None)
    touched("Інша стаття") shouldBe defined
  }

  it should "leave to the wiki a title whose way passes a page a change since names by id" in {
    val removed = titles(RedirectChanges(Set(PageId(3)), Vector.empty, Set.empty, 0))
    removed.resolve(PageTitle("Перше ім'я")) shouldBe None
    val redirected =
      titles(
        RedirectChanges(
          Set.empty,
          Vector(RedirectPage(PageId(1), PageTitle("Стаття"))),
          Set.empty,
          0
        )
      )
    redirected.resolve(PageTitle("Перше ім'я")) shouldBe None
    redirected.resolve(PageTitle("Головна")) shouldBe defined
  }
