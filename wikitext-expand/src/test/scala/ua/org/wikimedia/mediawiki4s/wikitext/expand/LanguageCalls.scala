package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.util.Random

/** Random calls of the functions that go by the wiki's language. */
private[expand] final class LanguageCalls(random: Random):

  private def oneOf(from: String*): String = from(random.nextInt(from.size))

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
    case 1 => oneOf("<ref>12345</ref>", "<nowiki>12345</nowiki>", " ", "\n", "<!-- 1 -->")
    case _ => anyNumber

  /** `{{formatnum:…}}`. */
  def number: String =
    val text = Vector.fill(oneOf("1", "1", "1", "2", "3").toInt)(piece).mkString
    val option = oneOf("", "", "", "|R", "|Н", "|NOSEP", "|LOSSLESS", "|LOSSLESS|NOSEP", "||R")
    s"{{formatnum:$text$option}}"
