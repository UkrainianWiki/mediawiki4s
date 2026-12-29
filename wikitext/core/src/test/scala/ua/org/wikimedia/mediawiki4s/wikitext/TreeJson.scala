package ua.org.wikimedia.mediawiki4s.wikitext

import Node.*

/** Nodes as JSON, short enough to read in a test and to compare with MediaWiki's own tree: a text
  * is a string (neighbours joined, empty ones left out), any other node an array that begins with
  * its kind.
  */
object TreeJson:

  def of(source: String, nodes: Vector[Node]): ujson.Arr =
    val values = nodes.foldLeft(Vector.empty[ujson.Value]): (done, node) =>
      (done.lastOption, json(source, node)) match
        case (_, ujson.Str(""))                         => done
        case (Some(ujson.Str(before)), ujson.Str(text)) => done.init :+ ujson.Str(before + text)
        case (_, value)                                 => done :+ value
    ujson.Arr.from(values)

  private def json(source: String, node: Node): ujson.Value = node match
    case Text(span)                   => ujson.Str(span.in(source))
    case Comment(span)                => ujson.Arr("comment", span.in(source))
    case Ignored(span)                => ujson.Arr("ignore", span.in(source))
    case Template(_, name, arguments) =>
      ujson.Arr("template", part(source, name), all(source, arguments))
    case Parameter(_, name, defaults) =>
      ujson.Arr("tplarg", part(source, name), all(source, defaults))
    case Extension(span, tag, content, _) =>
      ujson.Arr("ext", tag, span.in(source), orNull(content.map(it => ujson.Str(it.in(source)))))
    case Heading(_, level, _, children) => ujson.Arr("h", level, of(source, children))
    case Link(span, _, _)               => ujson.Arr("link", span.in(source))

  private def part(source: String, part: Part): ujson.Value = of(source, part.nodes)

  private def all(source: String, arguments: Vector[Argument]): ujson.Value =
    ujson.Arr.from(
      arguments.map(argument =>
        ujson.Arr(orNull(argument.name.map(part(source, _))), part(source, argument.value))
      )
    )

  private def orNull(value: Option[ujson.Value]): ujson.Value = value.getOrElse(ujson.Null)
