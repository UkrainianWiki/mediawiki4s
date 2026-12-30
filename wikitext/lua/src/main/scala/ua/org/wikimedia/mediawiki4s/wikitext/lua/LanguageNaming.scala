package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{LanguageNames, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.LanguageTable

import LanguageNaming.*

/** What MediaWiki calls languages: in themselves, in English and in Ukrainian by files of this
  * module, in others by `others`. When those do not know a language, `ofJava` is asked for one name
  * in it, and what that lacks too is a [[Kind.NoLanguageNames]].
  */
private[wikitext] final class LanguageNaming private[lua] (
    others: LanguageNames,
    ofJava: Option[JavaNames]
):

  /** One by the names that a caller gives. Java is not asked then, for a name that they lack
    * neither.
    */
  def this(others: LanguageNames) = this(others, None)

  /** The name of the language `code` in itself. */
  def own(code: String): Option[String] =
    LanguageTable.of(LanguageTable.codeOf(code)).flatMap(_.name)

  /** Its name in the language of the code `in`, or in those whose texts stand in for that one's, of
    * which English is the last; else in itself.
    */
  def in(code: String, in: String): Option[String] =
    val language = target(in)
    val asked = LanguageTable.codeOf(code)
    def self = LanguageTable.of(asked).flatMap(_.name)
    def named = chain(language).flatMap(nameOf(asked, _)).nextOption()
    if asked == Jest && language == LanguageTable.English then None
    else if asked == language then self.orElse(named)
    else named.orElse(self)

  /** The codes and the names of all languages in that of the code `in`, and those that a language
    * has for itself alone without one.
    */
  def all(in: Option[String]): Vector[(String, String)] =
    val language = in.map(target)
    val selves = LanguageTable.all.flatMap(entry => entry.name.map(entry.code -> _)).toMap
    val found = language.fold(selves): language =>
      val named = chain(language).map(names).foldRight(selves)((from, found) => found ++ from)
      (if language == LanguageTable.English then named - Jest else named) ++ selves
        .get(language)
        .map(language -> _)
    found.toVector.sortBy((code, _) => code)

  /** The name of `code` that `language` itself has. */
  private def nameOf(code: String, language: String): Option[String] =
    known(language) match
      case Some(names) => names.get(code)
      case None        => ofJava.flatMap(_.in(code, language)).orElse(missing(language))

  /** All that `language` itself has. */
  private def names(language: String): Map[String, String] =
    known(language).getOrElse(missing(language))

  /** The same, `None` when they are not known. */
  private def known(language: String): Option[Map[String, String]] =
    if LanguageTable.of(language).exists(_.hasNames) then
      Here.get(language).map(_.value).orElse(others.in(language))
    else Some(Map.empty)

  private def missing(language: String): Nothing =
    throw Unsupported(Kind.NoLanguageNames(language))

private[wikitext] object LanguageNaming:

  /** One for who gives no names. */
  def withoutNames(ofJava: JavaNames): LanguageNaming =
    LanguageNaming(LanguageNames.None, Some(ofJava))

  /** The language that MediaWiki names in when it is asked for `code`: English for no code. */
  private def target(code: String): String =
    Some(LanguageTable.codeOf(code)).filter(LanguageTable.isValid).getOrElse(LanguageTable.English)

  /** `language`, and those whose texts stand in for its own. */
  private def chain(language: String): Iterator[String] =
    (language +: LanguageTable.fallbacks(language, isStrict = false)).iterator

  /** A language that MediaWiki lists only where a wiki has turned it on; the lists in other
    * languages have it from the English file all the same.
    */
  private val Jest = "en-x-piglatin"

  /** The languages whose names are in files of this module, read when they are first asked for. */
  private val Here: Map[String, Names] =
    Vector(LanguageTable.English, "uk").map(language => language -> Names(language)).toMap

  private final class Names(language: String):
    lazy val value: Map[String, String] =
      val file = classOf[LuaModules].getResourceAsStream(s"languages/names/$language.tsv")
      val text = Using.resource(file)(in => String(in.readAllBytes, UTF_8))
      text.linesIterator.map(_.split('\t')).collect { case Array(code, name) => code -> name }.toMap
