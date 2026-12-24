package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.title.FileName
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.{UploadResult, UploadWarning}
import ua.org.wikimedia.mediawiki4s.model.UploadWarning.*
import ua.org.wikimedia.mediawiki4s.testkit.{Fixtures, ScriptedBackend, TestWiki}

class UploadSpec extends AnyFlatSpec with Matchers:

  private val p = UploadParams().filename(FileName("Example.png"))
  private val bytes = Array.tabulate[Byte](600)(_.toByte)

  private def response(body: String) = ApiResponse(ujson.read(body), Nil, None, false)
  private def fixture(name: String) = response(Fixtures.load("upload", name))

  private val six: List[UploadWarning] = List(
    Exists(FileName("Example.png")),
    Duplicate(List(FileName("Other.png"), FileName("Third.png"))),
    WasDeleted(FileName("Example.png")),
    BadFilename(FileName("Example_file.png")),
    NoChange,
    Other("large-file", "[100,200]")
  )

  "contentType" should "come from the extension, whatever its case, and fall back to octet-stream" in {
    Seq("Example.png", "photo.JPG", "a.b.svg", "scan.djvu", "clip.webm")
      .map(Upload.contentType) shouldBe
      Seq("image/png", "image/jpeg", "image/svg+xml", "image/vnd.djvu", "video/webm")
    Seq("README", "data.bin").map(Upload.contentType) shouldBe
      Seq("application/octet-stream", "application/octet-stream")
  }

  "UploadParams" should "yield wire names in call order" in {
    UploadParams()
      .filename(FileName("Example.png"))
      .comment("c")
      .text("t")
      .tags("a")
      .ignorewarnings()
      .filekey("k")
      .stash()
      .filesize(2500)
      .offset(1024)
      .toParams shouldBe Vector(
      "filename" -> Single("Example.png"),
      "comment" -> Single("c"),
      "text" -> Single("t"),
      "tags" -> Multi(Seq("a")),
      "ignorewarnings" -> Flag,
      "filekey" -> Single("k"),
      "stash" -> Flag,
      "filesize" -> Single("2500"),
      "offset" -> Single("1024")
    )
  }

  it should "replace a parameter in place and remove a flag that is turned off" in {
    UploadParams()
      .filename(FileName("Example.png"))
      .ignorewarnings()
      .offset(0)
      .stash()
      .offset(1024)
      .ignorewarnings(false)
      .stash(false)
      .toParams shouldBe Vector("filename" -> Single("Example.png"), "offset" -> Single("1024"))
  }

  "Upload" should "build three kinds of request, all posted writes with a csrf token" in {
    val file = Upload.file(p, bytes, "image/png").request
    val chunk = Upload.chunk(p, bytes).request
    val publish = Upload.publish(p).request
    file.files.map(f => (f.name, f.fileName, f.contentType)) shouldBe
      Vector(("file", "Example.png", "image/png"))
    chunk.files.map(f => (f.name, f.fileName, f.contentType)) shouldBe
      Vector(("chunk", "Example.png", "application/octet-stream"))
    publish.files shouldBe empty
    Seq(file, chunk, publish).map(r => (r.action, r.post, r.write, r.token)) shouldBe
      Seq.fill(3)(("upload", true, true, Some("csrf")))
  }

  /** The message of the `IllegalArgumentException` that `call` fails with inside `F`, and that
    * nothing was sent.
    */
  private def refusal[R](call: ApiCall[R]): String =
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config.copy(anonymousWrites = true), backend)
    val message = (the[IllegalArgumentException] thrownBy wiki.call(call)).getMessage
    backend.sent shouldBe empty
    backend.assertExhausted()
    message

  it should "refuse params that carry a file part of their own, in all three forms" in {
    val withFile = p.file("Other.png", "image/png", bytes)
    val withChunk = p.chunk("Other.png", "image/png", bytes)
    val both = withFile.chunk("Other.png", "image/png", bytes)
    val expected = "file is set: Upload sends the file part itself; build the params without " +
      "file(...) and chunk(...)"
    refusal(Upload.file(withFile, bytes, "image/gif")) shouldBe expected
    refusal(Upload.chunk(withFile, bytes)) shouldBe expected
    refusal(Upload.publish(withFile)) shouldBe expected
    refusal(Upload.publish(withChunk)) should startWith("chunk is set: ")
    refusal(Upload.file(both, bytes, "image/gif")) should
      startWith("file and chunk are set: ")
  }

  it should "refuse async and checkstatus, whose queued answer it cannot read" in {
    refusal(Upload.publish(p.filekey("k").async())) shouldBe
      "async is set: Upload cannot read a queued upload's answer, so the outcome would be " +
      "unknown; upload without async"
    refusal(Upload.file(p.checkstatus(), bytes, "image/png")) should
      startWith("checkstatus is set: ")
    refusal(Upload.chunk(p.async(), bytes)) should startWith("async is set: ")
    Upload
      .publish(p.async().async(false))
      .request
      .params
      .map((name, _) => name) should not contain "async"
  }

  it should "refuse a file or a chunk without a filename" in {
    val unnamed = UploadParams().comment("c")
    refusal(Upload.file(unnamed, bytes, "image/png")) shouldBe
      "filename is not set: the file part is named after it; set UploadParams().filename(...)"
    refusal(Upload.chunk(unnamed.stash(), bytes)) should startWith("filename is not set: ")
  }

  it should "refuse a publication without a filename, which the wiki refuses too" in {
    refusal(Upload.publish(UploadParams().filekey("k"))) shouldBe
      "filename is not set: the wiki refuses an upload without one; set " +
      "UploadParams().filename(...)"
  }

  /** What a stash-only upload (`stash`) answers: the file key, no file name. */
  private val stashOnly =
    response("""{"upload":{"result":"Success","filekey":"abc123.png","sessionkey":"abc123.png"}}""")

  it should "not read a stash-only answer as an uploaded file" in {
    val thrown = the[DecodeError] thrownBy
      Upload.file(p.stash(), bytes, "image/png").decode(stashOnly)
    thrown.getMessage should include("filename")
    the[DecodeError] thrownBy Upload.publish(p.filekey("k").stash()).decode(stashOnly)
  }

  it should "refuse stash in a whole file and a publication, whose stash-only answer it cannot read" in {
    refusal(Upload.file(p.stash(), bytes, "image/png")) shouldBe
      "stash is set: the wiki would only stash the file and answer without its name, so the " +
      "outcome could not be read; upload without stash, or in chunks with wiki.pages.upload"
    refusal(Upload.publish(p.filekey("k").stash())) should startWith("stash is set: ")
    Upload.chunk(p.stash(), bytes).request.params should contain("stash" -> Flag)
    Upload
      .file(p.stash().stash(false), bytes, "image/png")
      .request
      .params
      .map((name, _) => name) should
      not contain "stash"
  }

  it should "show a file part's name and size, never its bytes" in {
    val secret = "not-a-real-secret".getBytes("UTF-8")
    val shown = Upload.file(p, secret, "text/plain").request.toString
    shown should include("FilePart(file, Example.png, text/plain, 17 bytes)")
    shown should not include "not-a-real-secret"
  }

  it should "decode success, with the file's addresses" in {
    Upload.file(p, bytes, "image/png").decode(fixture("success")) shouldBe UploadResult.Uploaded(
      FileName("Example.png"),
      Some("https://example.org/images/a/a9/Example.png"),
      Some("https://example.org/wiki/File:Example.png"),
      Some("0000000000000000000000000000000000000001"),
      Nil
    )
  }

  it should "decode success without imageinfo, and the warnings that were ignored" in {
    val body =
      """{"upload":{"result":"Success","filename":"Example.png","warnings":{"exists":"Example.png"}}}"""
    Upload.publish(p).decode(response(body)) shouldBe
      UploadResult.Uploaded(
        FileName("Example.png"),
        None,
        None,
        None,
        List(Exists(FileName("Example.png")))
      )
  }

  it should "decode warnings as values, in order, keeping the file key" in {
    Upload.file(p, bytes, "image/png").decode(fixture("warning")) shouldBe
      UploadResult.Warnings(six, Some("1example.abc.42.png"))
  }

  it should "read a listed warning of another shape as Other" in {
    val body =
      """{"upload":{"result":"Warning","warnings":{"exists":7,"duplicate":["A.png",3],"badfilename":null}}}"""
    Upload.publish(p).decode(response(body)) shouldBe UploadResult.Warnings(
      List(Other("exists", "7"), Other("duplicate", "[\"A.png\",3]"), Other("badfilename", "null")),
      None
    )
  }

  it should "decode the three chunk answers and drop the file key of a chunk warning" in {
    val chunk = Upload.chunk(p, bytes)
    chunk.decode(
      response("""{"upload":{"result":"Continue","offset":1024,"filekey":"1chunk.abc.42.png"}}""")
    ) shouldBe Upload.ChunkResult.Continue(1024, "1chunk.abc.42.png")
    chunk.decode(
      response("""{"upload":{"result":"Success","filekey":"1chunk.abc.42.png"}}""")
    ) shouldBe Upload.ChunkResult.Stashed("1chunk.abc.42.png")
    chunk.decode(fixture("warning")) shouldBe Upload.ChunkResult.Warnings(six)
  }

  it should "fail with DecodeError on an unknown result" in {
    val poll = response("""{"upload":{"result":"Poll","stage":"queued"}}""")
    a[DecodeError] should be thrownBy Upload.file(p, bytes, "image/png").decode(poll)
    a[DecodeError] should be thrownBy Upload.publish(p).decode(poll)
    a[DecodeError] should be thrownBy Upload.chunk(p, bytes).decode(poll)
  }

  it should "decode the dry-run marker as DryRun, never as an answer" in {
    val call = Upload.file(p, bytes, "image/png")
    val marker = Pipeline.dryRunResponse(call.request)
    call.decode(marker) shouldBe UploadResult.DryRun(call.request)
    val chunk = Upload.chunk(p, bytes)
    chunk.decode(Pipeline.dryRunResponse(chunk.request)) shouldBe
      Upload.ChunkResult.DryRun(chunk.request)
  }

  "UploadOptions" should "reject a chunk size below 1024" in {
    an[IllegalArgumentException] should be thrownBy UploadOptions(chunkSize = 1023)
    UploadOptions().chunkSize shouldBe 1048576
    UploadOptions(chunkSize = 1024).chunkSize shouldBe 1024
  }
