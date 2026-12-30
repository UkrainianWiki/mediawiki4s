package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.oracle.Catalogue
import ua.org.wikimedia.mediawiki4s.oracle.OracleModules

class PlaceholderSpec extends AnyFlatSpec with Matchers:

  "Placeholder.seeded" should "build the units of every typed read module" in {
    OracleModules.all.foreach(m =>
      noException should be thrownBy m.units(Placeholder.seeded(Instant.EPOCH))
    )
  }

  it should "name what a fresh install holds" in {
    val seeded = Placeholder.seeded(Instant.EPOCH)
    seeded.run shouldBe "probe"
    seeded.prefix shouldBe "Main Page"
    seeded.started shouldBe Instant.EPOCH
    seeded.targets(Catalogue.OrdinaryPage) shouldBe Vector("Main Page")
    seeded.targets(Catalogue.OtherNamespace) shouldBe Vector("Template:Main Page")
    seeded.targets(Catalogue.FileTwoVersions) shouldBe Vector("File:Example.png")
    seeded.users shouldBe Map(
      "ExampleOracle" -> Catalogue.Editor,
      "ExampleOracleBlocked" -> Catalogue.Blocked,
      "ExampleOracleHidden" -> Catalogue.HiddenUser,
      "Probe nobody" -> Catalogue.MissingUser,
      "Probe <invalid>" -> Catalogue.InvalidUser
    )
  }

  it should "give every state a target and a distinct revision to each state asked of one" in {
    val seeded = Placeholder.seeded(Instant.EPOCH)
    Catalogue.all.foreach(state => seeded.targets.get(state).toVector.flatten should not be empty)
    seeded.revisions.filter((_, state) => state == Catalogue.OrdinaryPage).keySet shouldBe Set(
      1L,
      2L
    )
    val others = seeded.revisions.filter((_, state) => state != Catalogue.OrdinaryPage)
    others.values.toVector.distinct.size shouldBe others.size
    others.values.toSet shouldBe Set(
      Catalogue.UserHidden,
      Catalogue.CommentHidden,
      Catalogue.TextHidden,
      Catalogue.Suppressed,
      Catalogue.DeletedPage,
      Catalogue.DeletedTextHidden
    )
  }
