package ua.org.wikimedia.mediawiki4s.title

import java.util.Locale

/** The first letter of a text as MediaWiki 1.47 writes it, by the wiki's language code. */
private[mediawiki4s] object FirstLetter:

  /** Those that `LanguageTr` stands for, itself or as the language to fall back to. */
  private val Turkic: Set[String] =
    Set("crh", "crh-cyrl", "crh-latn", "gag", "kiu", "lzz", "tr")

  private val Capitals: Map[String, Map[Char, Char]] =
    Turkic.map(_ -> Map('i' -> 'İ', 'ı' -> 'I')).toMap ++
      Map("az" -> Map('i' -> 'İ'), "kaa" -> Map('ı' -> 'Í'))

  private val Smalls: Map[String, Map[Char, Char]] =
    Turkic.map(_ -> Map('I' -> 'ı', 'İ' -> 'i')).toMap ++ Map("kaa" -> Map('Í' -> 'ı'))

  /** `text` with a capital first (`Language::ucfirst`). */
  def capitalised(text: String, language: String): String =
    first(text, Capitals.getOrElse(language, Map.empty))(titleCase)

  /** `text` with the capital with which a wiki in `language` writes a title or an account's name.
    * Wikimedia's wikis leave `ß` as it is (`$wgOverrideUcfirstCharacters`, which else holds back
    * only letters whose capitals are newer than PHP 8.3), and so does this; a wiki without that
    * setting writes `Ss`, and does not tell so.
    */
  def ofTitle(text: String, language: String): String =
    if text.startsWith(Eszett) then text else capitalised(text, language)

  private val Eszett = "\u00df"

  /** `text` with a small letter first (`Language::lcfirst`). */
  def uncapitalised(text: String, language: String): String =
    first(text, Smalls.getOrElse(language, Map.empty))(_.toLowerCase(Locale.ROOT))

  /** `text` with its first character as `own` has it, or else changed by `change`. */
  private def first(text: String, own: Map[Char, Char])(change: String => String): String =
    if text.isEmpty then ""
    else
      own
        .get(text.charAt(0))
        .fold {
          val end = text.offsetByCodePoints(0, 1)
          change(text.substring(0, end)) + text.substring(end)
        }(letter => s"$letter${text.substring(1)}")

  /** Whether the letter's capital came with Unicode 16 or 17, which MediaWiki's PHP 8.3 does not
    * know and Wikimedia's setting holds back for a newer PHP: a newer Java than 21 has it.
    */
  private def isNewer(letter: Int): Boolean = Newer.exists(_.contains(letter))

  private val Newer: Vector[Range] =
    Vector(0x019b, 0x0264, 0x1c8a, 0xa7cd, 0xa7cf, 0xa7d3, 0xa7d5, 0xa7db).map(one => one to one) ++
      Vector(0x10d70 to 0x10d85, 0x16ebb to 0x16ed3)

  /** `character` as a word begins with it (`MB_CASE_TITLE`). */
  private def titleCase(character: String): String =
    if isNewer(character.codePointAt(0)) then character else raised(character)

  private def raised(character: String): String =
    val single = Character.toString(Character.toTitleCase(character.codePointAt(0)))
    val upper = character.toUpperCase(Locale.ROOT)
    val isWhole = single != character || Character.isTitleCase(character.codePointAt(0))
    if isWhole || upper.codePointCount(0, upper.length) == 1 then single
    else if character == WithApostrophe then upper
    else upper.take(1) + small(upper.drop(1))

  /** `ŉ`, the one that begins with no letter: both of its characters are capital ones. */
  private val WithApostrophe = "\u0149"

  /** What follows a capital: small letters, and a Greek iota under it. */
  private def small(text: String): String =
    text.replace('\u0399', '\u0345').toLowerCase(Locale.ROOT)
