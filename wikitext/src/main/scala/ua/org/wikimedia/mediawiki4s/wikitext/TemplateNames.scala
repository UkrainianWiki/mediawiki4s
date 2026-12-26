package ua.org.wikimedia.mediawiki4s.wikitext

import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title}

import Blanks.trimmed

/** What the name between `{{` and the first `|` stands for. */
private[wikitext] enum CalledName:

  /** A parser function or a variable. */
  case Function

  /** A name that is not read here: with a template or a parameter in it, which only the wiki can
    * tell, or with a character by a name that [[Escapes]] does not have.
    */
  case Unread

  /** A page of another wiki, or a subpage of one that is not known here. */
  case Elsewhere

  /** No page can have this name. */
  case Impossible

  case Page(title: PageTitle)

/** The `text` of a name with nothing but text in it, and whether its call has `noArguments`: they
  * decide what is called.
  */
private[wikitext] final case class WrittenName(text: String, noArguments: Boolean)

/** Reads the names of calls as `Parser::braceSubstitution` of MediaWiki 1.47 does. */
private[wikitext] object TemplateNames:

  /** The page that a call of `name` calls; `None` when `name` is a function's or no page of this
    * wiki.
    */
  def title(name: String, syntax: WikiSyntax): Option[PageTitle] =
    val called = withoutModifiers(withoutSubst(trimmed(name)))
    if isFunction(called, syntax) then None
    else
      pageOf(called, syntax) match
        case CalledName.Page(title) => Some(title)
        case _                      => None

  /** Whether a link may stand in `name`, whose links are still text. */
  def mayHoldLinks(source: String, name: Part): Boolean = name.nodes.exists:
    case Node.Text(span) => span.in(source).contains('[')
    case _: Node.Heading => true
    case _               => false

  /** Whether `name` is nothing but text, with comments and marks in it. */
  def isText(name: Part): Boolean = name.nodes.forall(isPlain)

  /** What `call`, a node of `source` with its links read, calls. */
  def of(source: String, call: Node.Template, syntax: WikiSyntax): CalledName =
    if call.arguments.isEmpty && isVariable(source, call, syntax) then CalledName.Function
    else if isFunction(withoutModifiers(startOf(source, call.name)), syntax) then
      CalledName.Function
    else if call.name.nodes.exists(holdsCall) then CalledName.Unread
    else
      val text = call.name.nodes.map(textOf(source, _)).mkString
      pageOf(withoutModifiers(withoutSubst(trimmed(text))), syntax)

  /** Whether `call` is of a variable when it has no arguments. */
  def isVariable(source: String, call: Node.Template, syntax: WikiSyntax): Boolean =
    isText(call.name) && syntax.isVariable(startOf(source, call.name))

  /** The text before the first node that is not text: the whole name, when there is none. */
  private def startOf(source: String, name: Part): String =
    val texts = name.nodes.takeWhile(isPlain).collect { case Node.Text(span) => span.in(source) }
    withoutSubst(trimmed(Siblings.readFrom(texts.mkString)))

  private def isPlain(node: Node): Boolean = node match
    case _: (Node.Text | Node.Comment | Node.Ignored) => true
    case _                                            => false

  /** Whether `node` of a name is a template or a parameter, or a heading's line with one. */
  private def holdsCall(node: Node): Boolean = node match
    case _: (Node.Template | Node.Parameter) => true
    case Node.Heading(_, _, children)        =>
      children.exists:
        case _: (Node.Template | Node.Parameter) => true
        case _                                   => false
    case _ => false

  /** The text of `node`, of a name without templates and parameters, as far as a title needs it. */
  private def textOf(source: String, node: Node): String = node match
    case Node.Heading(_, _, children) => children.map(textInLine(source, _)).mkString
    case _                            => textInLine(source, node)

  /** What holds other nodes has a bracket for its text: a link begins with one, a tag with `<`, and
    * a heading in a heading follows an open one. No title can have it, but after a `#` anything may
    * stand. So names in names are not read again at every level. Only a U+FFFD in such a node is
    * missed: MediaWiki refuses a name that has one anywhere.
    */
  private def textInLine(source: String, node: Node): String = node match
    case Node.Text(span)                  => Siblings.readFrom(span.in(source))
    case _: (Node.Comment | Node.Ignored) => ""
    case _                                => "["

  private val Substitutions = Vector("safesubst:", "subst:")
  private val Messages = Vector("msgnw:", "msg:")
  private val Raw = Vector("raw:")

  /** The words are those of English, which every wiki takes: the wiki's words of its own language
    * are not among its [[ua.org.wikimedia.mediawiki4s.title.MarkupWords]].
    */
  private def withoutSubst(name: String): String = trimmed(without(name, Substitutions))

  /** `msg:`, `msgnw:` and `raw:` say how the page is put in, not which. */
  private def withoutModifiers(name: String): String = without(without(name, Messages), Raw)

  /** `name` without the first of `prefixes` that it begins with, in any case. */
  private def without(name: String, prefixes: Vector[String]): String =
    prefixes
      .find(prefix => name.regionMatches(true, 0, prefix, 0, prefix.length))
      .fold(name)(prefix => name.substring(prefix.length))

  private def isFunction(name: String, syntax: WikiSyntax): Boolean =
    name.startsWith("#") || {
      val colon = name.indexWhere(char => char == ':' || char == '\uff1a')
      colon >= 0 && isFunctionWithoutHash(name.substring(0, colon), syntax)
    }

  /** A function that takes no `#` is not called as a namespace is, so `Special:A` is a page. */
  private def isFunctionWithoutHash(word: String, syntax: WikiSyntax): Boolean =
    syntax.isFunction(word) && syntax.titles.namespaceId(word).isEmpty

  private val SubpageStarts = Vector("/", "../")

  /** The page called `name`: one without a namespace and without a `:` first is a template. */
  private def pageOf(written: String, syntax: WikiSyntax): CalledName =
    val name = LinkTarget.decoded(written)
    if name.contains(Escapes.Unreadable) then CalledName.Impossible
    else if SubpageStarts.exists(name.startsWith) then
      // Some text stands for the page it is on.
      val onSomePage =
        if name.startsWith("/") then s"${Siblings.Unknown}$name"
        else LinkTarget.fromSomePage(name)
      titleOf(onSomePage, syntax).fold(CalledName.Impossible)(_ => CalledName.Elsewhere)
    else
      titleOf(name, syntax) match
        case None                                    => CalledName.Impossible
        case Some(title) if title.interwiki.nonEmpty => CalledName.Elsewhere
        case Some(title) if title.ns == Namespace.Main && !beginsWithColon(name) =>
          templateOf(name, syntax)
        case Some(title) => page(title, syntax)

  /** Read with the namespace's name before it, so that its rule for the first letter holds. */
  private def templateOf(name: String, syntax: WikiSyntax): CalledName =
    val namespace = syntax.titles
      .namespace(Namespace.Template)
      .fold(Namespace.CanonicalNames(Namespace.Template))(_.name)
    titleOf(s"$namespace:$name", syntax).fold(CalledName.Impossible)(page(_, syntax))

  private def titleOf(name: String, syntax: WikiSyntax): Option[Title] =
    LinkTarget.titleOf(name, syntax.titles)

  private def page(title: Title, syntax: WikiSyntax): CalledName =
    if title.text.value.contains(Siblings.Unknown) then CalledName.Unread
    else CalledName.Page(PageTitle(syntax.titles.format(title.copy(fragment = None))))

  private def beginsWithColon(name: String): Boolean =
    name.dropWhile(char => char == '_' || Character.isSpaceChar(char)).startsWith(":")
