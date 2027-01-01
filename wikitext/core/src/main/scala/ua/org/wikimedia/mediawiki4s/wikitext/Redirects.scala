package ua.org.wikimedia.mediawiki4s.wikitext

import ua.org.wikimedia.mediawiki4s.title.{PageTitle, Title}

/** Reads `#REDIRECT [[page]]` as `WikitextContentHandler::extractRedirectTargetAndText` does. */
private[wikitext] object Redirects:

  /** What follows the word: a link at once, or after a colon. */
  private val Opening = """\s*+:?\s*+\[\[""".r

  def target(source: String, syntax: WikiSyntax): Option[PageTitle] =
    read(source, syntax)
      .filter((title, _) => title.text.value.nonEmpty)
      .map((title, _) => PageTitle(syntax.titles.format(title.copy(fragment = None))))

  /** The title that the redirect leads to, with its part of the page, and where the text after the
    * redirect begins. The title may be a prefix with nothing after it, which leads to a page only
    * when it is this wiki's own: the syntax does not tell which are.
    */
  def read(source: String, syntax: WikiSyntax): Option[(Title, Int)] =
    for
      rest <- syntax.afterWord("redirect", source.dropWhile(Blanks.isBlank))
      (link, end) <- linkIn(rest)
      name = LinkTarget.decoded(percentDecoded(link))
      title <- LinkTarget.titleOf(name, syntax.titles)
      if (title.interwiki.isDefined || !title.text.value.isEmpty) && !name.contains(
        Escapes.Unreadable
      )
    yield (title, source.length - rest.substring(end).dropWhile(Blanks.isBlank).length)

  /** What the link at the start of `text` names, and where the link ends, in its line. */
  private def linkIn(text: String): Option[(String, Int)] =
    for
      opening <- Opening.findPrefixMatchOf(text)
      line = text.substring(opening.end).takeWhile(_ != '\n')
      end <- Option(line.indexOf(Close)).filter(_ >= 0)
    yield (line.substring(0, end).takeWhile(_ != '|'), opening.end + end + Close.length)

  private val Close = "]]"

  private def percentDecoded(target: String): String =
    if target.contains('%') then Escapes.percentDecoded(target.dropWhile(_ == ':')) else target
