package ua.org.wikimedia.mediawiki4s.oracle

import java.time.Instant

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class SeederSpec extends AnyFlatSpec with Matchers:

  private val prefix = "Oracle 12/"

  "Seeder.namesRun" should "accept the run's titles in every form the seeding writes" in {
    Seeder.namesRun(prefix, "Oracle 12/Ordinary") shouldBe true
    Seeder.namesRun(prefix, "Talk:Oracle 12/Ordinary") shouldBe true
    Seeder.namesRun(prefix, "Oracle 12/<Invalid>") shouldBe true
    Seeder.namesRun(prefix, "File:Oracle 12-Two versions.png") shouldBe true
    Seeder.namesRun(prefix, "Special:PrefixIndex/Oracle 12/") shouldBe true
    Seeder.namesRun(prefix, "mediawikiwiki:Oracle 12/Interwiki") shouldBe true
  }

  it should "refuse another run's titles, also one whose run starts with the same digits" in {
    Seeder.namesRun(prefix, "Oracle 123/Ordinary") shouldBe false
    Seeder.namesRun(prefix, "Talk:Oracle 123/Ordinary") shouldBe false
    Seeder.namesRun(prefix, "File:Oracle 123-Two versions.png") shouldBe false
    Seeder.namesRun(prefix, "Special:PrefixIndex/Oracle 123/") shouldBe false
    Seeder.namesRun(prefix, "mediawikiwiki:Oracle 123/Interwiki") shouldBe false
  }

  it should "refuse a file name outside the File namespace and a subpage outside Special" in {
    Seeder.namesRun(prefix, "Oracle 12-Two versions.png") shouldBe false
    Seeder.namesRun(prefix, "Talk:Other/Oracle 12/Ordinary") shouldBe false
  }

  "Seeder.runId" should "tell apart two runs that start in the same second" in {
    val second = Instant.ofEpochSecond(1_700_000_000L)
    val first = Seeder.runId(second, Random(1))
    val other = Seeder.runId(second, Random(2))
    first should not be other
    first should fullyMatch regex "1700000000-[a-z0-9]{4}"
    // Neither run's prefix names the other's titles, in any form the seeding writes.
    Seeder.namesRun(s"Oracle $first/", s"Oracle $other/Ordinary") shouldBe false
    Seeder.namesRun(s"Oracle $first/", s"File:Oracle $other-Two versions.png") shouldBe false
    Seeder.namesRun(s"Oracle $first/", s"File:Oracle $first-Two versions.png") shouldBe true
  }
