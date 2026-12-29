package ua.org.wikimedia.mediawiki4s.title

import java.util.Locale

/** What a wiki calls its special pages. `wiki.site.specialPages` asks a wiki for its own.
  *
  * @param pages
  *   the pages in the wiki's order, those with other names than their own
  * @param language
  *   the code of the wiki's language
  */
final case class SpecialPages(pages: Vector[SpecialPages.Page], language: String):

  import SpecialPages.*

  /** Whose name each is, by [[SpecialPages.folded]] (`SpecialPageFactory::getAliasList`): a page's
    * own name is always its own, then the first in the list of a page stays with that page, and of
    * the pages that have a name further on the last one gets it.
    */
  private val owners: Map[String, Page] =
    val own = pages.map(page => folded(page.name) -> page).toMap
    val firsts = pages
      .flatMap(page => page.aliases.headOption.map(folded(_) -> page))
      .reverse
      .toMap
    val others = pages.flatMap(page => page.aliases.drop(1).map(folded(_) -> page)).toMap
    others ++ firsts ++ own

  /** The name by which the wiki links to the special page that `text`, a title without its
    * namespace, names by any of its names: the first of them that is no other page's, with what
    * follows the first `/` of `text`. `None` for a name that the wiki does not list.
    */
  def named(text: TitleText): Option[TitleText] =
    val (name, below) = text.value.span(_ != '/')
    ownerOf(name).map: page =>
      val called = page.aliases.find(ownerOf(_).contains(page)).getOrElse(page.name)
      TitleText(FirstLetter.ofTitle(called, language) + below)

  /** The same for a page that the software calls `name`, which is `name` when it is not listed. */
  def local(name: String): TitleText = named(TitleText(name)).getOrElse(TitleText(name))

  /** A capital of a Turkish title may stand for the `I` of an English name. */
  private def ownerOf(name: String): Option[Page] =
    val key = folded(name)
    owners.get(key).orElse(owners.get(key.replace('İ', 'I')))

object SpecialPages:

  /** A special page: its own name, which every wiki knows, and what the wiki calls it, the name for
    * its links first.
    */
  final case class Page(name: String, aliases: Vector[String])

  /** `name` in the form in which names are compared. */
  private def folded(name: String): String = name.replace(' ', '_').toUpperCase(Locale.ROOT)
