package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Using

/** A language that has a wiki, by the `code` its address starts with. */
final case class Language(code: String, name: String, english: String):

  /** The language's own name, with the English one where it is another. */
  def label: String = if name == english then name else s"$name, $english"

/** The languages the Run step offers: those with an open wiki in Commons' site matrix of 2026-12-25
  * (https://commons.wikimedia.org/w/api.php?action=sitematrix), kept in `languages.tsv`. A language
  * that is newer can still be typed.
  */
object Languages:

  private val File = "languages.tsv"

  lazy val all: Vector[Language] =
    val stream = Option(getClass.getResourceAsStream(File))
      .getOrElse(throw IllegalStateException(s"the file $File is not in the resources"))
    Using
      .resource(stream)(in => String(in.readAllBytes, UTF_8))
      .linesIterator
      .drop(1)
      .map(_.split('\t'))
      .collect { case Array(code, name, english) => Language(code, name, english) }
      .toVector
