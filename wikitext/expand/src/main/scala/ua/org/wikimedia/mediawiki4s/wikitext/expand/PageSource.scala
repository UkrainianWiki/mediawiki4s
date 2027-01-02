package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.Instant

import scala.annotation.unused

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle, SiteInfo, TitleText}
import ua.org.wikimedia.mediawiki4s.user.UserTarget
import ua.org.wikimedia.mediawiki4s.wikitext.{WikiSyntax, Wikitext}

/** What a [[PageSource]] knows about a page. */
enum PageAnswer:

  /** Its wikitext, as the page that is put in, and the revision that has it. */
  case Found(text: String, revision: Option[RevisionId])

  /** There is no such page. */
  case Missing

  /** The bytes of its text, 0 without one. */
  def size: Long = this match
    case Found(text, _) => Escaping.bytes(text)
    case Missing        => 0L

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

  /** What is known of each file of `names`, for the pictures of a page and for modules that ask how
    * large a file is (`mw.title.new(…).file`). One the source does not know about is left out, and
    * so is every one unless a source says otherwise.
    */
  def files(@unused names: Vector[FileName]): Map[FileName, FileAnswer] = Map.empty

  /** The numbers of those of `titles` that are there, which a module may ask for
    * (`mw.title.new(…).id`). One the source does not know about is left out, and so is every one
    * unless a source says otherwise.
    */
  def ids(@unused titles: Vector[PageTitle]): Map[PageTitle, PageId] = Map.empty

  /** The content models of those of `titles` that are there, MediaWiki's words for what a page
    * holds (`wikitext`, `json`), for a module that reads a page as data (`mw.loadJsonData`) whose
    * title does not tell that it is JSON. One the source does not know about is left out, and so is
    * every one unless a source says otherwise.
    */
  def models(@unused titles: Vector[PageTitle]): Map[PageTitle, String] = Map.empty

  /** How many bytes the text of each of `titles` has, for `{{PAGESIZE:…}}`: 0 for a page that is
    * not there. One the source does not know about is left out. Unless a source says otherwise, the
    * pages are asked for with their texts.
    */
  def sizes(titles: Vector[PageTitle]): Map[PageTitle, Long] =
    pages(titles).view.mapValues(_.size).toMap

  /** The protections of each of `titles`, a page that is not there too, for
    * `{{PROTECTIONLEVEL:…}}`, `{{PROTECTIONEXPIRY:…}}` and modules
    * (`mw.title.new(…).protectionLevels`): its own, not those that it has from a page that is
    * protected with all that it shows. A page without one has an empty list; one the source does
    * not know about is left out, and so is every one unless a source says otherwise.
    */
  def protections(@unused titles: Vector[PageTitle]): Map[PageTitle, Vector[OwnProtection]] =
    Map.empty

  /** The newest revisions of those of `titles` that are there, for `{{REVISIONUSER:…}}` and its
    * like. One the source does not know about is left out, and so is every one unless a source says
    * otherwise.
    */
  def revisions(@unused titles: Vector[PageTitle]): Map[PageTitle, LastRevision] = Map.empty

  /** Whether each of `titles` is a page of disambiguation, one with the switch `__DISAMBIG__` of
    * the extension Disambiguator, or a redirect to one; `false` for a page that is not there. A
    * page has the switch from a template as a rule, so its own text does not tell. Links to such
    * pages have a class, and modules ask for it (`mw.title.new(…).isDisambiguationPage`); nobody
    * asks in a wiki without the extension. One the source does not know about is left out, and so
    * is every one unless a source says otherwise.
    */
  def disambiguations(@unused titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty

  /** What the wiki counts (`wiki.site.numbers`), for `{{NUMBEROFARTICLES}}` and its like and for
    * modules (`mw.site.stats`). It is asked for once a page, and only by a page that needs it;
    * `None`, when the source does not know it, unless a source says otherwise.
    */
  def numbers: Option[SiteInfo.Numbers] = None

  /** How many pages are in each of the categories `titles`, which need no page of their own, for
    * `{{PAGESINCATEGORY:…}}` and modules (`mw.site.stats.pagesInCategory`): none in one that the
    * wiki does not know. A module needs the [[numbers]] too, since `mw.site` gives all of
    * `mw.site.stats` or nothing. Most pages have their categories from templates, so the texts of
    * the pages do not tell it. One the source does not know about is left out, and so is every one
    * unless a source says otherwise.
    */
  def categorySizes(@unused titles: Vector[PageTitle]): Map[PageTitle, CategorySize] = Map.empty

  /** The scans of the work whose index page is `index`, for `<pages>` of the extension
    * ProofreadPage: none of a work without scans, and of a page that is not there. `None`, when the
    * source does not know them, unless a source says otherwise: then the tag stays as it is
    * written.
    */
  def scans(@unused index: PageTitle): Option[ScansOf] = None

  /** Tells that the pages of `calls`, scans of a work with their texts from [[pages]], are to be
    * put in, each with the templates that its text calls: a source that is far away may ask for
    * these together before they are needed. Nothing is done unless a source says otherwise.
    */
  def expectCalled(@unused calls: Vector[(PageTitle, Vector[PageTitle])]): Unit = ()

  /** How far each of `titles`, scans that are there, is proofread, for the class that links to them
    * have: from 0, one without text, to 4, `None` for a redirect. One that the source leaves out is
    * read from its text ([[pages]]), and so is every one unless a source says otherwise.
    */
  def scanLevels(@unused titles: Vector[PageTitle]): Map[PageTitle, Option[Int]] = Map.empty

  /** The language of each of `titles`, scans of works, by its code, for the attribute `lang` of
    * what `<pages>` puts in: a work may have another than its wiki, from its index page. One that
    * the source leaves out counts as the others, and all as the wiki's when it tells of none, as
    * unless a source says otherwise.
    */
  def scanLanguages(@unused titles: Vector[PageTitle]): Map[PageTitle, String] = Map.empty

  /** What each of `titles`, the pages that a page has links to, is. One the source does not know
    * about is left out, and so is every one unless a source says otherwise.
    */
  def linked(@unused titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] = Map.empty

  /** The same for the page `page`, which has the links: a source that is far away may ask for all
    * links of a page together.
    */
  def linkedFrom(@unused page: PageTitle, titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
    linked(titles)

  /** The JSON of tables of Commons, the pages `Data:…` there, for modules that read them
    * (`mw.ext.data.get`): `titles` are their names without that prefix, such as
    * `Example/Numbers.tab`. One the source does not know about is left out, and so is every one
    * unless a source says otherwise. What a table's licence is called and where it is are messages
    * of the wiki, `jsonconfig-license-name-CC0-1.0` and `jsonconfig-license-url-CC0-1.0` for one of
    * them, which few modules read: [[ExpansionSite.messages]] or [[messages]] may have them.
    */
  def data(@unused titles: Vector[TitleText]): Map[TitleText, PageAnswer] = Map.empty

  /** Texts of the wiki's interface in its own language, for a page that asks for one that
    * [[ExpansionSite.messages]] does not have (`{{int:…}}`, `mw.message`). A key is as a page
    * writes it, with `_` for each blank and a small first letter; it may have any characters and
    * any length. `sunday/de` is `sunday` in German, also when there is no page
    * `MediaWiki:Sunday/de`, so [[MessageAnswer.Missing]] says that the wiki has none in that
    * language either: a source that knows the wiki's own pages alone leaves such a key out, as any
    * other that it does not know about. Every one is left out unless a source says otherwise.
    */
  def messages(@unused keys: Vector[String]): Map[String, MessageAnswer] = Map.empty

  /** What the wiki has drawn of each of `asked`, all the timelines of a page, by their names. One
    * that the source did not look for is left out, and so is every one unless a source says
    * otherwise.
    */
  def timelines(@unused asked: Vector[TimelineAsked]): Map[String, TimelineFile] = Map.empty

/** A protection of a page.
  *
  * @param action
  *   what it is of, by MediaWiki's name: `edit`, `move`, `upload`, or `create` for a page that is
  *   not there
  * @param level
  *   who may still do it, by MediaWiki's name: `sysop`, `autoconfirmed`
  * @param expiry
  *   `None` for one without an end
  */
final case class OwnProtection(action: String, level: String, expiry: Option[Instant])

/** When a revision was saved, and by whom, `None` when that is hidden. */
final case class LastRevision(at: Instant, user: Option[UserTarget.Actor])

/** How many pages a category has.
  *
  * @param all
  *   with its `subcategories` and `files`
  */
final case class CategorySize(all: Long, subcategories: Long, files: Long):

  /** Those that are neither categories nor files. */
  def pages: Long = all - subcategories - files

object CategorySize:

  /** That of a category with nothing in it. */
  val Empty: CategorySize = CategorySize(0, 0, 0)

/** A scanned page of a work, and its number as the work's list of pages shows it, a piece of HTML
  * in the language of the wiki: `12`, `xii`, `Cover`, `12<sup>r</sup>`.
  */
final case class Scan(title: PageTitle, number: String)

/** The scans of a work in their order.
  *
  * @param isFile
  *   whether they are the pages of one file, so that `<pages>` names them by their places and not
  *   by their titles
  */
final case class ScansOf(scans: Vector[Scan], isFile: Boolean)

object ScansOf:

  /** `scans` of the work whose index page is `index`. They are the pages of one file when they are
    * called as that and by their places, in the digits of any language: `Page:Example.djvu/1`.
    */
  def of(index: PageTitle, scans: Vector[Scan]): ScansOf =
    val work = afterPrefix(index)
    val isFile = scans.nonEmpty && scans.zipWithIndex.forall: (scan, n) =>
      val name = afterPrefix(scan.title)
      val at = name.lastIndexOf('/')
      at == work.length && name.startsWith(work) &&
      placeOf(name.substring(at + 1)).contains(n + 1)
    ScansOf(scans, isFile)

  private def afterPrefix(title: PageTitle): String =
    title.value.substring(title.value.indexOf(':') + 1)

  private def placeOf(digits: String): Option[Int] =
    digits.codePoints.toArray.toVector
      .map(Character.digit(_, Decimal))
      .foldLeft(Option.when(digits.nonEmpty)("")): (read, digit) =>
        read.filter(_ => digit >= 0).map(_ + digit.toString)
      .flatMap(_.toIntOption)

  private val Decimal = 10

/** What a [[PageSource]] knows about a message. */
enum MessageAnswer:

  /** Its text, as wikitext with `$1` still in it. */
  case Found(text: String)

  /** The wiki has no such message. */
  case Missing

/** A `<timeline>` of a page.
  *
  * @param name
  *   under what the wiki keeps its picture, `{uploads}/timeline/{name}.svg`, which follows from its
  *   text alone; its areas lie beside it (`{name}.map`)
  * @param mayHaveLinks
  *   whether its text may have links, without which it has no areas
  */
final case class TimelineAsked(name: String, mayHaveLinks: Boolean)

/** What a [[PageSource]] knows about a `<timeline>`. */
enum TimelineFile:

  /** There is a picture. `areas` is the text of the file with the parts of it that are links, as
    * the wiki has it; only what a page may have is taken from it.
    */
  case Drawn(areas: Option[String])

  /** The wiki has no picture of it: its text is wrong, or the wiki never showed it. */
  case NotDrawn

/** What a [[PageSource]] knows about a file. */
enum FileAnswer:

  /** The file, of a shared repository too. */
  case Found(facts: FileFacts)

  /** There is no such file. */
  case Missing

/** What a link to a page shows of it. */
enum LinkedPage:

  /** There is no such page. */
  case Missing

  case Page

  /** The page only leads to another one. */
  case Redirect

object PageSource:

  /** All the pages that a wiki has: any other is missing. Of files it knows nothing. Of redirects
    * it knows those that begin with `#REDIRECT`, not with the word of the wiki's language. Of
    * messages it knows those that have a page, by the English name `MediaWiki:` of the namespace,
    * and not whether the software has any other.
    */
  def of(pages: Map[PageTitle, String]): PageSource =
    OfMap(pages, InEnglish.findPrefixOf(_).isDefined)

  /** The same, with the redirects of a wiki with `syntax`. */
  def of(pages: Map[PageTitle, String], syntax: WikiSyntax): PageSource =
    OfMap(pages, Wikitext.redirect(_, syntax).isDefined)

  private val OfMessages = "MediaWiki:"

  private val InEnglish = "(?i)\\s*+#redirect\\b".r

  private final class OfMap(texts: Map[PageTitle, String], isRedirect: String => Boolean)
      extends PageSource:

    private lazy val changed: Map[String, MessageAnswer] =
      texts.collect:
        case (title, text) if title.value.startsWith(OfMessages) =>
          Messages.keyOf(title.value.stripPrefix(OfMessages)) -> MessageAnswer.Found(text)

    override def messages(keys: Vector[String]): Map[String, MessageAnswer] =
      keys.flatMap(key => changed.get(key).map(key -> _)).toMap

    override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
      titles
        .map: title =>
          title -> texts
            .get(title)
            .fold(LinkedPage.Missing): text =>
              if isRedirect(text) then LinkedPage.Redirect else LinkedPage.Page
        .toMap

    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
      titles.map(title => title -> answer(title)).toMap

    private def answer(title: PageTitle): PageAnswer =
      texts.get(title).fold(PageAnswer.Missing)(PageAnswer.Found(_, None))

    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] =
      titles.map(title => title -> texts.contains(title)).toMap
