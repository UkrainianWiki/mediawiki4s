package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.io.IOException
import java.net.URI
import java.nio.charset.StandardCharsets.ISO_8859_1
import java.util.Locale

import scala.annotation.tailrec
import scala.concurrent.duration.*
import scala.util.{Try, Using}

import ox.timeoutEither
import sttp.client4.*
import sttp.model.{HeaderNames, MediaType, StatusCode, Uri}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Failure, HashtagTool, LiveReads, PageText}
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.{ApiError, UserAgent}

/** A published report over the network: its page from a Wikimedia wiki, and the tabs that it links
  * to by their public links. Nothing is sent but the addresses and the User-Agent: no cookie and no
  * credentials, so that what is not public stays unread. Each document has `patience`, the reading
  * of its body included.
  */
private[cli] final class PublishedFetch(
    backend: Backend[Identity],
    userAgent: UserAgent,
    patience: FiniteDuration
) extends PublishedSource:
  import PublishedFetch.*

  def this(backend: Backend[Identity], userAgent: UserAgent) =
    this(backend, userAgent, PublishedFetch.Patience)

  def page(address: PageAddress): Either[FetchProblem, PageText] =
    if !Site.wikimediaWiki(address.wiki).endpoint.host.exists(Site.isWikimediaHost) then
      Left(FetchProblem.OtherHost)
    else
      inTime {
        try
          Using.resource(reads())(
            _(address.wiki).pageText(address.title).toRight(FetchProblem.Gone)
          )
        catch
          case ApiError(PrivateWiki, _, _, _, _)                => Left(FetchProblem.NotPublic)
          case e if Failure.isOfWiki(e) && !Http.interrupted(e) => Left(FetchProblem.NoAnswer)
      }

  private def reads(): LiveReads = LiveReads(
    Counting.opening(None, userAgent, backend, _ => ()),
    HashtagTool(Http(backend, userAgent, wait => Thread.sleep(wait.toMillis)))
  )

  /** The export of the tab as `.xlsx`, which has its formulas, but not the comments of cells. */
  def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] =
    for
      first <- exported(address).toRight(FetchProblem.Gone)
      bytes <- inTime(
        try follow(first, 0)
        catch
          case e: (SttpClientException | IOException) if !Http.interrupted(e) =>
            Left(FetchProblem.NoAnswer)
      )
      sheets <- Workbook.read(bytes).left.map {
        case WorkbookError.TooBig                              => FetchProblem.TooBig
        case WorkbookError.NotWorkbook | WorkbookError.Damaged => FetchProblem.NotWorkbook
      }
    yield sheets

  private def inTime[A](read: => Either[FetchProblem, A]): Either[FetchProblem, A] =
    timeoutEither(patience, FetchProblem.NoAnswer)(read)

  /** The body at `address`, or where that sends on to: each address is looked at before it is
    * asked.
    */
  @tailrec
  private def follow(address: URI, redirects: Int): Either[FetchProblem, Array[Byte]] =
    if isSignIn(address) then Left(FetchProblem.NotPublic)
    else if !isAsked(address) then Left(FetchProblem.OtherHost)
    else
      val answer = ask(address)
      if answer.code.isRedirect then
        answer.header(HeaderNames.Location).flatMap(resolved(address, _)) match
          case Some(next) if redirects < MostRedirects => follow(next, redirects + 1)
          case _                                       => Left(FetchProblem.NoAnswer)
      else body(answer)

  /** One byte more than the most is read, by which a longer body is told. */
  private def ask(address: URI): Response[Array[Byte]] =
    backend.send(
      basicRequest
        .get(asGiven(address))
        .header(HeaderNames.UserAgent, userAgent.value, DuplicateHeaderBehavior.Replace)
        .followRedirects(false)
        .response(asInputStreamAlways(_.readNBytes(MostBytes + 1)))
    )

private[cli] object PublishedFetch:

  private val Patience = 30.seconds
  private val MostRedirects = 5
  private val MostBytes = 10_485_760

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

  private def body(answer: Response[Array[Byte]]): Either[FetchProblem, Array[Byte]] =
    answer.code match
      case StatusCode.Unauthorized | StatusCode.Forbidden => Left(FetchProblem.NotPublic)
      case StatusCode.NotFound | StatusCode.Gone          => Left(FetchProblem.Gone)
      case code if !code.isSuccess                        => Left(FetchProblem.NoAnswer)
      case _ if answer.body.length > MostBytes            => Left(FetchProblem.TooBig)
      case _ if isPage(answer)                            => Left(FetchProblem.NotPublic)
      case _                                              => Right(answer.body)

  private val PageStart = """(?is)\s*<(?:!doctype\s+html|html)\b.*""".r

  /** As much of a body as shows whether it is a page. */
  private val StartLength = 200

  /** Whether a page for a person came, which asks to sign in, with a status of success too. */
  private def isPage(answer: Response[Array[Byte]]): Boolean =
    answer.contentType.exists(
      _.toLowerCase(Locale.ROOT).startsWith(MediaType.TextHtml.toString)
    ) || PageStart.matches(String(answer.body.take(StartLength), ISO_8859_1))
