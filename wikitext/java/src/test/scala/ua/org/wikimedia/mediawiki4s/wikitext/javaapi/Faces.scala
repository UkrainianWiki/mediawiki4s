package ua.org.wikimedia.mediawiki4s.wikitext.javaapi

import java.util.List as JavaList

import scala.jdk.CollectionConverters.*
import scala.jdk.OptionConverters.*

import ua.org.wikimedia.mediawiki4s.wikitext as own
import ua.org.wikimedia.mediawiki4s.wikitext.{Document, TemplateCall}

/** Nodes, calls and the rest of a page as lines of text, the same for the Scala face and the one
  * for Java, so that two readings can be compared. A node tells what it holds by its kind and its
  * place, not by what that holds in turn, so no depth takes stack.
  */
object Faces:

  private def at(span: own.Span): String = s"${span.start}-${span.end}"
  private def at(span: Span): String = s"${span.start}-${span.end}"

  // The Scala face

  private def brief(node: own.Node): String =
    val kind = node match
      case _: own.Node.Template => "Call"
      case other                => other.productPrefix
    s"$kind ${at(node.span)}"

  private def of(part: own.Part): String =
    s"part ${at(part.span)} ${part.nodes.map(brief)}"

  private def of(argument: own.Argument): String =
    s"argument ${argument.name.map(of)} ${of(argument.value)}"

  def of(node: own.Node): String =
    val held = node match
      case own.Node.Template(_, name, arguments)         => s"${of(name)} ${arguments.map(of)}"
      case own.Node.Parameter(_, name, defaults)         => s"${of(name)} ${defaults.map(of)}"
      case own.Node.Extension(_, tag, content, children) =>
        s"$tag ${content.map(at)} ${children.map(brief)}"
      case own.Node.Heading(_, level, number, children) =>
        s"$level $number ${children.map(brief)}"
      case own.Node.Link(_, target, parts) => s"${of(target)} ${parts.map(of)}"
      case _                               => ""
    s"${brief(node)} $held"

  def of(call: TemplateCall): String =
    s"${of(call.node)} ${call.name} ${call.title} ${call.isFunction} ${call.isCallable} " +
      call.values.toVector

  def of(page: Document): Vector[String] =
    page.nodes.map(brief) ++ page.all.map(of) ++ page.templates.map(of) ++
      page.links.map(link => s"${of(link)} ${page.target(link)}") ++
      page.categories.map(it => s"category ${it.name.value} ${it.sortKey} ${of(it.node)}") ++
      page.tables.map(of) ++ within(page.lists)(_.items.flatMap(_.lists)).map(of) ++
      page.webLinks.map(of) ++ page.tags.map(of) ++ page.emphasis.map(of)

  private def of(cell: own.TableCell): String =
    s"cell ${at(cell.span)} ${at(cell.content)} ${at(cell.attributes)} ${cell.isHeader} " +
      s"${cell.rowspan} ${cell.colspan} ${cell.text} ${cell.words} ${cell.tables.map(t => at(t.span))}"

  private def of(table: own.Table): String =
    val rows = table.rows.map(it => s"${at(it.span)} ${at(it.attributes)} ${it.cells.map(of)}")
    val grid = table.grid.rows.map(_.map(it => s"${at(it.cell.span)} ${it.isCovered}"))
    val columns = headings(table.rows.headOption.fold(Vector.empty)(_.cells.map(_.words)))
      .map(table.column(_).map(_.map(of)))
    val records = table.records.map(_.map(_.toVector.map((name, cell) => s"$name ${of(cell)}")))
    s"table ${table.isHtml} ${at(table.span)} ${at(table.attributes)} ${table.caption.map(of)} $rows " +
      s"${table.loose.map(at)} ${table.section.map(of)} $grid " +
      s"${table.grid.isWhole} ${table.grid.lack.map(it => FacesSpec.constant(it.toString))} " +
      s"$columns $records"

  private def of(one: own.Emphasis): String =
    s"emphasis ${at(one.span)} ${at(one.content)} ${one.isBold} ${one.isItalic}"

  private def of(tag: own.HtmlTag): String =
    s"tag ${at(tag.span)} ${tag.name} ${tag.isEnd} ${tag.attributes.toVector} " +
      s"${tag.end.map(end => at(end.span))}"

  private def of(link: own.WebLink): String =
    s"web ${at(link.span)} ${at(link.address)} ${link.label.map(at)} ${link.isBare} " +
      s"${link.target} ${link.words}"

  private def of(list: own.WikiList): String =
    val items = list.items.map: it =>
      s"item ${at(it.span)} ${at(it.content)} ${it.isTerm} ${it.text} ${it.words} " +
        it.lists.map(under => at(under.span))
    s"list ${list.isHtml} ${at(list.span)} ${FacesSpec.constant(list.kind.toString)} $items"

  /** Some headings to ask for, and one that no table has. */
  private def headings(words: Vector[String]): Vector[String] = words.distinct.take(5) :+ "none"

  /** `all` and those that `under` gives of them, at any depth; none takes stack. */
  private def within[A](all: Vector[A])(under: A => Vector[A]): Vector[A] =
    Iterator.iterate(all)(_.flatMap(under)).takeWhile(_.nonEmpty).flatten.toVector

  // The face for Java

  private def brief(node: Node): String =
    s"${node.getClass.getSimpleName} ${at(node.span)}"

  private def of(part: Node.Part): String =
    s"part ${at(part.span)} ${part.nodes.asScala.toVector.map(brief)}"

  private def of(argument: Node.Argument): String =
    s"argument ${argument.name.toScala.map(of)} ${of(argument.value)}"

  private def all(arguments: JavaList[Node.Argument]): Vector[String] =
    arguments.asScala.toVector.map(of)

  def of(node: Node): String =
    val held = node match
      case call: Node.Call           => s"${of(call.name)} ${all(call.arguments)}"
      case parameter: Node.Parameter => s"${of(parameter.name)} ${all(parameter.defaults)}"
      case tag: Node.Extension       =>
        s"${tag.tag} ${tag.content.toScala.map(at)} ${tag.children.asScala.toVector.map(brief)}"
      case heading: Node.Heading =>
        s"${heading.level} ${heading.number.toScala} " +
          heading.children.asScala.toVector.map(brief)
      case link: Node.Link => s"${of(link.target)} ${link.parts.asScala.toVector.map(of)}"
      case _: (Node.Text | Node.Comment | Node.Ignored) => ""
    s"${brief(node)} $held"

  def of(call: Template): String =
    s"${of(call.node)} ${call.name} ${call.title.toScala} ${call.isFunction} ${call.isCallable} " +
      call.values.asScala.toVector

  def of(page: Page): Vector[String] =
    page.nodes.asScala.toVector.map(brief) ++ page.all.iterator.asScala.map(of) ++
      page.templates.asScala.map(of) ++
      page.links.asScala.map(link => s"${of(link)} ${page.target(link)}") ++
      page.categories.asScala.map(it =>
        s"category ${it.name} ${it.sortKey.toScala} ${of(it.link)}"
      ) ++ page.tables.asScala.map(of) ++
      within(page.lists.asScala.toVector)(_.items.asScala.toVector.flatMap(_.lists.asScala))
        .map(of) ++ page.webLinks.asScala.map(of) ++ page.tags.asScala.map(of) ++
      page.emphasis.asScala.map(of)

  private def of(cell: TableCell): String =
    s"cell ${at(cell.span)} ${at(cell.content)} ${at(cell.attributes)} ${cell.isHeader} " +
      s"${cell.rowspan} ${cell.colspan} ${cell.text} ${cell.words} " +
      cell.tables.asScala.toVector.map(t => at(t.span))

  private def of(table: Table): String =
    val rows = table.rows.asScala.toVector.map: it =>
      s"${at(it.span)} ${at(it.attributes)} ${it.cells.asScala.toVector.map(of)}"
    val grid = table.grid.rows.asScala.toVector
      .map(_.asScala.toVector.map(it => s"${at(it.cell.span)} ${it.isCovered}"))
    val first = table.rows.asScala.headOption.fold(Vector.empty)(_.cells.asScala.toVector)
    val columns = headings(first.map(_.words))
      .map(table.column(_).toScala.map(_.asScala.toVector.map(of)))
    val records = table.records.toScala.map(
      _.asScala.toVector.map(_.cells.asScala.toVector.map((name, cell) => s"$name ${of(cell)}"))
    )
    s"table ${table.isHtml} ${at(table.span)} ${at(table.attributes)} ${table.caption.toScala.map(of)} $rows " +
      s"${table.loose.asScala.toVector.map(at)} ${table.section.toScala.map(of)} $grid " +
      s"${table.grid.isWhole} ${table.grid.lack.toScala.map(_.name)} " +
      s"$columns $records"

  /** The tables, lists and items of a page, which are equal only when they are the same. */
  def listsAndTables(page: Page): Vector[Piece] =
    val lists =
      within(page.lists.asScala.toVector)(_.items.asScala.toVector.flatMap(_.lists.asScala))
    page.tables.asScala.toVector ++ lists ++ lists.flatMap(_.items.asScala)

  private def of(one: Emphasis): String =
    s"emphasis ${at(one.span)} ${at(one.content)} ${one.isBold} ${one.isItalic}"

  private def of(tag: HtmlTag): String =
    s"tag ${at(tag.span)} ${tag.name} ${tag.isEnd} ${tag.attributes.asScala.toVector} " +
      s"${tag.end.toScala.map(end => at(end.span))}"

  private def of(link: WebLink): String =
    s"web ${at(link.span)} ${at(link.address)} ${link.label.toScala.map(at)} ${link.isBare} " +
      s"${link.target} ${link.words.toScala}"

  private def of(list: WikiList): String =
    val items = list.items.asScala.toVector.map: it =>
      s"item ${at(it.span)} ${at(it.content)} ${it.isTerm} ${it.text} ${it.words} " +
        it.lists.asScala.toVector.map(under => at(under.span))
    s"list ${list.isHtml} ${at(list.span)} ${list.kind.name} $items"
