package ua.org.wikimedia.mediawiki4s

import java.text.Normalizer
import java.time.Instant
import java.util.Arrays

import scala.util.control.NonFatal

import sttp.monad.MonadError
import sttp.monad.syntax.*
import ua.org.wikimedia.mediawiki4s.api.Batch
import ua.org.wikimedia.mediawiki4s.api.Pacing
import ua.org.wikimedia.mediawiki4s.api.Pager
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.model.UploadResult
import ua.org.wikimedia.mediawiki4s.modules.Edit
import ua.org.wikimedia.mediawiki4s.modules.EditError
import ua.org.wikimedia.mediawiki4s.modules.EditParams
import ua.org.wikimedia.mediawiki4s.modules.Revisions
import ua.org.wikimedia.mediawiki4s.modules.Upload
import ua.org.wikimedia.mediawiki4s.modules.UploadOptions
import ua.org.wikimedia.mediawiki4s.modules.UploadParams
import ua.org.wikimedia.mediawiki4s.query.GeneratorModule
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.query.PageResult.*

/** The text of a page's current revision. */
final case class PageText(
    pageId: Long,
    title: String,
    revId: Long,
    timestamp: Instant,
    content: String
)

/** A page's current revision. */
final case class PageRevision(pageId: Long, title: String, revId: Long, timestamp: Instant)

/** Common page reads, each one query of [[Wiki.query]] with its results mapped, and the writes most
  * bots need: a whole-page `save`, a guarded read-modify-write `edit`, `addSection` and `upload`.
  */
final class PageOps[F[_]] private[mediawiki4s] (wiki: Wiki[F]):

  private def monad: MonadError[F] = wiki.monad
  private given MonadError[F] = monad

  /** The text of `title`'s current revision; `None` when the page has no local text. A title that
    * names no local page (invalid, special or on another wiki) fails with
    * `ApiError("invalidtitle")`. No `redirects` is sent: a redirect page gives its own text
    * (`#REDIRECT [[…]]`).
    */
  def text(title: String): F[Option[PageText]] =
    monad.flatMap(texts(Seq(title)).take(1)) { results =>
      results.headOption match
        case Some(Found(_, _, _, text, _)) => monad.unit(Some(text))
        // `texts` turns `Known` into `Missing`; the arm keeps the match exhaustive.
        case Some(Missing(_, _)) | Some(Known(_, _, _, _)) => monad.unit(None)
        case Some(Invalid(t, reason))                      =>
          monad.error(invalidTitle(t, badTitle(t, reason)))
        case Some(Special(t)) =>
          monad.error(invalidTitle(t, s"\"$t\" is a special page and has no text."))
        case Some(Interwiki(t, prefix)) =>
          monad.error(invalidTitle(t, s"\"$t\" is a page on another wiki (prefix $prefix)."))
        case None =>
          monad.error(
            DecodeError(s"no page for \"$title\"", new NoSuchElementException("no page"))
          )
    }

  /** The text of each page's current revision, in response order, batch after batch. A page known
    * without a local row is `Missing`; a found page without a revision, or whose current revision
    * has no readable main-slot text (hidden or missing), fails with [[DecodeError]] naming the
    * page. No `redirects` is sent: a redirect page gives its own text (`#REDIRECT [[…]]`). A page
    * is given once per chunk of `titles`: two spellings of one title in different chunks give it
    * twice.
    */
  def texts(titles: Seq[String]): Pager[F, PageResult[PageText]] =
    val fields = Revisions.ids ++ Revisions.timestamp ++ Revisions.content
    mapped(wiki.query.titles(titles).prop(Revisions(fields)).pages) {
      _.map {
        case Found(id, ns, title, props, raw) =>
          val rev = props.revisions.headOption.getOrElse(malformed(title, "it has no revision"))
          val content = rev.content.getOrElse(
            malformed(title, NoText)
          )
          Found(id, ns, title, PageText(id, title, rev.revid, rev.timestamp, content), raw)
        case Known(_, title, _, _) => Missing(Some(title), None)
        case other @ (Missing(_, _) | Invalid(_, _) | Special(_) | Interwiki(_, _)) => other
      }
    }

  /** Whether each input title names a page that exists, keyed by the input as given. Each title is
    * sent in its NFC form, which the server would use anyway, so two spellings with the same NFC
    * form are one value of the request and two keys of the answer. A redirect exists; an invalid,
    * missing, special or interwiki title does not.
    */
  def exists(titles: Seq[String]): F[Map[String, Boolean]] =
    val inputs = titles.distinct
    val sent = inputs.map(input => input -> Normalizer.normalize(input, Normalizer.Form.NFC)).toMap
    val start = inputs.map(_ -> false).toMap
    wiki.query.titles(inputs.map(sent)).batches.foldLeft(start) { (answers, batch) =>
      val existing = batch.pages.collect {
        case Found(_, _, title, _, _) => title
        case Known(_, title, _, _)    => title
      }.toSet
      inputs.foldLeft(answers) { (acc, input) =>
        if existing(batch.titles.resolve(sent(input))) then acc.updated(input, true) else acc
      }
    }

  /** The current revision of each page that `generator` lists and that exists; other results are
    * skipped.
    */
  def revisionIds(generator: GeneratorModule): Pager[F, PageRevision] =
    val fields = Revisions.ids ++ Revisions.timestamp
    mapped(wiki.query.generator(generator).prop(Revisions(fields)).pages) {
      _.collect { case Found(id, _, title, props, _) =>
        val rev = props.revisions.headOption.getOrElse(malformed(title, "it has no revision"))
        PageRevision(id, title, rev.revid, rev.timestamp)
      }
    }

  /** Replaces the text of `title` with `text`. It reads the page first: an existing page is saved
    * with `baserevid` and `starttimestamp` from that read and `nocreate`. If the page changed
    * since, the wiki merges the two edits as it does for an editor: when they touch different parts
    * of the text it saves the merge, so the result is `EditResult.Saved` (its `oldRevId` is the
    * intervening revision) and the stored text is not exactly `text`; when they cannot be merged,
    * or the page was deleted since, it refuses the save with [[EditError.Conflict]]. A missing page
    * is created with `createonly`, so it fails with [[EditError.AlreadyExists]] if someone created
    * it since. Neither failure is retried: replacing a whole page blindly is the caller's decision,
    * and [[edit]] is the call that builds on the current text. The same text as the current one
    * gives `EditResult.Unchanged` from the wiki. Under `config.dryRun` the read is sent and the
    * result is `EditResult.DryRun`.
    *
    * Pacing: it first waits for the wiki's write slot (`config.writeInterval` since the last write
    * of this `Wiki`, writers served in order), then reads, then saves at once in that slot, so the
    * save is based on a read made after the wait. Other writers of this `Wiki` wait until the save
    * is done; reads do not.
    */
  def save(title: String, text: String, summary: String): F[EditResult] =
    wiki.withWriteSlot { pacing =>
      monad.flatMap(this.text(title)) {
        case Some(page) => wiki.callWith(Edit(guarded(title, page, text, summary)), pacing)
        case None       =>
          val created = EditParams().title(title).text(text).summary(summary).createonly()
          wiki.callWith(Edit(created), pacing)
      }
    }

  /** Reads the current text of `title`, applies `transform` and saves the result guarded by that
    * read (`baserevid`, `starttimestamp`, `nocreate`), so an edit made in between is never
    * overwritten: the wiki merges it with this one when they touch different parts of the text (the
    * stored text is then the merge), and refuses with [[EditError.Conflict]] when it cannot merge
    * them. On [[EditError.Conflict]] it reads the page again and applies `transform` to the fresh
    * text, at most [[PageOps.ConflictRetries]] times; the conflict of the last attempt is the
    * failure. `transform` may therefore run up to `1 + ConflictRetries` times, each time on the
    * text of a new read; it runs inside `F`, in the write slot (see Pacing below), and a failure it
    * throws fails the result without saving. Because no other write of this `Wiki` can go out while
    * it runs, `transform` must not write to this `Wiki` and wait for that write: the wait would
    * never end.
    *
    * No other failure is retried here: a write whose answer was lost (a timeout, a broken
    * connection) is not sent again, nor is one the wiki refused for another reason. A missing page
    * fails with [[EditError.Missing]] and sends no edit, also when it disappears between attempts.
    * When `transform` returns the text unchanged, nothing is sent and the result is
    * `EditResult.Unchanged`. Under `config.dryRun` the read is sent, `transform` runs once and the
    * result is `EditResult.DryRun`.
    *
    * Pacing: each attempt, the first and each retry after a conflict, first waits for the wiki's
    * write slot (`config.writeInterval` since the last write of this `Wiki`, writers served in
    * order), then reads, applies `transform` and saves at once in that slot, so every save is based
    * on a read made after its wait. Other writers of this `Wiki` wait until the attempt is done
    * (`transform` included); reads do not. An attempt that sends no edit leaves the time of the
    * last write as it was.
    */
  def edit(title: String, summary: String)(transform: String => String): F[EditResult] =
    def once: F[EditResult] = wiki.withWriteSlot { pacing =>
      for
        read <- text(title)
        page <- read.fold(monad.error[PageText](EditError.Missing(title)))(monad.unit)
        updated <- applied(transform, page.content)
        result <-
          if updated == page.content then monad.unit(EditResult.Unchanged(page.pageId, page.title))
          else wiki.callWith(Edit(guarded(title, page, updated, summary)), pacing)
      yield result
    }
    // A conflict is handled outside the slot, so the retry waits for the slot again.
    def attempt(retriesLeft: Int): F[EditResult] =
      if retriesLeft == 0 then once
      else monad.handleError(once) { case _: EditError.Conflict => attempt(retriesLeft - 1) }
    attempt(PageOps.ConflictRetries)

  /** Appends a new section headed `heading` to `title`, in one request without a read; a missing
    * page is created. A paced write: it waits out `config.writeInterval` since the last write.
    */
  def addSection(title: String, heading: String, text: String, summary: String): F[EditResult] =
    wiki.call(
      Edit(
        EditParams().title(title).section("new").sectiontitle(heading).text(text).summary(summary)
      )
    )

  /** Uploads `bytes` as `File:{fileName}` with the description page `text` and the log `comment`,
    * with the default [[UploadOptions]].
    */
  def upload(fileName: String, bytes: Array[Byte], text: String, comment: String): F[UploadResult] =
    upload(fileName, bytes, text, comment, UploadOptions())

  /** Uploads `bytes` as `File:{fileName}` with the description page `text` and the log `comment`,
    * each omitted when empty. A file of at most `options.chunkSize` bytes goes in one request. A
    * larger one goes in chunks of `options.chunkSize` bytes to the stash, each chunk starting at
    * the offset the wiki returned for the previous one, and is then published by one more request;
    * only that request is spaced by `config.writeInterval`, so an upload counts as one write. The
    * content type (`options.contentType`, else by extension) is that of a direct upload; chunks are
    * sent as `application/octet-stream` and the wiki detects the type of the assembled file.
    *
    * Warnings (an existing name, a duplicate, a bad name, …) are a value, `UploadResult.Warnings`,
    * and `ignorewarnings` is sent only when `options.ignoreWarnings` is set. When the warnings
    * answer a whole file, their `fileKey` names the stashed file, which
    * `wiki.call(Upload.publish(UploadParams(fileName).filekey(key).ignorewarnings()))` publishes;
    * when they answer a chunk, the upload stops there and offers no key, since the stash holds a
    * fragment.
    *
    * Nothing is sent twice here: a chunk or a publication whose answer is lost (a timeout, a server
    * error, an unreadable answer) fails the upload, as does an offset that is not the end of the
    * chunk just sent, and the stash is published only after the last chunk was accepted. Each
    * request goes through the session on its own, so the session's repairs and the pipeline's
    * retries of an outright refusal still apply to it. A chunked upload that fails or stops leaves
    * its partial stash entry on the wiki, which expires it.
    *
    * A chunked upload is several requests, each bound to the session it is issued under, not one
    * request bound to the session it started in. If the session is logged out or switched to
    * another account between chunks, the wiki refuses the next request, because a stash belongs to
    * the account that made it, and the upload fails. Do not log out or switch accounts while an
    * upload is running.
    *
    * Under `config.dryRun` nothing is sent and the result is `UploadResult.DryRun` with the first
    * request, a direct upload or the first chunk.
    */
  def upload(
      fileName: String,
      bytes: Array[Byte],
      text: String,
      comment: String,
      options: UploadOptions
  ): F[UploadResult] =
    val base = UploadParams().filename(fileName).ignorewarnings(options.ignoreWarnings)
    val commented = if comment.isEmpty then base else base.comment(comment)
    val described = if text.isEmpty then commented else commented.text(text)
    if bytes.length <= options.chunkSize then
      val contentType = options.contentType.getOrElse(Upload.contentType(fileName))
      wiki.call(Upload.file(described, bytes, contentType))
    else monad.suspend(chunked(base, described, bytes, options.chunkSize))

  /** The chunks of `bytes` from offset 0, each sent once, then the publication of the stash. */
  private def chunked(
      base: UploadParams,
      described: UploadParams,
      bytes: Array[Byte],
      chunkSize: Int
  ): F[UploadResult] =
    val total = bytes.length
    val stashing = base.stash().filesize(total.toLong)
    wiki.runtime.loop[(Int, Option[String]), UploadResult]((0, None)) { (offset, key) =>
      val end = math.min(offset.toLong + chunkSize, total.toLong).toInt
      val params = key.fold(stashing.offset(offset.toLong))(stashing.offset(offset.toLong).filekey)
      val slice = Arrays.copyOfRange(bytes, offset, end)
      monad.flatMap(wiki.callWith(Upload.chunk(params, slice), Pacing.Unpaced)) {
        case Upload.ChunkResult.Continue(next, nextKey) =>
          if end < total && next == end.toLong then monad.unit(Left((end, Some(nextKey))))
          else if end == total then
            monad.error(chunkAnswer(s"asked for more at offset $next after the last chunk"))
          else monad.error(chunkAnswer(s"continues at offset $next, not at $end"))
        case Upload.ChunkResult.Stashed(stashKey) =>
          if end == total then
            monad.map(wiki.call(Upload.publish(described.filekey(stashKey))))(Right(_))
          else monad.error(chunkAnswer(s"reported the file stashed after $end of $total bytes"))
        case Upload.ChunkResult.Warnings(warnings) =>
          monad.unit(Right(UploadResult.Warnings(warnings, None)))
        case Upload.ChunkResult.DryRun(request) => monad.unit(Right(UploadResult.DryRun(request)))
      }
    }

  private def chunkAnswer(what: String): DecodeError =
    val detail = s"chunked upload: the wiki $what"
    DecodeError(detail, new IllegalStateException(detail))

  /** The edit of `title` to `text` guarded by the read `page`. No `basetimestamp`: with it the wiki
    * lets an account's own intervening edit through. No `md5`: the wiki hashes the text after its
    * own normalisation.
    */
  private def guarded(title: String, page: PageText, text: String, summary: String): EditParams =
    EditParams()
      .title(title)
      .text(text)
      .summary(summary)
      .baserevid(page.revId)
      .starttimestamp(page.timestamp)
      .nocreate()

  /** `transform(content)`, a throw of it failing inside `F`. */
  private def applied(transform: String => String, content: String): F[String] =
    try monad.unit(transform(content))
    catch case NonFatal(e) => monad.error(e)

  /** `source` with each batch's items replaced by `f`; a failure of `f` fails the step inside `F`.
    */
  private def mapped[A, B](source: Pager[F, A])(f: Vector[A] => Vector[B]): Pager[F, B] =
    Pager.fromStep(monad, wiki.runtime) { continuation =>
      monad.flatMap(source.step(continuation)) { batch =>
        try monad.unit(Batch(f(batch.items), batch.next, batch.warnings))
        catch case NonFatal(e) => monad.error(e)
      }
    }

  private val NoText =
    "the main slot of its current revision has no readable text (hidden or missing)"

  private def malformed(title: String, what: String): Nothing =
    throw DecodeError(
      s"page \"$title\": $what",
      new NoSuchElementException(s"$what: \"$title\"")
    )

  /** `Bad title "{title}": {reason}`, ending with one period, or `Bad title "{title}".` */
  private def badTitle(title: String, reason: Option[String]): String =
    reason.map(_.trim).filter(_.nonEmpty) match
      case Some(r) =>
        val end = if r.endsWith(".") || r.endsWith("!") || r.endsWith("?") then "" else "."
        s"Bad title \"$title\": $r$end"
      case None => s"Bad title \"$title\"."

  private def invalidTitle(title: String, info: String): ApiError =
    ApiError("invalidtitle", info, data = ujson.Obj("title" -> title))

object PageOps:

  /** How many times [[PageOps.edit]] reads again and retries after an edit conflict. */
  val ConflictRetries: Int = 3
