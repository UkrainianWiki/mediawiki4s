package ua.org.wikimedia.mediawiki4s.wikitext.tools

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*

/** Our answers to the probes of `cases/runs.jsonl` in `parser-features/`, what a program does with
  * a page: the counterpart of the programs in `programs/` there, by the same rules.
  */
final class OurRuns(wiki: Answers):

  /** The answer to a probe under its key, `cannot` for a row for which we have nothing to call, or
    * why it `failed`.
    */
  def of(line: ujson.Value): ujson.Obj =
    val answer = ujson.Obj("id" -> line("id"))
    try
      val page = Wikitext.parse(line("text").str, wiki.site.syntax)
      line("row").str match
        case "tree"             => answer("tree") = elements(page, page.nodes)
        case "tables"           => answer("tables") = tables(expanded(line))
        case "lists"            => answer("lists") = lists(expanded(line))
        case "weblinks"         => answer("weblinks") = webLinks(expanded(line))
        case "tags"             => answer("tags") = tags(expanded(line))
        case "emphasis"         => answer("emphasis") = emphasis(expanded(line))
        case "read"             => answer("value") = read(callOf(page, line), line("name").str)
        case "change" | "stays" => answer("text") = edited(page, line)
        case row                => answer("cannot") = row
    catch case NonFatal(thrown) => answer("failed") = thrown.toString
    answer

  private def callOf(page: Document, line: ujson.Value): TemplateCall =
    val name = line("call").str
    page
      .templates(name)
      .headOption
      .getOrElse(throw IllegalArgumentException(s"the page has no call of $name"))

  private def read(call: TemplateCall, name: String): ujson.Value =
    call.value(name).fold(ujson.Null)(ujson.Str(_))

  private def edited(page: Document, line: ujson.Value): String =
    val call = callOf(page, line)
    val set = line.obj.get("set").toVector.flatMap(_.obj).map((name, to) => call.set(name, to.str))
    val removed = line.obj.get("remove").toVector.flatMap(_.arr).map(name => call.remove(name.str))
    page.edited(set ++ removed)

  /** The page with its templates expanded, as the README says to do for the tables that they make.
    */
  private def expanded(line: ujson.Value): Document =
    val page = PageCase.of(line)
    val expander =
      Expander(wiki.site, page.source(wiki.site.syntax), Limits.Default, OurAnswers.Modules)
    val made = expander.expand(PageTitle(page.title), page.text, wiki.at, PageState.Unsaved)
    Wikitext.parse(made.text, wiki.site.syntax)

  private def tables(page: Document): ujson.Value =
    def of(table: Table): ujson.Value =
      ujson.Arr.from(table.rows.map(row => ujson.Arr.from(row.cells.map(_.words))))
    ujson.Arr.from(page.tables.map(of))

  /** The items in the order of the page, each before those of the lists under it. */
  private def lists(page: Document): ujson.Value =
    def of(list: WikiList, level: Int): Vector[ujson.Value] =
      list.items.flatMap: item =>
        ujson.Arr(tagOf(list.kind, item), level, item.words) +:
          item.lists.flatMap(of(_, level + 1))
    ujson.Arr.from(page.lists.flatMap(of(_, 1)))

  private def tagOf(kind: ListKind, item: ListItem): String = kind match
    case ListKind.Bullets     => "ul"
    case ListKind.Numbers     => "ol"
    case ListKind.Definitions => if item.isTerm then "dt" else "dd"

  private def webLinks(page: Document): ujson.Value =
    ujson.Arr.from(page.webLinks.map: link =>
      ujson.Arr(link.target, link.words.fold(ujson.Null)(ujson.Str(_))))

  private def tags(page: Document): ujson.Value =
    def of(tag: HtmlTag) =
      ujson.Obj.from(tag.attributes.map((name, value) => name -> ujson.Str(value)))
    ujson.Arr.from(page.tags.filterNot(_.isEnd).map(tag => ujson.Arr(tag.name, of(tag))))

  /** Each text as the page writes it, twice where it is both. */
  private def emphasis(page: Document): ujson.Value =
    def of(one: Emphasis) =
      Vector("bold" -> one.isBold, "italic" -> one.isItalic).collect:
        case (kind, true) => ujson.Arr(kind, page.text(one.content))
    ujson.Arr.from(page.emphasis.flatMap(of))

  private def elements(page: Document, nodes: Vector[Node]): ujson.Arr =
    ujson.Arr.from(nodes.flatMap(element(page, _)))

  /** A node as one element with those in it, or only these where it is none itself. */
  private def element(page: Document, node: Node): Vector[ujson.Value] =
    def one(kind: String, name: ujson.Value, inside: Vector[Node]) =
      Vector(ujson.Obj("kind" -> kind, "name" -> name, "children" -> elements(page, inside)))
    def written(part: Part) = ujson.Str(page.text(part.span))
    node match
      case call: Node.Template =>
        one(
          "template",
          written(call.name),
          (call.name +: call.arguments.flatMap(parts)).flatMap(_.nodes)
        )
      case parameter: Node.Parameter =>
        val inside = parameter.name +: parameter.defaults.flatMap(parts)
        one("parameter", written(parameter.name), inside.flatMap(_.nodes))
      case tag: Node.Extension   => one("tag", tag.tag, tag.children)
      case _: Node.Comment       => one("comment", ujson.Null, Vector.empty)
      case heading: Node.Heading => one("heading", heading.level.toString, heading.children)
      case link: Node.Link       =>
        one("link", page.target(link), (link.target +: link.parts).flatMap(_.nodes))
      case _ => Vector.empty

  private def parts(argument: Argument) =
    argument.name.toVector :+ argument.value
