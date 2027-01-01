package ua.org.wikimedia.mediawiki4s

import java.time.format.DateTimeFormatter
import java.time.{Instant, ZoneOffset}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.id.{FileArchiveId, RevisionId}
import ua.org.wikimedia.mediawiki4s.model.{
  BlockResult,
  DeleteResult,
  EditResult,
  RevisionDeleteResult,
  UploadResult
}
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.modules.RevisionDelete.ItemId
import ua.org.wikimedia.mediawiki4s.modules.RevisionDeleteParams.{Hide, Items, Show, Suppress}
import ua.org.wikimedia.mediawiki4s.title.{File, FileName, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** `revisiondelete` against the disposable wiki, as the bot password that holds the oversight
  * grants.
  */
class RevisionDeleteContainerSpec extends AnyFlatSpec with Matchers:

  "RevisionDelete" should "hide two old revisions, refuse the current one, and show the hiding to a reader" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val title = ContainerWiki.uniqueTitle("RevDel")
    Seq("line A", "line B", "line C").foreach(wiki.pages.save(title, _, "s"))
    val ids = wiki.pager(Revisions.history(title, Revisions.ids)).all.map(_.revid)
    val (first, second, current) = ids.sortBy(_.value) match
      case Seq(first, second, current) => (first, second, current)
      case other                       => fail(s"not three revisions: $other")

    val hidden = wiki.call(
      RevisionDelete(
        RevisionDeleteParams(Items.Revisions(Seq(first, second), Some(title)))
          .hide(Hide.Content)
          .suppress(Suppress.Yes)
          .reason("Personal data")
      )
    )
    val items = hidden match
      case RevisionDeleteResult.Done(items) => items
      case other                            => fail(s"not done: $other")
    items should have size 2
    items.map(_.id).toSet shouldBe Set(ItemId.Revision(first), ItemId.Revision(second))
    all(items.map(_.ok)) shouldBe true
    all(items.map(_.textHidden)) shouldBe true

    // The wiki reports no suppression per item: read it back as the operator.
    val fields = Revisions.ids ++ Revisions.content ++ Revisions.texthidden ++ Revisions.suppressed
    val operator = wiki.query
      .revIds(Seq(first, second))
      .prop(Revisions(fields))
      .pages
      .all
      .flatMap {
        case PageResult.Found(_, _, _, props, _) => props.revisions
        case other                               => fail(s"not a found page: $other")
      }
    operator.map(r => (r.revid, r.texthidden, r.suppressed)).toSet shouldBe
      Set((first, true, true), (second, true, true))

    val refused = wiki.call(
      RevisionDelete(
        RevisionDeleteParams(Items.Revisions(Seq(current), Some(title))).hide(Hide.Content)
      )
    )
    val refusedItems = refused match
      case RevisionDeleteResult.Done(items) => items
      case other                            => fail(s"not done: $other")
    refusedItems.map(i => (i.id, i.ok, i.errors, i.textHidden)) shouldBe
      Vector((ItemId.Revision(current), false, Vector("revdelete-hide-current"), false))

    val rows = ContainerWiki
      .wiki()
      .pager(Revisions.history(title, Revisions.ids ++ Revisions.texthidden))
      .all
    rows.filter(_.revid == first).map(_.texthidden) shouldBe Vector(true)
    rows.filter(_.revid == second).map(_.texthidden) shouldBe Vector(true)
    rows.filter(_.revid == current).map(_.texthidden) shouldBe Vector(false)
  }

  it should "hide a log entry's summary by its LogId, and refuse a change that hides nothing" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val title = ContainerWiki.uniqueTitle("RevDelLog")
    wiki.pages.save(title, "text", "s")
    val logId = wiki.call(Delete(title, "Personal data in the summary")) match
      case DeleteResult.Deleted(_, id) => id
      case other                       => fail(s"not deleted: $other")

    val hidden = wiki.call(
      RevisionDelete.logEntries(
        Seq(logId),
        Seq(Hide.Comment),
        Seq.empty,
        Suppress.Yes,
        "Personal data"
      )
    )
    hidden match
      case RevisionDeleteResult.Done(items) =>
        items.map(i => (i.id, i.ok, i.commentHidden, i.textHidden, i.userHidden)) shouldBe
          Vector((logId, true, true, false, false))
      case other => fail(s"not done: $other")

    val entry = LogEvents(
      LogEvents.ids ++ LogEvents.comment ++ LogEvents.visibility,
      LogEventsParams().page(LogEventsParams.Page.Title(title)).`type`(LogEventsParams.Type.Delete)
    )
    ContainerWiki.wiki().pager(entry).all.map(r => (r.logid, r.comment, r.commenthidden)) shouldBe
      Vector((logId, None, true))
    wiki.pager(entry).all.map(r => (r.commenthidden, r.suppressed)) shouldBe Vector((true, true))

    val nothing = intercept[RevisionDeleteError.Other](
      wiki.call(RevisionDelete.logEntries(Seq(logId), Seq.empty, Seq.empty, Suppress.Nochange, "x"))
    )
    nothing.error match
      case e: ApiError => e.code shouldBe "badparams"
      case other       => fail(s"not an API error: $other")
  }

  it should "hide and show each kind of item, each read back as its own kind" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()

    // A revision, and a deleted revision of another page, named by the second it was saved.
    val page = ContainerWiki.uniqueTitle("RevDelKinds")
    val revision = saved(wiki, page, "line A")
    saved(wiki, page, "line B")
    val gone = ContainerWiki.uniqueTitle("RevDelKindsGone")
    val archived = wiki.pages.save(gone, "a deleted revision", "s") match
      case EditResult.Saved(_, _, _, _, at, _) => at
      case other                               => fail(s"not saved: $other")
    wiki.call(Delete(gone, "test")) shouldBe a[DeleteResult.Deleted]

    // An old version of a file, named by the second it was replaced: its archive name's timestamp.
    val name = FileName(s"RevDelKinds ${System.nanoTime}.png")
    Seq("first", "second").foreach(text => uploaded(wiki, name, text))
    val archiveName =
      wiki.pager(ImageInfo.history(name, ImageInfo.archivename)).all.flatMap(_.archivename) match
        case Vector(one) => one
        case other       => fail(s"not one old version: $other")
    val replaced = Instant.from(ArchiveTimestamp.parse(archiveName.takeWhile(_ != '!')))

    // A deleted file's version, and the log entry of its deletion.
    val deletedName = FileName(s"RevDelKindsGone ${System.nanoTime}.png")
    uploaded(wiki, deletedName, "deleted")
    val log = wiki.call(Delete(File(deletedName.value), "test")) match
      case DeleteResult.Deleted(_, id) => id
      case other                       => fail(s"not deleted: $other")
    val fileArchive = fileArchiveIds(wiki, deletedName) match
      case Vector(one) => one
      case other       => fail(s"not one deleted version: $other")

    val kinds = Vector(
      Items.Revisions(Seq(revision), Some(page)) -> ItemId.Revision(revision),
      Items.Archived(gone, Seq(archived)) -> ItemId.Archived(archived),
      Items.OldFiles(File(name.value), Seq(replaced)) -> ItemId.OldFile(replaced),
      Items.FileArchive(File(deletedName.value), Seq(fileArchive)) ->
        ItemId.FileArchive(fileArchive),
      Items.Logging(Seq(log)) -> ItemId.Log(log)
    )
    kinds.foreach { (items, id) =>
      withClue(s"$items: ") {
        wiki.call(RevisionDelete(RevisionDeleteParams(items).hide(Hide.Comment))) match
          case RevisionDeleteResult.Done(found) =>
            found.map(i => (i.id, i.ok, i.commentHidden)) shouldBe Vector((id, true, true))
          case other => fail(s"not done: $other")
        wiki.call(RevisionDelete(RevisionDeleteParams(items).show(Show.Comment))) match
          case RevisionDeleteResult.Done(found) =>
            found.map(i => (i.id, i.ok, i.commentHidden)) shouldBe Vector((id, true, false))
          case other => fail(s"not done: $other")
      }
    }

    // The old version named by its archive name's second is the one hidden, the current one not.
    wiki.call(
      RevisionDelete(
        RevisionDeleteParams(Items.OldFiles(File(name.value), Seq(replaced))).hide(Hide.Comment)
      )
    )
    val versions = ContainerWiki
      .wiki()
      .pager(ImageInfo.history(name, ImageInfo.archivename ++ ImageInfo.commenthidden))
      .all
      .map(v => (v.archivename, v.commenthidden))
    versions shouldBe Vector((None, false), (Some(archiveName), true))
  }

  it should "fail with NotAllowed for an account without the right" taggedAs Container in {
    val wiki = ContainerWiki.wiki()
    wiki.session.login(ContainerWiki.patroller)
    val title = ContainerWiki.uniqueTitle("RevDel")
    val admin = ContainerWiki.loggedIn()
    admin.pages.save(title, "x", "s")
    val error = intercept[RevisionDeleteError.NotAllowed](
      wiki.call(
        RevisionDelete(
          RevisionDeleteParams(Items.Revisions(Seq(RevisionId(1)), Some(title)))
            .hide(Hide.Content)
        )
      )
    )
    error.code shouldBe "permissiondenied"
  }

  /** The timestamp of an old version's archive name, as MediaWiki writes it. */
  private val ArchiveTimestamp =
    DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withZone(ZoneOffset.UTC)

  private def saved(wiki: Wiki[Identity], title: PageTitle, text: String): RevisionId =
    wiki.pages.save(title, text, "s") match
      case EditResult.Saved(_, _, _, id, _, _) => id
      case other                               => fail(s"not saved: $other")

  private def uploaded(wiki: Wiki[Identity], name: FileName, text: String): Unit =
    val options = UploadOptions(ignoreWarnings = true)
    wiki.pages.upload(name, ContainerWiki.randomPng(), text, "s", options) match
      case UploadResult.Uploaded(_, _, _, _, _) => ()
      case other                                => fail(s"not uploaded: $other")

  /** The ids of the deleted versions of `name`, read raw: no binding reads `list=filearchive`. */
  private def fileArchiveIds(wiki: Wiki[Identity], name: FileName): Vector[FileArchiveId] =
    val request = generated
      .QueryParams()
      .list(generated.QueryParams.List.Filearchive)
      .toParams ++ generated.FileArchiveParams().prefix(name.value).toParams
    wiki
      .request(generated.QueryParams.meta.request(request))
      .body("query")("filearchive")
      .arr
      .map(row => FileArchiveId(row("id").num.toLong))
      .toVector

  /** Lifts any block on `ExampleVandal`, whatever state a case left it in. */
  /** The vandal of the container, as the target of a block. */
  private val vandal = BlockParams.Target.User(UserName("ExampleVandal"))

  private def unblockVandal(wiki: Wiki[Identity]): Unit =
    try
      wiki.request(
        generated
          .UnblockParams(generated.UnblockParams.Target.User(UserName("ExampleVandal")))
          .reason("test")
          .toRequest
      )
    catch case _: ApiError => () // not blocked

  "Block" should "block an ordinary user, and refuse to hide the name as NotAllowed for want of the grant" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    unblockVandal(wiki)
    try
      wiki.call(
        Block(BlockParams(vandal).expiry("infinite").reason("Abuse"))
      ) should matchPattern { case BlockResult.Blocked(Some(_), Some(_), "infinite", false) => }

      // The bot password's grants cannot carry `hideuser`, though the account holds the right:
      // stock 1.43 to 1.47 answers `permissiondenied` (not `canthide`, which no source of them
      // raises).
      val refused = intercept[BlockError](
        wiki.call(
          Block(
            BlockParams(BlockParams.Target.Reblock(UserName("ExampleVandal")))
              .expiry("infinite")
              .hidename()
          )
        )
      )
      refused should matchPattern { case BlockError.NotAllowed("permissiondenied", _) => }
    finally unblockVandal(wiki)
  }

  it should "refuse a second block without reblock and a user that does not exist" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    unblockVandal(wiki)
    try
      val block = BlockParams(vandal).expiry("1 day")
      wiki.call(Block(block)) shouldBe a[BlockResult.Blocked]
      intercept[BlockError](wiki.call(Block(block))) shouldBe a[BlockError.AlreadyBlocked]
      wiki.call(
        Block(BlockParams(BlockParams.Target.Reblock(UserName("ExampleVandal"))).expiry("infinite"))
      ) should matchPattern { case BlockResult.Blocked(_, _, "infinite", false) =>
      }
      intercept[BlockError](
        wiki.call(
          Block(BlockParams(BlockParams.Target.User(UserName("ExampleNobodyHere"))).expiry("1 day"))
        )
      ) shouldBe a[BlockError.NoSuchUser]
    finally unblockVandal(wiki)
  }

  it should "fail with NotAllowed for an account without the right" taggedAs Container in {
    val wiki = ContainerWiki.wiki()
    wiki.session.login(ContainerWiki.vandal)
    val error = intercept[BlockError.NotAllowed](
      wiki.call(Block(BlockParams(vandal).expiry("1 day")))
    )
    error.code shouldBe "permissiondenied"
  }
