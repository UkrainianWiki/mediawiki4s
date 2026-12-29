package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import java.nio.charset.StandardCharsets

import scala.util.Using

/** The languages in which a map may have its names. */
private[maps] object MapLanguages:

  /** The names in the language of each place. */
  val OfPlaces: String = "local"

  /** The codes of the languages that MediaWiki knows (`LanguageNameUtils::isKnownLanguageTag`): the
    * known ones of the table of `mediawiki4s-wikitext-lua`.
    */
  val Known: Set[String] =
    val text = Using.resource(getClass.getResourceAsStream("languages.txt")): in =>
      String(in.readAllBytes, StandardCharsets.UTF_8)
    text.linesIterator.toSet

  def isKnown(code: String): Boolean = code == OfPlaces || Known(code)
