package ua.org.wikimedia.mediawiki4s.wikitext

/** A run of nodes with nothing between them: a name, a value or a part of a link. */
final case class Part(span: Span, nodes: Vector[Node])

/** What follows a `|`: `name` is what stands before the `=`, `None` without one, and `value` the
  * rest.
  */
final case class Argument(name: Option[Part], value: Part)

/** A piece of a page's source as the parser reads it. New cases may be added in any release, so a
  * `match` needs a last `case _`. Until the first release that reads HTML tags and links to the
  * web, a case may get new fields too, such as the attributes of an [[Extension]]. So match a case
  * by its type and read its fields by their names, `case tag: Node.Extension => tag.content`; its
  * constructor, its `copy` and a pattern with all its fields may change.
  *
  * `==`, `hashCode` and `toString` call themselves for each level of nodes, so they are for small
  * trees only: a hostile page nests tens of thousands of nodes. [[Document.all]] walks any tree.
  */
enum Node:

  /** Text that is nothing else here. */
  case Text(span: Span)

  /** `<!-- … -->`. */
  case Comment(span: Span)

  /** What a page that is viewed does not take as text: `<noinclude>`, `<onlyinclude>` and their
    * closing tags, each a node of its own, and an `<includeonly>` with all that is in it. In a page
    * read as it is transcluded these are a `<noinclude>` with all that is in it, the tags
    * `<includeonly>` and `</includeonly>`, and what stands outside `<onlyinclude>`.
    */
  case Ignored(span: Span)

  /** `{{name|argument|…}}`: a template, a parser function or a variable. */
  case Template(span: Span, name: Part, arguments: Vector[Argument])

  /** `{{{name|default}}}`: a parameter of a template, with all that follows its first `|`. */
  case Parameter(span: Span, name: Part, defaults: Vector[Argument])

  /** An extension's tag, such as `<ref>…</ref>`: its name `tag`, the span of what is between the
    * opening and the closing tag (`None` for `<ref />`) and, for a tag that holds wikitext, the
    * nodes of that content; for any other tag `children` is empty.
    */
  case Extension(span: Span, tag: String, content: Option[Span], children: Vector[Node])

  /** `== … ==`, its `level` from 1 to 6, with the nodes of its line. `number` is that of the
    * section that begins here, as `action=edit&section=…` names it: the headings are counted from
    * 1, also those in calls. `None` has one that begins no section: one in a call, and one whose
    * line begins with a comment or a mark such as `<noinclude>`.
    */
  case Heading(span: Span, level: Int, number: Option[Int], children: Vector[Node])

  /** `[[target|part|…]]`. A file that is shown has a part for each `|`, and its caption may hold
    * links; any other link has one part at most, its label, in which a `|` is text. A comment
    * between two brackets that belong together (`[<!-- … -->[`) is in the span only.
    */
  case Link(span: Span, target: Part, parts: Vector[Part])

  def span: Span
