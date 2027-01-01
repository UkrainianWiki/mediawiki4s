package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.wikitext.*

/** What mediawiki4s has in its trees for the cases about trees of `parser-features/`, in the form
  * of `parser-features/parsers/README.md`, on a wiki of `syntax`.
  *
  * What other pages do not get of a page, and what they get alone, is read from the page as they
  * read it. Links to files and to other languages are links as any other here.
  */
final class OurTrees(syntax: WikiSyntax):

  import OurTrees.*

  def of(line: ujson.Value): ujson.Obj =
    val source = line("text").str
    val page = Wikitext.parse(source, syntax)
    val categories = page.categories.map(_.node).toSet
    val inPage = page.all.flatMap(element(page, categories, _))
    val transcluded = Wikitext.parseTranscluded(source, syntax)
    ujson.Obj(
      "id" -> line("id"),
      "tree" -> ujson.Arr.from(inPage ++ ofOthers(transcluded)),
      "back" -> (page.edited(Vector.empty) == source),
      "lacks" -> ujson.Arr("file", "language")
    )

  private def element(
      page: Document,
      categories: Set[Node.Link],
      node: Node
  ): Option[ujson.Obj] =
    def made(kind: String, fields: (String, ujson.Value)*) =
      Some(at(page.source, kind, node.span, fields*))
    node match
      case call: Node.Template =>
        made("template", "name" -> page.text(call.name.span), "args" -> arguments(page, call))
      case parameter: Node.Parameter =>
        val default = parameter.defaults.headOption.map(textOf(page, _))
        made(
          "parameter",
          "name" -> page.text(parameter.name.span),
          "default" -> default.fold(ujson.Null)(ujson.Str(_))
        )
      case tag: Node.Extension =>
        val content = tag.content.map(page.text)
        made("tag", "name" -> tag.tag, "content" -> content.fold(ujson.Null)(ujson.Str(_)))
      case _: Node.Comment       => made("comment")
      case heading: Node.Heading =>
        val title = titleOf(page, heading)
        made("heading", "level" -> heading.level, "title" -> title)
      case ignored: Node.Ignored if beginsWith(page, ignored, "<includeonly") =>
        made("includeonly")
      case link: Node.Link =>
        made(if categories(link) then "category" else "link", "target" -> page.target(link))
      case _ => None

  private def arguments(page: Document, call: Node.Template): ujson.Arr =
    val places = call.arguments.scanLeft(0)((n, one) => if one.name.isEmpty then n + 1 else n).tail
    ujson.Arr.from(call.arguments.zip(places).map { (one, place) =>
      ujson.Obj(
        "name" -> one.name.fold(place.toString)(name => page.text(name.span)),
        "value" -> page.text(one.value.span),
        "place" -> one.name.isEmpty
      )
    })

  /** The line of a heading without the comments and blanks behind it and without its marks: the
    * node has the line whole.
    */
  private def titleOf(page: Document, heading: Node.Heading): String =
    val hidden = heading.children.collect { case comment: Node.Comment => comment.span }
    val starts = heading.span.start +: hidden.map(_.end)
    val ends = hidden.map(_.start) :+ heading.span.end
    val line = starts.zip(ends).map((from, until) => page.text(Span(from, until))).mkString.trim
    line.substring(heading.level, line.length - heading.level).trim

  /** A `<noinclude>` with all that is in it, and the places of what stands in `<onlyinclude>`: all
    * outside is ignored, its tags too.
    */
  private def ofOthers(page: Document): Vector[ujson.Obj] =
    val ignored = page.all.collect { case node: Node.Ignored => node }.toVector
    val without = ignored.filter(beginsWith(page, _, "<noinclude")).map(_.span)
    val opened = ignored.map(_.span).filter(page.text(_).endsWith(Open)).map(_.end - Open.length)
    val closed =
      ignored.map(_.span).filter(page.text(_).startsWith(Close)).map(_.start + Close.length)
    without.map(at(page.source, "noinclude", _)) ++
      opened.zip(closed).map((from, until) => at(page.source, "onlyinclude", Span(from, until)))

object OurTrees:

  private val Open = "<onlyinclude>"
  private val Close = "</onlyinclude>"

  private def beginsWith(page: Document, node: Node, tag: String): Boolean =
    page.text(node.span).toLowerCase(Locale.ROOT).startsWith(tag)

  /** A default whole, with a `=` in it. */
  private def textOf(page: Document, default: Argument): String =
    page.text(Span(default.name.getOrElse(default.value).span.start, default.value.span.end))

  /** An element at `span`, counted in characters and not in units of UTF-16. */
  private def at(
      source: String,
      kind: String,
      span: Span,
      fields: (String, ujson.Value)*
  ): ujson.Obj =
    val places = Vector(span.start, span.end).map(source.codePointCount(0, _))
    ujson.Obj.from(
      Vector[(String, ujson.Value)]("kind" -> kind, "at" -> ujson.Arr.from(places)) ++ fields
    )
