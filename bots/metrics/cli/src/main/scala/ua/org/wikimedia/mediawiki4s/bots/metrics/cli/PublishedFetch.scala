package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.io.IOException
import java.net.URI
import java.nio.charset.StandardCharsets.ISO_8859_1
import java.util.Locale

import scala.annotation.tailrec
import scala.concurrent.duration.*
import scala.util.Try

import ox.timeoutEither
import sttp.client4.*
import sttp.model.{HeaderNames, MediaType, StatusCode, Uri}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.RetryPolicy
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.{Sheet, Workbook, WorkbookError}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.PageText
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.Failure
import ua.org.wikimedia.mediawiki4s.bots.{BotConfig, Site, Sites}
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.modules.Revisions
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.{ApiError, HttpError, RetriesExhausted, UserAgent, Wiki}

/** A published report over the network: its page from a Wikimedia wiki, and the tabs that it links
  * to by their public links. Nothing is sent but the addresses and the User-Agent: no cookie and no
  * credentials, so that what is not public stays unread. `userAgent`, which may have a person's own
  * contact, is for the wiki alone; the spreadsheet service is told the project's page. Each
  * document has `patience`, the reading of its body included.
  */
private[cli] final class PublishedFetch(
    backend: Backend[Identity],
    userAgent: UserAgent,
    patience: FiniteDuration
) extends PublishedSource:
  import PublishedFetch.*

  def this(backend: Backend[Identity], userAgent: UserAgent) =
    this(backend, userAgent, PublishedFetch.Patience)

  def page(address: PageAddress): Either[FetchProblem, PublishedPage] =
    if !Site.wikimediaWiki(address.wiki).endpoint.host.exists(Site.isWikimediaHost) then
      Left(FetchProblem.OtherHost)
    else
      inTime {
        try pageOf(address).toRight(FetchProblem.Gone)
        catch
          case ApiError(PrivateWiki, _, _, _, _)                => Left(FetchProblem.NotPublic)
          case e if Failure.isOfWiki(e) && !Http.interrupted(e) =>
            Left(if isBusy(e) then FetchProblem.NotNow else FetchProblem.NoAnswer)
      }

  /** The latest text, a redirect followed, with the title of the page that it leads to. */
  private def pageOf(address: PageAddress): Option[PublishedPage] =
    val read = for
      case PageResult.Found(id, _, title, props, _) <-
        wiki(address.wiki).query
          .titles(Vector(address.title))
          .redirects()
          .prop(Revisions(TextFields))
          .pages
          .all
      latest <- props.revisions
      text <- latest.content
    yield PublishedPage(title, PageText(id, latest.revid, latest.timestamp, text))
    read.headOption

  private def wiki(id: String): Wiki[Identity] =
    val config = BotConfig.forSite(Site.wikimediaWiki(id), userAgent, _ => ())
    Sites.anonymous(config.copy(retry = Retries), backend)

  /** The export of the tab as `.xlsx`, which has its formulas, but not the comments of cells. */
  def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] =
    workbook(address).map(_.sheets)

  /** The same, with the title in the name of the export. */
  override def workbook(address: SheetAddress): Either[FetchProblem, PublishedWorkbook] =
    for
      first <- exported(address).toRight(FetchProblem.Gone)
      answer <- inTime(
        try follow(first, 0)
        catch
          case e: (SttpClientException | IOException) if !Http.interrupted(e) =>
            Left(FetchProblem.NoAnswer)
      )
      sheets <- Workbook.read(answer.body).left.map {
        case WorkbookError.TooBig                              => FetchProblem.TooBig
        case WorkbookError.NotWorkbook | WorkbookError.Damaged => FetchProblem.NotWorkbook
      }
    yield PublishedWorkbook(
      answer.header(HeaderNames.ContentDisposition).flatMap(DocumentTitle.of),
      sheets
    )

  private def inTime[A](read: => Either[FetchProblem, A]): Either[FetchProblem, A] =
    timeoutEither(patience, FetchProblem.NoAnswer)(read)

  /** The answer with a body at `address`, or where that sends on to: each address is looked at
    * before it is asked.
    */
  @tailrec
  private def follow(address: URI, redirects: Int): Either[FetchProblem, Response[Array[Byte]]] =
    if isSignIn(address) then Left(FetchProblem.NotPublic)
    else if !isAsked(address) then Left(FetchProblem.OtherHost)
    else
      val answer = ask(address)
      if answer.code.isRedirect then
        answer.header(HeaderNames.Location).flatMap(resolved(address, _)) match
          case Some(next) if redirects < MostRedirects => follow(next, redirects + 1)
          case _                                       => Left(FetchProblem.NoAnswer)
      else withBody(answer)

  /** One byte more than the most is read, by which a longer body is told. */
  private def ask(address: URI): Response[Array[Byte]] =
    backend.send(
      basicRequest
        .get(asGiven(address))
        .header(HeaderNames.UserAgent, ProjectAgent.value, DuplicateHeaderBehavior.Replace)
        .followRedirects(false)
        .response(asInputStreamAlways(_.readNBytes(MostBytes + 1)))
    )

private[cli] object PublishedFetch:

  private val Patience = 30.seconds
  private val MostRedirects = 5
  private val MostBytes = 10_485_760

  /** Few enough to end within the time that a document has. */
  private val Retries = RetryPolicy(maxAttempts = 3, initialDelay = 1.second)

  private val TextFields = Revisions.ids ++ Revisions.timestamp ++ Revisions.content

  /** It names the project's page as the contact, whatever is set for the wikis. */
  private val ProjectAgent = Counting.agent(Map.empty)

  /** The code by which a wiki refuses who is not its member. */
  private val PrivateWiki = "readapidenied"

  private val Sheets = "docs.google.com"

  /** Where the service keeps what it exports, a host for each. */
  private val Exports = ".googleusercontent.com"
  private val SignIn = "accounts.google.com"
  private val Secure = "https"
  private val SecurePort = 443

  /** The id comes from a page that anybody can edit, so nothing else gets into the address. */
  private val DocumentId = "[A-Za-z0-9_-]+".r

  private def isBusy(code: StatusCode): Boolean =
    code == StatusCode.TooManyRequests || code.isServerError

  /** Whether a wiki answered that it is busy or failing: of its own errors only those are tried
    * again until the attempts run out.
    */
  private def isBusy(error: Throwable): Boolean = error match
    case HttpError(status, _, _)                    => isBusy(StatusCode(status))
    case RetriesExhausted(_, _: ApiError)           => true
    case RetriesExhausted(_, HttpError(code, _, _)) => isBusy(StatusCode(code))
    case _                                          => false

  private def exported(address: SheetAddress): Option[URI] =
    Option.when(DocumentId.matches(address.document)) {
      val tab = address.tab.fold("")(id => s"&gid=${id.toString}")
      URI.create(s"$Secure://$Sheets/spreadsheets/d/${address.document}/export?format=xlsx$tab")
    }

  private def hostOf(address: URI): String =
    Option(address.getHost).fold("")(_.toLowerCase(Locale.ROOT))

  private def isSignIn(address: URI): Boolean = hostOf(address) == SignIn

  private def isAsked(address: URI): Boolean =
    val host = hostOf(address)
    Secure.equalsIgnoreCase(address.getScheme) &&
    (host == Sheets || host.endsWith(Exports)) &&
    Option(address.getRawUserInfo).isEmpty &&
    (address.getPort == -1 || address.getPort == SecurePort)

  /** With its path and query as they stand: read anew, an escape could be written in another way,
    * and the service signs what it sends on to.
    */
  private def asGiven(address: URI): Uri =
    val ascii = URI.create(address.toASCIIString)
    val path = Option(ascii.getRawPath).fold("")(_.stripPrefix("/"))
    val site = Uri(Secure, hostOf(ascii)).addPathSegment(Uri.Segment(path, identity))
    Option(ascii.getRawQuery).fold(site)(query =>
      site.addQuerySegment(Uri.QuerySegment.Plain(query, identity))
    )

  /** `location` as it is meant at `address`, `None` when it is no address. */
  private def resolved(address: URI, location: String): Option[URI] =
    Try(address.resolve(location.trim)).toOption

  /** The `answer` when its body can be a workbook. */
  private def withBody(
      answer: Response[Array[Byte]]
  ): Either[FetchProblem, Response[Array[Byte]]] =
    answer.code match
      case StatusCode.Unauthorized | StatusCode.Forbidden => Left(FetchProblem.NotPublic)
      case StatusCode.NotFound | StatusCode.Gone          => Left(FetchProblem.Gone)
      case code if isBusy(code)                           => Left(FetchProblem.NotNow)
      case code if !code.isSuccess                        => Left(FetchProblem.NoAnswer)
      case _ if answer.body.length > MostBytes            => Left(FetchProblem.TooBig)
      case _ if isPage(answer)                            => Left(FetchProblem.NotPublic)
      case _                                              => Right(answer)

  private val PageStart = """(?is)\s*<(?:!doctype\s+html|html)\b.*""".r

  /** As much of a body as shows whether it is a page. */
  private val StartLength = 200

  /** Whether a page for a person came, which asks to sign in, with a status of success too. */
  private def isPage(answer: Response[Array[Byte]]): Boolean =
    answer.contentType.exists(
      _.toLowerCase(Locale.ROOT).startsWith(MediaType.TextHtml.toString)
    ) || PageStart.matches(String(answer.body.take(StartLength), ISO_8859_1))
