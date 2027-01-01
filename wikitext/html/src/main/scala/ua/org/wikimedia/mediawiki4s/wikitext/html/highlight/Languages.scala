package ua.org.wikimedia.mediawiki4s.wikitext.html.highlight

import java.nio.charset.StandardCharsets

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes

/** The languages of code that MediaWiki knows (`SyntaxHighlight::getLexer`). */
private[html] object Languages:

  private val File = "languages.tsv"

  /** The names of Pygments and the older ones of GeSHi, in small letters, with that of Pygments: a
    * table that `scripts/highlight-languages.sh` writes.
    */
  private val lexers: Map[String, String] =
    val text = Using.resource(getClass.getResourceAsStream(File)): in =>
      String(in.readAllBytes, StandardCharsets.UTF_8)
    text.linesIterator
      .drop(1)
      .map(_.split('\t'))
      .map:
        case Array(name, lexer) => name -> lexer
        case _                  => throw IllegalStateException(s"$File does not read")
      .toMap

  /** The name that Pygments has for the language `name`. */
  def lexer(name: String): Option[String] = lexers.get(Attributes.lowered(name))

  def names: Set[String] = lexers.keySet
