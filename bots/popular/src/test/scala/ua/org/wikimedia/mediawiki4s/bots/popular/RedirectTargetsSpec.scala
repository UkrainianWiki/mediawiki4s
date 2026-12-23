package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.{Instant, LocalDate}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId

class RedirectTargetsSpec extends AnyFlatSpec with Matchers:

  private val Read = Instant.parse("2026-12-01T00:00:00Z")
  private val Now = Instant.parse("2026-12-22T10:00:00Z")
  private val Source = RedirectSource.Dump(LocalDate.of(2026, 12, 1))

  private def listed(redirects: RedirectTargets): Vector[(PageId, String)] =
    val rows = Vector.newBuilder[(PageId, String)]
    redirects.foreach((id, target) => rows += (id -> target))
    rows.result()

  "updated" should "take out the pages no longer redirects, then put in those that are now" in {
    val builder = RedirectTargets.builder(Read, Source)
    builder.add(PageId(1), "Kept")
    builder.add(PageId(2), "Unredirected")
    builder.add(PageId(3), "Old target")
    builder.add(PageId(4), "Deleted, then restored")
    val changes = RedirectChanges(
      removed = Set(PageId(2), PageId(4)),
      redirects = Vector(
        RedirectPage(PageId(3), "Retargeted"),
        RedirectPage(PageId(4), "Restored"),
        RedirectPage(PageId(5), "New")
      ),
      touched = Set.empty,
      hidden = 0
    )
    val updated = builder.result().updated(changes, Now)
    listed(updated) shouldBe Vector(
      PageId(1) -> "Kept",
      PageId(3) -> "Retargeted",
      PageId(4) -> "Restored",
      PageId(5) -> "New"
    )
    updated.readAt shouldBe Now
    updated.source shouldBe Source
    updated.firstReadAt shouldBe Read
  }
