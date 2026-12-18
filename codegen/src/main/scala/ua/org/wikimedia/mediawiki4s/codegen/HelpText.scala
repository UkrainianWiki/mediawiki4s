package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.regex.Matcher
import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*
import scala.util.Try

/** A piece of running text of a help string. */
enum Inline:
  case Text(text: String)
  case Code(text: String)
  case ModuleLink(path: String, label: String)

  /** An external URL, or a wiki page as `{site}:{page}`. */
  case Link(target: String, label: String)
  case Emphasis(parts: Vector[Inline])

/** A block of a help string. */
enum DocBlock:
  case Paragraph(parts: Vector[Inline])

  /** One item of a list. */
  case Item(parts: Vector[Inline])

final case class DocText(blocks: Vector[DocBlock])

/** The one reader of the recorded wikitext of a help string: a small scanner (no parser library)
  * into `DocText`, which has a JSON form and a scaladoc form.
  */
object HelpText:

  private val CodeTags = Set("var", "kbd", "code", "samp", "tt")
  private val ApiHelpPrefix = "Special:ApiHelp/"
  private val MediaWikiSite = "mw"
  private val MediaWikiPages = "https://www.mediawiki.org/wiki/"
  private val TagPattern =
    Pattern.compile("<(?<slash>/?)(?<name>[A-Za-z][A-Za-z0-9]*)[^<>]*>")
  private val Definition = Pattern.compile("(?<term>(?:<[^<>]*>|[^:<]|<)*+):(?<rest>.*)")
  private val Colon = ":"
  private val FullStop = "."
  private val Slash = "slash"
  private val Name = "name"
  private val Body = 1
  private val HexPrefix = 2
  private val DecimalRadix = 10
  private val Brackets = 2
  private val AnyTag = Pattern.compile("</?[A-Za-z][A-Za-z0-9]*[^<>]*>")
  private val EntityPattern = Pattern.compile("&(#[0-9]+|#[xX][0-9A-Fa-f]+|[A-Za-z]+);")
  private val ListMarker = Pattern.compile("^[*#]+\\s*")
  private val SafeUrl = Pattern.compile("https?://[^\\s\\[\\]()<>\"`\\\\$@*|]+")
  private val Named =
    Map(
      "lt" -> "<",
      "gt" -> ">",
      "amp" -> "&",
      "quot" -> "\"",
      "apos" -> "'",
      "nbsp" -> " ",
      "ndash" -> "\u2013",
      "mdash" -> "\u2014",
      "hellip" -> "\u2026",
      "laquo" -> "\u00ab",
      "raquo" -> "\u00bb",
      "lsquo" -> "\u2018",
      "rsquo" -> "\u2019",
      "ldquo" -> "\u201c",
      "rdquo" -> "\u201d",
      "bull" -> "\u2022",
      "middot" -> "\u00b7",
      "times" -> "\u00d7",
      "copy" -> "\u00a9",
      "reg" -> "\u00ae",
      "trade" -> "\u2122",
      "rarr" -> "\u2192",
      "larr" -> "\u2190",
      "harr" -> "\u2194",
      "deg" -> "\u00b0",
      "euro" -> "\u20ac",
      "shy" -> "\u00ad",
      "zwj" -> "\u200d",
      "zwnj" -> "\u200c",
      "lrm" -> "\u200e",
      "rlm" -> "\u200f"
    )
  private val MediaWikiSites = Set("mw", "mediawikiwiki")
  private val Comment = "<!--"
  private val CommentEnd = "-->"
  private val LinkStart = "[["
  private val LinkEnd = "]]"
  private val ExternalStarts = Vector("[http://", "[https://")
  private val ExternalEnd = "]"

  /** The closing tag of any code tag (`</code >`), its name as the one group. */
  private val CodeClose =
    Pattern.compile(
      CodeTags.toVector.sorted.mkString("</(", "|", ")\\s*>"),
      Pattern.CASE_INSENSITIVE
    )
  private val Apostrophes = Pattern.compile("'+")
  private val LineBreak = "br"
  private val HexRadix = 16
  private val EmphasisRun = 2
  private val StrongRun = 3
  private val BothRun = 5

  /** The widths of an apostrophe run that open emphasis. */
  private val EmphasisWidths = Set(EmphasisRun, StrongRun, BothRun)

  /** The characters a link address of a comment cannot carry (`SafeUrl`), percent-encoded in a
    * mediawiki.org page name.
    */
  private val UnsafeInUrl = Pattern.compile("[\\[\\]()<>\"`\\\\$@*|]")

  /** The space, encoded with the control characters below it, and the delete, U+007F. */
  private val AsciiControl = 0x20
  private val AsciiDelete = 0x7f
  private val ByteMask = 0xff

  /** A run of well-formed percent escapes. */
  private val PercentRun = "(?:%[0-9A-Fa-f]{2})+".r

  /** The characters a decoded escape is encoded again for, since they would change the address. */
  private val AddressChars = Set('?', '#', '&', '=', '+').map(_.toInt)

  def parse(wikitext: String): DocText =
    val blocks = Vector.newBuilder[DocBlock]
    val lines = Vector.newBuilder[String]
    def flush(): Unit =
      val joined = lines.result().map(_.trim).mkString(" ")
      lines.clear()
      val parts = readInline(joined)
      if parts.nonEmpty then blocks += DocBlock.Paragraph(parts)
    withoutComments(wikitext, unclosedToEnd = false).split("\\R", -1).foreach { line =>
      val trimmed = line.trim
      if trimmed.isEmpty then flush()
      else if ListMarker.matcher(trimmed).find() then
        flush()
        val parts = readInline(ListMarker.matcher(trimmed).replaceFirst(""))
        if parts.nonEmpty then blocks += DocBlock.Item(parts)
      else if trimmed.startsWith(";") then
        flush()
        blocks += definition(trimmed.drop(1))
      else lines += trimmed
    }
    flush()
    DocText(blocks.result())

  /** A text without its closed comments (`<!-- … -->`, over any number of lines), read once from
    * left to right; an unclosed comment is dropped to the end of the text when `unclosedToEnd`, as
    * MediaWiki's preprocessor drops it, else kept with what follows it.
    */
  def withoutComments(text: String, unclosedToEnd: Boolean): String =
    @tailrec def loop(from: Int, out: StringBuilder): String =
      val open = text.indexOf(Comment, from)
      val close = if open < 0 then -1 else text.indexOf(CommentEnd, open + Comment.length)
      if open < 0 then (out ++= text.substring(from)).result()
      else if close < 0 then
        (out ++= text.substring(from, if unclosedToEnd then open else text.length)).result()
      else loop(close + CommentEnd.length, out ++= text.substring(from, open))
    loop(0, StringBuilder())

  /** `term:definition`, the colon being the first outside a tag. */
  private def definition(text: String): DocBlock =
    val m = Definition.matcher(text)
    val (term, rest) = if m.matches() then (m.group("term"), m.group("rest")) else (text, "")
    val name = plain(term).trim
    val head =
      (if name.isEmpty then Vector.empty else Vector(Inline.Code(name))) :+ Inline.Text(": ")
    DocBlock.Paragraph(merge(head ++ readInline(rest.trim)))

  /** Text with its tags dropped and its entities decoded. */
  private def plain(text: String): String = decode(AnyTag.matcher(text).replaceAll(""))

  private def decode(text: String): String =
    EntityPattern
      .matcher(text)
      .replaceAll(m => Matcher.quoteReplacement(entity(m.group(Body)).getOrElse(m.group())))

  private def entity(body: String): Option[String] =
    if body.startsWith("#x") || body.startsWith("#X") then codePoint(body.drop(HexPrefix), HexRadix)
    else if body.startsWith("#") then codePoint(body.drop(1), DecimalRadix)
    else Named.get(body)

  private def codePoint(digits: String, radix: Int): Option[String] =
    Try(Integer.parseInt(digits, radix)).toOption
      .filter(Character.isValidCodePoint)
      .map(Character.toString)

  /** How far a construct at one position reads, and what it gives. */
  private final case class Step(next: Int, pieces: Vector[Inline])

  private def readInline(text: String): Vector[Inline] =
    def withText(acc: Vector[Inline], raw: StringBuilder): Vector[Inline] =
      val done = if raw.isEmpty then acc else acc :+ Inline.Text(decode(raw.toString))
      raw.clear()
      done
    val closers = Closers(text)
    @tailrec def scan(i: Int, raw: StringBuilder, acc: Vector[Inline]): Vector[Inline] =
      if i >= text.length then withText(acc, raw)
      else
        step(text, i, closers) match
          case Some(Step(next, pieces)) => scan(next, raw, withText(acc, raw) ++ pieces)
          case None                     => scan(i + 1, raw.append(text.charAt(i)), acc)
    merge(scan(0, new StringBuilder, Vector.empty))

  /** What a scan of one text asks about the closers after a position, answered without searching
    * the rest of the text, so that a run of unclosed openers is read in linear time: where the last
    * comment end (`-->`), wiki link end (`]]`) and bracket start (-1 for none: a construct opened
    * at `i` is closed only when its closer starts at `i` or later), the closing tags of code by
    * name, and the apostrophe runs of each width that opens emphasis, each list in text order. A
    * nested text (an emphasis's) has its own.
    */
  private final class Closers(text: String):
    val comment: Int = text.lastIndexOf(CommentEnd)
    val link: Int = text.lastIndexOf(LinkEnd)
    val bracket: Int = text.lastIndexOf(ExternalEnd)

    private val closingTags: Map[String, Vector[Int]] =
      CodeClose
        .matcher(text)
        .results()
        .iterator()
        .asScala
        .toVector
        .groupMap(_.group(1).toLowerCase(Locale.ROOT))(_.start())

    /** The maximal runs of apostrophes of exactly 2, 3 or 5, by length. */
    private val runs: Map[Int, Vector[Int]] =
      Apostrophes
        .matcher(text)
        .results()
        .iterator()
        .asScala
        .toVector
        .filter(r => EmphasisWidths(r.end() - r.start()))
        .groupMap(r => r.end() - r.start())(_.start())

    /** Where the first closing tag of `name` (`</name>`, any case, spaces before `>`) starts at or
      * after `from`; -1 for none.
      */
    def closingTag(name: String, from: Int): Int = firstFrom(closingTags.get(name), from)

    /** Where the first run of exactly `width` apostrophes starts at or after `from`; -1 for none.
      */
    def run(width: Int, from: Int): Int = firstFrom(runs.get(width), from)

    private def firstFrom(starts: Option[Vector[Int]], from: Int): Int =
      starts.fold(-1) { all =>
        val at = all.search(from).insertionPoint
        if at < all.size then all(at) else -1
      }

  /** The construct that starts at `i`, `None` when the character is plain text. */
  private def step(text: String, i: Int, closers: Closers): Option[Step] =
    val c = text.charAt(i)
    lazy val tag = TagPattern.matcher(text).region(i, text.length)
    if text.startsWith(Comment, i) && closers.comment >= i then
      Some(Step(text.indexOf(CommentEnd, i) + CommentEnd.length, Vector.empty))
    else if c == '<' && tag.lookingAt() then
      Some(tagStep(text, tag.group(Slash), tag.group(Name), tag.end(), closers))
    else if text.startsWith(LinkStart, i) && closers.link >= i + Brackets then
      val end = text.indexOf(LinkEnd, i + Brackets)
      Some(Step(end + Brackets, Vector(wikiLink(text.substring(i + Brackets, end)))))
    else if c == '[' && ExternalStarts.exists(text.startsWith(_, i)) && closers.bracket >= i
    then
      val end = text.indexOf(ExternalEnd, i)
      Some(Step(end + 1, Vector(externalLink(text.substring(i + 1, end)))))
    else if c == '\'' then Some(quoteStep(text, i, closers))
    else None

  private def tagStep(text: String, slash: String, name: String, end: Int, closers: Closers): Step =
    val lower = name.toLowerCase(Locale.ROOT)
    val closing =
      if slash.isEmpty && CodeTags(lower) then closers.closingTag(lower, end) else -1
    if lower == LineBreak then Step(end, Vector(Inline.Text(" ")))
    else if closing < 0 then Step(end, Vector.empty)
    else
      val code = plain(text.substring(end, closing)).trim
      Step(
        text.indexOf('>', closing) + 1,
        if code.isEmpty then Vector.empty else Vector(Inline.Code(code))
      )

  /** A run of apostrophes: emphasis when a run of the same width (exactly) closes it later, else
    * the apostrophes.
    */
  private def quoteStep(text: String, i: Int, closers: Closers): Step =
    val after = text.indexWhere(_ != '\'', i)
    val run = (if after < 0 then text.length else after) - i
    val width = if run >= BothRun then BothRun else if run > StrongRun then StrongRun else run
    val start = i + run - width
    val close = if width >= EmphasisRun then closers.run(width, start + width) else -1
    if close >= 0 then
      val inner = Inline.Emphasis(readInline(text.substring(start + width, close)))
      val emphasis = if width == BothRun then Inline.Emphasis(Vector(inner)) else inner
      Step(close + width, Vector(Inline.Text("'" * (run - width)), emphasis))
    else Step(i + run, Vector(Inline.Text("'" * run)))

  /** Parts with every empty text dropped and neighbouring texts, or neighbouring code, joined. */
  private def merge(parts: Vector[Inline]): Vector[Inline] =
    val kept = parts.filterNot(_ == Inline.Text(""))
    def isText(part: Inline): Boolean = part match
      case _: Inline.Text => true
      case _              => false
    def isCode(part: Inline): Boolean = part match
      case _: Inline.Code => true
      case _              => false
    @tailrec def runEnd(i: Int, same: Inline => Boolean): Int =
      if i < kept.size && same(kept(i)) then runEnd(i + 1, same) else i
    @tailrec def joined(at: Int, out: Vector[Inline]): Vector[Inline] =
      if at >= kept.size then out
      else if isText(kept(at)) then
        val end = runEnd(at, isText)
        val text = kept.slice(at, end).collect { case Inline.Text(t) => t }.mkString
        joined(end, out :+ Inline.Text(text))
      else if isCode(kept(at)) then
        val end = runEnd(at, isCode)
        val code = kept.slice(at, end).collect { case Inline.Code(t) => t }.mkString
        joined(end, out :+ Inline.Code(code))
      else joined(at + 1, out :+ kept(at))
    joined(0, Vector.empty)

  /** A module link, a link to a mediawiki.org page (`mw:X`) or, for any other page, its text; the
    * target's entities decoded.
    */
  private def wikiLink(content: String): Inline =
    val bar = content.indexOf('|')
    val target = decode((if bar < 0 then content else content.take(bar)).trim).stripPrefix(":")
    val label = if bar < 0 then None else Some(plain(content.drop(bar + 1)).trim)
    val shown = label.filter(_.nonEmpty)
    val colon = target.indexOf(':')
    if target.regionMatches(true, 0, ApiHelpPrefix, 0, ApiHelpPrefix.length) then
      val path = target.drop(ApiHelpPrefix.length)
      Inline.ModuleLink(path, shown.getOrElse(path))
    else if colon > 0 && MediaWikiSites(target.take(colon).toLowerCase(Locale.ROOT)) then
      val page = target.drop(colon + 1)
      Inline.Link(MediaWikiSite + ":" + page, shown.getOrElse(page))
    else Inline.Text(shown.getOrElse(target))

  private def externalLink(content: String): Inline =
    val parts = content.trim.split("\\s+", Brackets)
    val url = parts.head
    Inline.Link(url, parts.drop(1).headOption.map(plain(_).trim).filter(_.nonEmpty).getOrElse(url))

  /** The JSON contract read by mediawiki4s-apidocs. */
  def toJson(text: DocText): ujson.Arr =
    ujson.Arr.from(text.blocks.map {
      case DocBlock.Paragraph(parts) => ujson.Obj("p" -> inlines(parts))
      case DocBlock.Item(parts)      => ujson.Obj("li" -> inlines(parts))
    })

  private def inlines(parts: Vector[Inline]): ujson.Arr = ujson.Arr.from(parts.map {
    case Inline.Text(t)             => ujson.Obj("t" -> t)
    case Inline.Code(t)             => ujson.Obj("c" -> t)
    case Inline.ModuleLink(p, l)    => ujson.Obj("m" -> p, "l" -> l)
    case Inline.Link(target, label) => ujson.Obj("u" -> target, "l" -> label)
    case Inline.Emphasis(inner)     => ujson.Obj("e" -> inlines(inner))
  })

  /** The text with a colon that ends it (the last piece of text of its last block, spaces after it
    * ignored) made a full stop: a description that introduced a list of values its own text no
    * longer holds. Any other text is returned as it is.
    */
  def endingWithFullStop(text: DocText): DocText =
    def ended(parts: Vector[Inline]): Vector[Inline] = parts.lastOption match
      case Some(Inline.Text(t)) if t.stripTrailing.endsWith(Colon) =>
        parts.init :+ Inline.Text(t.stripTrailing.stripSuffix(Colon) + FullStop)
      case _ => parts
    text.blocks.lastOption match
      case Some(DocBlock.Paragraph(parts)) =>
        DocText(text.blocks.init :+ DocBlock.Paragraph(ended(parts)))
      case Some(DocBlock.Item(parts)) => DocText(text.blocks.init :+ DocBlock.Item(ended(parts)))
      case None                       => text

  /** Scaladoc body text, safe for a comment: every piece through `ScalaText.comment` or `code`, and
    * a last pass over the whole text that breaks every comment opener and terminator the pieces
    * could form together. The build reads comments as Scala 3 Markdown: a module link is
    * `[[Class]]`, an external link `[label](url)`, emphasis `*...*`.
    */
  def scaladoc(text: DocText, classOf: String => Option[String]): String =
    val blocks = text.blocks
    val body = blocks.zipWithIndex.map { (block, index) =>
      val separator = (blocks.lift(index - 1), block) match
        case (None, _)                                  => ""
        case (Some(_: DocBlock.Item), _: DocBlock.Item) => "\n"
        case _                                          => "\n\n"
      separator + (block match
        case DocBlock.Paragraph(parts) => notAnItem(render(parts, classOf))
        case DocBlock.Item(parts)      => ListItem + render(parts, classOf))
    }.mkString
    guard(body)

  /** A list item's marker in a comment. */
  private val ListItem = "- "

  /** A word that starts a block at the start of a comment line: a bullet (`-`, `+`, `*`), a
    * Markdown ordered marker (`1.`, `2)`), a Scaladoc one (`a.`, `A.`, `i.`, `I.`), a Markdown
    * heading (`#` to `######`) or a block quote (`>`, whatever follows it).
    */
  private val ListMarkerWord = Pattern.compile("[-+*]|[0-9]{1,9}[.)]|[aAiI]\\.|#{1,6}|>.*")

  /** A paragraph whose first word would read as a list marker (`- ...`, `1. ...`, or the marker
    * alone) with that word escaped.
    */
  private def notAnItem(text: String): String =
    val space = text.indexOf(' ')
    val first = if space < 0 then text else text.substring(0, space)
    lineStart(first) + text.drop(first.length)

  /** A word that would start a list item at the start of a line (`ListMarkerWord`) with its first
    * character written as a character reference (`&#45;`, `&#49;.`); any other word as it is.
    * `ScalaText.doc` puts every word that starts a wrapped line through it.
    */
  def lineStart(word: String): String =
    if ListMarkerWord.matcher(word).matches() then s"&#${word.charAt(0).toInt};${word.drop(1)}"
    else word

  /** A text with its entities decoded (`&amp;` as `&`), the rest as it is. */
  def decodeEntities(text: String): String = decode(text)

  /** A text with every comment terminator and opener broken (`*&#47;`, `&#47;*`): the last pass
    * over a whole comment body, which pieces that are safe one by one can still form when joined.
    */
  def guard(text: String): String = text.replace("*/", "*&#47;").replace("/*", "&#47;*")

  private def render(parts: Vector[Inline], classOf: String => Option[String]): String =
    parts.map {
      case Inline.Text(t)          => safe(t)
      case Inline.Code(t)          => ScalaText.code(t)
      case Inline.ModuleLink(p, _) =>
        classOf(p).map(c => s"[[${ScalaText.comment(c)}]]").getOrElse(ScalaText.code(p))
      case Inline.Link(target, label) =>
        url(target).fold(safe(label))(u => s"[${safe(label)}]($u)")
      case Inline.Emphasis(inner) => "*" + render(inner, classOf) + "*"
    }.mkString

  private def url(target: String): Option[String] =
    val address =
      if target.startsWith(MediaWikiSite + ":") then
        MediaWikiPages + percentEncoded(target.drop(MediaWikiSite.length + 1).replace(' ', '_'))
      else target
    externalUrl(address)

  /** A page name percent-encoded for a link address: each run of well-formed escapes that is UTF-8
    * decoded first (`%20` stays `%20`, `%c3%a9` becomes `%C3%A9`; a run that is not UTF-8 is kept,
    * in upper case), then each character `SafeUrl` refuses (`(` as `%28`), a `%` (a lone one as
    * `%25`), a control character and every character outside ASCII encoded as its UTF-8 bytes, and
    * in a decoded run also the characters that would change the address (`?`, `#`, `&`, `=`, `+`).
    */
  private def percentEncoded(page: String): String =
    val runs = PercentRun.findAllMatchIn(page).toVector
    val starts = 0 +: runs.map(_.end)
    val gaps =
      starts.zip(runs.map(_.start) :+ page.length).map((from, to) => page.substring(from, to))
    val encodedRuns = runs.map(run => decodedRun(run.matched))
    gaps.map(encoded(_, Set.empty)).zipAll(encodedRuns, "", "").map(_ + _).mkString

  /** A run of escapes decoded as UTF-8 and encoded again, or as it is, in upper case, if it is not
    * UTF-8.
    */
  private def decodedRun(run: String): String =
    val bytes = run.split('%').toVector.drop(1).map(h => Integer.parseInt(h, HexRadix).toByte)
    Try(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toArray)).toString)
      .fold(_ => run.toUpperCase(Locale.ROOT), encoded(_, AddressChars))

  /** A text with the characters `percentEncoded` names, and those of `also`, percent-encoded. */
  private def encoded(text: String, also: Set[Int]): String =
    text.codePoints.toArray.toVector.map { cp =>
      val char = Character.toString(cp)
      if cp > AsciiControl && cp < AsciiDelete && cp != '%' && !also(cp) &&
        !UnsafeInUrl.matcher(char).matches()
      then char
      else
        char
          .getBytes(StandardCharsets.UTF_8)
          .map(b => "%%%02X".formatLocal(Locale.ROOT, b & ByteMask))
          .mkString
    }.mkString

  /** An http or https address that a comment can carry as it is: `None` for any other. */
  def externalUrl(address: String): Option[String] =
    Option.when(SafeUrl.matcher(address).matches())(address)

  /** Text for a comment that Markdown also reads as plain: no link, tag or emphasis syntax. */
  private def safe(text: String): String =
    ScalaText
      .comment(text)
      .replace("[", "&#91;")
      .replace("]", "&#93;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("*", "&#42;")
      .replace("__", "_&#95;")
