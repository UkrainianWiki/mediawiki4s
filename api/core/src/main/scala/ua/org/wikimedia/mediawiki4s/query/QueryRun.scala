package ua.org.wikimedia.mediawiki4s.query

import scala.util.control.NonFatal

import sttp.monad.MonadError
import sttp.monad.syntax.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.{ApiError, ApiMessage, DecodeError, Wiki, WikiError}

/** The requests of one query, as [[QueryBuilder.plan]] gives them for one limit. */
private[mediawiki4s] enum QueryPlan:

  /** An explicit page set: its deduplicated values, the most values one request carries, and the
    * request of a chunk of values.
    */
  case Explicit(values: Vector[String], size: Int, request: Seq[String] => ApiRequest)

  /** A generator: one request that the server pages. */
  case Generated(request: ApiRequest)

private[mediawiki4s] object QueryRun:

  /** What ends the `continue` value's own part, before the list of the finished modules. */
  private val Finished = "||"

  /** The continuation key holding the position in an explicit page set; it is never sent to the
    * server, and with it a continuation is a complete resume token: a pager built again from an
    * equal query resumes from it. The position does not depend on the limit. `{offset}` is the
    * number of values that earlier chunks have finished; the next chunk is cut from there with the
    * limit current then. `{offset}:{size}` names the chunk in progress, whose server continuation
    * the same continuation carries; a resume sends exactly those values. Absent means offset 0; a
    * generator's position is always 0.
    *
    * A continuation that `fragments` takes from a response that did not complete its batch carries
    * the suffix [[PartialMarker]] (`0:2/partial`, `0/partial`): it resumes `fragments` only, and
    * `pages` and `batches` refuse it inside `F`, because they would take the rest of the batch for
    * complete pages.
    */
  val ChunkKey: String = "mediawiki4s-batch"

  /** The suffix of a position taken inside a batch. */
  val PartialMarker: String = "/partial"

  /** The request of one step: `size` values from `offset` of `total` (all 0 for a generator). */
  private final case class Chunk(request: ApiRequest, offset: Int, size: Int, total: Int):
    /** Part of an explicit page set; a generator's chunk holds no values. */
    def explicit: Boolean = size > 0

  /** Where a page is merged: its id, else its title; a page with neither stands alone. */
  private enum Key:
    case Id(value: Long)
    case Title(value: String)
    case Alone(index: Int)

  /** A page so far: its JSON merged over the answers that carried it ([[mergeRaw]]). */
  private final case class Entry(raw: ujson.Obj)

  /** The responses of one step so far. */
  private final case class Acc(
      order: Vector[Key],
      entries: Map[Key, Entry],
      interwiki: Vector[PageResult.Interwiki],
      titles: TitleMap,
      warnings: List[ApiMessage]
  )

  private val emptyAcc = Acc(Vector.empty, Map.empty, Vector.empty, TitleMap.empty, Nil)

  /** `later`'s keys added to `earlier`'s: two arrays are concatenated, two objects joined by the
    * same rule, otherwise the earlier value stays. This is the one join of a page's answers:
    * MediaWiki sends no finished module again in a later answer of the same batch
    * (`ApiContinuationManager` lists the finished modules in `continue` and skips them), so the
    * parts of an array are disjoint, and an object comes again only with its next part
    * (`wbentityusage`, whose items are an object by their ids).
    */
  private def mergeRaw(earlier: ujson.Obj, later: ujson.Obj): ujson.Obj =
    val out = ujson.Obj.from(earlier.value)
    later.value.foreach { (key, value) =>
      (out.value.get(key), value) match
        case (None, _)                          => out(key) = value
        case (Some(ujson.Arr(a)), ujson.Arr(b)) => out(key) = ujson.Arr.from(a ++ b)
        case (Some(a: ujson.Obj), b: ujson.Obj) => out(key) = mergeRaw(a, b)
        case _                                  => ()
    }
    out

  private def asObj(what: String, value: ujson.Value): ujson.Obj = value match
    case o: ujson.Obj => o
    case other        =>
      throw new IllegalStateException(s"$what is not an object: ${ApiResponse.shown(other)}")

  private def stuck(continuation: Continuation): DecodeError =
    DecodeError(
      "the query continuation did not advance",
      new IllegalStateException(s"continue=${continuation.params}")
    )

/** Runs the requests of one query. `plan(limit)` gives the page set and how to request it; each
  * chunk of an explicit page set has its own continuation. `row` builds a found page's row from one
  * value per module, in module order, and `slice` a slice row the same way. A page's answers are
  * merged as JSON; its row is decoded once, when its batch is complete. Nothing is requested before
  * a pager runs a step, and every failure surfaces inside `F`.
  */
private[mediawiki4s] final class QueryRun[F[_], R, P](
    wiki: Wiki[F],
    plan: Int => QueryPlan,
    modules: Vector[PropModule[?, ?, ?]],
    row: Vector[Any] => R,
    slice: Vector[Any] => P
):
  import QueryRun.*

  private val monad = wiki.monad
  private given MonadError[F] = monad
  private val props = modules.map(_.asInstanceOf[PropModule[?, Any, Any]])

  /** One item per complete batch: the step's requests are followed until `batchcomplete`. */
  def batches: Pager[F, QueryBatch[R, P]] = Pager.fromStep(monad, wiki.runtime)(batchStep)

  /** Complete pages, one batch per step. */
  def pages: Pager[F, PageResult[R, P]] = collect { case page => page }

  /** Complete pages that `pf` is defined at, one batch per step. */
  def collect[B](pf: PartialFunction[PageResult[R, P], B]): Pager[F, B] =
    Pager.fromStep(monad, wiki.runtime) { continuation =>
      monad.map(batchStep(continuation)) { batch =>
        Batch(batch.items.flatMap(_.pages).collect(pf), batch.next, batch.warnings)
      }
    }

  /** The pages of each response as it holds them, read as slices, one response per step. A
    * continuation taken inside a batch is marked with [[QueryRun.PartialMarker]] and resumes
    * `fragments` only.
    */
  def fragments: Pager[F, PageFragment[P]] =
    Pager.fromStep(monad, wiki.runtime) { continuation =>
      prepared(continuation, insideBatch = true) {
        case (None, _)             => monad.unit(Batch(Vector.empty, None, Nil))
        case (Some(chunk), server) =>
          monad.flatMap(send(chunk, server)) { response =>
            guarded {
              response.continuation.filter(server.contains).foreach(c => throw stuck(c))
              val acc = add(emptyAcc, response)
              val inside = response.continuation.isDefined && !response.batchComplete
              Batch(sliced(acc), next(response, chunk, inside), acc.warnings)
            }
          }
      }
    }

  private def batchStep(continuation: Option[Continuation]): F[Batch[QueryBatch[R, P]]] =
    prepared(continuation, insideBatch = false) {
      case (None, _)             => monad.unit(Batch(Vector.empty, None, Nil))
      case (Some(chunk), server) =>
        type State = (Option[Continuation], Acc, Set[Continuation])
        wiki.runtime.loop[State, Batch[QueryBatch[R, P]]]((server, emptyAcc, server.toSet)) {
          case (current, acc, seen) =>
            monad.flatMap(send(chunk, current)) { response =>
              guarded {
                val updated = add(acc, response)
                response.continuation.filter(seen).foreach(c => throw stuck(c))
                response.continuation match
                  case Some(c) if !response.batchComplete => Left((Some(c), updated, seen + c))
                  case _                                  =>
                    val batch = QueryBatch(results(updated), updated.titles)
                    Right(Batch(Vector(batch), next(response, chunk), updated.warnings))
              }
            }
        }
    }

  /** Reads the limit, the plan and the position inside `F`, then runs `body` with the chunk of this
    * step (None for an empty page set) and the server's part of the continuation. A position taken
    * inside a batch is accepted only when `insideBatch` is set (by `fragments`).
    */
  private def prepared[B](continuation: Option[Continuation], insideBatch: Boolean)(
      body: ((Option[Chunk], Option[Continuation])) => F[B]
  ): F[B] =
    for
      limit <- monad.suspend(wiki.multiValueLimit)
      cursor <-
        try
          val params = continuation.fold(Map.empty[String, String])(_.params)
          val server = params - ChunkKey
          val position = params.get(ChunkKey).map(unmarked(_, insideBatch))
          val chunk = locate(plan(limit), params.get(ChunkKey), position)
          monad.unit((chunk, Option.when(server.nonEmpty)(Continuation(server))))
        catch case NonFatal(e) => monad.error(e)
      result <- body(cursor)
    yield result

  /** `value` without its [[PartialMarker]]; a marked value fails with `IllegalArgumentException`
    * unless `insideBatch` is set, and so does a malformed one.
    */
  private def unmarked(value: String, insideBatch: Boolean): String =
    def bad(why: String) = throw IllegalArgumentException(s"$ChunkKey=$value: $why")
    val position = value.stripSuffix(PartialMarker)
    if position.isEmpty || position.contains('/') then
      bad(s"not {position} or {position}$PartialMarker")
    if position != value && !insideBatch then
      bad("a continuation taken inside a batch resumes fragments only, not pages or batches")
    position

  /** The chunk at `position`, the unmarked part of `value`; a malformed position fails with
    * `IllegalArgumentException`.
    */
  private def locate(
      plan: QueryPlan,
      value: Option[String],
      position: Option[String]
  ): Option[Chunk] =
    def bad(why: String) = throw IllegalArgumentException(s"$ChunkKey=${value.get}: $why")
    def number(text: String) = text.toIntOption.getOrElse(bad(s"$text is not a number"))
    plan match
      case QueryPlan.Generated(request) =>
        if position.exists(_ != "0") then bad("the position of a generator is always 0")
        Some(Chunk(request, 0, 0, 0))
      case QueryPlan.Explicit(values, limit, request) =>
        val (offset, inProgress) = position.fold((0, None)) { text =>
          text.split(":", -1) match
            case Array(o)    => (number(o), None)
            case Array(o, n) => (number(o), Some(number(n)))
            case _           => bad("not {offset} or {offset}:{size}")
        }
        if position.isDefined && (offset < 0 || offset >= values.size) then
          bad(s"the offset is outside the ${values.size} values of the page set")
        inProgress.foreach { n =>
          if n <= 0 || n > values.size - offset then
            bad(s"no chunk of $n values from $offset in ${values.size} values")
        }
        val size = inProgress.getOrElse(limit min (values.size - offset))
        Option.when(size > 0)(
          Chunk(request(values.slice(offset, offset + size)), offset, size, values.size)
        )

  /** Sends the chunk's request from `server`; every pager reads the response through [[declined]].
    */
  private def send(chunk: Chunk, server: Option[Continuation]): F[ApiResponse] =
    val request = server.fold(chunk.request)(chunk.request.continued)
    val sent = monad.handleError(monad.suspend(wiki.request(request))) {
      case e: ApiError if e.code == "badgenerator" && generatorOf(request).isDefined =>
        val unavailable = ModuleUnavailable("query+" + generatorOf(request).get)
        unavailable.initCause(e)
        monad.error(unavailable)
    }
    monad.flatMap(sent) { response =>
      guarded {
        unavailable(response)
        declined(response, chunk.explicit)
      }
    }

  private def generatorOf(request: ApiRequest): Option[String] =
    request.params.collectFirst { case ("generator", ParamValue.Single(g)) => g }

  /** Fails with [[ModuleUnavailable]] when the wiki did not recognise a prop module of the query
    * (the first, in request order); a value no requested module has leaves the response as it is.
    * An unknown generator is not a warning: the wiki answers it with the error `badgenerator`,
    * which [[send]] maps. That answer has no warnings, so a missing generator wins over a missing
    * prop.
    */
  private def unavailable(response: ApiResponse): Unit =
    val unrecognized = ModuleUnavailable.unrecognized(response)
    if unrecognized.nonEmpty then
      props
        .map(m => m.name: String)
        .find(unrecognized)
        .foreach(name => throw ModuleUnavailable("query+" + name))

  /** The response without the continuation keys that its prop modules decline: their keys are
    * dropped and the declining modules join the finished list after `||` in `continue`, so the
    * server skips them for the rest of the batch. An explicit chunk with nothing else to continue
    * ends its batch there; otherwise the rewritten object is the continuation and the response
    * keeps its `batchcomplete`.
    */
  private def declined(response: ApiResponse, explicit: Boolean): ApiResponse =
    response.continuation.fold(response) { continuation =>
      val params = continuation.params
      val declining = props.filter(_.declinedContinuation.exists(params.contains))
      if declining.isEmpty then response
      else
        val names = declining.map(m => m.name: String)
        def fail(what: String) = throw DecodeError(
          s"prop ${names.mkString("|")} declined its continuation, but $what",
          new IllegalStateException(s"continue=$params")
        )
        val value = params.getOrElse("continue", fail("the response has no continue"))
        val at = value.indexOf(Finished)
        if at < 0 then fail(s"continue=$value has no list of finished modules")
        val finished = value.drop(at + Finished.length).split('|').toVector.filter(_.nonEmpty)
        val all = finished ++ names.filterNot(finished.contains)
        val rewritten = params -- declining.flatMap(_.declinedContinuation) +
          ("continue" -> s"${value.take(at)}$Finished${all.mkString("|")}")
        if explicit && rewritten.keySet == Set("continue") then
          response.copy(continuation = None, batchComplete = true)
        else response.copy(continuation = Some(Continuation(rewritten)))
    }

  /** With a server continuation, the same chunk, marked when the continuation is `insideBatch`;
    * else the offset after it, unless that is the end.
    */
  private def next(
      response: ApiResponse,
      chunk: Chunk,
      insideBatch: Boolean = false
  ): Option[Continuation] =
    val current = if chunk.size == 0 then "0" else s"${chunk.offset}:${chunk.size}"
    val position = if insideBatch then current + PartialMarker else current
    val after = chunk.offset + chunk.size
    response.continuation match
      case Some(c)                     => Some(Continuation(c.params + (ChunkKey -> position)))
      case None if after < chunk.total => Some(Continuation(Map(ChunkKey -> after.toString)))
      case None                        => None

  /** A failure that is not a [[WikiError]] becomes a [[DecodeError]]. */
  private def guarded[B](value: => B): F[B] =
    try monad.unit(value)
    catch
      case e: WikiError => monad.error(e)
      case NonFatal(e)  => monad.error(DecodeError(Option(e.getMessage).getOrElse(e.toString), e))

  /** A failure of `module` on `page` becomes a [[DecodeError]] that names both. */
  private def inModule[B](module: PropModule[?, ?, ?], what: String, page: ujson.Obj)(
      value: => B
  ): B =
    try value
    catch
      case e: WikiError => throw e
      case NonFatal(e)  =>
        val title = page.value.get("title").collect { case ujson.Str(t) => s"\"$t\"" }
        val id = page.value.get("pageid").collect { case ujson.Num(n) => s"pageid ${n.toLong}" }
        val name = (title ++ id).map(" " + _).mkString(",")
        throw DecodeError(
          s"prop ${module.name} could not $what page$name: ${e.getMessage}",
          e
        )

  private def add(acc: Acc, response: ApiResponse): Acc =
    val query = response.body.obj.get("query").map(asObj("query", _))
    val pages = query.flatMap(_.value.get("pages")).fold(Vector.empty[ujson.Value])(_.arr.toVector)
    val interwiki = query
      .flatMap(_.value.get("interwiki"))
      .fold(Vector.empty[PageResult.Interwiki])(
        // the page set's own list, the answer of no module that id-keys.tsv could name
        _.arr.toVector.map(e =>
          PageResult.Interwiki(PageTitle(e("title").str), e("iw").str) // scalafix:ok NoHandReadId
        )
      )
    val withPages = pages.foldLeft(acc)((a, page) => addPage(a, asObj("page", page)))
    withPages.copy(
      interwiki = withPages.interwiki ++ interwiki,
      titles = withPages.titles ++ query.fold(TitleMap.empty)(TitleMap.fromQuery),
      warnings = withPages.warnings ++ response.warnings
    )

  private def addPage(acc: Acc, page: ujson.Obj): Acc =
    val key = page.value.get("pageid") match
      case Some(ujson.Num(id)) => Key.Id(id.toLong)
      case _                   =>
        page.value.get("title") match
          case Some(ujson.Str(title)) => Key.Title(title)
          case _                      => Key.Alone(acc.order.size)
    acc.entries.get(key) match
      case None =>
        acc.copy(order = acc.order :+ key, entries = acc.entries + (key -> Entry(page)))
      case Some(entry) =>
        acc.copy(entries = acc.entries + (key -> Entry(mergeRaw(entry.raw, page))))

  /** The complete pages in first-seen order, classified on their merged JSON: a found page's row
    * read with each module's `decode`, a known page's with `decodeSlice`; then the interwiki
    * titles.
    */
  private def results(acc: Acc): Vector[PageResult[R, P]] =
    acc.order.map { key =>
      val raw = acc.entries(key).raw
      PageResult.fromPage(raw)(
        row(props.map(m => inModule(m, "decode", raw)(m.decode(raw)))),
        sliceOf(raw)
      )
    } ++ acc.interwiki.distinctBy(_.title0)

  /** One response's pages as [[PageFragment]]s, read with each module's `decodeSlice` only. */
  private def sliced(acc: Acc): Vector[PageFragment[P]] =
    acc.order.map { key =>
      val raw = acc.entries(key).raw
      PageFragment(PageResult.fromPage(raw)(sliceOf(raw), sliceOf(raw)))
    } ++ acc.interwiki.distinctBy(_.title0).map(PageFragment(_))

  private def sliceOf(raw: ujson.Obj): P =
    slice(props.map(m => inModule(m, "decode", raw)(m.decodeSlice(raw))))
