package ua.org.wikimedia.mediawiki4s.wikitext.html.cite

import java.nio.charset.StandardCharsets.UTF_8
import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.collection.mutable
import scala.jdk.StreamConverters.*

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Marks, Php, Tag}
import ua.org.wikimedia.mediawiki4s.wikitext.html.Attributes
import ua.org.wikimedia.mediawiki4s.wikitext.html.cite.CiteArguments.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.cite.CiteError.{fatal, joined, warning}

/** What a `<ref>` is given, as it is used, and what is wrong with it. */
final private[html] case class RefArguments(
    group: String,
    name: Option[String],
    encodedName: String,
    follow: Option[String],
    dir: Option[String],
    isPart: Boolean,
    errors: Vector[CiteError]
):

  /** The name, unless it is one that Cite takes for none. */
  def usedName: Option[String] = name.filter(CiteArguments.isSet)

/** What a `<references>` is given. */
final private[html] case class ListArguments(
    group: String,
    responsive: Option[Boolean],
    errors: Vector[CiteError]
)

/** Reads the attributes of Cite's tags (`Cite\Validator`). `encoded` writes a value so that no step
  * reads it as wikitext. `inParts` tells whether the wiki has footnotes in parts, by `details`.
  */
final private[html] class CiteArguments(encoded: String => String, inParts: Boolean):

  private val ofRefs = if inParts then OfRef :+ Details else OfRef

  /** Those of a `<ref>` with `text`, which stands in the `<references>` of `list` if in any. */
  def ofRef(tag: Tag, text: Option[String], list: Option[String]): RefArguments =
    val all = attributesOf(tag)
    val written = all.toMap
    val isNumber = written.get("name").exists(isDigits)
    val name = written.get("name").filterNot(isDigits)
    val follow = written.get("follow")
    val hasFollow = follow.exists(isSet)
    val dir = written.get("dir").map(Attributes.lowered)
    val isDir = dir.forall(Directions.contains)
    val group = written.get("group").orElse(list).getOrElse("")
    val general = Vector(
      Option.when(isNumber)(warning("ref_numeric_key")),
      Option.when(!isNumber && follow.exists(isDigits))(fatal("ref_numeric_key")),
      Option.when(hasFollow && name.exists(isSet))(fatal("ref_follow_conflicts")),
      Option.when(!isDir)(warning("ref_invalid_dir", written.getOrElse("dir", "")))
    ).flatten
    val ofPlace = list.fold(onPage(name, text))(inList(_, group, name, text))
    RefArguments(
      list.getOrElse(group),
      name,
      encoded(name.getOrElse("")),
      follow.filter(isSet),
      dir.filter(_ => isDir),
      inParts && written.get(Details).exists(!isBlank(_)),
      joined(joined(unknown(all, ofRefs).toVector, general), ofPlace)
    )

  private def onPage(name: Option[String], text: Option[String]): Vector[CiteError] =
    val lacking =
      if name.exists(isSet) then None
      else if text.isEmpty then Some(fatal("ref_no_key"))
      else Option.when(text.forall(isBlank))(fatal("ref_no_input"))
    lacking.toVector ++ Option.when(text.exists(hasOpenRef))(fatal("included_ref"))

  private def inList(
      list: String,
      group: String,
      name: Option[String],
      text: Option[String]
  ): Vector[CiteError] = Vector(
    Option.when(group != list)(warning("references_group_mismatch", encoded(group))),
    Option.unless(name.exists(isSet))(warning("references_no_key")),
    Option.when(text.forall(isBlank)):
      fatal("empty_references_define", encoded(name.getOrElse("")), encoded(group))
  ).flatten

  /** Those of a `<references>`. */
  def ofList(tag: Tag): ListArguments =
    val all = attributesOf(tag)
    val written = all.toMap
    val included = tag.content.exists(IncludedList.matcher(_).find())
    ListArguments(
      written.getOrElse("group", ""),
      written.get("responsive").map(_ != "0"),
      unknown(all, OfList).toVector ++ Option.when(included)(fatal("included_references"))
    )

private[html] object CiteArguments:

  private val OfRef = Vector("group", "name", "follow", "dir")
  private val Details = "details"
  private val OfList = Vector("group", "responsive")
  private val Directions = Set("rtl", "ltr", "auto")

  /** A tag that `#tag` made has no text of attributes. */
  private def attributesOf(tag: Tag): Vector[(String, String)] =
    val written = Attributes.read(tag.attributeText).map(one => one.name -> one.value)
    val names = written.map((name, _) => name).toSet
    written ++ tag.attributes.filterNot((name, _) => names(name))

  /** Whether `text` has blanks alone, those that `trim` takes away. */
  def isBlank(text: String): Boolean = Php.trimmed(text).isEmpty

  /** What PHP takes for true. */
  def isSet(value: String): Boolean = value.nonEmpty && value != "0"

  private def isDigits(value: String): Boolean =
    value.nonEmpty && value.forall(char => char >= '0' && char <= '9')

  /** The error of the first attribute that is none of `known`. */
  private def unknown(
      attributes: Vector[(String, String)],
      known: Vector[String]
  ): Option[CiteError] =
    attributes
      .map((name, _) => name)
      .find(!known.contains(_))
      .map: name =>
        // PHP takes such a name for a number, and counts those anew.
        val shown = if Whole.matches(name) then "0" else name
        if known == OfList then
          warning("references_invalid_parameters", shown, known.sorted.mkString(", "))
        else
          closest(shown, known) match
            case Some(meant) => warning("ref_parameter_suggestion", shown, meant)
            case None        => warning("ref_too_many_keys", shown, known.sorted.mkString(", "))

  private val Whole = "0|-?[1-9][0-9]{0,17}".r

  /** Longer names are like none of the known ones. */
  private val LongestLike = 20

  /** The part of a name that may be written wrong. */
  private val MostChanged = 0.5

  /** The one of `known` that `name` may have been meant for. */
  private def closest(name: String, known: Vector[String]): Option[String] =
    val bytes = Attributes.lowered(name.trim).getBytes(UTF_8).toVector
    if bytes.size > LongestLike then None
    else
      val distances = known.map(one => one -> distance(bytes, one.getBytes(UTF_8).toVector))
      distances
        .collectFirst { case (one, far) if far <= 1 => one }
        .orElse:
          distances
            .minByOption((_, far) => far)
            .collect { case (one, far) if far <= one.length * MostChanged => one }

  /** How many bytes must be put in, taken out or changed to make `one` of `other`. */
  private def distance(one: Vector[Byte], other: Vector[Byte]): Int =
    val last = one.zipWithIndex.foldLeft(Vector.range(0, other.size + 1)):
      case (above, (byte, row)) =>
        other.zipWithIndex.scanLeft(row + 1):
          case (left, (wanted, column)) =>
            val changed = above(column) + (if byte == wanted then 0 else 1)
            changed.min(left + 1).min(above(column + 1) + 1)
    last.last

  private val IncludedList =
    Pattern.compile(s"(?:<|${Pattern.quote(Marks.Prefix)}-(?:ext-)?)(?i:references\\b)")

  private val OpenRef = Pattern.compile("(?i)<ref(?:erences)?\\b")
  private val Opening = Pattern.compile("<(?<name>\\w++)|<!--")
  private val Closing = Pattern.compile("</(?<name>\\w++)\\s*+>")
  private val CommentEnd = "-->"

  /** Whether `text` has a `<ref>` once the tags that end and comments are taken out: its own end
    * was probably forgotten, and it goes on up to that of the next one.
    */
  private def hasOpenRef(text: String): Boolean =
    hasRef(text) && hasRef(withoutWhole(text))

  private def hasRef(text: String): Boolean =
    val opening = OpenRef.matcher(text)
    opening.find() && text.indexOf('>', opening.end) >= 0

  private def withoutWhole(text: String): String =
    val ends = Closing
      .matcher(text)
      .results()
      .toScala(Vector)
      .groupMap(_.group("name"))(end => end.start -> end.end)
      .view
      .mapValues(_.to(mutable.ArrayDeque))
      .toMap
    val brackets = Places(text, ">")
    val comments = Places(text, CommentEnd)
    val opening = Opening.matcher(text)
    val out = StringBuilder()

    /** Where the tag of `name`, which begins before `from`, ends. */
    def endOf(name: String, from: Int): Option[Int] =
      for
        open <- brackets.from(from)
        all <- ends.get(name)
        _ = all.dropWhileInPlace((start, _) => start < open)
        (_, end) <- all.headOption
      yield end

    @tailrec def from(copied: Int, at: Int): Unit =
      if !opening.find(at) then out ++= text.substring(copied): Unit
      else
        val ended = Option(opening.group("name")) match
          case Some(name) => endOf(name, opening.end)
          case None       => comments.from(opening.end)
        ended match
          case Some(after) =>
            out ++= text.substring(copied, opening.start)
            from(after, after)
          case None => from(copied, opening.start + 1)
    from(0, 0)
    out.toString

  /** Finds `wanted` in `text` from places that only grow, reading each part of the text once. */
  final private class Places(text: String, wanted: String):

    private var next = 0 // scalafix:ok DisableSyntax.var

    /** Where the first one that begins at `at` or later ends. */
    def from(at: Int): Option[Int] =
      if next >= 0 && next < at || next == 0 then next = text.indexOf(wanted, at)
      Option.when(next >= 0)(next + wanted.length)
