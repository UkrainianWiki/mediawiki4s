package ua.org.wikimedia.mediawiki4s.testkit

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class FixturesSpec extends AnyFlatSpec with Matchers:

  "Fixtures.load" should "read a fixture with or without a leading slash" in {
    Fixtures.load("/categorymembers", "page1") shouldBe Fixtures.load("categorymembers", "page1")
    Fixtures.load("categorymembers", "page1") should startWith("{")
  }

  it should "refuse a missing fixture as a failed requirement naming its path" in {
    val missing = the[IllegalArgumentException] thrownBy Fixtures.load("categorymembers", "none")
    missing.getMessage shouldBe "requirement failed: Fixture not found: categorymembers/none.json"
  }
