package ua.org.wikimedia.mediawiki4s.wikitext.languagenames

import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.ConcurrentHashMap

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.expand.LanguageNames

/** What Wikimedia's wikis call languages, by MediaWiki's extension `cldr`: a file for each language
  * that has names of others, which is read when it is first asked for and kept.
  * `scripts/wikitext-truth.sh save-languages` writes them.
  */
object AllLanguageNames extends LanguageNames:

  def in(language: String): Option[Map[String, String]] =
    Option(kept.get(language)).orElse:
      for
        name <- Option.when(Code.matches(language))(s"names/$language.tsv")
        file <- Option(getClass.getResourceAsStream(name))
      yield
        val text = Using.resource(file)(in => String(in.readAllBytes, UTF_8))
        kept.putIfAbsent(language, read(text))
        kept.get(language)

  private val kept = ConcurrentHashMap[String, Map[String, String]]()

  private def read(text: String): Map[String, String] =
    text.linesIterator.map(_.split('\t')).collect { case Array(code, name) => code -> name }.toMap

  private val Code = "[a-z0-9-]+".r
