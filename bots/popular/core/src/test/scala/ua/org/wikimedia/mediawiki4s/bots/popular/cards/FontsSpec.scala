package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.HexFormat

import scala.collection.mutable.ArrayBuffer

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.UriContext
import sttp.model.Uri

class FontsSpec extends AnyFlatSpec with Matchers:

  private val bytes = "font bytes".getBytes
  private val face = Face("Example Sans", Weight.Bold)
  private val uri = uri"https://example.org/fonts/ExampleSans-Bold.ttf"

  private final class Counting extends Fetch:
    val asked = ArrayBuffer.empty[Uri]
    def bytes(uri: Uri): Array[Byte] =
      asked += uri
      FontsSpec.this.bytes

  private def sha256(data: Array[Byte]) =
    HexFormat.of.formatHex(MessageDigest.getInstance("SHA-256").digest(data))

  "load" should "fetch a font once and keep it" in {
    val folder = Files.createTempDirectory("fonts")
    val fetch = Counting()
    val pinned = Vector(Fonts.Pinned(face, uri, sha256(bytes)))
    Fonts.load(folder, fetch, pinned)(face).toVector shouldBe bytes.toVector
    Fonts.load(folder, fetch, pinned)(face).toVector shouldBe bytes.toVector
    fetch.asked shouldBe Seq(uri)
    Files.exists(folder.resolve("ExampleSans-Bold.ttf")) shouldBe true
  }

  it should "refuse a font that does not match its checksum and keep nothing" in {
    val folder = Files.createTempDirectory("fonts")
    val error = intercept[IOException](
      Fonts.load(folder, Counting(), Vector(Fonts.Pinned(face, uri, "0" * 64)))
    )
    Cards.describe(error) should include("ExampleSans-Bold.ttf")
    Files.list(folder).count shouldBe 0
  }

  it should "name the font it cannot fetch" in {
    val folder = Files.createTempDirectory("fonts")
    val refusing: Fetch = (_: Uri) => throw IOException("refused")
    val error = intercept[Exception](
      Fonts.load(folder, refusing, Vector(Fonts.Pinned(face, uri, "0" * 64)))
    )
    Cards.describe(error) should include("ExampleSans-Bold.ttf")
  }

  it should "fetch again a kept file that no longer matches" in {
    val folder = Files.createTempDirectory("fonts")
    Files.write(folder.resolve("ExampleSans-Bold.ttf"), "damaged".getBytes)
    val fetch = Counting()
    Fonts.load(folder, fetch, Vector(Fonts.Pinned(face, uri, sha256(bytes))))
    fetch.asked shouldBe Seq(uri)
  }

  "All" should "pin the six faces of the two looks" in {
    Fonts.All.map(_.face).toSet shouldBe
      Look.All.flatMap(look => Vector(look.regular, look.bold, look.italic)).toSet
    Fonts.All.map(_.sha256).forall(_.matches("[0-9a-f]{64}")) shouldBe true
  }
