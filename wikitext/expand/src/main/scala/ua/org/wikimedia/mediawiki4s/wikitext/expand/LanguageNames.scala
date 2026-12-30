package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** What languages are called in other languages, for `{{#language:de|fr}}` and
  * `mw.language.fetchLanguageName`. The module `mediawiki4s-wikitext-language-names` has the names
  * of MediaWiki's wikis.
  *
  * Several threads may ask it at once.
  */
trait LanguageNames:

  /** The names that the language `language` itself has, by the codes of what they name, and not
    * those of the languages that stand in for it; `None` when they are not known here. Both codes
    * are MediaWiki's (`zh-hans`). A page asks for a language again and again: keep what was read.
    */
  def in(language: String): Option[Map[String, String]]

object LanguageNames:

  /** None are known: for who wants a problem told in place of a name that Java has. */
  val None: LanguageNames = _ => Option.empty
