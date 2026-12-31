package ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook

import java.util.regex.Pattern

import scala.util.matching.Regex

/** Where a thread's text mentions a person, by an `@` and a name, which the writer may have
  * shortened.
  */
private[published] final case class Mention(from: Int, length: Int)

private[published] object Mention:

  /** `text` with `…` for each of the `mentions`; one that is not at an `@` of the text is left. */
  def hidden(text: String, mentions: Vector[Mention]): String =
    val built = StringBuilder()
    val end = mentions.sortBy(_.from).foldLeft(0) { (before, mention) =>
      val isThere = mention.from >= before && mention.from < text.length &&
        text.charAt(mention.from) == '@' && mention.length > 0 &&
        mention.length <= text.length - mention.from
      if isThere then
        built ++= text.substring(before, mention.from)
        built ++= ListedPeople.Hidden
        mention.from + mention.length
      else before
    }
    (built ++= text.substring(end)).toString

/** The persons whom a workbook lists: who wrote its comments, or is mentioned in them. */
private[published] final class ListedPeople(names: Vector[String]):

  import ListedPeople.*

  private val listed = names.map(_.trim).filter(_.nonEmpty).distinct
  private val letters = listed.map(_.length.toLong).sum
  private val searches = Allowance(MostSearches)

  /** Each name in any case, the longest first. A name begins where a word does, unless it stands
    * after an `@`; one of several words may have an ending of its case after it.
    */
  private lazy val anyName: Regex =
    if listed.exists(_.length > LongestName) then throw Refusal(WorkbookError.TooBig)
    searches.take(Preparing * letters)
    val (single, several) = listed.sortBy(-_.length).partition(_.split(Blank).length == 1)
    val inWords = Option.when(several.nonEmpty)(s"(?<!$Letter)${oneOf(several)}")
    val alone = Option.when(single.nonEmpty)(s"(?<!$Letter)${oneOf(single)}(?!$Letter)")
    (Vector(s"@${oneOf(several ++ single)}") ++ inWords ++ alone).mkString("(?iu)", "|", "").r

  /** `text` with `…` for each of their names, and for the `@` before it. */
  def hidden(text: String): String =
    if listed.isEmpty || text.isEmpty then text
    else
      searches.take(text.length * letters)
      anyName.replaceAllIn(text, Hidden)

private[published] object ListedPeople:

  /** What stands for a name. */
  val Hidden: String = "…"

  /** Longer than any program lets a name be; the search goes deeper with each word of a name. */
  private val LongestName = 1000

  /** The letters of texts times those of names, so that no file can make the search endless. */
  private val MostSearches = 500_000_000L

  /** What making the pattern costs, which is done once, in letters of a text. */
  private val Preparing = 1000L

  private val Letter = """[\p{L}\p{M}\p{N}_]"""
  private val Blank = """[\s\x{A0}]+"""

  private def oneOf(names: Vector[String]): String =
    names.map(_.split(Blank).map(Pattern.quote).mkString(s"$Blank+")).mkString("(?:", "|", ")")

/** Takes from a comment what the program that saved it wrote into it, and the names. */
private[published] object CommentText:

  private val Placeholder = "[Threaded comment]"
  private val PlaceholderEnd = "Comment:"
  private val Reply = "Reply:"

  /** Google Sheets ends each comment of a thread that it saves as a note with a tab, a dash and the
    * author's name, no longer than programs let it be.
    */
  private val Signature = """(?:\A|\n)\t-(\S[^\n]{0,254})(?=\n|\z)""".r

  /** The line between a note and a thread on one cell. */
  private val Between = """(?:\A|\n)----(?=\n|\z)""".r

  /** Excel begins a note with its author's name. */
  private val Author = s"\\A\\s*${ListedPeople.Hidden}:".r

  /** Google Sheets tells so, in the language of who assigned the comment. */
  private val Assigned =
    s"(?iu)(?:\\A|\\n)(?:Assigned to|Призначено користувачу)[ \\x{A0}]+${ListedPeople.Hidden}[ \\t]*(?=\\n|\\z)".r

  /** Who signed the comments of a thread in this note; one word could also be an honest line. */
  def signers(text: String): Vector[String] =
    val typed = unified(text)
    if isSigned(typed) then
      Signature
        .findAllMatchIn(typed)
        .map(_.group(1).trim)
        .filter(name => name.contains(' ') || name.contains('@'))
        .toVector
    else Vector.empty

  /** Whether the note is such a thread, whose last line is a signature; in any other note a line
    * like one is somebody's list.
    */
  private def isSigned(text: String): Boolean =
    val typed = text.stripTrailing
    Signature.matches(typed.substring(typed.lastIndexOf('\n').max(0)))

  def shown(text: String, people: ListedPeople): String =
    val named = people.hidden(withoutProgram(unified(text)))
    val own = if named.contains(ListedPeople.Hidden) then
      Assigned.replaceAllIn(Author.replaceFirstIn(named, ""), "")
    else named
    own.trim

  private def unified(text: String): String = text.replace("\r\n", "\n")

  private def withoutProgram(text: String): String =
    val typed = text.trim
    val own = typed.indexOf(PlaceholderEnd)
    if typed.startsWith(Placeholder) && own >= 0 then
      typed
        .drop(own + PlaceholderEnd.length)
        .linesIterator
        .map(_.trim)
        .filter(line => line.nonEmpty && line != Reply)
        .mkString("\n")
    else if isSigned(text) then Between.replaceAllIn(Signature.replaceAllIn(text, ""), "")
    else text
