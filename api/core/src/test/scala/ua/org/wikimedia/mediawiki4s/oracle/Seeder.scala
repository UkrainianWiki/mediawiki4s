package ua.org.wikimedia.mediawiki4s.oracle

import ua.org.wikimedia.mediawiki4s.title.{File, FileName, FileTitle, PageRef, PageTitle}
import java.time.format.DateTimeFormatter
import java.time.ZoneOffset
import java.time.{Duration, Instant}

import scala.annotation.tailrec
import scala.collection.mutable.ArrayBuffer
import scala.util.Random

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.id.{LogId, RevisionId}
import ua.org.wikimedia.mediawiki4s.model.{
  BlockResult,
  DeleteResult,
  EditResult,
  ProtectResult,
  PurgeResult,
  RevisionDeleteResult,
  UploadResult,
  UserLookup
}
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.modules.RevisionDeleteParams.{Hide, Items, Suppress}
import ua.org.wikimedia.mediawiki4s.modules.generated.UnblockParams
import ua.org.wikimedia.mediawiki4s.oracle.scan.SeedAttempts
import ua.org.wikimedia.mediawiki4s.{ApiError, ContainerWiki, Wiki}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** Creates the states of [[Catalogue]] on the container's wiki through the typed writes, every
  * title under `Oracle {run}/`, and records which revisions, log entries, titles and accounts it
  * made in which state.
  *
  * @param admin
  *   logged in as `ExampleAdmin` with the account's own password (a full session: `hidename` needs
  *   `hideuser`, which no bot password grant carries); it protects, deletes, hides, uploads and
  *   blocks, and reads back what a result does not carry
  * @param anonymous
  *   never logged in, with `anonymousWrites`, for the IP address's edits: two per run (the
  *   [[Catalogue.IpEdit]] page and the first revision of [[Catalogue.DeletedIpEdit]]). MediaWiki
  *   1.43 counted each anonymous edit twice against stock MediaWiki's limit for an IP address
  *   (`$wgRateLimits['edit']['ip']`, 8 per 60 s, which the container keeps; not re-checked on
  *   1.47), so a run takes 4 of the 8 and two seedings fit in one minute; a third waits out the
  *   pipeline's `ratelimited` retries ([[OracleContainer.shared]])
  * @param editor
  *   `ExampleOracle`, the author of the pages
  * @param blocked
  *   `ExampleOracleBlocked`, blocked by the seeding
  * @param hidden
  *   `ExampleOracleHidden`, blocked by the seeding with the name hidden
  * @param attempts
  *   how a failed step is taken: strictly (the failure ends the seeding, the response oracle's
  *   mode), or skipped and recorded as a gap in [[Seeded.gaps]] (a version scan's). Each state's
  *   writes are one step, named after the state, and the reads of its titles' log entries another
  *   ([[Seeder.logsStep]], `{state} logs`); the shared steps ([[PurgeLinksStep]],
  *   [[AwaitPurgeStep]], [[AwaitIndexStep]], [[ChangesStep]]) name no state.
  */
final class Seeder(
    admin: Wiki[Identity],
    anonymous: Wiki[Identity],
    editor: Wiki[Identity],
    blocked: Wiki[Identity],
    hidden: Wiki[Identity],
    attempts: SeedAttempts = SeedAttempts.strict()
):
  import Catalogue.*
  import Seeder.*

  /** The waits of this seeder's runs, in order (one seeder seeds one run). */
  private val waited = ArrayBuffer.empty[Waited]

  /** Creates every state under "Oracle {run}/" and returns what it made. A container an earlier run
    * seeded is fine: the pages, revisions and log entries are made anew under the run's prefix, and
    * the accounts, which persist, are unblocked, edit once and are blocked again. A step that
    * [[attempts]] skips makes nothing: its state has no title, revision, log entry or target.
    */
  def seed(run: String): Seeded =
    val started = Instant.now
    val prefix = s"Oracle $run/"
    def page(name: String): String = prefix + name
    val ordinary = page("Ordinary")
    val template = s"${TemplatePrefix}${page("Template")}"
    val emptyCategory = s"${CategoryPrefix}${page("Empty")}"
    val fullCategory = s"${CategoryPrefix}${page("Full")}"
    val twoVersions = s"${fileNamePrefix(prefix)}Two versions.png"
    val oldDeleted = s"${fileNamePrefix(prefix)}Old version deleted.png"
    val oldHidden = s"${fileNamePrefix(prefix)}Old version hidden.png"
    val oldSuppressed = s"${fileNamePrefix(prefix)}Old version suppressed.png"
    val inFull = s"[[$fullCategory]]"

    val pages = Vector(
      ofState(OrdinaryPage)(
        made(
          OrdinaryPage,
          ordinary,
          Vector(
            save(editor, ordinary, "First version."),
            save(editor, ordinary, "Second version.")
          )
        )
      ),
      ofState(Creation)(created(Creation, page("Creation"), "The only revision.")),
      ofState(OtherNamespace)(created(OtherNamespace, s"$TalkPrefix$ordinary", "A talk page.")),
      ofState(OtherNamespace)(created(OtherNamespace, template, "Transcluded text.")),
      ofState(Redirect)(created(Redirect, page("Redirect"), s"#REDIRECT [[$ordinary]]")),
      ofState(SectionRedirect)(
        created(
          SectionRedirect,
          page("Section redirect"),
          s"#REDIRECT [[$ordinary#$SectionFragment]]"
        )
      ),
      ofState(InterwikiRedirect)(
        interwikiRedirect(page("Interwiki redirect"), page(InterwikiTarget))
      ),
      ofState(Protected)(protectedPage(page("Protected"))),
      ofState(FileTwoVersions)(file(FileTwoVersions, twoVersions, inFull)),
      ofState(OldVersionDeleted)(fileWithOldVersionDeleted(oldDeleted)),
      ofState(OldVersionHidden)(
        fileWithOldVersionHidden(OldVersionHidden, oldHidden, Suppress.No)
      ),
      ofState(OldVersionSuppressed)(
        fileWithOldVersionHidden(OldVersionSuppressed, oldSuppressed, Suppress.Yes)
      ),
      ofState(EmptyCategory)(
        created(EmptyCategory, emptyCategory, s"A category without members. $inFull")
      ),
      ofState(FullCategory)(
        created(
          FullCategory,
          fullCategory,
          s"A category with a page, a subcategory and a file. $PropertyWord"
        )
      ),
      ofState(Linking)(
        created(
          Linking,
          page("Linking"),
          s"[[$ordinary]] [[${page("Redirect")}]] {{${page("Template")}}} " +
            s"[[$FilePrefix$twoVersions]] $inFull " +
            LanguagePrefixes.map(language => s"[[$language:${page("Linking")}]]").mkString(" ")
        )
      ),
      ofState(IpEdit)(ipEdit(page("IP edit"))),
      ofState(UserHidden)(
        hiddenParts(UserHidden, page("User hidden"), Seq(Hide.User), Suppress.No)
      ),
      ofState(CommentHidden)(
        hiddenParts(CommentHidden, page("Comment hidden"), Seq(Hide.Comment), Suppress.No)
      ),
      ofState(TextHidden)(
        hiddenParts(TextHidden, page("Text hidden"), Seq(Hide.Content), Suppress.No)
      ),
      ofState(Suppressed)(
        hiddenParts(
          Suppressed,
          page("Suppressed"),
          Seq(Hide.User, Hide.Comment, Hide.Content),
          Suppress.Yes
        )
      ),
      ofState(DeletedPage)(deletedPage(page("Deleted"))),
      ofState(DeletedTextHidden)(
        deletedFirst(DeletedTextHidden, page("Deleted text hidden"), editor, Seq(Hide.Content))
      ),
      ofState(DeletedTextSuppressed)(
        deletedFirst(
          DeletedTextSuppressed,
          page("Deleted text suppressed"),
          editor,
          Seq(Hide.Content),
          Suppress.Yes
        )
      ),
      ofState(DeletedIpEdit)(
        deletedFirst(DeletedIpEdit, page("Deleted IP edit"), anonymous, Seq.empty)
      ),
      ofState(DeletedPartsHidden)(
        deletedFirst(
          DeletedPartsHidden,
          page("Deleted parts hidden"),
          editor,
          Seq(Hide.User, Hide.Comment)
        )
      ),
      ofState(DeletedPartsSuppressed)(
        deletedFirst(
          DeletedPartsSuppressed,
          page("Deleted parts suppressed"),
          editor,
          Seq(Hide.User, Hide.Comment),
          Suppress.Yes
        )
      ),
      ofState(PerformerHidden)(
        hiddenLogEntry(PerformerHidden, page("Performer hidden"), Seq(Hide.User), Suppress.No)
      ),
      ofState(ActionHidden)(
        hiddenLogEntry(ActionHidden, page("Action hidden"), Seq(Hide.Content), Suppress.No)
      ),
      ofState(LogCommentHidden)(
        hiddenLogEntry(
          LogCommentHidden,
          page("Log comment hidden"),
          Seq(Hide.Comment),
          Suppress.No
        )
      ),
      ofState(LogSuppressed)(
        hiddenLogEntry(
          LogSuppressed,
          page("Log suppressed"),
          Seq(Hide.Content, Hide.Comment),
          Suppress.Yes
        )
      )
    )
    val accounts = Vector(
      attempts.attempt(Editor.name, Editor)(account(Editor, editor)),
      attempts.attempt(Blocked.name, Blocked)(
        blockedAccount(Blocked, blocked, page("Blocked account's edit"), identity, run)
      ),
      attempts.attempt(HiddenUser.name, HiddenUser)(
        blockedAccount(
          HiddenUser,
          hidden,
          page("Hidden account's edit"),
          _.hidename(),
          run
        )
      )
    ).flatten
    val written = joined(pages ++ accounts.map(_.made))
    val pageTitles = written.titles.keys.toVector
    attempts.attempt(PurgeLinksStep)(purgeLinks(pageTitles))
    val logs = joined(pageTitles.map { title =>
      val state = written.titles(title)
      attempts
        .attempt(logsStep(state), state)(logsOf(written.titles)(title))
        .getOrElse(Made.empty)
    })
    val withoutPages = Vector(
      titled(Missing, page("Missing")),
      titled(Invalid, page("<Invalid>")),
      titled(Special, s"${SpecialPrefix}PrefixIndex/$prefix"),
      titled(Interwiki, s"$InterwikiPrefix:${page("Interwiki")}")
    )
    // The entries a write reported win over those read by title (the same state either way).
    // Names without an account, which `list=users` answers as missing or invalid.
    val names = Vector(
      named(MissingUser, s"Oracle $run nobody"),
      named(InvalidUser, s"Oracle $run <invalid>")
    )
    val all = joined(Vector(logs, written) ++ withoutPages ++ names.map(_.made))
    val users = (accounts ++ names).map(account => account.name -> account.state).toMap
    attempts.attempt(AwaitPurgeStep)(awaitPurge(pageTitles, started))
    attempts.attempt(AwaitIndexStep)(awaitIndex(prefix))
    val changes = attempts
      .attempt(ChangesStep)(changesOf(all.revisions, all.logs, started))
      .getOrElse(Map.empty)
    Seeded(
      run,
      prefix,
      all.titles,
      all.revisions,
      all.logs,
      changes,
      users,
      all.targets,
      started,
      waited.toVector,
      attempts.gaps
    )

  /** What `work` made for `state`, or nothing when [[attempts]] skipped it. */
  private def ofState(state: StateId)(work: => Made): Made =
    attempts.attempt(state.name, state)(work).getOrElse(Made.empty)

  /** One saved edit's revision id. */
  private def save(wiki: Wiki[Identity], title: String, text: String): Long =
    wiki.pages.save(PageTitle(title), text, Summary) match
      case EditResult.Saved(_, _, _, revId, _, _) => revId.value
      case other => throw IllegalStateException(s"$title was not saved: $other")

  private def created(state: StateId, title: String, text: String): Made =
    made(state, title, Vector(save(editor, title, text)))

  /** A redirect at `title` to `target` of the wiki behind [[Seeder.InterwikiPrefix]]; `target` is
    * labelled too, since `allredirects` names a redirect's row by its target, but is no target of
    * the modules, having no page here.
    */
  private def interwikiRedirect(title: String, target: String): Made =
    created(InterwikiRedirect, title, s"#REDIRECT [[$InterwikiPrefix:$target]]") ++
      Made(Map(target -> InterwikiRedirect), Map.empty, Map.empty, Map.empty)

  private def protectedPage(title: String): Made =
    val revision = save(editor, title, "A protected page.")
    admin.call(Protect(PageTitle(title), Protections, Infinite, Reason)) match
      case ProtectResult.Protected(_, _) => made(Protected, title, Vector(revision))
      case other => throw IllegalStateException(s"$title was not protected: $other")

  private def ipEdit(title: String): Made =
    made(IpEdit, title, Vector(save(anonymous, title, "An IP address's edit.")))

  /** A first revision with `hide` hidden (and suppressed with `suppress`), the only revision in
    * `state`, and a current one, an ordinary visible revision in [[Catalogue.OrdinaryPage]]; the
    * title is in `state`.
    */
  private def hiddenParts(
      state: StateId,
      title: String,
      hide: Seq[Hide],
      suppress: Suppress
  ): Made =
    val first = save(editor, title, "The revision whose parts are hidden.")
    val current = save(editor, title, "The current revision.")
    val params =
      RevisionDeleteParams(Items.Revisions(Seq(RevisionId(first)), Some(PageTitle(title))))
        .hide(hide*)
        .suppress(suppress)
        .reason(Reason)
    done(title, admin.call(RevisionDelete(params)))
    made(state, title, Vector(first)) ++
      Made(Map.empty, Map(current -> OrdinaryPage), Map.empty, Map.empty)

  private def done(target: String, result: RevisionDeleteResult[?]): Unit = result match
    case RevisionDeleteResult.Done(items) if items.nonEmpty && items.forall(_.ok) => ()
    case other => throw IllegalStateException(s"$target was not hidden: $other")

  /** Deletes `title` once recentchanges holds a row of each of its `revisions`: the row of an edit
    * is written after the edit's answer is sent (`RecentChange::notifyEdit` and `notifyNew`,
    * `POSTSEND`), and the deletion removes only the rows already written (`LinksDeletionUpdate`),
    * so a row written after it would stay and be read or not depending on timing.
    */
  private def deleted(title: String, revisions: Vector[Long]): Long =
    val params = RecentChangesParams()
      .title(PageTitle(title))
      .`type`(RecentChangesParams.Type.Edit, RecentChangesParams.Type.New)
    def unwritten(): Vector[Long] =
      val written =
        admin.pager(RecentChanges(RecentChanges.ids, params)).all.flatMap(_.revid.map(_.value))
      revisions.filterNot(written.contains)
    waited += Waited(
      UnwrittenChanges,
      awaitNone(s"rows of recentchanges of $title", PurgeTimeout, PurgeInterval, Clock, Sleep)(
        unwritten
      )
    )
    admin.call(Delete(PageTitle(title), Reason)) match
      case DeleteResult.Deleted(_, logId) => logId.value
      case other => throw IllegalStateException(s"$title was not deleted: $other")

  private def deletedFirst(
      state: StateId,
      title: String,
      firstBy: Wiki[Identity],
      hide: Seq[Hide]
  ): Made = deletedFirst(state, title, firstBy, hide, Suppress.No)

  private def deletedPage(title: String): Made =
    val revisions =
      Vector(save(editor, title, "First version."), save(editor, title, "Second version."))
    val log = deleted(title, revisions)
    made(DeletedPage, title, revisions) ++ Made.log(log, DeletedPage)

  /** A page of two revisions whose first revision, saved by `firstBy`, has `hide` hidden (and
    * suppressed with `suppress`; nothing is hidden when `hide` is empty), then deleted: only the
    * first revision is in `state` ([[Catalogue.DeletedTextHidden]],
    * [[Catalogue.DeletedTextSuppressed]], [[Catalogue.DeletedIpEdit]] or
    * [[Catalogue.DeletedPartsHidden]] or [[Catalogue.DeletedPartsSuppressed]]), the other one in
    * [[Catalogue.DeletedPage]].
    */
  private def deletedFirst(
      state: StateId,
      title: String,
      firstBy: Wiki[Identity],
      hide: Seq[Hide],
      suppress: Suppress
  ): Made =
    val first = save(firstBy, title, "The first revision, before the deletion.")
    val current = save(editor, title, "The current revision.")
    if hide.nonEmpty then
      val params =
        RevisionDeleteParams(Items.Revisions(Seq(RevisionId(first)), Some(PageTitle(title))))
          .hide(hide*)
          .suppress(suppress)
          .reason(Reason)
      done(title, admin.call(RevisionDelete(params)))
    deleted(title, Vector(first, current))
    made(state, title, Vector(first)) ++
      Made(Map.empty, Map(current -> DeletedPage), Map.empty, Map.empty)

  /** A deleted page whose deletion entry has `hide` hidden (and suppressed with `suppress`): the
    * performer ([[Hide.User]]), the action ([[Hide.Content]], the title and the parameters of a log
    * entry) or the comment.
    */
  private def hiddenLogEntry(
      state: StateId,
      title: String,
      hide: Seq[Hide],
      suppress: Suppress
  ): Made =
    val revision = save(editor, title, "A page whose deletion entry hides a part.")
    val log = deleted(title, Vector(revision))
    done(
      s"log entry $log",
      admin.call(
        RevisionDelete(
          RevisionDeleteParams(Items.Logging(Seq(LogId(log))))
            .hide(hide*)
            .suppress(suppress)
            .reason(Reason)
        )
      )
    )
    made(state, title, Vector(revision)) ++ Made.log(log, state)

  private def upload(fileName: String, text: String): Unit =
    admin.pages.upload(
      FileName(fileName),
      ContainerWiki.randomPng(),
      text,
      Summary,
      UploadOptions(ignoreWarnings = true)
    ) match
      case UploadResult.Uploaded(_, _, _, _, _) => ()
      case other => throw IllegalStateException(s"$fileName was not uploaded: $other")

  /** A file of two versions, with the revisions of its description page. */
  private def file(state: StateId, fileName: String, text: String): Made =
    upload(fileName, text)
    upload(fileName, text)
    val title = FilePrefix + fileName
    made(
      state,
      title,
      admin.pager(Revisions.history(PageTitle(title), Revisions.ids)).all.map(_.revid.value)
    )

  private def fileWithOldVersionDeleted(fileName: String): Made =
    val two = file(OldVersionDeleted, fileName, "A file whose old version is deleted.")
    val title = FilePrefix + fileName
    val archiveName = oldVersion(File(fileName))
    val log =
      admin.call(
        Delete(DeleteParams(PageRef.page(PageTitle(title))).oldimage(archiveName).reason(Reason))
      ) match
        case DeleteResult.Deleted(_, logId) => logId.value
        case other => throw IllegalStateException(s"$archiveName was not deleted: $other")
    two ++ Made.log(log, OldVersionDeleted)

  /** The archive name of the one old version of `file`, else it fails. */
  private def oldVersion(file: FileTitle): String =
    admin.pager(ImageInfo.history(file, ImageInfo.archivename)).all.flatMap(_.archivename) match
      case Vector(archiveName) => archiveName
      case other => throw IllegalStateException(s"not one old version of ${file.value}: $other")

  /** A file of two versions whose old version has its file, uploader and comment hidden (and
    * suppressed with `suppress`) by revision deletion. An old version is named by the timestamp
    * before the `!` of its archive name (`RevDelFileList::doQuery`). The hiding's own log entry is
    * ordinary ([[HidingStates]]).
    */
  private def fileWithOldVersionHidden(state: StateId, fileName: String, suppress: Suppress): Made =
    val two = file(state, fileName, "A file whose old version is hidden.")
    val title = FilePrefix + fileName
    val timestamp = oldVersion(File(fileName)).takeWhile(_ != ArchiveNameSeparator)
    val replaced = Instant.from(ArchiveTimestamp.parse(timestamp))
    val params = RevisionDeleteParams(Items.OldFiles(File(fileName), Seq(replaced)))
      .hide(Hide.Content, Hide.User, Hide.Comment)
      .suppress(suppress)
      .reason(Reason)
    done(title, admin.call(RevisionDelete(params)))
    two

  /** Waits until no row of recentchanges is left of an edit of the pages the seeding deleted (the
    * deletion removes them, `LinksDeletionUpdate`), so that every later read of recentchanges sees
    * the same rows; fails naming the pages after [[PurgeTimeout]].
    */
  private def awaitPurge(titles: Vector[String], started: Instant): Unit =
    val deleted =
      admin.pages
        .exists(titles.map(PageTitle(_)))
        .collect { case (title, false) => title.value }
        .toSet
    val edits = RecentChangesParams()
      .`type`(RecentChangesParams.Type.Edit, RecentChangesParams.Type.New)
      .end(started.minus(ClockMargin))
    def left(): Vector[String] =
      admin
        .pager(RecentChanges(RecentChanges.ids ++ RecentChanges.title, edits))
        .all
        .flatMap(_.title)
        .map(_.value)
        .filter(deleted)
        .distinct
    waited += Waited(
      DeletedChanges,
      awaitNone(
        "rows of recentchanges of deleted pages",
        PurgeTimeout,
        PurgeInterval,
        Clock,
        Sleep
      )(
        left
      )
    )

  /** Waits until the search finds every page under `prefix` in the main namespace (the index is
    * updated after an edit's answer is sent, `SearchUpdate`), so that `list=search` answers the
    * same rows in every run; fails naming the pages not found after [[SearchTimeout]].
    */
  private def awaitIndex(prefix: String): Unit =
    val pages = admin.pager(AllPages(AllPagesParams().prefix(prefix))).all.map(_.title)
    def left(): Vector[PageTitle] =
      val found =
        admin.pager(Search(prefix, Search.page)).all.map(_.title).toSet
      pages.filterNot(found)
    waited += Waited(
      SearchIndex,
      awaitNone(
        "pages of the run the search does not find",
        SearchTimeout,
        PurgeInterval,
        Clock,
        Sleep
      )(
        left
      )
    )

  /** Purges the pages with a links update, so the link tables hold every seeded link before the
    * oracle reads them (an edit updates them after its answer is sent).
    */
  private def purgeLinks(titles: Vector[String]): Unit =
    admin.call(
      Purge(PurgeParams().pages(PageSelection.Titles(titles.map(PageTitle(_)))).forcelinkupdate())
    ) match
      case PurgeResult.Purged(_) => ()
      case other                 => throw IllegalStateException(s"not purged: $other")

  /** Every log entry of `title`, as the admin sees them, in the title's state, or in
    * [[Catalogue.OrdinaryPage]] for a page of [[HidingStates]].
    */
  private def logsOf(titles: Map[String, StateId])(title: String): Made =
    // An entry of a page whose state hides something hides nothing itself (a creation, the revision
    // deletion's own entry): it is an ordinary entry. The one entry that hides its performer,
    // action or comment is the one the deletion reported, which wins over this read.
    val state = titles(title) match
      case hiding if HidingStates(hiding) => OrdinaryPage
      case other                          => other
    val ids = admin
      .pager(
        LogEvents(
          LogEvents.ids,
          LogEventsParams().page(LogEventsParams.Page.Title(PageTitle(title)))
        )
      )
      .all
    Made(Map.empty, Map.empty, ids.map(_.logid.value -> state).toMap, Map.empty)

  /** The run's rows of recentchanges, as the admin sees them, each `rcid` in the state of its
    * revision or log entry: a reader from whom a log entry's action is hidden gets neither its
    * title nor its `logid`, only the `rcid` (`ApiQueryRecentChanges::extractRowInfo`). The read
    * goes back to the run's start, with [[ClockMargin]] for the wiki's clock.
    */
  private def changesOf(
      revisions: Map[Long, StateId],
      logs: Map[Long, StateId],
      started: Instant
  ): Map[Long, StateId] =
    val rows = admin
      .pager(
        RecentChanges(
          RecentChanges.ids ++ RecentChanges.loginfo,
          RecentChangesParams().end(started.minus(ClockMargin))
        )
      )
      .all
    rows.flatMap { row =>
      row.revid
        .flatMap(id => revisions.get(id.value))
        .orElse(row.logid.flatMap(id => logs.get(id.value)))
        .map(row.rcid.value -> _)
    }.toMap

  private def isBlocked(name: String): Boolean =
    admin.pager(Users.byNames(Seq(UserName(name)), Users.identity ++ Users.block)).all match
      case Vector(UserLookup.Found(user)) => user.block.isDefined
      case other => throw IllegalStateException(s"$name was not found: $other")

  /** The account `wiki` is logged in as, the author of the pages. */
  private def account(state: StateId, wiki: Wiki[Identity]): Account =
    val name = wiki.session.userInfo.user.wire
    Account(state, name, Made.target(state, name))

  /** The account `wiki` is logged in as, which persists across runs: unblocked when an earlier run
    * left it blocked (an account found unblocked is fine), it saves `title`, then it is blocked
    * again with `block` (`hidename` too for the hidden account, which hides the new edit's name
    * with the older ones), its reason naming the run. So every run has a revision of the account
    * inside its own window ([[Seeded.since]]), which the bounded lists read, whatever earlier runs
    * did. Only this run's revision and the newest block entry are in its state; the earlier runs'
    * revisions are rows the run did not seed. A block in place equal to the new one
    * (`alreadyblocked`, a run seeding at the same time) is tolerated: it stands.
    *
    * The hidden account grows by one edit per seeding, and MediaWiki refuses `hidename` for an
    * account with more edits than `$wgHideUserContribLimit` (1000, which the container keeps), so a
    * container takes about 1000 seedings; past that the block fails (`BlockError.HideTooManyEdits`)
    * and the container is taken `down` and `up` again.
    */
  private def blockedAccount(
      state: StateId,
      wiki: Wiki[Identity],
      title: String,
      block: BlockParams => BlockParams,
      run: String
  ): Account =
    val name = wiki.session.userInfo.user.wire
    // A run seeding at the same time may block the account again between the unblock and the
    // save: the save is tried again after another unblock, a bounded number of times.
    def attempt(): Option[Long] =
      if isBlocked(name) then unblock(name)
      try Some(save(wiki, title, "An edit before the block."))
      catch
        case _: EditError.Blocked => None
    // The page is the account's, not a target: its state's rows are selected by the name.
    val revision = Iterator
      .continually(attempt())
      .take(BlockedAttempts)
      .collectFirst { case Some(saved) => saved }
      .getOrElse(throw IllegalStateException(s"$name stayed blocked: no edit of this run"))
    val edited = Made(Map(title -> state), Map(revision -> state), Map.empty, Map.empty)
    val reblock = block(BlockParams(BlockParams.Target.Reblock(UserName(name))))
      .expiry(Infinite)
      .reason(s"$Reason $run")
    try
      admin.call(Block(reblock)) match
        case BlockResult.Blocked(_, _, _, _) => ()
        case other => throw IllegalStateException(s"$name was not blocked: $other")
    catch case _: BlockError.AlreadyBlocked => ()
    val log = latestBlock(state, name)
    Account(state, name, Vector(edited, log, Made.target(state, name)).reduce(_ ++ _))

  /** Lifts the block an earlier run left on `name`. No typed binding of `unblock` exists, so its
    * generated params go through the raw tier (`wiki.request`; the session fills the csrf token). A
    * refusal is tolerated when the account is found unblocked after it (a run seeding at the same
    * time lifted it first).
    */
  private def unblock(name: String): Unit =
    try
      admin.request(
        UnblockParams(UnblockParams.Target.User(UserName(name))).reason(Reason).toRequest
      )
    catch case _: ApiError if !isBlocked(name) => ()

  /** The newest entry of the user page's logs, which the block just wrote: a block or a suppression
    * entry of a block or a reblock, else it fails.
    */
  private def latestBlock(state: StateId, name: String): Made =
    val newest = admin
      .pager(
        LogEvents(
          LogEvents.ids ++ LogEvents.`type`,
          LogEventsParams().page(LogEventsParams.Page.Title(PageTitle(s"$UserPrefix$name")))
        )
      )
      .take(1)
    newest match
      case Vector(entry) if BlockLogs(entry.logtype) && BlockActions(entry.action) =>
        Made.log(entry.logid.value, state)
      case other => throw IllegalStateException(s"no block entry for $name: $other")

object Seeder:
  /** The steps of a seeding that make no state of their own: the links update of the run's pages,
    * the waits for recentchanges ([[awaitNone]]) and the search index, and the read of the run's
    * rows of recentchanges.
    */
  val PurgeLinksStep = "purge links"
  val AwaitPurgeStep = "await purge"
  val AwaitIndexStep = "await index"
  val ChangesStep = "changes"

  /** The step that reads a state's log entries by title, apart from the state's own writes, so that
    * a gap of either is told by its step.
    */
  def logsStep(state: StateId): String = s"${state.name} logs"

  /** The edit summary and the log reason of every seeded write. */
  val Summary = "Response oracle seed"
  val Reason = "Response oracle seed"

  val Infinite = "infinite"

  /** How far before the run's start the seeder reads recentchanges, for the wiki's clock. */
  val ClockMargin: Duration = Duration.ofMinutes(1)

  /** How long the seeding waits for the wiki to write, or to remove, the rows of recentchanges of a
    * page it deletes, and how often it reads them meanwhile.
    */
  val PurgeTimeout: Duration = Duration.ofSeconds(30)
  val PurgeInterval: Duration = Duration.ofMillis(200)

  /** The kinds of [[Waited]]: recentchanges holding a page's edits before its deletion, no row left
    * of the deleted pages' edits, the search index holding the run's pages.
    */
  val UnwrittenChanges = "recentchanges rows of a page before its deletion"
  val DeletedChanges = "recentchanges rows of the deleted pages gone"
  val SearchIndex = "search index holding the run's pages"

  /** How many times a reused account is unblocked for its edit before the seeding gives up. */
  val BlockedAttempts = 3

  /** How long the seeding waits for the search index to hold the run's pages. */
  val SearchTimeout: Duration = Duration.ofSeconds(30)

  private val Clock: () => Instant = () => Instant.now
  private val Sleep: Duration => Unit = pause => Thread.sleep(pause)

  /** Reads `left` until it is empty, sleeping `interval` between reads; once `timeout` has passed
    * since the first read and something is still left, fails naming it as `what`.
    */
  def awaitNone[A](
      what: String,
      timeout: Duration,
      interval: Duration,
      now: () => Instant,
      sleep: Duration => Unit
  )(left: () => Vector[A]): Duration =
    val start = now()
    val deadline = start.plus(timeout)
    @tailrec def poll(): Unit =
      val rest = left()
      if rest.nonEmpty then
        if now().isBefore(deadline) then
          sleep(interval)
          poll()
        else throw IllegalStateException(s"$what still left after $timeout: ${rest.mkString(", ")}")
    poll()
    Duration.between(start, now())

  /** Edits and moves for sysops only. */
  val Protections: Seq[(String, String)] = Seq("edit" -> "sysop", "move" -> "sysop")

  /** The language prefixes `setup.sh` adds to the interwiki table. */
  val LanguagePrefixes: Vector[String] = Vector("de", "fr")

  /** A word of a page's text that the wiki keeps as a property of the page, `newsectionlink`. */
  val PropertyWord: String = "__NEWSECTIONLINK__"

  /** A stock interwiki prefix that is not a language. */
  val InterwikiPrefix = "mediawikiwiki"

  val TalkPrefix = "Talk:"
  val TemplatePrefix = "Template:"
  val CategoryPrefix = "Category:"
  val FilePrefix = "File:"
  val SpecialPrefix = "Special:"
  val UserPrefix = "User:"

  /** What separates an old file version's timestamp from the file's name in its archive name. */
  val ArchiveNameSeparator = '!'

  /** The timestamp of an old version's archive name, as MediaWiki writes it. */
  private val ArchiveTimestamp =
    DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withZone(ZoneOffset.UTC)

  /** The states of pages where something is hidden; their log entries read by title hide nothing.
    */
  val HidingStates: Set[StateId] = Set(
    Catalogue.UserHidden,
    Catalogue.CommentHidden,
    Catalogue.TextHidden,
    Catalogue.Suppressed,
    Catalogue.PerformerHidden,
    Catalogue.DeletedTextHidden,
    Catalogue.DeletedTextSuppressed,
    Catalogue.OldVersionHidden,
    Catalogue.OldVersionSuppressed,
    Catalogue.ActionHidden,
    Catalogue.LogCommentHidden,
    Catalogue.LogSuppressed
  )

  /** The logs a block entry is written to: `block`, or `suppress` for a block that hides the name.
    */
  val BlockLogs: Set[String] = Set("block", "suppress")
  val BlockActions: Set[String] = Set("block", "reblock")

  /** The letters of a run's suffix: lower-case letters and digits, valid in any title. */
  private val SuffixLetters = ('a' to 'z') ++ ('0' to '9')

  /** How many letters a run's suffix has. */
  val SuffixLength = 4

  /** A run's id: the second it starts and a random suffix of [[SuffixLength]] letters, so that two
    * seedings that start in the same second (sbt runs suites in parallel) never share a prefix.
    */
  def runId(now: Instant, random: Random): String =
    val suffix = Vector.fill(SuffixLength)(SuffixLetters(random.nextInt(SuffixLetters.size)))
    s"${now.getEpochSecond}-${suffix.mkString}"

  /** A file name cannot hold `/` (`$wgIllegalFileChars`), so a file's name starts with the prefix
    * with `-` for its slash.
    */
  def fileNamePrefix(prefix: String): String = s"${prefix.stripSuffix("/")}-"

  /** Whether `title` names the run of `prefix`: the title or the name after its namespace or
    * interwiki prefix starts with the prefix, a special page's subpage does, or a file's name
    * starts with [[fileNamePrefix]].
    */
  def namesRun(prefix: String, title: String): Boolean =
    val name = title.drop(title.indexOf(':') + 1)
    val subpage = name.drop(name.indexOf('/') + 1)
    title.startsWith(prefix) || name.startsWith(prefix) ||
    title.startsWith(SpecialPrefix) && subpage.startsWith(prefix) ||
    title.startsWith(FilePrefix) && name.startsWith(fileNamePrefix(prefix))

  /** Titles, revisions, log entries and targets made in their states. */
  private final case class Made(
      titles: Map[String, StateId],
      revisions: Map[Long, StateId],
      logs: Map[Long, StateId],
      targets: Map[StateId, Vector[String]]
  ):
    def ++(other: Made): Made =
      Made(
        titles ++ other.titles,
        revisions ++ other.revisions,
        logs ++ other.logs,
        (targets.keySet ++ other.targets.keySet).map { state =>
          state -> (targets.getOrElse(state, Vector.empty) ++
            other.targets.getOrElse(state, Vector.empty))
        }.toMap
      )

  private object Made:
    val empty: Made = Made(Map.empty, Map.empty, Map.empty, Map.empty)
    def log(id: Long, state: StateId): Made =
      Made(Map.empty, Map.empty, Map(id -> state), Map.empty)
    def target(state: StateId, target: String): Made =
      Made(Map.empty, Map.empty, Map.empty, Map(state -> Vector(target)))

  /** Every one of `made` in one, a later one's entries winning; [[Made.empty]] for none. */
  private def joined(made: Vector[Made]): Made = made.foldLeft(Made.empty)(_ ++ _)

  /** A page `title` of `state` with its `revisions`. */
  private def made(state: StateId, title: String, revisions: Vector[Long]): Made =
    Made(
      Map(title -> state),
      revisions.map(_ -> state).toMap,
      Map.empty,
      Map(state -> Vector(title))
    )

  /** A title without a page. */
  private def titled(state: StateId, title: String): Made =
    Made(Map(title -> state), Map.empty, Map.empty, Map(state -> Vector(title)))

  /** An account's state and name, and what the seeding made with it. */
  private final case class Account(state: StateId, name: String, made: Made)

  /** A user name of `state` that names no account: its only target. */
  private def named(state: StateId, name: String): Account =
    Account(state, name, Made.target(state, name))
