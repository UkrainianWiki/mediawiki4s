package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.wikitext.Wikitext

/** What is told of each tag of a page at the moment at which MediaWiki would run its extension, so
  * that references are numbered in its order. Only this library can make one.
  */
trait TagReader:

  private[mediawiki4s] def begin(page: TagPage): TagsOfPage

object TagReader:

  /** Reads no tag. */
  val None: TagReader = new TagReader:
    private[mediawiki4s] def begin(page: TagPage): TagsOfPage = new TagsOfPage:
      def read(tag: Tag): Boolean = false
      def undo(): () => Unit = Nothing
      def ended(): Unit = ()

  private val Nothing = () => ()

/** The tags of one page. */
private[mediawiki4s] trait TagsOfPage:

  /** Reads `tag`, whose mark was just made; it is the very object that [[Expansion.tags]] has.
    * Tells whether a template that holds it must be expanded again at each call
    * (`PPFrame::setVolatile`).
    */
  def read(tag: Tag): Boolean

  /** Gives what forgets all that is read after this moment. */
  def undo(): () => Unit

  /** The page is expanded to its end. */
  def ended(): Unit

/** What the tags of a page may ask of it. */
private[mediawiki4s] final class TagPage private[expand] (run: Run):

  /** `text`, which is written in `tag`, with its calls expanded and marks for its tags, as if it
    * stood in no template (`Parser::recursiveTagParse` without a frame). A call that needs what is
    * not here stays as it is written, with a problem at the call that gave `tag`.
    */
  def expanded(text: String, tag: Tag): String =
    val document = Wikitext.parse(text, run.site.syntax)
    run.within(tag)(Frame.root(run, document.source).apart(document.nodesWithoutLinks))

  /** The notice `key`, in English when the wiki's own is not known. */
  def notice(key: String, values: String*): String = run.notice(key, values*)

  def note(kind: Problem.Kind): Unit = run.note(kind)
