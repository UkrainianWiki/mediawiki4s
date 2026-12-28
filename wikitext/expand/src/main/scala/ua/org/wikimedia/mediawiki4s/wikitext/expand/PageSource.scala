package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.annotation.unused

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle}

/** What a [[PageSource]] knows about a page. */
enum PageAnswer:

  /** Its wikitext, as the page that is put in, and the revision that has it. */
  case Found(text: String, revision: Option[RevisionId])

  /** There is no such page. */
  case Missing

/** Where the pages come from that an expansion needs: a dump, a database, a wiki or a map. What an
  * implementation throws ends the expansion and passes to its caller. It is asked by the thread
  * that expands, so it must be safe for as many threads as use its [[Expander]].
  */
trait PageSource:

  /** The pages called `titles`, each with its prefix in the wiki's own name. A page that the source
    * does not know about is left out, which is not the same as a page that is missing.
    */
  def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer]

  /** Whether each of `titles` is there; one the source does not know about is left out. */
  def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean]

  /** Whether there is a file of each of `names`, for `{{#ifexist:Media:…}}`: one that the wiki
    * shows, so of a shared repository too, which has no page on the wiki itself. One the source
    * does not know about is left out, and so is every one unless a source says otherwise.
    */
  def filesExist(@unused names: Vector[FileName]): Map[FileName, Boolean] = Map.empty

  /** The numbers of those of `titles` that are there, which a module may ask for
    * (`mw.title.new(…).id`). One the source does not know about is left out, and so is every one
    * unless a source says otherwise.
    */
  def ids(@unused titles: Vector[PageTitle]): Map[PageTitle, PageId] = Map.empty

object PageSource:

  /** All the pages that a wiki has: any other is missing. Of files it knows nothing. */
  def of(pages: Map[PageTitle, String]): PageSource = OfMap(pages)

  private final class OfMap(texts: Map[PageTitle, String]) extends PageSource:

    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
      titles.map(title => title -> answer(title)).toMap

    private def answer(title: PageTitle): PageAnswer =
      texts.get(title).fold(PageAnswer.Missing)(PageAnswer.Found(_, None))

    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] =
      titles.map(title => title -> texts.contains(title)).toMap
