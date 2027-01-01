package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.HexFormat

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, Attributes, HtmlAttributes}
import ua.org.wikimedia.mediawiki4s.wikitext.html.styles.TemplateStyles.*

/** Reads the tags `<templatestyles>` of one page, as MediaWiki's extension TemplateStyles does. */
final private[html] class TemplateStyles(page: TagPage, titles: Titles, sheets: StyleSheets):

  /** The styles of the page as they stand in it, by their keys. */
  private var written = Map.empty[String, String] // scalafix:ok DisableSyntax.var

  /** The names of the texts whose revisions are not known. */
  private val hashes = mutable.HashMap.empty[String, String]

  /** How much was read and written for the styles of the page. */
  private var done = 0L // scalafix:ok DisableSyntax.var

  /** Gives back the state of now: what was told of a style that is forgotten is told again. */
  def undo(): () => Unit =
    val known = written
    () => written = known

  def read(tag: Tag): Shown =
    val attributes = Attributes.of(tag).map(one => one.name -> one.value).toMap
    def valueOf(name: String) = attributes.get(name).map(Php.trimmed).filter(_.nonEmpty)
    val wrapper = valueOf("wrapper").map(text => text -> sheets.wrapper(text))
    if valueOf("src").isEmpty then error("missing-src")
    else if wrapper.exists((_, selector) => selector.isEmpty) then error("invalid-wrapper")
    else
      attributes
        .get("src")
        .flatMap(titles.read(_, Namespace.Template))
        .filter(title => title.interwiki.isEmpty && title.text.value.nonEmpty) match
        case None        => error("invalid-src")
        case Some(title) =>
          of(title, wrapper.flatMap((text, selector) => selector.map(text -> _)))

  private def of(title: Title, wrapper: Option[(String, StyleWrapper)]): Shown =
    val name = titles.pageTitle(title).value
    page.source(title) match
      case None                     => Shown.NotKnown(titles.pageTitle(title))
      case Some(PageAnswer.Missing) => error("bad-src-missing", name, page.escaped(name))
      // A source does not tell what kind of page it is.
      case Some(PageAnswer.Found(_, _)) if !name.endsWith(Ending) =>
        error("bad-src", name, page.escaped(name), page.message("content-model-wikitext"))
      case Some(PageAnswer.Found(css, revision)) =>
        val ofText = revision.fold(hashes.getOrElseUpdate(name, sha1(css)))(id => s"r${id.value}")
        val key = ofText + wrapper.fold("")((text, _) => s"/mw-parser-output/$text")
        val inside = written.getOrElse(
          key, {
            if done > page.mostBytes then page.tooMuch()
            else
              val style = sheets.filtered(key, css, wrapper.map((_, selector) => selector))
              val text =
                if style == FilteredStyle.TooLong then page.tooMuch()
                else commentOf(name, revision, style.errors) + style.css.getOrElse(Refused)
              done += css.length.max(text.length)
              text
          }
        )
        written = written.updated(key, inside)
        val attribute = Attribute(ByKey, s"TemplateStyles:$key")
        Shown.Style(s"<style${HtmlAttributes.written(Vector(attribute))}>", inside)

  private def error(key: String, values: String*): Shown =
    Shown.Error(page.message(s"templatestyles-$key", values*))

  /** Tells what is wrong in the style sheet `name`, in signs that end no comment and no tag. */
  private def commentOf(
      name: String,
      revision: Option[RevisionId],
      errors: Vector[StyleError]
  ): String =
    if errors.isEmpty then ""
    else
      val all = errors.map(textOf)
      val told =
        if all.size == 1 then s"* ${all.head}\n"
        else s"<ul>\n${all.map(one => s"<li>\n$one\n</li>\n").mkString}</ul>\n"
      val id = revision.fold("")(_.value.toString)
      val text = page.message("templatestyles-errorcomment", name, id, told)
      s"/*\n${Php.trimmed(Alike.in(text))}\n*/\n"

  private def textOf(error: StyleError): String =
    if error.message != TooLarge then page.message(error.message, error.values*)
    else
      page.message(TooLarge, error.values.take(1) :+ page.message("size-kilobytes", MostKilobytes)*)

private[html] object TemplateStyles:

  /** What stands for a tag. */
  enum Shown:

    /** The start tag of a `<style>`, and what is in it. */
    case Style(opening: String, css: String)

    /** The wikitext of a message in its place. */
    case Error(message: String)

    /** Nothing, since the source does not know the page. */
    case NotKnown(title: PageTitle)

  /** `texts`, whose tags are repaired, with a link in place of each style that stands before it, in
    * the same text or in one before (`DeduplicateStylesText`).
    */
  def withoutRepeated(texts: Vector[String]): Vector[String] =
    val seen = mutable.HashSet.empty[String]
    texts.map(withoutRepeated(_, seen))

  private def withoutRepeated(html: String, seen: mutable.HashSet[String]): String =
    val out = StringBuilder()
    @tailrec def from(at: Int): String =
      val start = html.indexOf(Opening, at)
      if start < 0 then out.append(html.substring(at)).toString
      else
        val keyStart = start + Opening.length
        val keyEnd = html.indexOf('"', keyStart)
        val end = html.indexOf(Closing, keyEnd) + Closing.length
        // The key is written in the address with its codes, as MediaWiki does.
        val key = html.substring(keyStart, keyEnd)
        out ++= html.substring(at, start)
        if seen.add(key) then out ++= html.substring(start, end)
        else
          val address = Urls.percent(key, "-_.~;@$!*(),/:").replace("%20", "+")
          out ++= s"""<link rel="mw-deduplicated-inline-style" href="mw-data:$address" />"""
        from(end)
    from(0)

  private def sha1(text: String): String =
    HexFormat.of.formatHex(MessageDigest.getInstance("SHA-1").digest(text.getBytes(UTF_8)))

  /** Of the pages of a wiki those whose names end so are taken for style sheets. */
  private val Ending = ".css"

  private val ByKey = "data-mw-deduplicate"
  private val Opening = s"<style $ByKey=\""
  private val Closing = "</style>"

  private val Refused = "/* Fatal error, no CSS will be output */"
  private val TooLarge = "templatestyles-size-exceeded"
  private val MostKilobytes = "100"

  /** Characters that look like those that mean something. */
  private val Alike = Escaping.Replacements(
    "*" -> "•",
    "-" -> "‐",
    "<" -> "⧼",
    ">" -> "⧽",
    "\u007f" -> "\ufffd"
  )
