package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.title.{CategoryName, FileName, PageTitle, TitleText}

/** Where a page leads to.
  *
  * @param pages
  *   the pages of its own wiki, in the order in which it names them first
  * @param languages
  *   the pages that say the same in other languages, one for each prefix
  * @param categories
  *   those that it is in
  * @param wikis
  *   the pages of other wikis, each once, but for `languages`
  * @param web
  *   the addresses outside the wiki, each once, as MediaWiki records them
  * @param files
  *   those that it shows or leads to, each once, a redirect before its target
  */
final private[html] case class PageLinks(
    pages: Vector[PageTitle],
    languages: Vector[LanguageLink],
    categories: Vector[PageCategory],
    wikis: Vector[WikiLink],
    web: Vector[String],
    files: Vector[FileName]
)

/** The page `title` of the wiki that `prefix` leads to, maybe a `section` of it. */
final case class LanguageLink(
    prefix: String,
    title: TitleText,
    section: Option[String]
)

/** The page `title` of the wiki that `prefix` leads to, by a link in the text. */
final case class WikiLink(prefix: String, title: TitleText)

/** A category of a page and the key by which the page is sorted in it, when it gives one there. */
final case class PageCategory(name: CategoryName, sortKey: Option[String])

/** How a link looks by what is known of its page. */
private[html] enum Look:
  case Plain, Redirect, Missing
