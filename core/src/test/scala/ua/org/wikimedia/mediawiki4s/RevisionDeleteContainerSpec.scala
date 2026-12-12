package ua.org.wikimedia.mediawiki4s

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.model.RevisionDeleteResult
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.modules.RevisionDeleteParams.{Hide, Suppress, Type}

/** `revisiondelete` against the disposable wiki, as the bot password that holds the oversight
  * grants.
  */
class RevisionDeleteContainerSpec extends AnyFlatSpec with Matchers:

  "RevisionDelete" should "hide two old revisions, refuse the current one, and show the hiding to a reader" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val title = ContainerWiki.uniqueTitle("RevDel")
    Seq("line A", "line B", "line C").foreach(wiki.pages.save(title, _, "s"))
    val ids = wiki.pager(Revisions.history(title, Revisions.ids)).all.map(_.revid)
    val Seq(first, second, current) = ids.sorted.map(_.toString)

    val hidden = wiki.call(
      RevisionDelete(
        RevisionDeleteParams(Type.Revision, Seq(first, second))
          .target(title)
          .hide(Hide.Content)
          .suppress(Suppress.Yes)
          .reason("Personal data")
      )
    )
    hidden should matchPattern { case RevisionDeleteResult.Done(items) if items.size == 2 => }
    val RevisionDeleteResult.Done(items) = hidden: @unchecked
    items.map(_.id).toSet shouldBe Set(first.toLong, second.toLong)
    all(items.map(_.ok)) shouldBe true
    all(items.map(_.textHidden)) shouldBe true

    // The wiki reports no suppression per item: read it back as the operator.
    val fields = Revisions.ids ++ Revisions.content ++ Revisions.texthidden ++ Revisions.suppressed
    val operator = wiki.query
      .revIds(Seq(first.toLong, second.toLong))
      .prop(Revisions(fields))
      .pages
      .all
      .flatMap { case PageResult.Found(_, _, _, props, _) => props.revisions }
    operator.map(r => (r.revid, r.texthidden, r.suppressed)).toSet shouldBe
      Set((first.toLong, true, true), (second.toLong, true, true))

    val refused = wiki.call(
      RevisionDelete(
        RevisionDeleteParams(Type.Revision, Seq(current)).target(title).hide(Hide.Content)
      )
    )
    val RevisionDeleteResult.Done(refusedItems) = refused: @unchecked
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

  it should "fail with NotAllowed for an account without the right" taggedAs Container in {
    val wiki = ContainerWiki.wiki()
    wiki.session.login(ContainerWiki.patroller)
    val title = ContainerWiki.uniqueTitle("RevDel")
    val admin = ContainerWiki.loggedIn()
    admin.pages.save(title, "x", "s")
    val error = intercept[RevisionDeleteError.NotAllowed](
      wiki.call(
        RevisionDelete(
          RevisionDeleteParams(Type.Revision, Seq("1")).target(title).hide(Hide.Content)
        )
      )
    )
    error.code shouldBe "permissiondenied"
  }
