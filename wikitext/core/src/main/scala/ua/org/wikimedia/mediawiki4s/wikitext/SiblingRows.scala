package ua.org.wikimedia.mediawiki4s.wikitext

/** Finds the lists of siblings of a page whose text it may show. */
private[wikitext] object SiblingRows:

  /** Those right in `node`, one of `document`. The name of a template's argument is none, and
    * neither is a default of a parameter after the first.
    */
  def inside(document: Document, node: Node): Vector[Vector[Node]] = node match
    case call: Node.Template =>
      val isFunction = TemplateNames.isFunction(document.source, call, document.syntax)
      val first = Option.when(isFunction)(call.name.nodes).toVector
      first ++ call.arguments.map(shown(_, isFunction))
    case Node.Parameter(_, _, defaults)    => defaults.take(1).map(shown(_, isWhole = true))
    case Node.Extension(_, _, _, children) => Vector(children)
    case link: Node.Link                   => link.parts.map(_.nodes)
    case _                                 => Vector.empty

  /** The value of an argument; a function and a parameter take it with its name when it `isWhole`.
    */
  private def shown(argument: Argument, isWhole: Boolean): Vector[Node] =
    argument.name.filter(_ => isWhole) match
      case Some(name) =>
        val equals = Node.Text(Span(name.span.end, argument.value.span.start))
        (name.nodes :+ equals) ++ argument.value.nodes
      case None => argument.value.nodes
