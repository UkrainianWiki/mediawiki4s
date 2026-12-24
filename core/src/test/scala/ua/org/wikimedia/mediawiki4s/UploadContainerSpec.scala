package ua.org.wikimedia.mediawiki4s

import ua.org.wikimedia.mediawiki4s.title.FileName
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.ContainerWiki.{name, randomPng, sha1}
import ua.org.wikimedia.mediawiki4s.model.{UploadResult, UploadWarning}
import ua.org.wikimedia.mediawiki4s.modules.UploadOptions

/** `wiki.pages.upload` against the disposable wiki, with PNG files generated in memory and file
  * names no earlier run has used.
  */
class UploadContainerSpec extends AnyFlatSpec with Matchers:

  private def warnings(result: UploadResult): List[UploadWarning] = result match
    case UploadResult.Warnings(ws, _) => ws
    case other                        => fail(s"not warnings: $other")

  "upload" should "publish a small file" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val png = randomPng()
    wiki.pages.upload(name(), png, "text", "comment") match
      case UploadResult.Uploaded(_, url, _, sha, _) =>
        sha shouldBe Some(sha1(png))
        url shouldBe defined
      case other => fail(s"not uploaded: $other")
  }

  it should "report an existing name and a duplicate as warnings" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val png = randomPng()
    val n1 = name()
    wiki.pages.upload(n1, png, "text", "comment") shouldBe a[UploadResult.Uploaded]
    warnings(wiki.pages.upload(n1, randomPng(), "text", "comment")) should contain(
      UploadWarning.Exists(FileName(n1))
    )
    val duplicates = warnings(wiki.pages.upload(name(), png, "text", "comment")).collect {
      case UploadWarning.Duplicate(names) => names
    }
    duplicates.flatten should contain(FileName(n1))
  }

  it should "replace a file when warnings are ignored" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val n = name()
    wiki.pages.upload(n, randomPng(), "text", "comment") shouldBe a[UploadResult.Uploaded]
    val other = randomPng()
    wiki.pages.upload(n, other, "text", "comment", UploadOptions(ignoreWarnings = true)) match
      case UploadResult.Uploaded(_, _, _, sha, _) => sha shouldBe Some(sha1(other))
      case result                                 => fail(s"not uploaded: $result")
  }

  it should "upload in chunks through the stash" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val png = randomPng()
    png.length should be > 2 * 4096
    wiki.pages.upload(name(), png, "text", "comment", UploadOptions(chunkSize = 4096)) match
      case UploadResult.Uploaded(_, _, _, sha, _) => sha shouldBe Some(sha1(png))
      case other                                  => fail(s"not uploaded: $other")
  }

  it should "report an existing name as warnings in a chunked upload" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val n = name()
    val chunked = UploadOptions(chunkSize = 4096)
    wiki.pages.upload(n, randomPng(), "text", "comment", chunked) shouldBe a[UploadResult.Uploaded]
    warnings(wiki.pages.upload(n, randomPng(), "text", "comment", chunked)) should contain(
      UploadWarning.Exists(FileName(n))
    )
  }
