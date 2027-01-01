package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import ua.org.wikimedia.mediawiki4s.title.FileName
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Problem, Tag, TagPlace}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.{Part, Passage}

/** An extension of MediaWiki whose tags stand in pages. One serves all pages of a wiki, from
  * several threads at once: what belongs to a page is in [[TagsOnPage]].
  */
private[html] trait TagExtension:

  /** Its tags, in lower case. */
  def names: Set[String]

  /** What reads its tags in one page. */
  def onPage(page: PageOfTags): TagsOnPage

/** The tags of an extension in one page. What it remembers of those read is in cells
  * ([[PageOfTags.cell]]), so that it is forgotten with a call that is given up.
  */
private[html] trait TagsOnPage:

  /** Reads `tag` at the moment at which MediaWiki would run the extension. One with too much text
    * ([[PageOfTags.holdBeside]]) is left as it is written.
    */
  def read(tag: Tag, place: TagPlace): ReadTag

  /** Asks the source at once about all that was read. The page is expanded by then. */
  def ask(): Unit

  /** The modules of scripts that MediaWiki loads for the tags read, where the HTML does not show
    * them.
    */
  def scripts: Vector[String] = Vector.empty

/** A tag that was read.
  *
  * @param parts
  *   what stands for it in the page
  * @param print
  *   what tells two footnotes of one name apart that have it
  */
final private[html] case class ReadTag(parts: Vector[Part], print: Print)

/** By what two tags of an extension show the same. */
private[html] enum Print:

  /** They are written the same. */
  case Source

  /** They are written the same, and `more` is, which is asked for when they are compared. */
  case SourceAnd(more: () => String)

  /** They show the same, however they are written: `html` and, in it, `inside`. */
  case Shown(html: String, inside: Passage)

/** What a tag has made, whose HTML is written when the page is expanded. All that it needs of the
  * page's expansion was read before.
  */
private[html] trait OwnMade:

  /** The files that it seems to show, which are asked about with all others of the page. */
  def files(writing: PageWriting): Vector[FileName]

  /** Written in the order in which all was made, so what stands in it has its HTML. */
  def html(writing: PageWriting): MadeHtml

/** @param problems
  *   what is not as MediaWiki has it
  */
final private[html] case class MadeHtml(html: String, problems: Vector[Problem.Kind])
