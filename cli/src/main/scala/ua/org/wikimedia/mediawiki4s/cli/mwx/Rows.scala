package ua.org.wikimedia.mediawiki4s.cli.mwx

import scala.annotation.tailrec
import scala.util.control.NonFatal

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.Continuation
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.cli.StopSignal

/** What one row of a read is. */
private[mediawiki4s] enum RowMode:

  /** An element of `query.{key}`, the one list module's items. */
  case ListItems(key: String)

  /** A page of `query.pages`, merged across the responses of one batch. */
  case Pages

  /** A whole response body. */
  case Responses

/** How far a read goes. */
private[mediawiki4s] enum Extent:

  /** The first answer (a response, or a batch of merged pages), the design's default. */
  case FirstAnswer

  /** At most `n` rows (`--rows n`). */
  case Rows(n: Int)

  /** To the end (`--all`). */
  case All

/** The rows of a request, read through `wiki.pager`, which follows `continue` (and a one-module
  * `query-continue`), each with the value of every secret by name as `<redacted>`
  * ([[Redact.json]]): `meta=tokens`, `centralauthtoken` and the like print no token.
  */
private[mediawiki4s] object Rows:

  private val Query = "query"
  private val ListParam = "list"
  private val PagesKey = "pages"
  private val PageIdKey = "pageid"
  private val TitleKey = "title"
  private val PageSetParams = Set("titles", "pageids", "revids", "generator")
  private val MultiSeparator = '|'

  /** The rows of `request`: whole responses with `raw` or for an action other than `query`; the
    * pages of `query.pages` with a page set or a generator; the items of the list module when
    * `list` names exactly one; else whole responses.
    */
  def mode(request: ApiRequest, raw: Boolean): RowMode =
    val names = request.params.map((name, _) => name).toSet
    lazy val lists = request.params.collectFirst { case (ListParam, value) => values(value) }
    if raw || request.action != Query then RowMode.Responses
    else if names.exists(PageSetParams) then RowMode.Pages
    else
      lists match
        case Some(Vector(list)) => RowMode.ListItems(list)
        case _                  => RowMode.Responses

  private def values(value: ParamValue): Vector[String] = value match
    case ParamValue.Single(text)   => text.split(MultiSeparator).toVector.filter(_.nonEmpty)
    case ParamValue.Multi(several) => several.toVector
    case ParamValue.Flag           => Vector.empty

  /** Reads the rows of `request` in `mode`, giving each to `emit` once its answer is complete (a
    * response; for [[RowMode.Pages]] the responses up to `batchcomplete`), as far as `extent` says.
    *
    * With `resume` the read starts at its `continue` keys and skips its first `skip` rows; every
    * token is one of `tokens`, which names the read. It ends:
    *   - at the end of the result: `Right(None)`;
    *   - at the extent: the token of the answer cut, with the rows of it given, or of the next
    *     request when the answer was given whole: `Right(Some(token))`;
    *   - at a stop requested on `stop`, which is read before each request: the token of the request
    *     that was not sent (for [[RowMode.Pages]] of the batch it began, whose earlier responses
    *     are dropped): `Right(Some(token))`;
    *   - at a failure: the error and the token of the answer that failed, with the rows of it given
    *     before (only those a resumed token skipped): `Left((error, token))`.
    */
  def read(
      wiki: Wiki[Identity],
      request: ApiRequest,
      mode: RowMode,
      extent: Extent,
      resume: Option[ResumeToken],
      tokens: ResumeToken.Read,
      stop: StopSignal,
      emit: ujson.Value => Unit
  ): Either[(Throwable, ResumeToken), Option[ResumeToken]] =
    val pager = wiki.pager(request)
    val room = extent match
      case Extent.Rows(n) => n
      case _              => Int.MaxValue

    def answer(start: Option[Continuation]): Answer = mode match
      case RowMode.Pages        => batch(start, PageMerge.Empty)
      case RowMode.ListItems(k) => single(start)(response => items(response, k))
      case RowMode.Responses    => single(start)(response => Vector(redacted(response)))

    def single(start: Option[Continuation])(rows: ApiResponse => Vector[ujson.Value]): Answer =
      step(start).fold(Answer.Failed(_), (response, next) => Answer.Read(rows(response), next))

    // A stop is read before each request after the batch's first, which `loop` reads it before.
    @tailrec
    def batch(at: Option[Continuation], held: PageMerge): Answer =
      step(at) match
        case Left(error)             => Answer.Failed(error)
        case Right((response, next)) =>
          val merged = held.add(pages(response))
          if response.batchComplete || next.isEmpty then Answer.Read(merged.rows, next)
          else if stop.requested then Answer.Stopped
          else batch(next, merged)

    def step(at: Option[Continuation]): Either[Throwable, (ApiResponse, Option[Continuation])] =
      try
        val got = pager.step(at)
        got.items match
          case Vector(response) => Right((response, got.next))
          case other => Left(IllegalStateException(s"a step gave ${other.size} responses"))
      catch case NonFatal(error) => Left(error)

    @tailrec
    def loop(start: Option[Continuation], skip: Int, emitted: Int): Ended =
      val token = tokens.at(start, skip)
      if stop.requested then Right(Some(token))
      else
        answer(start) match
          case Answer.Failed(error)    => Left((error, token))
          case Answer.Stopped          => Right(Some(token))
          case Answer.Read(rows, next) =>
            val fresh = rows.drop(skip)
            val shown = fresh.take(room - emitted)
            shown.foreach(emit)
            val total = emitted + shown.size
            if shown.size < fresh.size then Right(Some(tokens.at(start, skip + shown.size)))
            else
              next match
                case None                                                     => Right(None)
                case Some(_) if extent == Extent.FirstAnswer || total >= room =>
                  Right(Some(tokens.at(next, 0)))
                case Some(_) => loop(next, 0, total)

    val start = resume.flatMap(_.continuation)
    loop(start, resume.fold(0)(_.skip), 0)

  private type Ended = Either[(Throwable, ResumeToken), Option[ResumeToken]]

  /** How the reading of one answer ended. */
  private enum Answer:
    case Read(rows: Vector[ujson.Value], next: Option[Continuation])
    case Stopped
    case Failed(error: Throwable)

  /** The items of `query.{key}`: an array's elements, any other value as one row. */
  private def items(response: ApiResponse, key: String): Vector[ujson.Value] =
    queryPart(response, key) match
      case Some(ujson.Arr(elements)) => elements.toVector
      case Some(other)               => Vector(other)
      case None                      => Vector.empty

  private def pages(response: ApiResponse): Vector[ujson.Value] =
    queryPart(response, PagesKey).flatMap(_.arrOpt).fold(Vector.empty)(_.toVector)

  /** The body every row is taken from: a secret's value, a token's among them, as `<redacted>`
    * ([[Redact.json]]), so no format prints one.
    */
  private def redacted(response: ApiResponse): ujson.Value = Redact.json(response.body)

  private def queryPart(response: ApiResponse, key: String): Option[ujson.Value] =
    for
      body <- redacted(response).objOpt
      query <- body.get(Query).flatMap(_.objOpt)
      part <- query.get(key)
    yield part

  /** What a page is merged by: its id, else its title (a missing or invalid title has no id), else
    * its place in the batch, so a page without either is a row of its own.
    */
  private enum PageKey:
    case Id(id: Double)
    case Title(title: String)
    case Alone(index: Int)

  /** The pages of a batch so far, in the order first seen. */
  private final case class PageMerge(order: Vector[PageKey], pages: Map[PageKey, ujson.Value]):

    def add(more: Vector[ujson.Value]): PageMerge =
      more.foldLeft(this) { (merge, page) =>
        val key = keyOf(page, merge.order.size)
        merge.pages.get(key) match
          case Some(seen) => merge.copy(pages = merge.pages.updated(key, combine(seen, page)))
          case None       => PageMerge(merge.order :+ key, merge.pages.updated(key, page))
      }

    def rows: Vector[ujson.Value] = order.map(pages)

  private object PageMerge:
    val Empty: PageMerge = PageMerge(Vector.empty, Map.empty)

  private def keyOf(page: ujson.Value, index: Int): PageKey =
    val fields = page.objOpt
    fields
      .flatMap(_.get(PageIdKey))
      .flatMap(_.numOpt)
      .map(PageKey.Id(_))
      .orElse(fields.flatMap(_.get(TitleKey)).flatMap(_.strOpt).map(PageKey.Title(_)))
      .getOrElse(PageKey.Alone(index))

  /** Two parts of one page: arrays concatenated, objects merged key by key, else the later. */
  private[mwx] def combine(earlier: ujson.Value, later: ujson.Value): ujson.Value =
    (earlier, later) match
      case (ujson.Arr(first), ujson.Arr(second)) => ujson.Arr.from(first ++ second)
      case (ujson.Obj(first), ujson.Obj(second)) =>
        val keys = first.keys.toVector ++ second.keys.filterNot(first.contains)
        ujson.Obj.from(keys.map { key =>
          key -> second.get(key).fold(first(key))(b => first.get(key).fold(b)(combine(_, b)))
        })
      case (_, value) => value
