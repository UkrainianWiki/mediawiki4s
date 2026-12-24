package ua.org.wikimedia.mediawiki4s

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.model.{
  AppliedProtection,
  DeleteResult,
  MoveResult,
  ProtectResult,
  PurgeResult,
  PurgedPage,
  SubpageMove,
  SubpageMoves,
  TalkMove,
  UndeleteResult
}
import ua.org.wikimedia.mediawiki4s.modules.{
  Delete,
  DeleteError,
  Move,
  MoveError,
  MoveParams,
  Protect,
  ProtectError,
  Purge,
  Undelete,
  UndeleteError
}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** The page-management writes against the disposable wiki, as its administrator through the bot
  * password, whose grants (`setup.sh`) include `delete` and `protect`. Each case works on pages no
  * earlier run has used. These cases are the authority on the keys the decoders read and the error
  * codes the bindings map.
  */
class PageManagementContainerSpec extends AnyFlatSpec with Matchers:

  private def fresh(): String = ContainerWiki.uniqueTitle("Manage")
  private def none(): String = ContainerWiki.uniqueTitle("None")

  "move" should "move a page, leave a redirect, and refuse a missing source, an existing target and the same title" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val (a, b, c) = (fresh(), fresh(), fresh())
    wiki.pages.save(a, "text", "s")
    wiki.call(Move(a, b, "r")) shouldBe
      MoveResult.Moved(
        PageTitle(a),
        PageTitle(b),
        true,
        false,
        None,
        SubpageMoves.NotAttempted,
        SubpageMoves.NotAttempted
      )
    wiki.pages.exists(Seq(a, b)) shouldBe Map(a -> true, b -> true)
    val missing = none()
    intercept[MoveError.Missing](wiki.call(Move(missing, b, "r"))) shouldBe
      MoveError.Missing(missing)
    wiki.pages.save(c, "text", "s")
    intercept[MoveError.TargetExists](wiki.call(Move(c, b, "r"))).getCause shouldBe an[ApiError]
    intercept[MoveError.SelfMove](wiki.call(Move(c, c, "r"))).getCause shouldBe an[ApiError]
  }

  it should "move the talk page and the subpages along when asked" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    // The Help namespace has subpages and a talk namespace; the main namespace has no subpages.
    val (a, b) = (s"Help:${fresh()}", s"Help:${fresh()}")
    val (talkA, talkB) = (a.replace("Help:", "Help talk:"), b.replace("Help:", "Help talk:"))
    wiki.pages.save(a, "text", "s")
    wiki.pages.save(s"$a/Sub", "text", "s")
    wiki.pages.save(talkA, "text", "s")
    val result = wiki.call(Move(MoveParams(b).from(a).reason("r").movetalk().movesubpages()))
    result shouldBe MoveResult.Moved(
      PageTitle(a),
      PageTitle(b),
      true,
      false,
      Some(TalkMove.Moved(PageTitle(talkA), PageTitle(talkB), false)),
      SubpageMoves.Done(Vector(SubpageMove.Moved(PageTitle(s"$a/Sub"), PageTitle(s"$b/Sub")))),
      SubpageMoves.Done(Vector.empty)
    )
    wiki.pages.exists(Seq(b, s"$b/Sub", talkB)) shouldBe
      Map(b -> true, s"$b/Sub" -> true, talkB -> true)
  }

  "delete and undelete" should "remove and restore a page" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val a = fresh()
    wiki.pages.save(a, "text", "s")
    wiki.call(Delete(a, "r")) should matchPattern { case DeleteResult.Deleted(PageTitle(`a`), _) =>
    }
    wiki.pages.exists(Seq(a)) shouldBe Map(a -> false)
    intercept[DeleteError.Missing](wiki.call(Delete(a, "r"))) shouldBe DeleteError.Missing(a)
    wiki.call(Undelete(a, "r")) shouldBe UndeleteResult.Restored(PageTitle(a), 1, 0)
    wiki.pages.text(a).map(_.content) shouldBe Some("text")
    // The status's non-fatal undelete-no-results comes first, then the cantundelete it dies with.
    intercept[UndeleteError.NothingToRestore](
      wiki.call(Undelete(none(), "r"))
    ).getCause should matchPattern {
      case ApiError("undelete-no-results", _, _, _, List(ApiMessage("cantundelete", _, _, _))) =>
    }
  }

  "protect" should "apply and lift a protection and refuse an unknown level, a past expiry and a missing page" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val a = fresh()
    wiki.pages.save(a, "text", "s")
    wiki.call(Protect(a, Seq("edit" -> "sysop"), "infinite", "r")) match
      case ProtectResult.Protected(PageTitle(`a`), ps) =>
        ps should contain(AppliedProtection("edit", Some("sysop"), "infinite"))
      case other => fail(s"not protected: $other")
    wiki.call(Protect(a, Seq("edit" -> "all"), "infinite", "r")) match
      case ProtectResult.Protected(PageTitle(`a`), ps) =>
        ps.find(_.action == "edit").map(_.level) shouldBe Some(None)
      case other => fail(s"not protected: $other")
    intercept[ProtectError.InvalidLevel](
      wiki.call(Protect(a, Seq("edit" -> "nosuchlevel"), "infinite", "r"))
    ).code shouldBe "protect-invalidlevel"
    intercept[ProtectError.InvalidExpiry](
      wiki.call(Protect(a, Seq("edit" -> "sysop"), "2001-01-01T00:00:00Z", "r"))
    ).code shouldBe "pastexpiry"
    val missing = none()
    intercept[ProtectError.Missing](
      wiki.call(Protect(missing, Seq("edit" -> "sysop"), "infinite", "r"))
    ) shouldBe ProtectError.Missing(missing)
  }

  "purge" should "report a purged, a missing, an invalid and a special title" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val a = fresh()
    val missing = none()
    wiki.pages.save(a, "text", "s")
    wiki.call(Purge.titles(Seq(a, missing, "<bad>", "Special:Version"))) should matchPattern {
      case PurgeResult.Purged(
            Vector(
              PurgedPage.Invalid(PageTitle("<bad>"), ApiMessage(_, _, _, _)),
              PurgedPage.Special(PageTitle("Special:Version")),
              PurgedPage.Missing(Namespace.Main, PageTitle(`missing`)),
              PurgedPage.Found(Namespace.Main, PageTitle(`a`), true, false)
            )
          ) =>
    }
  }
