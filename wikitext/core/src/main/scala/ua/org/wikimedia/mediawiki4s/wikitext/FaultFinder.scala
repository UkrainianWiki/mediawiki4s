package ua.org.wikimedia.mediawiki4s.wikitext

/** Finds what is broken in a page by the tree that the parser made: what never closed is text
  * there. The links are still text in that tree, so a page whose links nobody asks for is read
  * once.
  */
private[wikitext] object FaultFinder:

  /** The faults of `page`, in the order of the text. */
  def in(page: Document): Vector[Fault] =
    val nodes = page.allWithoutLinks.toVector
    val tags = TagFaults(page, nodes)
    val rows = page.nodesWithoutLinks +: nodes.flatMap(rowsIn(_, tags))
    val found = tags.faults ++ SwallowedCallFaults.in(page, tags) ++
      rows.flatMap(BracketFaults.in(page.source, _)) ++ DoubledParameterFaults.in(page)
    found.sortBy(_.span.start)

  /** The lists of siblings right in `node`: each name and value of a call, and the content of a
    * heading or a tag. A tag that took the end of another cuts the calls where it begins and ends,
    * so what it holds tells nothing until it is mended.
    */
  private def rowsIn(node: Node, tags: TagFaults): Iterator[Vector[Node]] = node match
    case Node.Template(_, name, arguments) => rowsOf(name, arguments)
    case Node.Parameter(_, name, defaults) => rowsOf(name, defaults)
    case tag: Node.Extension               =>
      Option.when(!tags.isUnclosed(tag))(tag.children).iterator
    case Node.Heading(_, _, _, children) => Iterator.single(children)
    case _                               => Iterator.empty

  private def rowsOf(name: Part, arguments: Vector[Argument]): Iterator[Vector[Node]] =
    Iterator.single(name.nodes) ++ arguments.iterator.flatMap: argument =>
      argument.name.iterator.map(_.nodes) ++ Iterator.single(argument.value.nodes)
