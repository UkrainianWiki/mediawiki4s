package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class PersonNamesSpec extends AnyFlatSpec with Matchers:

  private def short(name: String) = PersonNames.shortened(name, "uk")

  "shortened" should "drop a patronymic between the given name and the surname" in {
    short("Юлія Анатоліївна Свириденко") shouldBe Some("Юлія Свириденко")
    short("Володимир Олександрович Зеленський") shouldBe Some("Володимир Зеленський")
  }

  it should "turn a title's surname-first order into the given name and the surname" in {
    short("Шевченко Тарас Григорович") shouldBe Some("Тарас Шевченко")
    short("Усик Олександр Олександрович") shouldBe Some("Олександр Усик")
    short("Свириденко Юлія Анатоліївна") shouldBe Some("Юлія Свириденко")
    short("Косач-Квітка Лариса Петрівна") shouldBe Some("Лариса Косач-Квітка")
    short("Ульянов Володимир Ілліч") shouldBe Some("Володимир Ульянов")
    short("Мар'яненко Ганна Григорівна") shouldBe Some("Ганна Мар'яненко")
  }

  it should "leave alone what is not a name of three words with one patronymic" in {
    short("Україна") shouldBe None
    short("Андрій Парубій") shouldBe None
    short("Список 250 найрейтинговіших фільмів IMDb") shouldBe None
    short("Іван Петрович Карпович") shouldBe None
    short("Тарас Григорович шевченко") shouldBe None
    short("Ряшів Ягідна Олександрівна (село)") shouldBe None
  }

  it should "have no rule for a language it does not know" in {
    PersonNames.shortened("Шевченко Тарас Григорович", "en") shouldBe None
  }
