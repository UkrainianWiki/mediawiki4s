package ua.org.wikimedia.mediawiki4s.bots.popular.publish

import java.util.concurrent.atomic.AtomicReference

import scala.collection.mutable.ArrayBuffer
import scala.util.control.NonFatal

import sttp.capabilities.Effect
import sttp.client4.wrappers.DelegateBackend
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.bots.popular.Publish
import ua.org.wikimedia.mediawiki4s.bots.{BotConfig, OpenSite, SafeError, Site, Sites}
import ua.org.wikimedia.mediawiki4s.cli.{StopSignal, UsageError}
import ua.org.wikimedia.mediawiki4s.model.{EditResult, UploadResult, UploadWarning}
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.session.{Credentials, UserRight}
import ua.org.wikimedia.mediawiki4s.title.{File, FileName, FileTitle, PageRef, PageTitle}
import ua.org.wikimedia.mediawiki4s.{ApiError, UserAgent, Wiki, WikiConfig}

/** Publishing on the counted wiki and on Wikimedia Commons, through the library's writes: the list
  * with `wiki.pages.edit` (guarded by its read) or a `createonly` edit, the cards with
  * `wiki.pages.upload` and, over a file that is there, `Upload.publish`. Without `confirm` it is a
  * dry run: the wikis are read and nothing is written (`WikiConfig.dryRun`). With `confirm` each
  * write is sent in a write window of `stop`, and none is started once a stop is requested. Closing
  * it logs out of every session it opened.
  */
final class LivePublishing private (
    confirm: Boolean,
    comment: String,
    wiki: Option[Wiki[Identity]],
    commons: Option[Wiki[Identity]],
    val account: Option[String],
    sessions: Vector[Wiki[Identity]],
    stop: StopSignal
) extends Publishing
    with AutoCloseable:
  import LivePublishing.*

  def saveList(page: String, list: String, summary: String): ListSaved =
    val target = wiki.getOrElse(throw IllegalStateException("this publication saves no list"))
    written(ListSaved.Refused(Stopped))(saved(target, page, list, summary))

  /** The list between the page's markers in one guarded edit, or a new page when it has none. */
  private def saved(target: Wiki[Identity], page: String, list: String, summary: String) =
    val edited = AtomicReference[Option[Edited]](None)
    try
      val result = target.pages.edit(PageTitle(page), summary) { current =>
        ListPage.replaced(current, list) match
          case Right(text) =>
            edited.set(Some(Edited(current, text)))
            text
          case Left(why) => throw MarkersMissing(why)
      }
      result match
        case _: EditResult.Saved     => ListSaved.Saved
        case _: EditResult.Unchanged => ListSaved.Unchanged
        case _: EditResult.DryRun    =>
          edited.get.fold(ListSaved.Refused("the page was not read"))(change =>
            ListSaved.DryRun(Some(change.before), change.after)
          )
    catch
      case MarkersMissing(why)          => ListSaved.Refused(why)
      case _: EditError.Missing         => created(target, page, list, summary)
      case e: EditError if !internal(e) => ListSaved.Refused(SafeError.describe(e))

  /** The list on a new page, which `createonly` keeps from replacing one made since the read. */
  private def created(target: Wiki[Identity], page: String, list: String, summary: String) =
    val text = ListPage.created(list)
    val params = EditParams(PageRef.page(PageTitle(page))).text(text).summary(summary).createonly()
    try
      target.call(Edit(params)) match
        case _: EditResult.Saved     => ListSaved.Saved
        case _: EditResult.Unchanged => ListSaved.Unchanged
        case _: EditResult.DryRun    => ListSaved.DryRun(None, text)
    catch
      case _: EditError.AlreadyExists =>
        ListSaved.Refused("the page was created since it was read (articleexists): run again")
      case e: EditError if !internal(e) => ListSaved.Refused(SafeError.describe(e))

  /** Whether `error` is the wiki's own exception ([[InternalError]]), whose outcome is not known:
    * thrown, never told as a refusal.
    */
  private def internal(error: EditError): Boolean = error match
    case EditError.Other(e: ApiError) => e.code.startsWith(InternalError)
    case _                            => false

  def cardsExisting(names: Vector[String]): Set[String] =
    if names.isEmpty then Set.empty
    else
      val found = files.pages.exists(names.map(fileTitle))
      names.filter(name => found.getOrElse(fileTitle(name), false)).toSet

  /** The card uploaded, or stopped at the wiki's warnings or its refusal (an [[ApiError]]: the
    * file's title protected, blacklisted or filtered, the file refused by the upload's checks, a
    * right lacking), named by its code. A failure whose outcome is not known (an `HttpError`, a
    * `DecodeError`, `RetriesExhausted`, a lost connection, or the wiki's own exception, an
    * `ApiError` of [[InternalError]], which may come after the file was stored) is thrown.
    */
  def uploadCard(file: CardFile, svg: Array[Byte], replace: Boolean): CardUploaded =
    written(CardUploaded.Stopped(Stopped)) {
      // The refusal of the first request, or of the stashed file's publication over a file there.
      try
        // One request whatever the size: a chunked upload's warnings would leave no file key.
        val options = UploadOptions(chunkSize = math.max(Upload.ChunkSize, svg.length))
        files.pages.upload(FileName(file.name), svg, file.description, comment, options) match
          case _: UploadResult.Uploaded          => CardUploaded.Uploaded
          case _: UploadResult.DryRun            => CardUploaded.DryRun
          case UploadResult.Warnings(found, key) => warned(file, found, key, replace)
      catch
        case e: ApiError if !e.code.startsWith(InternalError) =>
          CardUploaded.Stopped(SafeError.describe(e))
    }

  /** What the wiki's `warnings` on the first request leave: the file unchanged when it holds these
    * bytes already, the stashed file published over the one there when that is the only warning and
    * `replace`, else stopped, naming them.
    */
  private def warned(
      file: CardFile,
      warnings: List[UploadWarning],
      key: Option[String],
      replace: Boolean
  ): CardUploaded =
    (warnings, key) match
      case _ if warnings.contains(UploadWarning.NoChange)            => CardUploaded.Unchanged
      case (List(UploadWarning.Exists(_)), Some(stashed)) if replace =>
        val params =
          UploadParams()
            .filename(FileName(file.name))
            .filekey(stashed)
            .comment(comment)
            .ignorewarnings()
        files.call(Upload.publish(params)) match
          case _: UploadResult.Uploaded       => CardUploaded.Uploaded
          case _: UploadResult.DryRun         => CardUploaded.DryRun
          case UploadResult.Warnings(more, _) => CardUploaded.Stopped(shown(more))
      case _ => CardUploaded.Stopped(shown(warnings))

  private def files: Wiki[Identity] =
    commons.getOrElse(throw IllegalStateException("this publication uploads no cards"))

  /** `write` in a write window when it sends, `stopped` once the operator asked to stop. */
  private def written[A](stopped: => A)(write: => A): A =
    if !confirm then write
    else if stop.requested then stopped
    else
      try stop.duringWrites(write)
      catch case _: NotSent => stopped

  /** Logs out of every session opened, ignoring any failure. */
  def close(): Unit = sessions.reverse.foreach(Sites.logOut)

  override def toString: String =
    s"LivePublishing(${if confirm then "confirmed" else "dry run"})"

object LivePublishing:

  /** Wikimedia Commons, where the cards go. */
  val Commons: Site = Site.wikimediaWiki("commons.wikimedia")

  /** Why a write was not started. */
  private val Stopped = "stopped: the operator asked to stop"

  /** The code's prefix of an exception MediaWiki did not expect (`internal_api_error_{Class}`): not
    * a refusal, since it may come after the file was stored, so its outcome is not known.
    */
  private val InternalError = "internal_api_error_"

  /** A request of a write that the stop came before. */
  private final class NotSent extends RuntimeException(Stopped)

  /** `delegate`, sending nothing more of a write once a stop is asked: a write waits its turn
    * ([[WikiConfig.writeInterval]]) and reads first inside its window. One that is being sent goes
    * on, and what is outside a window, a logout, is still sent.
    */
  private final class UntilStopped(delegate: Backend[Identity], stop: StopSignal)
      extends DelegateBackend[Identity, Any](delegate)
      with Backend[Identity]:
    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      if stop.requested && stop.inWriteWindow then throw NotSent()
      delegate.send(request)

  private def fileTitle(name: String): FileTitle = File(name)

  /** The page's text as read and as it would be saved. */
  private final case class Edited(before: String, after: String)

  /** A page without its markers, thrown by the edit's transform so that nothing is saved. */
  private final case class MarkersMissing(why: String) extends Exception(why)

  /** A right the publication needs, the grant of a bot password or OAuth consumer that gives it,
    * and that grant's name in Special:BotPasswords.
    */
  private final case class Needed(right: UserRight, grant: String, label: String)

  private val ToEdit = Needed(UserRight.Edit, "editpage", "Edit existing pages")
  private val ToCreate =
    Needed(UserRight.Createpage, "createeditmovepage", "Create, edit, and move pages")
  private val ToUpload = Needed(UserRight.Upload, "uploadfile", "Upload new files")
  private val ToReupload =
    Needed(UserRight.Reupload, "uploadeditmovefile", "Upload, replace, and move files")

  /** The wikis to publish on: the counted one and Commons, each with its configuration. */
  private[popular] final case class Wikis(
      wiki: Site,
      wikiConfig: WikiConfig,
      commons: Site,
      commonsConfig: WikiConfig
  )

  /** Publishing as `publish` asks, on `wiki` (`{language}.{project}`) and on [[Commons]], each
    * card's upload commented with `comment`: logged in with `credentials` on each wiki it publishes
    * on (the same account across Wikimedia), its rights checked; or, for a dry run without them,
    * anonymously. `confirm` without credentials is a [[UsageError]] before anything is sent, and so
    * is a right the account lacks, after the login and before anything is counted, the sessions
    * opened logged out. The wikis' warnings are told through `tell`.
    */
  def open(
      publish: Publish,
      wiki: String,
      comment: String,
      backend: Backend[Identity],
      userAgent: UserAgent,
      credentials: Option[Credentials],
      tell: String => Unit,
      stop: StopSignal
  )(using ApiRuntime[Identity]): LivePublishing =
    val site = Site.wikimediaWiki(wiki)
    val wikis = Wikis(
      site,
      BotConfig.forSite(site, userAgent, tell),
      Commons,
      BotConfig.forSite(Commons, userAgent, tell)
    )
    opened(publish, wikis, comment, backend, credentials, stop)

  /** [[open]] on `wikis` as configured; it refuses `confirm` without credentials, for [[open]] too,
    * before anything is sent.
    */
  private[popular] def opened(
      publish: Publish,
      wikis: Wikis,
      comment: String,
      sending: Backend[Identity],
      credentials: Option[Credentials],
      stop: StopSignal
  )(using ApiRuntime[Identity]): LivePublishing =
    refuseAnonymousConfirm(publish, credentials)
    val backend = UntilStopped(sending, stop)
    val dryRun = !publish.confirm
    val wikiConfig = wikis.wikiConfig.copy(dryRun = dryRun)
    val commonsConfig = wikis.commonsConfig.copy(dryRun = dryRun)
    credentials match
      case None =>
        LivePublishing(
          publish.confirm,
          comment,
          publish.listPage.map(_ => Sites.anonymous(wikiConfig, backend)),
          publish.cards.map(_ => Sites.anonymous(commonsConfig, backend)),
          None,
          Vector.empty,
          stop
        )
      case Some(login) =>
        val sessions = ArrayBuffer.empty[Wiki[Identity]]
        // One session a wiki, paced by its write interval: a few writes gain nothing from speed.
        def logIn(site: Site, config: WikiConfig): OpenSite =
          val open = Sites.paced(site, login, config, backend)
          sessions += open.wiki
          open
        try
          val onWiki = publish.listPage.map { page =>
            val open = logIn(wikis.wiki, wikiConfig)
            checked(open, ToEdit)
            if !open.wiki.pages.exists(Seq(PageTitle(page))).getOrElse(PageTitle(page), false) then
              checked(open, ToCreate)
            open
          }
          // What an upload checks on the file's title (UploadBase::authorizeUpload): edit, which
          // on a page not there is create (createpage), then upload, then reupload over a file
          // that is there. A card's file may be new under --replace-cards too.
          val onCommons = publish.cards.map { cards =>
            val open = logIn(wikis.commons, commonsConfig)
            checked(open, ToEdit)
            checked(open, ToCreate)
            checked(open, ToUpload)
            if cards.replace then checked(open, ToReupload)
            open
          }
          LivePublishing(
            publish.confirm,
            comment,
            onWiki.map(_.wiki),
            onCommons.map(_.wiki),
            onWiki.orElse(onCommons).map(_.user.user.wire),
            sessions.toVector,
            stop
          )
        catch
          case NonFatal(e) =>
            sessions.reverseIterator.foreach(Sites.logOut)
            throw e

  private def refuseAnonymousConfirm(publish: Publish, credentials: Option[Credentials]): Unit =
    if publish.confirm && credentials.isEmpty then
      throw UsageError(
        "--confirm publishes as an account: set MEDIAWIKI4S_BOT_USER and " +
          "MEDIAWIKI4S_BOT_PASSWORD, MEDIAWIKI4S_OAUTH2_TOKEN, or MEDIAWIKI4S_ACCOUNT_USER and " +
          "MEDIAWIKI4S_ACCOUNT_PASSWORD"
      )

  /** A [[UsageError]] unless the account `open` logged in as has `needed`'s right. */
  private def checked(open: OpenSite, needed: Needed): Unit =
    if !open.user.hasRight(needed.right) then
      throw UsageError(
        s"the account lacks the right '${needed.right.wire}' on ${open.site.id}: give its bot " +
          s"password (or OAuth consumer) the grant '${needed.grant}' (${needed.label})"
      )

  /** The warnings by their codes, a duplicate with the files it duplicates. */
  private def shown(warnings: List[UploadWarning]): String =
    val named = warnings.map {
      case UploadWarning.Exists(_)           => "exists"
      case UploadWarning.Duplicate(names)    => s"duplicate (${names.mkString(", ")})"
      case UploadWarning.DuplicateArchive(_) => "duplicate-archive"
      case UploadWarning.WasDeleted(_)       => "was-deleted"
      case UploadWarning.BadFilename(_)      => "badfilename"
      case UploadWarning.NoChange            => "nochange"
      case UploadWarning.Other(code, _)      => SafeError.code(code)
    }
    s"the wiki's warnings: ${named.mkString(", ")}"
