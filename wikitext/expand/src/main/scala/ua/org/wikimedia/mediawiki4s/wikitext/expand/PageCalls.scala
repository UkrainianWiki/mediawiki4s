package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.wikitext.{Document, Node, WikiSyntax}

/** What the calls of a page say that stand in its own text with nothing to expand in them, so that
  * a source can be asked about all of them at once.
  */
private[expand] object PageCalls:

  /** What follows the `:` in the calls of the function `id`, in their order. */
  def firstOf(id: String, document: Document): Vector[String] =
    document.readNodes
      .collect { case Node.Template(_, name, _) => name.nodes }
      .collect { case Vector(Node.Text(span)) => span.in(document.source) }
      .flatMap(first(id, _, document.syntax))
      .toVector

  private def first(id: String, name: String, syntax: WikiSyntax): Option[String] =
    Option(name.indexOf(':'))
      .filter(colon => colon > 0 && syntax.functionId(name.substring(0, colon)).contains(id))
      .map(colon => Php.trimmed(name.substring(colon + 1)))
