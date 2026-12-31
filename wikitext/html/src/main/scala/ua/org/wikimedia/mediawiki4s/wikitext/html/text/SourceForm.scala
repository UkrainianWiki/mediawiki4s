package ua.org.wikimedia.mediawiki4s.wikitext.html.text

import java.lang.StringBuilder as Written

import scala.collection.mutable.ArrayBuffer

import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.Element

/** Writes the text as TextExtracts does (`ExtractFormatter::getText`,
  * `ApiQueryExtracts::doSections`): the characters of the page as they follow each other in its
  * HTML.
  */
final private[text] class SourceForm(headings: HeadingForm) extends TextForm:

  import SourceForm.*

  private val introduction = Written()
  private val sections = ArrayBuffer.empty[Begun]

  def opened(element: Element): Unit =
    for level <- Heading.levelOf(element) do
      last.append(BeforeHeading)
      sections += Begun(level, Written())

  def closed(element: Element): Unit = ()

  def read(text: String): Unit = last.append(text): Unit

  private def last: Written = sections.lastOption.fold(introduction)(_.text)

  def result: ArticleText =
    val first = trimmedBefore(normal(introduction))
    val parts = sections.toVector.map(one => one.level -> normal(one.text))
    val ended = parts.lastOption.map((level, text) => level -> trimmedAfter(text))
    val shown = ended.fold(Vector.empty)(parts.init :+ _).map(sectionOf)
    val before = if shown.isEmpty then trimmedAfter(first) else first
    ArticleText(
      shown
        .map(one => s"\n${headings.written(one.level, one.heading)}${one.rest}")
        .mkString(before, "", ""),
      trimmed(first),
      shown.map(one => TextSection(one.level, one.heading, trimmed(one.rest)))
    )

private object SourceForm:

  final private case class Begun(level: Int, text: Written)

  /** A section whose heading is the first line of it, whatever stands on that. */
  final private case class Shown(level: Int, heading: String, rest: String)

  private val BeforeHeading = "\n\n"
  private val Breaks = "\n{3,}+".r

  private def sectionOf(level: Int, text: String): Shown =
    val end = text.indexOf('\n')
    val (line, rest) = if end < 0 then (text, "") else text.splitAt(end)
    Shown(level, trimmed(line), rest)

  private def normal(text: Written): String =
    Breaks.replaceAllIn(text.toString.replace('\u00a0', ' ').replace('\r', '\n'), "\n\n")

  /** What PHP's `trim` takes from the ends. */
  private val Blank = " \t\n\r\u0000\u000b".toSet

  private def trimmed(text: String): String = trimmedBefore(trimmedAfter(text))

  private def trimmedBefore(text: String): String = text.dropWhile(Blank)

  private def trimmedAfter(text: String): String =
    text.substring(0, text.lastIndexWhere(one => !Blank(one)) + 1)
