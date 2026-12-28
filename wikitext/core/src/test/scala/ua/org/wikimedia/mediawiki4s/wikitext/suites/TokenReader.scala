package ua.org.wikimedia.mediawiki4s.wikitext.suites

import scala.collection.mutable

import PythonTokens.Token
import TokenReader.*

/** Writes the wikitext that a list of mwparserfromhell's tokens stands for, as that parser's
  * `Builder` and nodes do, and notes where each element of it stands.
  */
private final class TokenReader:

  private val written = StringBuilder()
  private val elements = mutable.ArrayBuffer.empty[Element]
  private val open = mutable.Stack.empty[Open]

  def read(tokens: Vector[Token]): TokenText =
    tokens.foreach(step)
    require(open.isEmpty, "a token that opens an element and none that closes it")
    TokenText(written.result(), elements.toVector.sortBy(_.start))

  private def step(token: Token): Unit = token.name match
    // The name of a tag that wiki markup stands for is a token, but it is not in the text.
    case "Text"         => if !open.headOption.exists(_.hidesName) then write(token.text("text"))
    case "TemplateOpen" => begin(token, "{{")
    case "TemplateParamSeparator" => mark(token, "|")
    case "TemplateParamEquals"    => mark(token, "=")
    case "TemplateClose"          => end("}}")
    case "ArgumentOpen"           => begin(token, "{{{")
    case "ArgumentSeparator"      => mark(token, "|")
    case "ArgumentClose"          => end("}}}")
    case "WikilinkOpen"           => begin(token, "[[")
    case "WikilinkSeparator"      => mark(token, "|")
    case "WikilinkClose"          => end("]]")
    case "CommentStart"           => begin(token, "<!--")
    case "CommentEnd"             => end("-->")
    case "HeadingStart"           => begin(token, "=" * token.text("level").toInt)
    case "HeadingEnd"             => end("=" * open.head.token.text("level").toInt)
    case "ExternalLinkOpen"       => begin(token, if token.flag("brackets") then "[" else "")
    case "ExternalLinkSeparator"  => mark(token, if token.flag("suppress_space") then "" else " ")
    case "ExternalLinkClose"      => end(if open.head.token.flag("brackets") then "]" else "")
    case "HTMLEntityStart"        => begin(token, "&")
    case "HTMLEntityNumeric"      => write("#")
    case "HTMLEntityHex"          => write(token.text("char"))
    case "HTMLEntityEnd"          => end(";")
    case _                        => stepInTag(token)

  private def stepInTag(token: Token): Unit = token.name match
    case "TagOpenOpen" =>
      val less = if token.flag("invalid") then "</" else "<"
      begin(token, token.argument(Markup).getOrElse(less))
    case "TagAttrStart" =>
      endAttribute()
      mark(token, token.text("pad_first"))
      changeOpen(_.copy(attributeEnd = token.text("pad_before_eq")))
    case "TagAttrEquals" =>
      val padding = open.head.marks.last.token.text("pad_after_eq")
      write(open.head.attributeEnd + "=" + padding)
      changeOpen(_.copy(attributeEnd = ""))
    case "TagAttrQuote" =>
      write(token.text("char"))
      changeOpen(_.copy(attributeEnd = token.text("char")))
    case "TagCloseOpen" =>
      endAttribute()
      write(token.text("padding"))
      mark(token, if open.head.isMarkup then token.text(Markup) else ">")
    case "TagCloseSelfclose" =>
      endAttribute()
      val greater = if token.flag("implicit") then ">" else "/>"
      end(token.text("padding") + (if open.head.isMarkup then token.text(Markup) else greater))
    case "TagOpenClose" =>
      mark(token, token.argument(Markup).orElse(open.head.token.argument(Markup)).getOrElse("</"))
    case "TagCloseClose" => end(if open.head.isMarkup then "" else ">")
    case other           => sys.error(s"an unknown token: $other")

  private def write(text: String): Unit = written ++= text

  private def begin(token: Token, text: String): Unit =
    open.push(Open(token, written.length, Vector.empty, attributeEnd = ""))
    write(text)

  private def mark(token: Token, text: String): Unit =
    val from = written.length
    write(text)
    changeOpen(it => it.copy(marks = it.marks :+ Mark(token, from, written.length)))

  private def end(text: String): Unit =
    val contentEnd = written.length
    write(text)
    val closed = open.pop()
    elements += Element(closed.token, closed.start, closed.marks, contentEnd)

  private def endAttribute(): Unit =
    write(open.head.attributeEnd)
    changeOpen(_.copy(attributeEnd = ""))

  private def changeOpen(change: Open => Open): Unit = open.push(change(open.pop())): Unit

object TokenReader:

  def read(tokens: Vector[Token]): TokenText = TokenReader().read(tokens)

  /** A token inside an element that parts it, and where its text stands. */
  final case class Mark(token: Token, start: Int, end: Int)

  /** What the token `opening` opens at `start`; what closes it begins at `contentEnd`. */
  final case class Element(opening: Token, start: Int, marks: Vector[Mark], contentEnd: Int)

  /** The `text` of a list of tokens and its elements, in the order in which they open. */
  final case class TokenText(text: String, elements: Vector[Element])

  private val Markup = "wiki_markup"

  /** An element that is not closed yet; `attributeEnd` is what an attribute of a tag still lacks:
    * its closing quote, or the blanks before a `=` that may follow.
    */
  private final case class Open(
      token: Token,
      start: Int,
      marks: Vector[Mark],
      attributeEnd: String
  ):

    def isMarkup: Boolean = token.argument(Markup).isDefined

    /** Whether the reading is at the name of the tag, at its beginning or its end. */
    def hidesName: Boolean =
      isMarkup && marks.lastOption.forall(_.token.name == "TagOpenClose")
