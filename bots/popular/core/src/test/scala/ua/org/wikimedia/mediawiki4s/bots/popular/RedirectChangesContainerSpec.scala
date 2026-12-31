package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.modules.{Delete, Move, MoveParams, Undelete}
import ua.org.wikimedia.mediawiki4s.title.{PageRef, PageTitle}
import ua.org.wikimedia.mediawiki4s.{Container, ContainerWiki}

/** The change read against the disposable wiki: a redirect list read before every kind of change
  * the bot follows, brought up to date with [[WikiPageDirectory.redirectChangesSince]], is the list
  * the wiki gives after them. The changes are made as the container's administrator through the bot
  * password, on pages no earlier run has used; the lists are read anonymously.
  */
class RedirectChangesContainerSpec extends AnyFlatSpec with Matchers:

  private def listed(redirects: RedirectTargets): Vector[(PageId, PageTitle)] =
    val rows = Vector.newBuilder[(PageId, PageTitle)]
    redirects.foreach((id, target) => rows += (id -> target))
    rows.result()

  /** Each redirect of the list with the article its target leads to on the wiki now. */
  private def leading(redirects: RedirectTargets)(using directory: PageDirectory) =
    val pairs = listed(redirects)
    val resolved = directory.resolve(pairs.map((_, target) => target).distinct)
    pairs.map((id, target) => id -> resolved.get(target).flatMap(_.article)).toMap

  "redirectChangesSince" should "bring a redirect list up to date with every change since it was read" taggedAs Container in {
    val admin = ContainerWiki.loggedIn()
    val reader = ContainerWiki.wiki()
    given directory: PageDirectory = WikiPageDirectory(reader, () => Instant.now())
    def page(name: String) = ContainerWiki.uniqueTitle(s"Redirects $name")
    val (a, b) = (page("A"), page("B"))
    val retargeted = page("retargeted")
    val unredirected = page("unredirected")
    val blanked = page("blanked")
    val deleted = page("deleted")
    val restored = page("restored")
    val (madeRedirect, moved, movedQuietly) = (page("article"), page("moved"), page("quiet"))
    Seq(a, b, madeRedirect, moved, movedQuietly).foreach(admin.pages.save(_, "text", "s"))
    Seq(retargeted, unredirected, blanked, deleted, restored).foreach(
      admin.pages.save(_, s"#REDIRECT [[$a]]", "s")
    )
    val before = directory.redirectTargets()

    admin.pages.save(page("new"), s"#REDIRECT [[$b]]", "s")
    admin.pages.save(retargeted, s"#REDIRECT [[$b]]", "s")
    admin.pages.save(unredirected, "an article now", "s")
    admin.pages.save(blanked, "", "s")
    admin.pages.save(madeRedirect, s"#REDIRECT [[$a]]", "s")
    admin.call(Move(moved, page("moved to"), "r"))
    admin.call(
      Move(
        MoveParams(PageRef.page(movedQuietly), page("quietly moved to")).reason("r").noredirect()
      )
    )
    admin.call(Delete(deleted, "r"))
    admin.call(Delete(restored, "r"))
    admin.call(Undelete(restored, "r"))

    val changes = directory.redirectChangesSince(before.readAt.minus(RedirectChanges.Overlap))
    changes.hidden shouldBe 0
    // A changed redirect is put in under its own title, which leads through it to its target: the
    // two lists agree on the ids and on the article each id leads to.
    val updated = leading(before.updated(changes, Instant.now()))
    val now = leading(directory.redirectTargets())
    updated.keySet shouldBe now.keySet
    updated shouldBe now
  }
