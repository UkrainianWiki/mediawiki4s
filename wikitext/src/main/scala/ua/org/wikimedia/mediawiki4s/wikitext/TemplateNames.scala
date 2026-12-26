package ua.org.wikimedia.mediawiki4s.wikitext

import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title}

import Blanks.trimmed

/** What the name between `{{` and the first `|` stands for. */
private[wikitext] enum CalledName:

  /** A parser function or a variable. */
  case Function

  /** A name with a template or a parameter in it, which only the wiki can tell. */
  case Unread

  /** A page of another wiki, or a subpage of one that is not known here. */
  case Elsewhere

  /** No page can have this name. */
  case Impossible

  case Page(title: PageTitle)

/** Reads the names of calls as `Parser::braceSubstitution` of MediaWiki 1.47 does. */
private[wikitext] object TemplateNames:

  /** The page that a call of `name` calls; `None` when `name` is no page of this wiki. */
  def title(name: String, syntax: WikiSyntax): Option[PageTitle] =
    pageOf(withoutModifiers(withoutSubst(trimmed(name))), syntax) match
      case CalledName.Page(title) => Some(title)
      case _                      => None

  /** What `call` of `document` calls. */
  def of(document: Document, call: Node.Template): CalledName =
    val syntax = document.syntax
    val (plain, rest) = call.name.nodes.span(isPlain)
    val whole = rest.isEmpty
    // The text before the first node that is not text: the whole name, when there is none.
    val start = withoutSubst(trimmed(plain.collect { case Node.Text(span) =>
      document.text(span)
    }.mkString))
    val name = withoutModifiers(start)
    if whole && call.arguments.isEmpty && syntax.isVariable(start) then CalledName.Function
    else if isFunction(name, syntax) then CalledName.Function
    else if whole then pageOf(name, syntax)
    else if rest.exists(holdsCall) then CalledName.Unread
    else if rest.exists(isNeverInName) then CalledName.Impossible
    else pageOf(withoutModifiers(withoutSubst(trimmed(document.kept(call.name)))), syntax)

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

  /** Whether no title can have `node`: a link has `[` and a tag `<`, and between a heading's line
    * and a heading in it stands an open bracket. So what is left for [[Document.kept]] to read
    * holds no other nodes, and names in names are not read again at every level.
    */
  private def isNeverInName(node: Node): Boolean = node match
    case _: (Node.Link | Node.Extension) => true
    case Node.Heading(_, _, children)    =>
      children.exists:
        case _: (Node.Link | Node.Extension | Node.Heading) => true
        case _                                              => false
    case _ => false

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
    CalledName.Page(PageTitle(syntax.titles.format(title.copy(fragment = None))))

  private def beginsWithColon(name: String): Boolean =
    name.dropWhile(char => char == '_' || Character.isSpaceChar(char)).startsWith(":")
