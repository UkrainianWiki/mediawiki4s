package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.net.{URLDecoder, URLEncoder}
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.Sheet
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.PageText
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Where a published report is had from: each document is asked for once, one after another. */
trait PublishedSource:

  /** The latest text of the page, or of the one that it redirects to, with the title of the page
    * that came: that title may name another year.
    */
  def page(address: PageAddress): Either[FetchProblem, PublishedPage]

  /** The sheets of the workbook that has the tab; all of the document's without a tab. */
  def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]]

  /** The same with the document's own title, for a source that knows it. */
  def workbook(address: SheetAddress): Either[FetchProblem, PublishedWorkbook] =
    sheet(address).map(PublishedWorkbook(None, _))

/** The sheets of a spreadsheet, and its own title where the site told it. */
final case class PublishedWorkbook(title: Option[String], sheets: Vector[Sheet])

/** A page as it was read, by the `title` that the wiki gives it. */
final case class PublishedPage(title: PageTitle, text: PageText)

/** Why a document was not had: `NotNow` when the site says that it is busy or failing, `NoAnswer`
  * when nothing came or what came tells no other reason. `text` names no address and quotes nothing
  * that was answered.
  */
enum FetchProblem(val reason: Reason):
  case NoAnswer extends FetchProblem(Reason.NoAnswer)
  case NotNow extends FetchProblem(Reason.NotNow)
  case Gone extends FetchProblem(Reason.Gone)
  case NotPublic extends FetchProblem(Reason.NotPublic)
  case TooBig extends FetchProblem(Reason.TooBig)
  case NotWorkbook extends FetchProblem(Reason.NotWorkbook)
  case OtherHost extends FetchProblem(Reason.OtherHost)

  def text: String = reason.text

/** A page of a Wikimedia wiki: the wiki's id, as `Site.wikimediaWiki` takes it, and the title. */
final case class PageAddress(wiki: String, title: PageTitle):

  /** The address that a browser shows the page at. */
  def url: String =
    val encoded = URLEncoder.encode(title.value.replace(' ', '_'), UTF_8)
    s"https://$wiki.org/wiki/${encoded.replace("%2F", "/").replace("%3A", ":")}"

object PageAddress:

  /** `https` alone, a host without a user or a port, then the path and the query. */
  private val Address = """(?i:https)://([A-Za-z0-9.-]+)(/[^?#]*)(?:\?([^#]*))?(?:#.*)?""".r
  private val Pages = "/wiki/(.+)".r
  private val Scripts = Set("/w/index.php", "/wiki/")
  private val TitleKey = "title="
  private val Domain = ".org"

  /** What no title has: `\ufffd` stands for bytes that are no text. */
  private val NoTitle = """[\p{Cntrl}\ufffd<>\[\]{}|#]""".r.unanchored

  /** The page that a browser shows at `address`, `None` when it is not a Wikimedia wiki's. The
    * section that the address names is dropped, and so is a revision: the latest is read. An
    * address that gives two titles is refused.
    */
  def of(address: String): Option[PageAddress] = address.trim match
    case Address(host, path, query) if Site.isWikimediaHost(host) =>
      val inQuery = Option(query).toVector.flatMap(titlesIn)
      val title = path match
        case Pages(title) if inQuery.isEmpty => decoded(title.replace("+", "%2B"))
        case _ if Scripts(path)              =>
          Option(inQuery).collect { case Vector(one) => one }.flatMap(decoded)
        case _ => None
      title.map(PageAddress(host.toLowerCase(Locale.ROOT).stripSuffix(Domain), _))
    case _ => None

  private def titlesIn(query: String): Vector[String] =
    query.split('&').toVector.filter(_.startsWith(TitleKey)).map(_.drop(TitleKey.length))

  private def decoded(text: String): Option[PageTitle] =
    Try(URLDecoder.decode(text, UTF_8)).toOption
      .map(_.replace('_', ' ').trim)
      .filterNot(title => title.isEmpty || NoTitle.matches(title))
      .map(PageTitle(_))
