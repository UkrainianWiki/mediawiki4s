package ua.org.wikimedia.mediawiki4s.wikitext

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Reads `#REDIRECT [[page]]` as `WikitextContentHandler::extractRedirectTargetAndText` does. */
private[wikitext] object Redirects:

  /** What follows the word: a link at once, or after a colon. */
  private val Link = """\s*+:?\s*+\[\[(.*?)(?:\|.*?)?\]\]""".r

  def target(source: String, syntax: WikiSyntax): Option[PageTitle] =
    for
      rest <- syntax.afterWord("redirect", source.dropWhile(Blanks.isBlank))
      link <- Link.findPrefixMatchOf(rest)
      name = LinkTarget.decoded(percentDecoded(link.group(1)))
      title <- LinkTarget.titleOf(name, syntax.titles)
      if !title.text.value.isEmpty && !name.contains(Escapes.Unreadable)
    yield PageTitle(syntax.titles.format(title.copy(fragment = None)))

  private def percentDecoded(target: String): String =
    if target.contains('%') then Escapes.percentDecoded(target.dropWhile(_ == ':')) else target
