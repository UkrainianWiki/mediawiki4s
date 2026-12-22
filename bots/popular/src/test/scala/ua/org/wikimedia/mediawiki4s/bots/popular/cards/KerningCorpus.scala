package ua.org.wikimedia.mediawiki4s.bots.popular.cards

/** Texts to measure against the JDK's layout: every pair of the letters, digits and punctuation a
  * Ukrainian or English title holds, and texts of the cards and the edge cases of measuring.
  */
object KerningCorpus:

  private val Ukrainian = "АБВГҐДЕЄЖЗИІЇЙКЛМНОПРСТУФХЦЧШЩЬЮЯ"
  private val Latin = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
  private val Others = ".,-'«»0123456789 "

  private val Alphabet = Ukrainian + Ukrainian.toLowerCase + Latin + Latin.toLowerCase + Others

  /** Characters drawn without a glyph of their own, put between letters that kern: the default
    * ignorables (soft hyphen, joiners, a variation selector, a bidi control, a tag), the JDK's
    * invisible line separator, and the spaces and hyphen a font may lack.
    */
  private val Between = Vector(0x00ad, 0x200b, 0x200c, 0x200d, 0x2060, 0xfe0f, 0xfeff, 0x180b,
    0x202a, 0x2028, 0xe0020, 0x2000, 0x2001, 0x2004, 0x2005, 0x2006, 0x2007, 0x2008, 0x2009, 0x200a,
    0x202f, 0x205f, 0x3000, 0x2011)

  private val Texts = Vector(
    "1 512 000",
    "19 грудня 2026",
    "Найпопулярніші статті 2026 року",
    "Георгій Т. «Ястреб»",
    "Назва 🙂 漢",
    "и\u0306а",
    "Т\u0306а",
    // A closing bracket or quote in the script of its opening one
    "Я (f)",
    "Y (Т)",
    "Я “A”",
    "Фільм «Avatar» (2009)",
    "Oppenheimer (фільм)",
    "Twitter (X)",
    "«Аb» (Аb) [bА] {Аb} ‹bА›",
    "Я (f [Т) f",
    ") Аb (",
    "{Аb} ‹bА›",
    "«Аb» «bА»",
    "«Я [f) А» f",
    "«Я (f] А» f",
    "(Я «f» А) f",
    "А(Б(В)T)А",
    "Я (Б (В) T) А",
    "«А (Б) T» А",
    "(Т(а)V)A",
    "Т [а (Б) V] у",
    // Several runs at once
    "Taylor Swift альбом",
    "Ліга чемпіонів UEFA",
    "Компанія OpenAI та ChatGPT",
    "Назва 🙂 漢 далі",
    // Numbers as a locale groups them
    "1\u00A0512\u00A0000",
    "1\u202F512\u202F000"
  ) ++ Between.map(codePoint => s"A${String(Character.toChars(codePoint))}V") ++
    Between.map(codePoint => s"Т${String(Character.toChars(codePoint))}а")

  val lines: Vector[String] =
    (for
      first <- Alphabet
      second <- Alphabet
    yield s"$first$second").toVector ++ Texts
