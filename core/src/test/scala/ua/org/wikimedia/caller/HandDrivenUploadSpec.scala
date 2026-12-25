package ua.org.wikimedia.caller

import ua.org.wikimedia.mediawiki4s.title.FileName
import scala.annotation.tailrec
import scala.concurrent.duration.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.model.UploadResult
import ua.org.wikimedia.mediawiki4s.modules.{Upload, UploadParams}
import ua.org.wikimedia.mediawiki4s.testkit.*

/** A caller of the library drives a chunked upload by hand with the public `Upload.chunk` and
  * `Upload.publish` through `wiki.call`. This spec's package is outside `mediawiki4s`, so it sees
  * only what a user of the library sees: it compiles only while `Upload.chunk` is public.
  */
class HandDrivenUploadSpec extends AnyFlatSpec with Matchers:

  private def up(pairs: (String, String)*)(reply: Reply): Step =
    Step.write((("action" -> "upload") +: ("filename" -> "Example.png") +: pairs)*)(reply)

  private def chunkStep(offset: Int, pairs: (String, String)*)(reply: Reply): Step =
    up((Seq("stash" -> "", "filesize" -> "2500", "offset" -> offset.toString) ++ pairs)*)(reply)

  private def cont(offset: Int) =
    Reply.json(s"""{"upload":{"result":"Continue","offset":$offset,"filekey":"k1"}}""")

  "Upload.chunk" should "let a caller send a file in chunks at the offsets the wiki returns, each a paced write, and publish the stash" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      chunkStep(0)(cont(1024)),
      chunkStep(1024, "filekey" -> "k1")(cont(2048)),
      chunkStep(2048, "filekey" -> "k1")(
        Reply.json("""{"upload":{"result":"Success","filekey":"k1"}}""")
      ),
      up("filekey" -> "k1", "comment" -> "c")(Reply.fixture("/upload", "success"))
    )
    val bytes = Array.fill[Byte](2500)(1)
    val stashing =
      UploadParams().filename(FileName("Example.png")).stash().filesize(bytes.length.toLong)

    @tailrec def send(offset: Int, key: Option[String]): String =
      val params = key.fold(stashing.offset(offset.toLong))(stashing.offset(offset.toLong).filekey)
      val slice = bytes.slice(offset, math.min(offset + 1024, bytes.length))
      fx.wiki.call(Upload.chunk(params, slice)) match
        case Upload.ChunkResult.Continue(next, nextKey) => send(next.toInt, Some(nextKey))
        case Upload.ChunkResult.Stashed(stashKey)       => stashKey
        case other                                      => fail(s"not a chunk answer: $other")

    val key = send(0, None)
    val publish = UploadParams().filename(FileName("Example.png")).comment("c").filekey(key)
    fx.wiki.call(Upload.publish(publish)) shouldBe a[UploadResult.Uploaded]
    // Through `wiki.call` every chunk is a paced write: one interval after the one before.
    fx.time.slept shouldBe Vector.fill(3)(10.seconds)
    fx.sent.flatMap(_.files.map(f => (f.name, f.size))) shouldBe
      Vector(("chunk", 1024), ("chunk", 1024), ("chunk", 452))
    fx.backend.assertExhausted()
  }
