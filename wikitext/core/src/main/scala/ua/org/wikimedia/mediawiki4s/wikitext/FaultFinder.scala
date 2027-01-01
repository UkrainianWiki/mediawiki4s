package ua.org.wikimedia.mediawiki4s.wikitext

/** Finds what is broken in a page by the tree that the parser made: what never closed is text
  * there. The links are still text in that tree, so a page whose links nobody asks for is read
  * once.
  */
private[wikitext] object FaultFinder:

  /** The faults of `page`, in the order of the text. */
  def in(page: Document): Vector[Fault] =
    val nodes = page.allWithoutLinks.toVector
    val rows = page.nodesWithoutLinks +: nodes.flatMap(rowsIn)
    val brackets = rows.flatMap(BracketFaults.in(page.source, _))
    (brackets ++ TagFaults(page, nodes).faults).sortBy(_.span.start)

  /** The lists of siblings right in `node`: each name and value of a call, and the content of a
    * heading or a tag.
    */
  private def rowsIn(node: Node): Iterator[Vector[Node]] = node match
    case Node.Template(_, name, arguments) => rowsOf(name, arguments)
    case Node.Parameter(_, name, defaults) => rowsOf(name, defaults)
    case Node.Extension(_, _, _, children) => Iterator.single(children)
    case Node.Heading(_, _, _, children)   => Iterator.single(children)
    case _                                 => Iterator.empty

  private def rowsOf(name: Part, arguments: Vector[Argument]): Iterator[Vector[Node]] =
    Iterator.single(name.nodes) ++ arguments.iterator.flatMap: argument =>
      argument.name.iterator.map(_.nodes) ++ Iterator.single(argument.value.nodes)
