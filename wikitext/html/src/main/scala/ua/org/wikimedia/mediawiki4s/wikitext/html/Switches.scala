package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.{Matcher, Pattern}

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.MarkupWords
import ua.org.wikimedia.mediawiki4s.wikitext.expand.AnyOf

/** Takes the switches of a page, such as `__NOTOC__`, out of its text
  * (`Parser::handleDoubleUnderscore`). `words` are the wiki's own.
  */
final private[html] class Switches(words: MarkupWords):

  import Switches.*

  /** Those of the wiki, or MediaWiki's own when it does not tell them, in one order. */
  private val ids: Vector[String] =
    if words.switches.isEmpty then Own else words.switches.toVector.sorted

  /** Those of any case first, as MediaWiki does: what is left may make one of the others. */
  private val passes: Vector[Pass] =
    val all = for
      id <- ids
      word <- words.others.getOrElse(id, Set.empty).toVector.sortBy(_.text)
    yield id -> word
    val (exact, anyCase) = all.partition((_, word) => word.caseSensitive)
    Vector(
      Pass.of(anyCase, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),
      Pass.of(exact, 0)
    ).flatten

  private val contents: Option[Pattern] =
    Pass
      .of(
        words.others.getOrElse(Contents, Set.empty).toVector.map(Contents -> _),
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
      )
      .map(_.pattern)

  /** What a text with a switch has, `__` in most languages; nothing when that cannot be told. */
  private val openings: Vector[String] =
    val all = ids.flatMap(id => words.others.getOrElse(id, Set.empty)).map(_.text)
    if all.exists(_.headOption.forall(mayHaveCase)) then Vector.empty
    else all.map(_.takeWhile(!mayHaveCase(_))).distinct

  def read(text: String): Switched =
    if openings.nonEmpty && !openings.exists(text.contains(_)) then Switched(text, Set.empty)
    else found(text)

  private def found(text: String): Switched =
    val place = contents.map(_.matcher(text)).filter(_.find())
    val marked = place.fold(text)(_.replaceFirst(Matcher.quoteReplacement(PlaceOfContents)))
    val found = mutable.Set.from(place.map(_ => Contents))
    val once = contents.fold(marked)(_.matcher(marked).replaceAll(""))
    val left = passes.foldLeft(once): (before, pass) =>
      pass.pattern
        .matcher(before)
        .replaceAll: switch =>
          found ++= pass.ids.zipWithIndex.collectFirst:
            case (id, n) if switch.start(n + 1) >= 0 => id
          ""
    Switched(left, found.toSet)

/** A text without its switches, and MediaWiki's ids of those that it had. */
final private[html] case class Switched(text: String, ids: Set[String])

private[html] object Switches:

  /** What `__TOC__` becomes, the place of the contents box. */
  val PlaceOfContents: String = "<meta property=\"mw:PageProp/toc\" />"

  private val Contents = "toc"

  /** The switches of MediaWiki itself (`MagicWordFactory`). */
  private val Own = Vector(
    "expectshortpage",
    "expectunusedcategory",
    "expectunusedtemplate",
    "forcetoc",
    "hiddencat",
    "index",
    "newsectionlink",
    "nocontentconvert",
    "noeditsection",
    "nogallery",
    "noindex",
    "nonewsectionlink",
    "notitleconvert",
    "notoc",
    "staticredirect",
    Contents
  )

  /** Whether `char` may be written in capitals or not: a letter, but also `Ⅰ` and `Ⓐ`, and half of
    * a character that takes two.
    */
  private def mayHaveCase(char: Char): Boolean =
    char.isLetter || char.isSurrogate || char.toUpper != char || char.toLower != char

  /** Finds the words of any of `ids`, those of each in a group of the pattern in their order. */
  final private class Pass(val ids: Vector[String], val pattern: Pattern)

  private object Pass:

    def of(words: Vector[(String, MarkupWords.Word)], flags: Int): Option[Pass] =
      val (ids, groups) = words
        .groupMap((id, _) => id)((_, word) => Pattern.quote(word.text))
        .toVector
        .sortBy((id, _) => id)
        .map((id, texts) => id -> s"(${texts.mkString("|")})")
        .unzip
      // One that begins with such a character may stand there in another case.
      val starts =
        if words.exists((_, word) => word.text.headOption.exists(mayHaveCase)) then ""
        else AnyOf.startOf(words.map((_, word) => word.text))
      Option.when(ids.nonEmpty):
        Pass(ids, Pattern.compile(s"$starts(?:${groups.mkString("|")})", flags))
