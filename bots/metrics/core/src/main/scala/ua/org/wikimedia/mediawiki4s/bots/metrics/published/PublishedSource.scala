package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.bots.metrics.PageText

/** Where a published report is had from: each document is asked for once, one after another. */
trait PublishedSource:

  /** The latest text of the page, or of the one that it redirects to. */
  def page(address: PageAddress): Either[FetchProblem, PageText]

  /** The sheets of the workbook that has the tab; all of the document's without a tab. */
  def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]]

/** Why a document was not had. `text` names no address and quotes nothing that was answered. */
enum FetchProblem(val text: String):
  case NoAnswer extends FetchProblem("no answer came")
  case Gone extends FetchProblem("it is not there")
  case NotPublic extends FetchProblem("it is not public")
  case TooBig extends FetchProblem("it is too big to be read")
  case NotWorkbook extends FetchProblem("what came is no workbook that can be read")
  case OtherHost extends FetchProblem("its address leads to a site that the bot does not ask")

/** A page of a Wikimedia wiki: the wiki's id, as `Site.wikimediaWiki` takes it, and the title. */
final case class PageAddress(wiki: String, title: String)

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
    * section that the address names is dropped, and so is a revision: the latest is read.
    */
  def of(address: String): Option[PageAddress] = address.trim match
    case Address(host, path, query) if Site.isWikimediaHost(host) =>
      val title = path match
        case Pages(title)       => decoded(title.replace("+", "%2B"))
        case _ if Scripts(path) => Option(query).flatMap(titleIn)
        case _                  => None
      title.map(PageAddress(host.toLowerCase(Locale.ROOT).stripSuffix(Domain), _))
    case _ => None

  private def titleIn(query: String): Option[String] =
    query.split('&').find(_.startsWith(TitleKey)).flatMap(of => decoded(of.drop(TitleKey.length)))

  private def decoded(text: String): Option[String] =
    Try(URLDecoder.decode(text, UTF_8)).toOption
      .map(_.replace('_', ' ').trim)
      .filterNot(title => title.isEmpty || NoTitle.matches(title))
