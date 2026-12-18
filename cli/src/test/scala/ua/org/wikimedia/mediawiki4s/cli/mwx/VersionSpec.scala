package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class VersionSpec extends AnyFlatSpec with Matchers:

  "Version.line" should "name the version, or say it is unknown" in {
    Version.line(Some("0.1.0")) shouldBe "mwx 0.1.0"
    Version.line(None) shouldBe "mwx (version unknown)"
  }

  "Version.current" should "be unknown when the tool runs from classes" in {
    Version.current shouldBe None
  }
