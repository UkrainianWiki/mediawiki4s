package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.HexFormat

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class AssetsSpec extends AnyFlatSpec with Matchers:

  private def sha256(bytes: Array[Byte]): String =
    HexFormat.of.formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

  private def notice: String =
    val stream = getClass.getResourceAsStream("assets/NOTICE.md")
    try String(stream.readAllBytes, UTF_8)
    finally stream.close()

  "Assets" should "serve htmx 4.0.2 byte for byte" in {
    sha256(Assets.bytes(Assets.Htmx)) shouldBe
      "fd25ba3fe5e44768756f23862a6daa4f928192199a121e825e882e719bc8aabd"
  }

  it should "serve Codex 2.9.0 byte for byte" in {
    sha256(Assets.bytes(Assets.Codex)) shouldBe
      "e5bef377a6be29d5fc8fb6b61d8e73b3c36c9e47147ab9dc13824a95c76f49ed"
  }

  it should "note each file's version, hash and licence" in {
    val text = notice
    for pinned <- Vector(Assets.Htmx, Assets.Codex) do
      text should include(pinned.file)
      text should include(pinned.version)
      text should include(pinned.sha256)
    text should include("BSD-0-Clause")
    text should include("GPL-2.0-or-later")
  }

  it should "refuse a file whose hash differs, naming it" in {
    val wrong = Assets.Htmx.copy(sha256 = "0" * 64)
    val refused = the[IllegalStateException] thrownBy Assets.bytes(wrong)
    refused.getMessage should include("htmx.min.js")
  }

  it should "refuse a file it does not hold, naming it" in {
    val absent = Assets.Pinned("absent.js", "1", "0" * 64)
    val refused = the[IllegalStateException] thrownBy Assets.bytes(absent)
    refused.getMessage should include("absent.js")
  }

  it should "hold the page's own CSS" in {
    String(Assets.PageCss, UTF_8) should include("max-width")
  }
