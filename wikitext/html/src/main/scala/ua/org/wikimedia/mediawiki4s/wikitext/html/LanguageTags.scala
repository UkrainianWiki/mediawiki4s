package ua.org.wikimedia.mediawiki4s.wikitext.html

/** What HTML calls the languages of MediaWiki (`LanguageCode::bcp47`). */
private[html] object LanguageTags:

  /** The tag of the language `code`, for the attribute `lang`. */
  def html(code: String): String =
    val known = code.toLowerCase
    val parts = Renamed.getOrElse(known, known).split('-').toVector
    parts.headOption.fold(""): first =>
      val rest = parts
        .zip(parts.tail)
        .map:
          case (before, part) if before.equalsIgnoreCase(Private) => part.toLowerCase
          case (_, part) if part.length == OfCountry              => part.toUpperCase
          case (_, part) if part.length == OfScript               => part.toLowerCase.capitalize
          case (_, part)                                          => part.toLowerCase
      (first.toLowerCase +: rest).mkString("-")

  /** Stands before a part that is no standard's. */
  private val Private = "x"
  private val OfCountry = 2
  private val OfScript = 4

  /** The names that are no standard's or not any more, as MediaWiki 1.47 has them. */
  private val Renamed = Map(
    "als" -> "gsw",
    "bat-smg" -> "sgs",
    "be-x-old" -> "be-tarask",
    "cbk-zam" -> "cbk",
    "crh-ro" -> "crh-Latn-RO",
    "de-formal" -> "de-x-formal",
    "eml" -> "egl",
    "en-rtl" -> "en-x-rtl",
    "es-formal" -> "es-x-formal",
    "fiu-vro" -> "vro",
    "hu-formal" -> "hu-x-formal",
    "kk-cn" -> "kk-Arab-CN",
    "kk-tr" -> "kk-Latn-TR",
    "map-bms" -> "jv-x-bms",
    "mo" -> "ro-Cyrl-MD",
    "nl-informal" -> "nl-x-informal",
    "nrm" -> "nrf",
    "roa-rup" -> "rup",
    "roa-tara" -> "nap-x-tara",
    "simple" -> "en-simple",
    "sr-ec" -> "sr-Cyrl",
    "sr-el" -> "sr-Latn",
    "zh-classical" -> "lzh",
    "zh-cn" -> "zh-Hans-CN",
    "zh-hk" -> "zh-Hant-HK",
    "zh-min-nan" -> "nan",
    "zh-mo" -> "zh-Hant-MO",
    "zh-my" -> "zh-Hans-MY",
    "zh-sg" -> "zh-Hans-SG",
    "zh-tw" -> "zh-Hant-TW",
    "zh-yue" -> "yue"
  )
