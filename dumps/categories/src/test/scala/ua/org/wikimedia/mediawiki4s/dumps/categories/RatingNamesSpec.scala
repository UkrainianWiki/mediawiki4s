package ua.org.wikimedia.mediawiki4s.dumps.categories

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.CategoryName

class RatingNamesSpec extends AnyFlatSpec with Matchers:

  private def read(name: String): Option[(String, Option[String], Option[String])] =
    Ukrainian.Names
      .read(CategoryName(name))
      .map(one => (one.project, one.quality.map(_.word), one.importance.map(_.word)))

  private def projectOf(name: String): Option[String] =
    Ukrainian.Names.read(CategoryName(name)).map(_.project)

  "A category's name" should "tell its project and what it is rated" in {
    read("Статті проєкту Фізика III рівня") shouldBe Some(("Фізика", Some("III"), None))
    read("Статті проєкту Фізика I рівня") shouldBe Some(("Фізика", Some("I"), None))
    read("Статті проєкту Фізика високої важливості") shouldBe
      Some(("Фізика", None, Some("висока")))
    read("Статті проєкту Фізика III рівня високої важливості") shouldBe
      Some(("Фізика", Some("III"), Some("висока")))
    read("Добрі статті проєкту Фізика низької важливості") shouldBe
      Some(("Фізика", Some("Добра стаття"), Some("низька")))
    read("Статті проєкту Фізика невідомого рівня") shouldBe Some(("Фізика", None, None))
    read("Статті проєкту Фізика") shouldBe Some(("Фізика", None, None))
    read("Списки проєкту Історія") shouldBe Some(("Історія", Some("Список"), None))
  }

  it should "keep the whole name of a project" in {
    projectOf("Статті проєкту «Київ» I рівня") shouldBe Some("Київ")
    projectOf("Статті проєкту Історія проєкту Манхеттен I рівня") shouldBe
      Some("Історія проєкту Манхеттен")
    projectOf("Статті проєкту Герої «Азову»") shouldBe Some("Герої «Азову»")
    projectOf("Статті проєкту «Азов» і «Айдар»") shouldBe Some("«Азов» і «Айдар»")
  }

  it should "tell nothing when it has another form" in {
    for other <- Vector(
        "Статті",
        "Статті проєкту",
        "Статті проєкту «»",
        "Статті проєкту III рівня",
        "Фізика",
        "Статті про Київ",
        "Статті проєктування мостів"
      )
    do withClue(other)(read(other) shouldBe None)
  }

  it should "make no project of a level that is not known" in {
    read("Статті проєкту Фізика V рівня") shouldBe None
    read("Статті проєкту Фізика V рівня високої важливості") shouldBe None
  }

  "A name that almost has a form" should "be told" in {
    val names = Ukrainian.Names
    names.isAlmost(CategoryName("Статті проєкту Фізика V рівня")) shouldBe true
    names.isAlmost(CategoryName("Статті проєкту Фізика V рівня високої важливості")) shouldBe true
    names.isAlmost(CategoryName("Статті проєкту Фізика надзвичайної важливості")) shouldBe true
    names.isAlmost(CategoryName("Статті проєкту Фізика III рівня")) shouldBe false
    names.isAlmost(CategoryName("Статті проєкту Фізика")) shouldBe false
    names.isAlmost(CategoryName("Мости III рівня")) shouldBe false
  }
