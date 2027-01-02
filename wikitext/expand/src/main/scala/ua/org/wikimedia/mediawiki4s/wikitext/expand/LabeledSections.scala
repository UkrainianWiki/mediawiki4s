package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.regex.Pattern

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.title.{PageTitle, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.{Document, Wikitext}

import PartTags.Extension

/** The functions of the extension LabeledSectionTransclusion, which put in a part of a page:
  * `{{#lst:page|name}}` what stands between `<section begin=name/>` and `<section end=name/>`,
  * `{{#lstx:page|name|other}}` all but that, and `{{#lsth:page|heading|next}}` what stands under a
  * heading.
  */
private[wikitext] object LabeledSections:

  /** The words of the extension's tag in a language, beside the English ones. */
  final private case class Words(tag: String, begin: String, end: String)

  private val English = Words("section", "begin", "end")

  /** `HOOK_TRANSLATION` of the extension. */
  private val OfLanguages = Map(
    "de" -> Words("abschnitt", "anfang", "ende"),
    "he" -> Words("קטע", "התחלה", "סוף"),
    "pt" -> Words("trecho", "começo", "fim")
  )

  private def wordsOf(language: String): Vector[Words] =
    English +: OfLanguages.get(language).toVector

  /** The names of the tag in a wiki whose language is `language`, in lower case. */
  def tags(language: String): Set[String] = wordsOf(language).map(_.tag).toSet

  /** The languages that have a name of their own for the tag. */
  val languages: Set[String] = OfLanguages.keySet

  /** What `\s` is in a pattern of PHP. */
  private val Space = " \t\n\u000b\f\r"

  private val LowestLevel = 6

  /** The arguments of `#lst` and `#lsth`, and of `#lstx`. */
  private val Begin = 1
  private val EndOfPart = 2
  private val Other = 2
  private val EndOfRest = 3

  /** MediaWiki takes no longer name of a part, in bytes. */
  private val LongestName = 2048

  private[expand] val ById: Map[String, FunctionCall => Result] = Map(
    "lst" -> (call => Result.Text(ofPage(call)(part))),
    "lstx" -> (call => Result.Text(ofPage(call)(allBut)))
  )

  /** `#lsth`, whose arguments MediaWiki gives ready. */
  private[expand] val UnderHeading: Map[String, PlainCall => Result] = Map("lsth" -> underHeading)

  /** What `made` gives of the page that `call` names, or the whole page when it names nothing else
    * (`LabeledSectionTransclusion::setupPfunc12`).
    */
  private def ofPage(call: FunctionCall)(made: (FunctionCall, Opened) => String): String =
    titleOf(call.run, call.first).fold(""): title =>
      val run = call.run
      val name = run.titles.pageTitle(title)
      if call.frame.isOpen(name) then
        Marks.errorSpan(run.notice("parser-template-loop-warning", name.value))
      else
        reached(run, title, name) match
          case Left(link)              => link
          case Right((page, document)) =>
            val frame =
              call.frame.called(document.source, page, Vector.empty, startsLine = false)
            if call.has(Begin) then
              made(call, Opened(frame, document, run.partTags(page, document)))
            else frame.called(document.nodesWithoutLinks.iterator)

  /** The page of this wiki that `text` names. */
  private def titleOf(run: Run, text: String): Option[Title] =
    run.titles.read(text).filter(_.interwiki.isEmpty)

  /** The page that `title` leads to, or else a link to it. */
  private def reached(
      run: Run,
      title: Title,
      name: PageTitle
  ): Either[String, (PageTitle, Document)] =
    // `#a` is the title of no page.
    val found =
      if name.value.isEmpty then Reached(name, None) else run.pages.template(title, name)
    found.page
      .map(found.name -> _)
      .toRight:
        if name.value.nonEmpty then run.missing(name)
        s"[[${name.value}]]"

  /** What stands between each begin and the end after it, one after another; without a name for the
    * begin all before the first end (`pfuncIncludeObj`).
    */
  private def part(call: FunctionCall, page: Opened): String =
    val begin = call(Begin)
    between(begin, endOf(call, EndOfPart, begin), page): (begins, ends) =>
      @tailrec def from(at: Int): Unit =
        // The tag that begins a part is in it, with what it holds.
        val start = if begin.isEmpty then Some(at) else page.find(begins, at)
        start.flatMap(page.putUntil(ends, _)) match
          case Some(last) if begin.nonEmpty => from(last + 1)
          case _                            => ()
      from(0)

  /** All but what stands between each begin and the end after it, with another text in place of
    * each (`pfuncExcludeObj`).
    */
  private def allBut(call: FunctionCall, page: Opened): String =
    val begin = call(Begin)
    val other = call(Other)
    between(begin, endOf(call, EndOfRest, begin), page): (begins, ends) =>
      @tailrec def from(at: Int): Unit =
        page.putUntil(begins, at) match
          case None        => ()
          case Some(start) =>
            page.put(other)
            page.find(ends, start) match
              case None       => ()
              case Some(last) =>
                page.putInside(last)
                from(last + 1)
      from(0)

  /** The argument `at` of `call`, or `begin` when it has none. */
  private def endOf(call: FunctionCall, at: Int, begin: String): String =
    if call.has(at) then call(at) else begin

  /** What `make` puts in of `page`, given the tags called `begin` and `end`. */
  private def between(begin: String, end: String, page: Opened)(
      make: (Pattern, Pattern) => Unit
  ): String =
    if !isTooLong(begin) && !isTooLong(end) then
      make(page.boundary(_.begin, begin), page.boundary(_.end, end))
    page.text

  /** What stands under the heading that `call` names, or before all of them, up to the next one or
    * the one that it names as the end (`pfuncIncludeHeading`). MediaWiki reads it twice: first by
    * itself, and then as the text that a template gives to the call.
    */
  private def underHeading(call: PlainCall): Result =
    val run = call.run
    titleOf(run, call.first).fold(Result.Text("")): title =>
      reached(run, title, run.titles.pageTitle(title)) match
        case Left(link)              => Result.Text(link)
        case Right((page, document)) =>
          val name = call(Begin)
          val headings = run.headings(page, document.source)
          val heading =
            if name.isEmpty then Some(HeadingLines.Found(0, LowestLevel, 0))
            else headings.named(name, 0)
          heading.fold(Result.Text("")): found =>
            val next = Some(call(EndOfPart))
              .filter(_.nonEmpty)
              .flatMap(headings.named(_, found.end))
              .map(_.start)
              .orElse(headings.ofLevel(found.level, found.end))
            val text = document.source.substring(found.end, endBefore(document.source, next))
            Result.PartOf(page, Php.trimmed(read(run, text)).replace("</section>", ""))

  /** The end of what stands in `text` before the line that begins at `next`. For MediaWiki that is
    * one place before it, and when there is none the last one of the text.
    */
  private def endBefore(text: String, next: Option[Int]): Int = next match
    case None     => text.length
    case Some(0)  => text.offsetByCodePoints(text.length, -1)
    case Some(at) => at - 1

  /** `text`, a part of a page, as it is when the page is put in another by itself. */
  private def read(run: Run, text: String): String =
    run.goesThrough(text.length)
    val document = Wikitext.parseTranscluded(text, run.site.syntax)
    Frame.root(run, document.source).called(document.nodesWithoutLinks.iterator)

  private def isTooLong(name: String): Boolean = Escaping.bytes(name) > LongestName

  /** A page that is open in `frame`, and the text that is made of it. MediaWiki sees only the tags
    * that the page itself has, not those that its calls give or that stand in a heading.
    */
  final private class Opened(frame: Frame, document: Document, tags: PartTags):
    private val run = frame.run
    private val words = wordsOf(run.site.general.lang)
    private val out = StringBuilder()

    def text: String = out.toString

    /** What the attributes of a tag have that is the `kind` of boundary of the part `name`. */
    def boundary(kind: Words => String, name: String): Pattern =
      val attribute = words.map(one => Pattern.quote(kind(one))).mkString("|")
      Pattern.compile(
        s"\\s(?i:$attribute)\\s*+=\\s*([\"']?)${Pattern.quote(name)}\\1(?:\\s|\\z)"
      )

    /** The place, from `at`, of the first tag that is `boundary`. */
    def find(boundary: Pattern, at: Int): Option[Int] =
      tags
        .from(at)
        // Past the limit of nodes no tag has its name.
        .takeWhile(_ => !run.isPastNodes)
        .collectFirst:
          case (place, tag) if sectionOf(tag).exists(isAt(boundary, _)) => place

    /** Puts in the nodes from `at` to the first tag that is `boundary`, and gives the place of that
      * one; all that is left when there is none.
      */
    def putUntil(boundary: Pattern, at: Int): Option[Int] =
      Iterator
        .range(at, tags.nodes.size)
        .find: place =>
          // Until then the limit of nodes is a bound.
          if run.isPastNodes then run.goesThrough(Run.Step)
          tags.tagAt(place).flatMap(sectionOf) match
            case Some(tag) =>
              val isHere = isAt(boundary, tag)
              if !isHere then putInside(tag)
              isHere
            case None =>
              put(frame.called(Iterator(tags.nodes(place))))
              false

    /** Puts in what the tag at `place` holds. */
    def putInside(place: Int): Unit =
      tags
        .tagAt(place)
        .foreach:
          case Extension.OfPart(tag) => putInside(tag)
          case Extension.Other(_)    => ()

    private def putInside(tag: Tag): Unit =
      tag.content.foreach: content =>
        run.goesThrough(content.length)
        val inside = Wikitext.parse(content, document.syntax)
        put(frame.reading(inside).called(inside.nodesWithoutLinks.iterator))

    /** Puts in `text`, no more of it than is needed to see that it has no room. */
    def put(text: String): Unit =
      run.goesThrough(text.length)
      val room = (run.limits.includeBytes + 1 - out.length).max(0)
      out ++= (if text.length <= room then text else text.substring(0, room.toInt))

    /** `tag` when it names a part. MediaWiki expands the pieces of any tag to see its name, which
      * counts for the limit of nodes.
      */
    private def sectionOf(tag: Extension): Option[Tag] = tag match
      case Extension.OfPart(written) =>
        Some(frame.read(written)).filter(_.name == written.name)
      case Extension.Other(hasContent) =>
        frame.read(if hasContent then PartTags.WithContent else PartTags.Empty): Unit
        None

    private def isAt(boundary: Pattern, tag: Tag): Boolean =
      run.goesThrough(tag.attributeText.length)
      // After `<section/a begin=b>` nothing is read.
      tag.attributeText.headOption.exists(Space.contains(_)) &&
      boundary.matcher(tag.attributeText).find()
