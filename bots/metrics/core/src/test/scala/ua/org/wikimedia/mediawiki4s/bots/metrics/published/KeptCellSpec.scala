package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The key of a name, held against the table that the page's `publishedName.test.ts` reads too. */
class KeptCellSpec extends AnyFlatSpec with Matchers:

  private val Cases = Path.of("bots/metrics/web/src/state/publishedName.cases.json")

  "The key of a name" should "be what the page takes it for" in {
    val cases = ujson.read(Files.readString(Cases, UTF_8)).arr
    cases should not be empty
    for one <- cases do KeptCell.key(one("name").str) shouldBe one("key").str
  }
