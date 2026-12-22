package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.util.Locale

/** A person's name without the patronymic, for the languages whose names carry one. */
object PersonNames:

  /** The endings of a patronymic, by language: the men's `-ич` (Олександрович, Кузьмич) and `-іч`
    * (Ілліч), the women's `-івна`, `-ївна`, `-овна` and `-ична`.
    */
  private val Endings: Map[String, Vector[String]] =
    Map("uk" -> Vector("ич", "іч", "івна", "ївна", "овна", "ична"))

  /** A capitalised word: letters, with apostrophes and hyphens inside (Мар'яненко, Косач-Квітка).
    */
  private val Word = """\p{Lu}[\p{L}'’ʼ-]*""".r

  /** The name as `{given name} {surname}`, when it is three capitalised words of which exactly one
    * of the last two is a patronymic: in the middle (`Юлія Анатоліївна Свириденко`) it is dropped;
    * last, the title's order (`Шевченко Тарас Григорович`), the first two are swapped. `None` for
    * anything else, and for a language without a rule.
    */
  def shortened(name: String, language: String): Option[String] =
    Endings.get(language).flatMap { endings =>
      def patronymic(word: String) =
        endings.exists(word.toLowerCase(Locale.forLanguageTag(language)).endsWith)
      name.split(" ").toVector match
        case Vector(first, second, third) if Vector(first, second, third).forall(Word.matches) =>
          (patronymic(second), patronymic(third)) match
            case (true, false) => Some(s"$first $third")
            case (false, true) => Some(s"$second $first")
            case _             => None
        case _ => None
    }
