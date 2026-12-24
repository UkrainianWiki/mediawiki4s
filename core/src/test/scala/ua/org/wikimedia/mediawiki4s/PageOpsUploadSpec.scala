package ua.org.wikimedia.mediawiki4s

import ua.org.wikimedia.mediawiki4s.title.{File, FileName, PageTitle}
import java.io.IOException

import scala.collection.mutable.ListBuffer
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.SttpClientException
import ua.org.wikimedia.mediawiki4s.EditTesting.{
  exhausted,
  isRestartError,
  loggedOutDuringToken,
  lost,
  read,
  refused,
  refusedLogin,
  saved,
  write
}
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.model.{UploadResult, UploadWarning}
import ua.org.wikimedia.mediawiki4s.model.UploadWarning.*
import ua.org.wikimedia.mediawiki4s.modules.UploadOptions
import ua.org.wikimedia.mediawiki4s.testkit.*

/** `wiki.pages.upload` on a logged-in scripted wiki: a direct upload, a chunked one through the
  * stash, warnings as values, and what is never sent twice. Every case scripts the exact parameters
  * of each request, counts the uploads sent and ends with `assertExhausted()`.
  */
class PageOpsUploadSpec extends AnyFlatSpec with Matchers:

  private def bytes(n: Int): Array[Byte] = Array.tabulate[Byte](n)(_.toByte)
  private val small = UploadOptions(chunkSize = 1024)
  private val csrf = TestSession.csrf()

  private def up(pairs: (String, String)*)(reply: Reply): Step =
    Step.write((("action" -> "upload") +: ("filename" -> "Example.png") +: pairs)*)(reply)

  private def cont(offset: Long): Reply =
    Reply.json(s"""{"upload":{"result":"Continue","offset":$offset,"filekey":"k1"}}""")

  private val stashed = Reply.json("""{"upload":{"result":"Success","filekey":"k1"}}""")

  private def chunkStep(offset: Long, pairs: (String, String)*)(reply: Reply): Step =
    up((Seq("stash" -> "", "filesize" -> "2500", "offset" -> offset.toString) ++ pairs)*)(reply)

  private val success = Reply.fixture("/upload", "success")
  private val warning = Reply.fixture("/upload", "warning")
  private val badtoken = Reply.fixture("/errors", "badtoken")

  /** The csrf token fetched after a `badtoken`. */
  private val fresh = "csrf-2+\\"

  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"upload"}]}""")

  private val six: List[UploadWarning] = List(
    Exists(FileName("Example.png")),
    Duplicate(List(FileName("Other.png"), FileName("Third.png"))),
    WasDeleted(FileName("Example.png")),
    BadFilename(FileName("Example_file.png")),
    NoChange,
    Other("large-file", "[100,200]")
  )

  /** The four requests of a 2500-byte upload in chunks of 1024, each with `extra`. */
  private def chunked(extra: (String, String)*): Seq[Step] = Seq(
    chunkStep(0, extra*)(cont(1024)),
    chunkStep(1024, (("filekey" -> "k1") +: extra)*)(cont(2048)),
    chunkStep(2048, (("filekey" -> "k1") +: extra)*)(stashed),
    up((Seq("filekey" -> "k1", "comment" -> "c", "text" -> "t") ++ extra)*)(success)
  )

  private def uploads(fx: LoggedIn): Vector[SentRequest] =
    fx.sent.filter(_.params.get("action").contains("upload"))

  "upload" should "send a small file as one multipart request with the type of its extension" in {
    val fx = TestSession.loggedIn(csrf, up("comment" -> "c", "text" -> "t")(success))
    exhausted(fx)(fx.wiki.pages.upload(FileName("Example.png"), bytes(600), "t", "c")) shouldBe
      a[UploadResult.Uploaded]
    uploads(fx).head.files shouldBe Vector(SentFile("file", "Example.png", "image/png", 600))
    uploads(fx).head.method shouldBe "POST"
  }

  it should "send a file given by its title as its name" in {
    val fx = TestSession.loggedIn(csrf, up("comment" -> "c")(success))
    exhausted(fx)(fx.wiki.pages.upload(File("Example.png"), bytes(600), "", "c")) shouldBe
      a[UploadResult.Uploaded]
    uploads(fx).head.params.get("filename") shouldBe Some("Example.png")
  }

  it should "omit an empty text and take the caller's content type" in {
    val fx = TestSession.loggedIn(csrf, up("comment" -> "c")(success))
    val options = UploadOptions(contentType = Some("image/x-example"))
    exhausted(fx)(fx.wiki.pages.upload(FileName("Example.png"), bytes(600), "", "c", options))
    uploads(fx).head.files.map(_.contentType) shouldBe Vector("image/x-example")
  }

  it should "return warnings as a value and not ignore them" in {
    val fx = TestSession.loggedIn(csrf, up("comment" -> "c")(warning))
    exhausted(fx)(fx.wiki.pages.upload(FileName("Example.png"), bytes(600), "", "c")) shouldBe
      UploadResult.Warnings(six, Some("1example.abc.42.png"))
    uploads(fx) should have size 1
  }

  it should "send ignorewarnings only when asked" in {
    val fx = TestSession.loggedIn(csrf, up("comment" -> "c", "ignorewarnings" -> "")(success))
    val options = UploadOptions(ignoreWarnings = true)
    exhausted(fx)(
      fx.wiki.pages.upload(FileName("Example.png"), bytes(600), "", "c", options)
    ) shouldBe
      a[UploadResult.Uploaded]
  }

  it should "send a file of exactly the chunk size in one request" in {
    val fx = TestSession.loggedIn(csrf, up("comment" -> "c")(success))
    exhausted(fx)(fx.wiki.pages.upload(FileName("Example.png"), bytes(1024), "", "c", small))
    uploads(fx).map(_.files.map(_.size)) shouldBe Vector(Vector(1024))
  }

  it should "send a file of one byte less than the chunk size in one request" in {
    val fx = TestSession.loggedIn(csrf, up("comment" -> "c")(success))
    exhausted(fx)(fx.wiki.pages.upload(FileName("Example.png"), bytes(1023), "", "c", small))
    uploads(fx).map(_.files.map(_.size)) shouldBe Vector(Vector(1023))
  }

  it should "send a file of one byte more than the chunk size in two chunks" in {
    val fx = TestSession.loggedIn(
      csrf,
      up("stash" -> "", "filesize" -> "1025", "offset" -> "0")(cont(1024)),
      up("stash" -> "", "filesize" -> "1025", "offset" -> "1024", "filekey" -> "k1")(stashed),
      up("filekey" -> "k1", "comment" -> "c")(success)
    )
    exhausted(fx)(
      fx.wiki.pages.upload(FileName("Example.png"), bytes(1025), "", "c", small)
    ) shouldBe
      a[UploadResult.Uploaded]
    uploads(fx).map(_.files.map(_.size)) shouldBe Vector(Vector(1024), Vector(1), Vector())
  }

  it should "chunk above 1,048,576 bytes by default, in chunks of 1,048,576 bytes" in {
    val total = 1048577
    val fx = TestSession.loggedIn(
      csrf,
      up("comment" -> "c")(success),
      up("stash" -> "", "filesize" -> total.toString, "offset" -> "0")(cont(1048576)),
      up("stash" -> "", "filesize" -> total.toString, "offset" -> "1048576", "filekey" -> "k1")(
        stashed
      ),
      up("filekey" -> "k1", "comment" -> "c")(success)
    )
    exhausted(fx) {
      fx.wiki.pages.upload(FileName("Example.png"), bytes(1048576), "", "c")
      fx.wiki.pages.upload(FileName("Example.png"), bytes(total), "", "c")
    }
    uploads(fx).map(_.files.map(f => (f.name, f.size))) shouldBe Vector(
      Vector(("file", 1048576)),
      Vector(("chunk", 1048576)),
      Vector(("chunk", 1)),
      Vector()
    )
  }

  it should "send an empty file as one request and surface the wiki's refusal" in {
    val fx = TestSession.loggedIn(csrf, up("comment" -> "c")(err("empty-file")))
    val e = exhausted(fx) {
      the[ApiError] thrownBy fx.wiki.pages.upload(
        FileName("Example.png"),
        Array.emptyByteArray,
        "",
        "c"
      )
    }
    e.code shouldBe "empty-file"
    uploads(fx).map(_.files.map(_.size)) shouldBe Vector(Vector(0))
  }

  it should "upload a larger file in chunks through the stash and then publish it" in {
    val fx = TestSession.loggedIn((csrf +: chunked())*)
    exhausted(fx)(
      fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "t", "c", small)
    ) shouldBe
      a[UploadResult.Uploaded]
    uploads(fx).map(_.files.map(f => (f.name, f.contentType, f.size))) shouldBe Vector(
      Vector(("chunk", "application/octet-stream", 1024)),
      Vector(("chunk", "application/octet-stream", 1024)),
      Vector(("chunk", "application/octet-stream", 452)),
      Vector()
    )
  }

  it should "count as one write for pacing" in {
    val fx =
      TestSession.loggedIn((Seq(read(10, "old"), csrf, write(10, "new")(saved)) ++ chunked())*)
    exhausted(fx) {
      fx.wiki.pages.save(PageTitle("Sandbox"), "new", "s")
      fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "t", "c", small)
    }
    fx.time.slept shouldBe Vector(10.seconds)
  }

  it should "upload in chunks on Future too, and fail the Future, not the call, on a bad offset" in {
    given ExecutionContext = ExecutionContext.global
    val backend =
      ScriptedBackend.future(((csrf +: chunked()) :+ chunkStep(0)(cont(0))).map(_.anonymous)*)
    val config = TestWiki.config.copy(anonymousWrites = true)
    val wiki = Wiki(config, backend)(using VirtualTime[Future])
    Await.result(
      wiki.pages.upload(FileName("Example.png"), bytes(2500), "t", "c", small),
      10.seconds
    ) shouldBe
      a[UploadResult.Uploaded]
    val failed = wiki.pages.upload(FileName("Example.png"), bytes(2500), "", "c", small)
    Await.ready(failed, 10.seconds).value.flatMap(_.failed.toOption) should matchPattern {
      case Some(_: DecodeError) =>
    }
    backend.sent.count(_.params.get("action").contains("upload")) shouldBe 5
    backend.assertExhausted()
  }

  it should "stop at a chunk whose repair's re-login is refused, passing LoginFailed through unchanged" in {
    val fx = TestSession.loggedIn(
      (Seq(csrf, chunkStep(0)(cont(1024)), chunkStep(1024, "filekey" -> "k1")(lost)) ++
        refusedLogin)*
    )
    exhausted(fx) {
      intercept[LoginFailed](
        fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "", "c", small)
      )
    } shouldBe refused
    uploads(fx) should have size 2
    fx.sent should have size 5
  }

  it should "stop at the first chunk when the session changes while it is prepared, passing the restart error through unchanged" in {
    val (wiki, backend) = loggedOutDuringToken(csrf)
    val failure = intercept[RetriesExhausted](
      wiki.pages.upload(FileName("Example.png"), bytes(2500), "", "c", small)
    )
    isRestartError(failure) shouldBe true
    backend.sent.count(_.params.get("action").contains("upload")) shouldBe 0
    backend.sent should have size 2
    backend.assertExhausted()
  }

  it should "return the warnings of the first chunk, offer no file key and stop" in {
    val fx = TestSession.loggedIn(csrf, chunkStep(0)(warning))
    exhausted(fx)(
      fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "", "c", small)
    ) shouldBe
      UploadResult.Warnings(six, None)
    uploads(fx) should have size 1
  }

  it should "return the warnings of a later chunk, offer no file key and stop" in {
    val fx = TestSession.loggedIn(
      csrf,
      chunkStep(0)(cont(1024)),
      chunkStep(1024, "filekey" -> "k1")(warning)
    )
    exhausted(fx)(
      fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "", "c", small)
    ) shouldBe
      UploadResult.Warnings(six, None)
    uploads(fx) should have size 2
  }

  it should "send ignorewarnings with every chunk and with the publication when asked" in {
    val fx = TestSession.loggedIn((csrf +: chunked("ignorewarnings" -> ""))*)
    val options = UploadOptions(ignoreWarnings = true, chunkSize = 1024)
    exhausted(fx)(
      fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "t", "c", options)
    ) shouldBe
      a[UploadResult.Uploaded]
  }

  it should "fail with DecodeError when the wiki's offset does not advance" in {
    val fx = TestSession.loggedIn(csrf, chunkStep(0)(cont(0)))
    exhausted(fx) {
      a[DecodeError] should be thrownBy
        fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "", "c", small)
    }
    uploads(fx) should have size 1
  }

  it should "fail with DecodeError when the wiki's offset is not the end of the chunk just sent" in {
    val fx = TestSession.loggedIn(csrf, chunkStep(0)(cont(2048)))
    exhausted(fx) {
      a[DecodeError] should be thrownBy
        fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "", "c", small)
    }
    uploads(fx) should have size 1
  }

  it should "not publish a stash the wiki reports complete before the last chunk" in {
    val fx = TestSession.loggedIn(
      csrf,
      chunkStep(0)(cont(1024)),
      chunkStep(1024, "filekey" -> "k1")(stashed)
    )
    exhausted(fx) {
      a[DecodeError] should be thrownBy
        fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "", "c", small)
    }
    uploads(fx) should have size 2
  }

  it should "fail with DecodeError when the wiki asks for more after the last chunk" in {
    val fx = TestSession.loggedIn(
      csrf,
      chunkStep(0)(cont(1024)),
      chunkStep(1024, "filekey" -> "k1")(cont(2048)),
      chunkStep(2048, "filekey" -> "k1")(cont(2500))
    )
    exhausted(fx) {
      a[DecodeError] should be thrownBy
        fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "", "c", small)
    }
    uploads(fx) should have size 3
  }

  it should "not send a chunk again when its response is lost" in {
    val fx = TestSession.loggedIn(
      csrf,
      chunkStep(0)(cont(1024)),
      chunkStep(1024, "filekey" -> "k1")(Reply.fail(new IOException("read timed out")))
    )
    exhausted(fx) {
      an[SttpClientException] should be thrownBy
        fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "", "c", small)
    }
    uploads(fx) should have size 2
  }

  it should "not send a chunk again when the wiki answers it with a server error" in {
    val fx = TestSession.loggedIn(csrf, chunkStep(0)(Reply.status(503, "unavailable")))
    exhausted(fx) {
      an[HttpError] should be thrownBy
        fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "", "c", small)
    }
    uploads(fx) should have size 1
  }

  it should "not send the publication again when its response is lost" in {
    val steps = chunked().dropRight(1) :+
      up("filekey" -> "k1", "comment" -> "c", "text" -> "t")(
        Reply.fail(new IOException("read timed out"))
      )
    val fx = TestSession.loggedIn((csrf +: steps)*)
    exhausted(fx) {
      an[SttpClientException] should be thrownBy
        fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "t", "c", small)
    }
    uploads(fx) should have size 4
  }

  it should "fail with the wiki's error and send nothing more when a later chunk is refused" in {
    val fx = TestSession.loggedIn(
      csrf,
      chunkStep(0)(cont(1024)),
      chunkStep(1024, "filekey" -> "k1")(err("stashwrongowner"))
    )
    val e = exhausted(fx) {
      the[ApiError] thrownBy fx.wiki.pages.upload(
        FileName("Example.png"),
        bytes(2500),
        "",
        "c",
        small
      )
    }
    e.code shouldBe "stashwrongowner"
    uploads(fx) should have size 2
  }

  it should "send a chunk refused with badtoken once more with a fresh token and go on" in {
    val withFresh = "token" -> fresh
    val fx = TestSession.loggedIn(
      csrf,
      chunkStep(0)(cont(1024)),
      chunkStep(1024, "filekey" -> "k1")(badtoken),
      TestSession.csrf(fresh),
      chunkStep(1024, "filekey" -> "k1", withFresh)(cont(2048)),
      chunkStep(2048, "filekey" -> "k1", withFresh)(stashed),
      up("filekey" -> "k1", "comment" -> "c", "text" -> "t", withFresh)(success)
    )
    exhausted(fx)(
      fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "t", "c", small)
    ) shouldBe
      a[UploadResult.Uploaded]
    uploads(fx).map(r => (r.params.get("offset"), r.files.map(f => (f.name, f.size)))) shouldBe
      Vector(
        (Some("0"), Vector(("chunk", 1024))),
        (Some("1024"), Vector(("chunk", 1024))),
        (Some("1024"), Vector(("chunk", 1024))),
        (Some("2048"), Vector(("chunk", 452))),
        (None, Vector())
      )
    fx.sent should have size 7
  }

  it should "send a publication refused with badtoken once more with a fresh token" in {
    val fx = TestSession.loggedIn(
      (csrf +: chunked().dropRight(1)) ++ Seq(
        up("filekey" -> "k1", "comment" -> "c", "text" -> "t")(badtoken),
        TestSession.csrf(fresh),
        up("filekey" -> "k1", "comment" -> "c", "text" -> "t", "token" -> fresh)(success)
      )*
    )
    exhausted(fx)(
      fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "t", "c", small)
    ) shouldBe
      a[UploadResult.Uploaded]
    uploads(fx).map(_.files.size) shouldBe Vector(1, 1, 1, 0, 0)
    fx.sent should have size 7
  }

  "a dry-run upload" should "send nothing and return the would-be first request" in {
    val seen = ListBuffer.empty[ApiRequest]
    val fx = TestSession.loggedIn(TestWiki.config.copy(dryRun = true, onDryRun = seen += _))()
    def request(result: UploadResult): ApiRequest = result match
      case UploadResult.DryRun(r) => r
      case other                  => fail(s"not a dry run: $other")
    val direct =
      request(exhausted(fx)(fx.wiki.pages.upload(FileName("Example.png"), bytes(600), "", "c")))
    direct.files.map(f => (f.name, f.bytes.length)) shouldBe Vector(("file", 600))
    val first = request(
      exhausted(fx)(fx.wiki.pages.upload(FileName("Example.png"), bytes(2500), "", "c", small))
    )
    first.files.map(f => (f.name, f.bytes.length)) shouldBe Vector(("chunk", 1024))
    first.params.toMap.get("offset") shouldBe Some(ParamValue.Single("0"))
    fx.sent shouldBe empty
    seen.toList shouldBe List(direct, first)
  }
