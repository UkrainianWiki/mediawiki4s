package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.LanguageTable

/** What Java calls languages, for who has no names of the wikis. It may be another name than the
  * wiki's, and another one in another version of Java.
  *
  * @param said
  *   what Java tells of a language, the first, in the second
  */
private[lua] final class JavaNames(said: (Locale, Locale) => String):

  /** The name of the language `code` in `language`, both codes MediaWiki's. For a code of several
    * parts, as `crh-latn`, there is none: Java's are nearly never MediaWiki's. Nor is what Java
    * tells when it has no name: the code, or the name in English.
    */
  def in(code: String, language: String): Option[String] =
    val asked = locale(code)
    val target = locale(language)
    if asked.toLanguageTag != asked.getLanguage then None
    else
      Option(said(asked, target)).filter: name =>
        name.nonEmpty && !name.equalsIgnoreCase(code) &&
          !name.equalsIgnoreCase(asked.getLanguage) &&
          (target.getLanguage == LanguageTable.English || name != said(asked, Locale.ENGLISH))

  private def locale(code: String): Locale = Locale.forLanguageTag(LanguageTable.standard(code))

private[lua] object JavaNames:

  /** Those of the Java that runs this. */
  val Running: JavaNames = JavaNames((asked, target) => asked.getDisplayLanguage(target))
