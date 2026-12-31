package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The years of a rehabilitation in made-up texts. */
class RehabilitationHintSpec extends AnyFlatSpec with Matchers:

  "a hint" should "find the year in the sentence" in {
    RehabilitationHint.years("Посмертно реабілітований 1956 року.") shouldBe Vector(1956)
  }

  it should "ignore a year in another sentence" in {
    RehabilitationHint.years("Помер 1938 року. Реабілітований посмертно.") shouldBe Vector.empty
    RehabilitationHint.years("Реабілітований посмертно.\nВидано 1956 року") shouldBe Vector.empty
  }

  it should "read 'реабілітовано у 1958'" in {
    RehabilitationHint.years("Реабілітовано у 1958 р. посмертно.") shouldBe Vector(1958)
    RehabilitationHint.years("Її реабілітовано у 1958.") shouldBe Vector(1958)
  }

  it should "give each year of such sentences once, in their order" in {
    val text = "Реабілітована 1989 року, вдруге 1956-го. Реабілітований 1956."
    RehabilitationHint.years(text) shouldBe Vector(1989, 1956)
  }

  it should "not split a sentence at an initial" in {
    RehabilitationHint.years("Реабілітований за клопотанням В. Прикладного 1956 року.") shouldBe
      Vector(1956)
  }

  it should "not end a sentence at an abbreviation" in {
    RehabilitationHint.years("У 1956 р. Прикладний посмертно реабілітований.") shouldBe
      Vector(1956)
    RehabilitationHint.years("Реабілітований у м. Києві 1956 року.") shouldBe Vector(1956)
    RehabilitationHint.years("Реабілітований в с. Прикладне ім. Прикладу 1956 року.") shouldBe
      Vector(1956)
  }

  it should "end a sentence before a digit, a quote or a bracket" in {
    val next = "Реабілітований посмертно. 1956 року вийшла збірка."
    RehabilitationHint.years(next) shouldBe Vector.empty
    RehabilitationHint.years("Реабілітований посмертно. (Видано 1956.)") shouldBe Vector.empty
    RehabilitationHint.years("Реабілітований посмертно. ''Вибране'' 1956.") shouldBe Vector.empty
  }

  it should "read a word with a stress mark" in {
    RehabilitationHint.years("Реабіліто\u0301ваний 1956 року.") shouldBe Vector(1956)
  }

  it should "pass over references and comments" in {
    val text = "Реабілітований посмертно.<ref name=a>Газета, 1990.</ref> <!-- 1991 --> Потім."
    RehabilitationHint.years(text) shouldBe Vector.empty
    val cited = "Реабілітований 1956 року.<ref>Довідник, 2001.</ref> Видано 1970 року."
    RehabilitationHint.years(cited) shouldBe Vector(1956)
  }

  it should "find nothing in a text without the word" in {
    RehabilitationHint.years("Помер 1956 року.") shouldBe Vector.empty
  }
