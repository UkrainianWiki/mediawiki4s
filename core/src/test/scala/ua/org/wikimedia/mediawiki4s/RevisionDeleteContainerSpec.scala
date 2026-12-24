package ua.org.wikimedia.mediawiki4s

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.model.{BlockResult, DeleteResult, RevisionDeleteResult}
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.modules.RevisionDeleteParams.{Hide, Suppress, Type}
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
    val (first, second, current) = ids.sorted.map(_.toString) match
      case Seq(first, second, current) => (first, second, current)
      case other                       => fail(s"not three revisions: $other")

    val hidden = wiki.call(
      RevisionDelete(
        RevisionDeleteParams(Type.Revision, Seq(first, second))
          .target(title.value)
          .hide(Hide.Content)
          .suppress(Suppress.Yes)
          .reason("Personal data")
      )
    )
    val items = hidden match
      case RevisionDeleteResult.Done(items) => items
      case other                            => fail(s"not done: $other")
    items should have size 2
    items.map(_.id).toSet shouldBe Set(first.toLong, second.toLong)
    all(items.map(_.ok)) shouldBe true
    all(items.map(_.textHidden)) shouldBe true

    // The wiki reports no suppression per item: read it back as the operator.
    val fields = Revisions.ids ++ Revisions.content ++ Revisions.texthidden ++ Revisions.suppressed
    val operator = wiki.query
      .revIds(Seq(RevisionId(first.toLong), RevisionId(second.toLong)))
      .prop(Revisions(fields))
      .pages
      .all
      .flatMap {
        case PageResult.Found(_, _, _, props, _) => props.revisions
        case other                               => fail(s"not a found page: $other")
      }
    operator.map(r => (r.revid, r.texthidden, r.suppressed)).toSet shouldBe
      Set((RevisionId(first.toLong), true, true), (RevisionId(second.toLong), true, true))

    val refused = wiki.call(
      RevisionDelete(
        RevisionDeleteParams(Type.Revision, Seq(current)).target(title.value).hide(Hide.Content)
      )
    )
    val refusedItems = refused match
      case RevisionDeleteResult.Done(items) => items
      case other                            => fail(s"not done: $other")
    refusedItems.map(i => (i.id, i.ok, i.errors, i.textHidden)) shouldBe
      Vector((current.toLong, false, Vector("revdelete-hide-current"), false))

    val rows = ContainerWiki
      .wiki()
      .pager(Revisions.history(title, Revisions.ids ++ Revisions.texthidden))
      .all
    rows.filter(_.revid.toString == first).map(_.texthidden) shouldBe Vector(true)
    rows.filter(_.revid.toString == second).map(_.texthidden) shouldBe Vector(true)
    rows.filter(_.revid.toString == current).map(_.texthidden) shouldBe Vector(false)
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
      LogEventsParams().title(title.value).`type`(LogEventsParams.Type.Delete)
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

  it should "fail with NotAllowed for an account without the right" taggedAs Container in {
    val wiki = ContainerWiki.wiki()
    wiki.session.login(ContainerWiki.patroller)
    val title = ContainerWiki.uniqueTitle("RevDel")
    val admin = ContainerWiki.loggedIn()
    admin.pages.save(title, "x", "s")
    val error = intercept[RevisionDeleteError.NotAllowed](
      wiki.call(
        RevisionDelete(
          RevisionDeleteParams(Type.Revision, Seq("1")).target(title.value).hide(Hide.Content)
        )
      )
    )
    error.code shouldBe "permissiondenied"
  }

  /** Lifts any block on `ExampleVandal`, whatever state a case left it in. */
  private def unblockVandal(wiki: Wiki[sttp.shared.Identity]): Unit =
    try
      wiki.request(
        generated.UnblockParams().user(UserName("ExampleVandal")).reason("test").toRequest
      )
    catch case _: ApiError => () // not blocked

  "Block" should "block an ordinary user, and refuse to hide the name as NotAllowed for want of the grant" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    unblockVandal(wiki)
    try
      wiki.call(
        Block(BlockParams().user(UserName("ExampleVandal")).expiry("infinite").reason("Abuse"))
      ) should matchPattern { case BlockResult.Blocked(Some(_), Some(_), "infinite", false) => }

      // The bot password's grants cannot carry `hideuser`, though the account holds the right:
      // stock 1.43 to 1.47 answers `permissiondenied` (not `canthide`, which no source of them
      // raises).
      val refused = intercept[BlockError](
        wiki.call(
          Block(
            BlockParams().user(UserName("ExampleVandal")).expiry("infinite").hidename().reblock()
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
      val block = BlockParams().user(UserName("ExampleVandal")).expiry("1 day")
      wiki.call(Block(block)) shouldBe a[BlockResult.Blocked]
      intercept[BlockError](wiki.call(Block(block))) shouldBe a[BlockError.AlreadyBlocked]
      wiki.call(Block(block.reblock().expiry("infinite"))) should matchPattern {
        case BlockResult.Blocked(_, _, "infinite", false) =>
      }
      intercept[BlockError](
        wiki.call(Block(BlockParams().user(UserName("ExampleNobodyHere")).expiry("1 day")))
      ) shouldBe a[BlockError.NoSuchUser]
    finally unblockVandal(wiki)
  }

  it should "fail with NotAllowed for an account without the right" taggedAs Container in {
    val wiki = ContainerWiki.wiki()
    wiki.session.login(ContainerWiki.vandal)
    val error = intercept[BlockError.NotAllowed](
      wiki.call(Block(BlockParams().user(UserName("ExampleVandal")).expiry("1 day")))
    )
    error.code shouldBe "permissiondenied"
  }
