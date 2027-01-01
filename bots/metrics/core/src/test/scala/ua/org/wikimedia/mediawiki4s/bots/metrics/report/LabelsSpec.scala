package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import org.scalatest.flatspec.AnyFlatSpec
import ua.org.wikimedia.mediawiki4s.bots.{Messages, MessagesBehaviours}

class LabelsSpec extends AnyFlatSpec with MessagesBehaviours:

  "The files of texts" should behave like
    filesOfTexts(classOf[Label], Labels.Languages, Label.values.toVector)

  "Every language" should "have each text of the report" in {
    val english = Messages.read(classOf[Label], Messages.English).keySet
    for language <- Labels.Languages do
      withClue(s"$language: ")(
        (english -- Messages.read(classOf[Label], language).keySet) shouldBe empty
      )
  }

  "Labels" should "be refused for a language without a file, naming those there are" in {
    Labels.of("xx").left.value shouldBe
      Labels.Languages.mkString("there are no labels in that language, only in: ", ", ", "")
  }

  it should "be given for a language that has one" in {
    Labels.of("en").value shouldBe Labels.English
    Labels.of("uk").value(Label.NotKnown) shouldBe "невідомо"
  }

  private val ukrainian = Labels.of("uk").value

  "A setting" should "agree with its number" in {
    Vector(1, 2, 5, 21).map(Labels.English(Label.Edits, _)) shouldBe Vector(
      "whoever edited it at least once",
      "whoever edited it at least 2 times",
      "whoever edited it at least 5 times",
      "whoever edited it at least 21 times"
    )
    Vector(1, 2, 5, 21).map(ukrainian(Label.Added, _)) shouldBe Vector(
      "людей, які додали до неї щонайменше 1 байт тексту",
      "людей, які додали до неї щонайменше 2 байти тексту",
      "людей, які додали до неї щонайменше 5 байтів тексту",
      "людей, які додали до неї щонайменше 21 байт тексту"
    )
    Vector(1, 3, 30).map(ukrainian(Label.NewOnWikiDays, _)) shouldBe Vector(
      "людей, які зареєструвалися у вікі заходу не раніше ніж за 1 день до його першого дня",
      "людей, які зареєструвалися у вікі заходу не раніше ніж за 3 дні до його першого дня",
      "людей, які зареєструвалися у вікі заходу не раніше ніж за 30 днів до його першого дня"
    )
  }

  "Whose a photo is" should "be told in Ukrainian in the words of the local page" in {
    ukrainian(Label.Author) shouldBe
      "обліковий запис автора, указаний на сторінці файлу, а якщо його немає — той, з якого " +
      "фото завантажено"
  }

  "The note on editors who may be new" should "speak of one, and of 21 as of many" in {
    def begins(labels: Messages, n: Long) =
      labels(Label.NewUnknown, n).takeWhile(_ != '.')
    begins(Labels.English, 1) shouldBe
      "1 editor was typed in without saying whether they are new"
    begins(Labels.English, 15) shouldBe
      "15 editors were typed in without saying how many of them are new"
    Vector(1L, 3L, 15L, 21L).map(begins(ukrainian, _)) shouldBe Vector(
      "1 людина редагувала, але невідомо, чи вона нова",
      "3 людини редагували, але невідомо, скільки серед них нових",
      "15 людей редагували, але невідомо, скільки серед них нових",
      "21 людина редагувала, але невідомо, скільки серед них нових"
    )
  }

  "The activities that could not be counted" should "be so many" in {
    def lacks(n: Int) = ukrainian(Label.IncompleteMeans, "неповні дані", "«A»", n)
    lacks(1) shouldBe
      "«неповні дані»: у сумі бракує 1 заходу, який не вдалося підрахувати: «A»."
    lacks(2) shouldBe
      "«неповні дані»: у сумі бракує 2 заходів, які не вдалося підрахувати: «A»."
    lacks(21) shouldBe
      "«неповні дані»: у сумі бракує 21 заходу, які не вдалося підрахувати: «A»."
  }

  "The people of a part" should "agree with their number" in {
    def begins(labels: Messages, n: Int) =
      labels(Label.PeopleNotAdded, "E", n, "«M»", "«W»").split("[.] ").toVector
    begins(Labels.English, 1).head shouldBe
      "E: 1 person was counted for the parts of «M» («W»), but not for «M» itself"
    begins(Labels.English, 2).head shouldBe
      "E: 2 people were counted for the parts of «M» («W»), but not for «M» itself"
    Vector(1, 3, 5, 21).map(begins(ukrainian, _).head) shouldBe
      Vector("1 людину", "3 людини", "5 людей", "21 людину").map(people =>
        s"E: $people пораховано для частин заходу «M» («W»), але не для самого заходу"
      )
    begins(ukrainian, 1).last should startWith(
      "Тому ні сума за заходами, ні річний підсумок за методикою організації її за цей захід " +
        "не враховують"
    )
    begins(ukrainian, 21).last should include(" їх за цей захід не враховують")
    def ends(programmes: Int) =
      ukrainian(Label.PeopleInTargets, "E", 2, "«M»", "«W»", "«P»", programmes)
        .split("[.] ")
        .last
    ends(1) shouldBe "Проте в показнику, з яким порівнюється ціль програми «P», є ті, кого " +
      "пораховано для її власних заходів."
    ends(2) shouldBe "Проте в показниках, з якими порівнюються цілі програм «P», є ті, кого " +
      "пораховано для їхніх власних заходів."
  }

  "The decisions" should "agree with their numbers, 0 among them" in {
    Labels.English(Label.DecisionsApplied, 1, 0) shouldBe
      "1 decision made by a person about a single account was applied in place of a rule. " +
      "There were no decisions without effect."
    ukrainian(Label.DecisionsApplied, 3, 1) shouldBe
      "Замість правила застосовано 3 рішення людини щодо окремих облікових записів. " +
      "1 рішення не мало наслідків."
    ukrainian(Label.DecisionsApplied, 1, 0) shouldBe
      "Замість правила застосовано 1 рішення людини щодо окремого облікового запису. " +
      "Рішень без наслідків не було."
    ukrainian(Label.DecisionsApplied, 0, 5) shouldBe
      "Замість правила застосовано 0 рішень людини щодо окремих облікових записів. " +
      "5 рішень не мали наслідків."
  }

  "The decisions not applied" should "agree with their number" in {
    def begins(labels: Messages, n: Int) = labels(Label.DecisionsOfOtherDays, n).split(": ").head
    Vector(1, 2).map(begins(Labels.English, _)) shouldBe Vector(
      "1 decision to count somebody was not applied",
      "2 decisions to count somebody were not applied"
    )
    Vector(1, 2, 5, 21).map(begins(ukrainian, _)) shouldBe Vector(
      "Одне рішення зарахувати людину не застосовано",
      "2 рішення зарахувати людину не застосовано",
      "5 рішень зарахувати людину не застосовано",
      "21 рішення зарахувати людину не застосовано"
    )
  }

  "A name" should "be filled in as it is" in {
    Labels.English(Label.PartAdded, "$2 {{PLURAL:$1|a}} | b", "W") should
      startWith("$2 {{PLURAL:$1|a}} | b is a part of W,")
  }
