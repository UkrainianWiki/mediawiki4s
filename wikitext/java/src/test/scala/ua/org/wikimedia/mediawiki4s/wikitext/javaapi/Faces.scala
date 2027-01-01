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
      page.categories.map(it => s"category ${it.name.value} ${it.sortKey} ${of(it.node)}")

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
      page.categories.asScala.map(it => s"category ${it.name} ${it.sortKey.toScala} ${of(it.link)}")
