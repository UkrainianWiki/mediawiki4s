package ua.org.wikimedia.mediawiki4s.container

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class HostBashSpec extends AnyFlatSpec with Matchers:

  "HostBash.supports" should "take bash 4.4 and newer, which the container scripts need" in {
    HostBash.supports("4.4") shouldBe true
    HostBash.supports("4.10") shouldBe true
    HostBash.supports("5.0") shouldBe true
    HostBash.supports("5.2") shouldBe true
  }

  it should "refuse an older bash, or a version it cannot read" in {
    HostBash.supports("3.2") shouldBe false
    HostBash.supports("4.3") shouldBe false
    HostBash.supports("") shouldBe false
    HostBash.supports("x.y") shouldBe false
  }

  "HostBash.version" should "read the host's bash as {major}.{minor}" in {
    HostBash.version.foreach(_ should fullyMatch regex "[0-9]+\\.[0-9]+")
  }
