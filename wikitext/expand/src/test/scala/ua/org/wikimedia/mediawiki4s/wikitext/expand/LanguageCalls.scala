package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.util.Random

/** Random calls of the functions that go by the wiki's language. */
private[expand] final class LanguageCalls(random: Random):

  private def oneOf(from: String*): String = from(random.nextInt(from.size))

  private val dates = RandomDates(random)

  /** `{{#time:…}}` or one of its kin. */
  def time: String =
    val letters = "dDjlFmMnYyaAgGhHiscreOPTwNzWtLoUIZ"
    val format = some(6)(random.nextInt(4) match
      case 0 => oneOf("xg", "xn", "xN", "xr", "xx", "x", "\\", "\"", "\" рік \"", "\\d", "\n", "xq")
      case 1 => oneOf(" ", ".", "-", ":", "р.", "&nbsp;", "\u00a0", "<b>", "xg Y")
      case _ => letters(random.nextInt(letters.length)).toString)
    val date = oneOf("", dates.next(), dates.next(), dates.date, dates.date, dates.date)
    val language = oneOf("", "", "", "|uk", "|en", "|", "|EN", "|мова")
    random.nextInt(8) match
      case 0 =>
        val form = oneOf("time", "date", "both", "pretty", "", "Date", "x")
        s"{{${oneOf("#timef", "#timefl")}:$date|$form$language}}"
      case 1 | 2 => s"{{#timel:$format|$date$language}}"
      case 3     => s"{{#time:$format|$date${if language.isEmpty then "|" else language}|1}}"
      case _     => s"{{#time:$format|$date$language}}"

  private def digits(most: Int): String =
    Vector.fill(random.nextInt(most) + 1)(random.nextInt(10)).mkString

  /** A number, or something like one. */
  def anyNumber: String =
    val sign = oneOf("", "", "", "", "-", "-", "+", "\u2212", " ")
    val whole = oneOf("", "0", "00", digits(5), digits(5), digits(9), digits(22))
    val fraction =
      oneOf("", "", "", ".", ",", s".${digits(3)}", s".${digits(22)}", s",${digits(3)}")
    val power = oneOf("", "", "", "", "", "e3", "E-3", s"e${digits(2)}", "e", "E+2")
    val grouped = oneOf("", "", "", s"\u00a0${digits(3)}", s",${digits(3)}", s" ${digits(3)}")
    sign + whole + grouped + fraction + power

  private def piece: String = random.nextInt(8) match
    case 0 => oneOf("INF", "NAN", "∞", "-INF", "\u2212∞", "Не число", "a", "–", "&nbsp;", "%")
    case 1 =>
      oneOf(
        "\n<ref>1</ref>",
        "\n<nowiki/>",
        "<ref>12345</ref>",
        "<nowiki>12345</nowiki>",
        " ",
        "\n",
        "<!-- 1 -->"
      )
    case _ => anyNumber

  private def some(most: Int)(make: => String): String =
    Vector.fill(random.nextInt(most + 1))(make).mkString

  /** `{{plural:…}}` or `{{grammar:…}}`. */
  def words: String =
    if random.nextInt(3) == 0 then grammar else plural

  private def plural: String =
    val count = if random.nextInt(3) == 0 then anyNumber else digits(3)
    val form = oneOf("a", "b", "", "c d", "few", "one=x", "<b>x</b>", "<ref>x</ref>", "x=1=y")
    def numbered = s"${oneOf(count, digits(1), "0", "1.5", "x3", "03")}=${oneOf("z", "", "z=1")}"
    s"{{plural:$count${some(5)(s"|${if random.nextInt(4) == 0 then numbered else form}")}}}"

  private def grammar: String =
    val name =
      oneOf("genitive", "accusative", "locative", "languagegen", "languageadverb", "dative")
    val end = oneOf("ія", "ти", "ди", "ник", "ка", "іврит", "їдиш", "", "а", "ія\n", "ка<ref/>")
    s"{{grammar:$name|${some(3)(oneOf("а", "Б", "ія", "\n", " ", "$1", "\\", "<ref>ка</ref>"))}$end}}"

  /** `{{formatnum:…}}`. */
  def number: String =
    val text = Vector.fill(oneOf("1", "1", "1", "2", "3").toInt)(piece).mkString
    val option = oneOf("", "", "", "|R", "|Н", "|NOSEP", "|LOSSLESS", "|LOSSLESS|NOSEP", "||R")
    s"{{formatnum:$text$option}}"
