package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.ConcurrentHashMap

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.LanguageTable

/** What MediaWiki calls languages: a file for each language that has names of others, which
  * `scripts/wikitext-truth.sh save-languages` writes and which is read when it is first asked for.
  */
private[wikitext] object LanguageNames:

  /** The name of the language `code` in itself. */
  def own(code: String): Option[String] =
    LanguageTable.of(LanguageTable.codeOf(code)).flatMap(_.name)

  /** Its name in `language`, or in those whose texts stand in for that one's, of which English is
    * the last; else in itself.
    */
  def in(code: String, language: String): Option[String] =
    val asked = LanguageTable.codeOf(code)
    def self = LanguageTable.of(asked).flatMap(_.name)
    def others = chain(language).iterator.flatMap(_.get(asked)).nextOption()
    if asked == language then self.orElse(others) else others.orElse(self)

  /** The codes and the names of all languages in `language`, and those that a language has for
    * itself alone without one.
    */
  def all(language: Option[String]): Vector[(String, String)] =
    val selves = LanguageTable.all.flatMap(entry => entry.name.map(entry.code -> _)).toMap
    val found = language.fold(selves): language =>
      val others = chain(language).foldRight(selves)((from, found) => found ++ from)
      others ++ selves.get(language).map(language -> _)
    found.toVector.sortBy((code, _) => code)

  /** The names in `language`, and in those whose texts stand in for that one's. */
  private def chain(language: String): Vector[Map[String, String]] =
    val valid = if LanguageTable.isValid(language) then language else LanguageTable.English
    val asked = LanguageTable.of(valid).flatMap(_.now).getOrElse(valid)
    (names(asked) - Jest) +: LanguageTable.fallbacks(asked, isStrict = false).map(names)

  /** What a language does not tell of itself unless the wiki has turned it on. */
  private val Jest = "en-x-piglatin"

  /** Those that were asked for, by the languages that have a file. */
  private val read = ConcurrentHashMap[String, Map[String, String]]()

  /** The names that `language` itself has. */
  private def names(language: String): Map[String, String] =
    Option(read.get(language)).getOrElse:
      val file = Option.when(LanguageTable.of(language).isDefined)(s"languages/names/$language.tsv")
      file
        .flatMap(name => Option(getClass.getResourceAsStream(name)))
        .fold(Map.empty): in =>
          val text = Using.resource(in)(in => String(in.readAllBytes, UTF_8))
          val all = text.linesIterator
            .map(_.split('\t'))
            .collect { case Array(code, name) => code -> name }
            .toMap
          read.putIfAbsent(language, all)
          all
