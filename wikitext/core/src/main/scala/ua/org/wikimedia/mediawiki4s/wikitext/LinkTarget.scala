package ua.org.wikimedia.mediawiki4s.wikitext

import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace, Title, TitleCodec}

/** What the target of a link names. */
private[wikitext] enum LinkTarget:

  /** A file that is shown where the link stands: its caption may hold links. */
  case File

  /** Any other page, a part of this one, or a file with a `:` before it. */
  case Page

private[wikitext] object LinkTarget:

  /** What `target` names, a text as [[Siblings]] give it; `None` when MediaWiki makes no link of it
    * (`Parser::handleInternalLinks2`): it begins with a protocol, or no page can have that name.
    */
  def of(target: String, syntax: WikiSyntax): Option[LinkTarget] =
    val written = Escapes.percentDecoded(target).dropWhile(_ == ' ')
    Option
      .unless(hasProtocol(written, syntax))(nameOf(written))
      .filterNot(_.contains(Escapes.Unreadable))
      .flatMap: name =>
        if SectionOnly.matches(name) then Some(Page)
        else
          titleOf(name, syntax.titles).map: title =>
            if isFile(title) && !written.startsWith(":") then File else Page

  /** The category that a link with this `target` puts its page in. */
  def category(target: String, titles: TitleCodec): Option[CategoryName] =
    val written = Escapes.percentDecoded(target).dropWhile(_ == ' ')
    Option
      .unless(written.startsWith(":"))(nameOf(written))
      .filterNot(_.contains(Siblings.Unknown))
      .flatMap(titleOf(_, titles))
      .filter(title => title.ns == Namespace.Category && title.interwiki.isEmpty)
      .map(title => CategoryName(title.text.value))

  private def hasProtocol(target: String, syntax: WikiSyntax): Boolean =
    val lowerCase = Stretch.lowerCase(target)
    syntax.protocols.exists(lowerCase.startsWith)

  private def isFile(title: Title): Boolean =
    title.ns == Namespace.File && title.interwiki.isEmpty

  /** The title of the page called `name`, which the codec reads, but for what it leaves to the wiki
    * (`TitleParser::splitTitleString`).
    */
  def titleOf(name: String, titles: TitleCodec): Option[Title] =
    titles
      .parse(name)
      .toOption
      .filterNot(title =>
        NeverInTitle.findFirstIn(title.text.value).isDefined || isTalkOfPrefix(title, titles)
      )

  /** `Talk:File:A` names no page: the talk page of a file is `File talk:A`. */
  private def isTalkOfPrefix(title: Title, titles: TitleCodec): Boolean =
    title.ns == Namespace.Talk && titles
      .parse(title.text.value)
      .forall(rest => rest.ns != Namespace.Main || rest.interwiki.isDefined)

  /** The name that a target gives. One that begins with `../` goes up from the page it is on, which
    * is not known here, so some text stands for that page.
    */
  private def nameOf(target: String): String =
    decoded(fromSomePage(target))

  /** `target` with some text for the pages that a `../` at its beginning goes up to. */
  def fromSomePage(target: String): String =
    PagesAbove.replaceFirstIn(target, s"${Siblings.Unknown}/")

  /** `name` as MediaWiki reads a title: references to characters decoded, and without the marks of
    * direction.
    */
  def decoded(name: String): String = withoutDirection(Escapes.referencesDecoded(name))

  def withoutDirection(name: String): String = name.filterNot(isDirection)

  private val PagesAbove = """^(?:\.\./)++""".r

  /** `#section` alone, a place in the page itself. */
  private val SectionOnly = "[ _\u00a0]*+:?[ _\u00a0]*+#[\\s\\S]*+".r

  /** The marks that change the direction of a text, which MediaWiki strips from a title. */
  private def isDirection(char: Char): Boolean =
    char == '\u200e' || char == '\u200f' || (char >= '\u202a' && char <= '\u202e')

  /** What the codec lets through: a character still written as a code, a part `.` or `..` of a
    * path, and a signature.
    */
  private val NeverInTitle =
    """%[0-9A-Fa-f]{2}|&[A-Za-z0-9\x{80}-\x{10ffff}]++;|(?:^|/)\.\.?(?:/|$)|~~~""".r
