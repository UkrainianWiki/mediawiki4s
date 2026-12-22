package ua.org.wikimedia.mediawiki4s.bots.popular.cards

/** Texts to measure against the JDK's layout: every pair of the letters, digits and punctuation a
  * Ukrainian or English title holds, and texts of the cards and the edge cases of measuring.
  */
object KerningCorpus:

  private val Ukrainian = "АБВГҐДЕЄЖЗИІЇЙКЛМНОПРСТУФХЦЧШЩЬЮЯ"
  private val Latin = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
  private val Others = ".,-'«»0123456789 "

  private val Alphabet = Ukrainian + Ukrainian.toLowerCase + Latin + Latin.toLowerCase + Others

  private val Texts = Vector(
    "1 512 000",
    "19 грудня 2026",
    "Найпопулярніші статті 2026 року",
    "Георгій Т. «Ястреб»",
    "Назва 🙂 漢",
    "и\u0306а",
    "Т\u0306а"
  )

  val lines: Vector[String] =
    (for
      first <- Alphabet
      second <- Alphabet
    yield s"$first$second").toVector ++ Texts
