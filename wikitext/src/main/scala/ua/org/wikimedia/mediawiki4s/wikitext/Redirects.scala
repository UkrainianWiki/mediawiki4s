package ua.org.wikimedia.mediawiki4s.wikitext

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Reads `#REDIRECT [[page]]` as `WikitextContentHandler::extractRedirectTargetAndText` does. */
private[wikitext] object Redirects:

  /** What follows the word: a link at once, or after a colon. */
  private val Opening = """\s*+:?\s*+\[\[""".r

  def target(source: String, syntax: WikiSyntax): Option[PageTitle] =
    for
      rest <- syntax.afterWord("redirect", source.dropWhile(Blanks.isBlank))
      link <- linkIn(rest)
      name = LinkTarget.decoded(percentDecoded(link))
      title <- LinkTarget.titleOf(name, syntax.titles)
      if !title.text.value.isEmpty && !name.contains(Escapes.Unreadable)
    yield PageTitle(syntax.titles.format(title.copy(fragment = None)))

  /** What the link at the start of `text` names; it ends in its line. */
  private def linkIn(text: String): Option[String] =
    for
      opening <- Opening.findPrefixMatchOf(text)
      line = text.substring(opening.end).takeWhile(_ != '\n')
      end <- Option(line.indexOf("]]")).filter(_ >= 0)
    yield line.substring(0, end).takeWhile(_ != '|')

  private def percentDecoded(target: String): String =
    if target.contains('%') then Escapes.percentDecoded(target.dropWhile(_ == ':')) else target
