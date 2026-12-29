package ua.org.wikimedia.mediawiki4s.wikitext.lua

import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.LanguageTable

/** What MediaWiki calls languages. */
private[wikitext] object LanguageNames:

  /** The name of the language `code` in itself. */
  def own(code: String): Option[String] = named(code, LanguageTable.Itself)

  /** Its name in `language`, in English when none is kept in that one. */
  def in(code: String, language: String): Option[String] =
    named(code, if LanguageTable.isNamedIn(language) then language else "en")

  private def named(code: String, column: String): Option[String] =
    LanguageTable.of(LanguageTable.codeOf(code)).flatMap(_.names.get(column))
