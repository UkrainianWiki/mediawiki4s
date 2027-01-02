package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.{PageTitle, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.{Document, WikiSyntax, Wikitext}

/** What is told of each tag of a page at the moment at which MediaWiki would run its extension, so
  * that references are numbered in its order.
  */
private[mediawiki4s] trait TagsOfPage:

  /** Reads `tag`, whose mark was just made; it is the very object that [[Expansion.tags]] has.
    * `place` is where it stands, for as long as it is read. Tells whether a template that holds it
    * must be expanded again at each call (`PPFrame::setVolatile`).
    */
  def read(tag: Tag, place: TagPlace): Boolean

  /** What a page as it is viewed has for the `<nowiki>` `tag`, for a module that takes it out of a
    * text; `None` where a text keeps its tags, as `action=expandtemplates` gives it.
    */
  def nowiki(tag: Tag): Option[String]

  /** Gives what forgets all that is read after this moment. */
  def undo(): () => Unit

  /** The page is expanded to its end. */
  def ended(): Unit

private[mediawiki4s] object TagsOfPage:

  /** Reads no tag. */
  object Ignored extends TagsOfPage:
    def read(tag: Tag, place: TagPlace): Boolean = false
    def nowiki(tag: Tag): Option[String] = None
    def undo(): () => Unit = Nothing
    def ended(): Unit = ()

  private val Nothing = () => ()

/** Where a tag stands: in the page or in a template, whose arguments its texts may ask for. */
private[mediawiki4s] trait TagPlace:

  /** The attributes that `#tag` gave the tag, as [[Tag.attributes]], but with the marks of the tags
    * in them: those were read already.
    */
  def attributes: Vector[(String, String)]

  /** `text` with its calls expanded and marks for its tags, as [[TagPage.expanded]] has it, but
    * with the arguments of the template in which the tag stands (`Parser::recursiveTagParse` with
    * its frame).
    */
  def expanded(text: String, tagAt: Int => Option[Tag]): TagPage.Expanded

/** What the tags of a page may ask of it. */
private[mediawiki4s] final class TagPage private[expand] (run: Run):

  import TagPage.*

  /** `text` with its calls expanded and marks for its tags, as if it stood in no template
    * (`Parser::recursiveTagParse` without a frame). A call that needs what is not here stays as it
    * is written, with a problem at the call that gave the tag in which it is written: `tagAt` gives
    * that for a place in `text`, `None` for what no tag has.
    */
  def expanded(text: String, tagAt: Int => Option[Tag]): Expanded =
    TagPage.expanded(run, text, tagAt)(document => Frame.root(run, document.source))

  /** `text` of the page `title`, as `action=expandtemplates` gives it there, with limits of its own
    * (`Parser::preprocess`). A call that needs what is not here stays as it is written, with a
    * problem that is told to the caller alone.
    */
  def expandedOn(title: Title, text: String): TagPage.Apart = run.expandedOn(title, text)

  /** The message `key` as wikitext, in English when the wiki's own is not known. */
  def message(key: String, values: String*): String = run.message(key, values*)

  /** The wiki's own text for the message `name`, `None` when it has none, or, with a [[Problem]],
    * when nobody knows about it.
    */
  def own(name: String): Option[String] =
    try
      run.messageOf(name) match
        case MessageAnswer.Found(text) => Some(text)
        case MessageAnswer.Missing     => None
    catch
      case unsupported: Unsupported =>
        tell(unsupported.kind)
        None

  /** The wiki's own text for the message `key` when it came with the site; nobody is asked. */
  def ofSite(key: String): Option[String] = run.site.messages.get(key)

  /** Asks at once about the messages `names`, for [[own]]. */
  def ask(names: Vector[String]): Unit = run.messages.ask(names.map(Messages.keyOf))

  /** `text` with what `put` gives in place of the mark of each tag; without that the mark stays. */
  def unmarked(text: String)(put: Tag => Option[String]): String =
    run.marks.replaced(text):
      case Marks.Held.OfTag(tag)      => put(tag)
      case Marks.Held.OfItem(html, _) => Some(html)
      case Marks.Held.OfHeading(_)    => Some("")

  /** `text` cut at its marks: what stands between them, and each mark with what it stands for. */
  def partsOf(text: String): Vector[Either[String, (String, Marks.Held)]] = run.marks.partsOf(text)

  /** A mark that stands for `html`, which stands in the page again before its lists and paragraphs
    * are read (`Parser::insertStripItem`).
    */
  def item(html: String): String = run.marks.item(html)

  /** A mark that stands for `html`, which no step of the page reads. */
  def aside(html: String): String = run.marks.lastItem(html)

  /** How many bytes all tags of the page together may have. */
  def mostBytes: Long = run.limits.unstripBytes

  /** What stands for a tag that is too much with those before it, told as a problem too. */
  def tooMuch(): String = run.marks.tooLong

  /** Tells that `length` characters more are to be held beside the page's text; when they are too
    * many, this throws [[Unsupported]], which leaves the outermost call as it is written.
    */
  def holdBeside(length: Long): Unit = run.holdBeside(length)

  /** How many characters may be held beside the page's text ([[holdBeside]]). */
  def mostBeside: Long = run.limits.mostText

  /** Counts one of the questions that are dear to a wiki, as those of `#ifexist`, and tells whether
    * it may be asked; past `expensive` of the [[Limits]] that is a problem.
    */
  def mayAsk(): Boolean = run.mayAsk()

  /** Whether the tag that is read now stands in a call. */
  def isInCall: Boolean = run.standsInCall

  /** Runs `body` for `tag`, which was read before: the problems that it tells are those of the call
    * that gave the tag.
    */
  def at[A](tag: Tag)(body: => A): A =
    run.elsewhere: outer =>
      run.standsIn(Some(tag), outer): Unit
      body

  /** Tells `kind` of the call or the tag that is read now. */
  def tell(kind: Problem.Kind): Unit = run.note(kind)

  /** What is known of the page `title`, which counts for what the page was made of; `None` when the
    * source does not know about it.
    */
  def source(title: Title): Option[PageAnswer] = run.pages.answer(title)

  /** The scans of the work whose index page is `index`, which count for what the page was made of;
    * `None` when the source does not know them.
    */
  def scans(index: Title): Option[ScansOf] = run.pages.scans(index)

  /** The markup of the wiki. */
  def syntax: WikiSyntax = run.site.syntax

  /** How far the scan with `text` is proofread, `None` for one that only leads to another page. */
  def scanLevel(text: String): Option[Int] = ScanText.levelOf(text, run.site.syntax)

  /** The languages of those of `titles`, scans of works, of which the source knows them. */
  def scanLanguages(titles: Vector[PageTitle]): Map[PageTitle, String] =
    run.pages.scanLanguages(titles)

  /** Asks at once about the pages `all`, which the page is to put in, and those `beside` them, and
    * tells the source what the former call.
    */
  def expectPutIn(all: Vector[PageTitle], beside: Vector[PageTitle]): Unit =
    run.pages.expectPutIn(all, beside)

  /** `text` with the numbers that the wiki's language writes as digits that PHP reads
    * (`Language::parseFormattedNumber`).
    */
  def number(text: String): String = run.numbers.read(text)

  /** Where those of `asked`, signs of a formula, lead by the item `item` of Wikidata; `None` when
    * nothing is known here of items at all. What is not known of this one is an [[Unsupported]].
    */
  def signs(item: EntityId, asked: Set[String]): Option[Map[String, SignLink]] =
    Option.when(run.scripting.hasItems)(run.scripts.signs(item, asked))

  /** `text` so that a page shows it as it is. */
  def escaped(text: String): String = run.escaped(text)

  /** `tag` as a page writes it. */
  def source(tag: Tag): String = run.marks.source(tag)

private[mediawiki4s] object TagPage:

  /** A text that is expanded apart from the page, and what was not known for it, which is for the
    * caller to tell.
    */
  final case class Apart(text: String, problems: Vector[Problem.Kind])

  /** An expanded text, and its parts in their order, each with the call of the page that gave the
    * tag in which it is written. One that is not expanded stands there as it is written.
    */
  final case class Expanded(text: String, pieces: Vector[Piece])

  /** `text`, which came up in a page, expanded in the frame that `frameOf` gives for it. */
  private[expand] def expanded(run: Run, text: String, tagAt: Int => Option[Tag])(
      frameOf: Document => Frame
  ): Expanded =
    val pieces = Vector.newBuilder[Piece]
    val document = Wikitext.parse(text, run.site.syntax)
    val written = run.elsewhere: outer =>
      frameOf(document).apart(
        document.nodesWithoutLinks,
        node => run.standsIn(tagAt(node.span.start), outer)
      )(pieces += _)
    Expanded(written, pieces.result())
