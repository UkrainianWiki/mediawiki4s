package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.Locale

/** What some languages have of their own in MediaWiki 1.47, by the wiki's language code. */
private[expand] object Languages:

  /** Those written in several scripts or spellings, in which a page is looked for by its names in
    * the others too (`LanguageConverterFactory`).
    */
  private val WithVariants: Set[String] =
    Set("ban", "crh", "gan", "iu", "ku", "mni", "sh", "shi", "sr", "tg", "tly", "uz") ++
      Set("wuu", "zgh", "zh")

  def hasVariants(language: String): Boolean = WithVariants(language)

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

  /** `character` as a word begins with it (`MB_CASE_TITLE`). */
  private def titleCase(character: String): String =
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
