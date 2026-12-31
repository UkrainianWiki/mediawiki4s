package ua.org.wikimedia.mediawiki4s

import ua.org.wikimedia.mediawiki4s.title.{FileName, PageRef, PageTitle}
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import scala.util.{Failure, Success}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.EditTesting.*
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, Pipeline, PipelineTesting}
import ua.org.wikimedia.mediawiki4s.api.PipelineTesting.{CountingLimiters, GatedTime, Held}
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.modules.{Edit, EditError, EditParams, UploadOptions}
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

/** When the writes of `wiki.pages` go out: `save` and `edit` wait for the wiki's write slot first,
  * then read the page, then send the write at once in the slot they waited for; each conflict retry
  * of `edit` waits for the slot again. The invariants of pacing hold whichever API writes: two
  * writes are never sent closer than `writeInterval`, a slot that is not used costs later writers
  * nothing beyond the interval of the last real write, and other callers' reads are not held up.
  *
  * The sequential cases run on `Identity` with virtual time and note the instant each request went
  * out; the concurrent ones run on `Future` with held answers, sleeps woken by the spec and the
  * count of callers queued at a limiter, never on timing.
  */
class PageOpsPacingSpec extends AnyFlatSpec with Matchers:

  private val csrf = TestSession.csrf()

  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"main"}]}""")

  private val purge = ApiRequest("purge", write = true)
  private val purgeStep = Step.user("action" -> "purge")(PipelineTesting.ok)

  /** A raw edit of `Sandbox` to `text` with `wiki.call`. */
  private def rawEdit(text: String) = Edit(
    EditParams(PageRef.page(PageTitle("Sandbox"))).text(text)
  )
  private def rawEditStep(text: String)(reply: Reply) =
    Step.write("action" -> "edit", "title" -> "Sandbox", "text" -> text)(reply)

  private val s10 = 10.seconds

  // Sequential cases: the instant each request went out.

  "save" should "wait out the write interval before it reads, and send its write at that instant" in {
    val fx = timedLogin()(
      read(10, "old"),
      csrf,
      write(10, "a")(saved),
      read(11, "a"),
      write(11, "b")(saved)
    )
    fx.exhausted {
      fx.wiki.pages.save(PageTitle("Sandbox"), "a", "s")
      fx.wiki.pages.save(PageTitle("Sandbox"), "b", "s")
    }
    fx.timeline shouldBe Vector(
      "read" -> 0.seconds,
      "token/csrf" -> 0.seconds,
      "edit" -> 0.seconds,
      "read" -> s10,
      "edit" -> s10
    )
    fx.time.slept shouldBe Vector(s10)
  }

  "edit" should "wait for the slot before each read, also before the read of each conflict retry" in {
    val fx = timedLogin()(
      read(10, "old"),
      csrf,
      write(10, "old!")(conflict),
      read(11, "other"),
      write(11, "other!")(conflict),
      read(12, "third"),
      write(12, "third!")(saved)
    )
    fx.exhausted(fx.wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!")) shouldBe a[
      EditResult.Saved
    ]
    fx.timeline shouldBe Vector(
      "read" -> 0.seconds,
      "token/csrf" -> 0.seconds,
      "edit" -> 0.seconds,
      "read" -> s10,
      "edit" -> s10,
      "read" -> 20.seconds,
      "edit" -> 20.seconds
    )
  }

  "writes through every API" should "be spaced by writeInterval, the chunks of an upload aside" in {
    def up(pairs: (String, String)*)(reply: Reply): Step =
      Step.write((("action" -> "upload") +: ("filename" -> "Example.png") +: pairs)*)(reply)
    def chunk(offset: Int, pairs: (String, String)*)(reply: Reply): Step =
      up((Seq("stash" -> "", "filesize" -> "2500", "offset" -> offset.toString) ++ pairs)*)(reply)
    def cont(offset: Int) =
      Reply.json(s"""{"upload":{"result":"Continue","offset":$offset,"filekey":"k1"}}""")
    val fx = timedLogin()(
      read(10, "old"),
      csrf,
      write(10, "a")(saved),
      rawEditStep("b")(saved),
      purgeStep,
      read(11, "b"),
      write(11, "b!")(saved),
      Step.write(
        "action" -> "edit",
        "title" -> "Talk:Sandbox",
        "section" -> "new",
        "sectiontitle" -> "Heading",
        "text" -> "body",
        "summary" -> "s"
      )(saved),
      chunk(0)(cont(1024)),
      chunk(1024, "filekey" -> "k1")(cont(2048)),
      chunk(2048, "filekey" -> "k1")(
        Reply.json("""{"upload":{"result":"Success","filekey":"k1"}}""")
      ),
      up("filekey" -> "k1", "comment" -> "c")(Reply.fixture("/upload", "success")),
      read(12, "c"),
      write(12, "d")(saved)
    )
    fx.exhausted {
      fx.wiki.pages.save(PageTitle("Sandbox"), "a", "s")
      fx.wiki.call(rawEdit("b"))
      fx.wiki.request(purge)
      fx.wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!")
      fx.wiki.pages.addSection(PageTitle("Talk:Sandbox"), "Heading", "body", "s")
      fx.wiki.pages.upload(
        FileName("Example.png"),
        Array.fill[Byte](2500)(1),
        "",
        "c",
        UploadOptions(chunkSize = 1024)
      )
      fx.wiki.pages.save(PageTitle("Sandbox"), "d", "s")
    }
    fx.timeline shouldBe Vector(
      "read" -> 0.seconds,
      "token/csrf" -> 0.seconds,
      "edit" -> 0.seconds,
      "edit" -> s10,
      "purge" -> 20.seconds,
      "read" -> 30.seconds,
      "edit" -> 30.seconds,
      "edit" -> 40.seconds,
      "upload" -> 40.seconds,
      "upload" -> 40.seconds,
      "upload" -> 40.seconds,
      "upload" -> 50.seconds,
      "read" -> 60.seconds,
      "edit" -> 60.seconds
    )
  }

  "the session's repairs inside a save" should "send the write again one interval after the refused one, as a paced write does" in {
    val fresh = "csrf-2+\\"
    def withFresh(step: Step) = step.copy(expected = step.expected + ("token" -> fresh))
    val fx = timedLogin()(
      (Seq(
        read(10, "old"),
        csrf,
        write(10, "a")(saved),
        read(11, "a"),
        write(11, "b")(Reply.fixture("/errors", "badtoken")),
        TestSession.csrf(fresh),
        withFresh(write(11, "b")(saved)),
        read(12, "b"),
        withFresh(write(12, "c")(lost))
      ) ++ TestSession.login() ++ Seq(
        csrf,
        write(12, "c")(saved)
      ))*
    )
    fx.exhausted {
      fx.wiki.pages.save(PageTitle("Sandbox"), "a", "s")
      fx.wiki.pages.save(PageTitle("Sandbox"), "b", "s")
      fx.wiki.pages.save(PageTitle("Sandbox"), "c", "s")
    }
    fx.timeline shouldBe Vector(
      "read" -> 0.seconds,
      "token/csrf" -> 0.seconds,
      "edit" -> 0.seconds,
      "read" -> s10,
      "edit" -> s10,
      "token/csrf" -> s10,
      "edit" -> 20.seconds,
      "read" -> 30.seconds,
      "edit" -> 30.seconds,
      "token/login" -> 30.seconds,
      "login" -> 30.seconds,
      "query" -> 30.seconds,
      "token/csrf" -> 30.seconds,
      "edit" -> 40.seconds
    )
  }

  "the pipeline's retry of a refused write inside a save" should "wait only its backoff" in {
    val fx = timedLogin()(
      read(10, "old"),
      csrf,
      write(10, "a")(saved),
      read(11, "a"),
      write(11, "b")(err("ratelimited")),
      write(11, "b")(saved)
    )
    fx.exhausted {
      fx.wiki.pages.save(PageTitle("Sandbox"), "a", "s")
      fx.wiki.pages.save(PageTitle("Sandbox"), "b", "s")
    }
    fx.timeline.drop(3) shouldBe Vector("read" -> s10, "edit" -> s10, "edit" -> 15.seconds)
  }

  // A slot that is not used.

  private def await[A](f: Future[A]): A = Await.result(f, 5.seconds)

  /** A `Future` wiki that has logged in, over `steps` after the login, with virtual time. */
  private def futureLogin(steps: Step*)(using ExecutionContext) =
    val backend = ScriptedBackend.future((TestSession.login() ++ steps)*)
    val time = VirtualTime[Future]
    val wiki = Wiki(TestWiki.config, backend)(using time)
    await(wiki.session.login(TestSession.credentials))
    (wiki, backend, time)

  "a slot that is not used" should "cost the next writer nothing beyond the interval of the last real write" in {
    given ExecutionContext = ExecutionContext.global
    type Case = (String, Seq[Step], Wiki[Future] => Future[EditResult], Throwable => Boolean)
    val cases: Seq[Case] = Seq(
      (
        "the read fails",
        Seq(TestSession.readText("Sandbox")(err("readapidenied"))),
        _.pages.edit(PageTitle("Sandbox"), "s")(_ + "!"),
        { case e: ApiError => e.code == "readapidenied"; case _ => false }
      ),
      (
        "the page is missing",
        Seq(missing),
        _.pages.edit(PageTitle("Sandbox"), "s")(_ + "!"),
        _ == EditError.Missing("Sandbox")
      ),
      (
        "the transform throws",
        Seq(read(10, "old")),
        _.pages.edit(PageTitle("Sandbox"), "s")(_ => throw new IllegalStateException("x")),
        _.isInstanceOf[IllegalStateException]
      ),
      (
        "the text is unchanged",
        Seq(read(10, "old")),
        _.pages.edit(PageTitle("Sandbox"), "s")(identity),
        _ => false
      )
    )
    for (name, steps, unused, expected) <- cases do
      withClue(name) {
        val (wiki, backend, time) = futureLogin(((purgeStep +: steps) :+ purgeStep)*)
        await(wiki.request(purge))
        Await.ready(unused(wiki), 5.seconds).value match
          case Some(Failure(e)) => withClue(e.toString)(expected(e) shouldBe true)
          case other            =>
            other shouldBe Some(Success(EditResult.Unchanged(PageId(7L), PageTitle("Sandbox"))))
        await(wiki.request(purge))
        await(time.slept) shouldBe Vector(s10)
        backend.assertExhausted()
      }
  }

  it should "cost nothing more when the write is refused before it is sent" in {
    given ExecutionContext = ExecutionContext.global
    val (wiki, backend, time) = futureLogin(
      (Seq(
        purgeStep,
        csrf,
        Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}")),
        read(10, "old").anonymous
      ) ++ TestSession.login() :+ purgeStep)*
    )
    await(wiki.request(purge))
    await(wiki.session.logout)
    intercept[IllegalStateException](await(wiki.pages.save(PageTitle("Sandbox"), "new", "s")))
    await(wiki.session.login(TestSession.credentials))
    await(wiki.request(purge))
    await(time.slept) shouldBe Vector(s10)
    backend.assertExhausted()
  }

  it should "be given back when its wait fails, and leave the last write as it was" in {
    given ExecutionContext = ExecutionContext.global
    val backend = ScriptedBackend.future(purgeStep.anonymous, purgeStep.anonymous)
    val time = new GatedTime
    val wiki = Wiki(TestWiki.config.copy(anonymousWrites = true), backend)(using time)
    await(wiki.request(purge))
    val failed = wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!")
    time.nextSleep() shouldBe s10
    time.failSleep(new IllegalStateException("cancelled"))
    intercept[IllegalStateException](await(failed))
    val next = wiki.request(purge)
    time.nextSleep() shouldBe s10
    time.wake()
    await(next).batchComplete shouldBe true
    backend.sent.map(_.params("action")) shouldBe Vector("purge", "purge")
    backend.assertExhausted()
  }

  "a dry run" should "take no slot: two edits read at once, with two main permits, and nothing waits" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(read(10, "old").anonymous, read(10, "old").anonymous)
    val held = Held(scripted)
    val first = held.hold(1)
    val time = VirtualTime[Future]
    val config = TestWiki.config.copy(dryRun = true, onDryRun = _ => (), maxConcurrent = 2)
    val wiki = Wiki(config, held)(using time)
    val one = wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!")
    held.nextSend() shouldBe 1
    val other = wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "?")
    // The second read goes out while the first one's answer is held.
    held.nextSend() shouldBe 2
    first.success(())
    Seq(await(one), await(other)).foreach(_ should matchPattern { case EditResult.DryRun(_) => })
    await(time.slept) shouldBe empty
    scripted.assertExhausted()
  }

  // Concurrent writers: held answers, sleeps woken by the spec, callers counted at the limiter.

  /** The pipeline's write limiter: the second limiter a wiki creates, after the main one. */
  private val WriteLimiter = 2

  "the pipeline" should "create its main limiter first and its write limiter second" in {
    given ExecutionContext = ExecutionContext.global
    val gates = PipelineTesting.HeldGrants(VirtualTime[Future])
    val backend = ScriptedBackend.future(Step.api("action" -> "purge")(PipelineTesting.ok))
    await(new Pipeline(TestWiki.config, backend, gates).run(purge))
    gates.granted shouldBe Vector(WriteLimiter, 1)
    backend.assertExhausted()
  }

  /** A `Future` wiki that writes anonymously over `held`, with sleeps the spec wakes and the count
    * of callers queued at each limiter; the csrf token is fetched first, so that no writer waits
    * for it.
    */
  private def concurrent(held: Held, config: WikiConfig = TestWiki.config)(using
      ExecutionContext
  ) =
    val time = new GatedTime
    val counting = CountingLimiters(time)
    val wiki = Wiki(config.copy(anonymousWrites = true), held)(using counting)
    await(wiki.session.token("csrf"))
    (wiki, time, counting)

  "a raw write issued while edit holds the slot" should "wait for edit's write, then for the interval" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      Seq(csrf, read(10, "old"), write(10, "old!")(saved), rawEditStep("raw")(saved))
        .map(_.anonymous)*
    )
    val held = Held(scripted)
    val readAnswer = held.hold(2)
    val (wiki, time, counting) = concurrent(held)
    held.nextSend() shouldBe 1
    val edit = wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!")
    held.nextSend() shouldBe 2
    val raw = wiki.call(rawEdit("raw"))
    counting.awaitWaitingAt(WriteLimiter, 1)
    readAnswer.success(())
    await(edit) shouldBe a[EditResult.Saved]
    time.nextSleep() shouldBe s10
    (scripted.sent.size, raw.isCompleted) shouldBe (3, false)
    time.wake()
    await(raw) shouldBe a[EditResult.Saved]
    scripted.sent.map(label) shouldBe Vector("token/csrf", "read", "edit", "edit")
    scripted.assertExhausted()
  }

  "edit issued while a raw write is in flight" should "wait for it and the interval before it reads" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      Seq(csrf, rawEditStep("raw")(saved), read(11, "raw"), write(11, "raw!")(saved))
        .map(_.anonymous)*
    )
    val held = Held(scripted)
    val rawAnswer = held.hold(2)
    val (wiki, time, counting) = concurrent(held)
    held.nextSend() shouldBe 1
    val raw = wiki.call(rawEdit("raw"))
    held.nextSend() shouldBe 2
    val edit = wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!")
    counting.awaitWaitingAt(WriteLimiter, 1)
    rawAnswer.success(())
    await(raw) shouldBe a[EditResult.Saved]
    time.nextSleep() shouldBe s10
    // Not read yet: the read follows the wait.
    (scripted.sent.size, edit.isCompleted) shouldBe (2, false)
    time.wake()
    await(edit) shouldBe a[EditResult.Saved]
    scripted.sent.map(label) shouldBe Vector("token/csrf", "edit", "read", "edit")
    scripted.assertExhausted()
  }

  "two concurrent edits" should "each read after the other's write and the interval" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      Seq(
        csrf,
        read(10, "old"),
        write(10, "old!")(saved),
        read(11, "old!"),
        write(11, "old!?")(saved)
      ).map(_.anonymous)*
    )
    val held = Held(scripted)
    val firstRead = held.hold(2)
    val (wiki, time, counting) = concurrent(held)
    held.nextSend() shouldBe 1
    val first = wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!")
    held.nextSend() shouldBe 2
    val second = wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "?")
    counting.awaitWaitingAt(WriteLimiter, 1)
    firstRead.success(())
    await(first) shouldBe a[EditResult.Saved]
    time.nextSleep() shouldBe s10
    (scripted.sent.size, second.isCompleted) shouldBe (3, false)
    time.wake()
    await(second) shouldBe a[EditResult.Saved]
    scripted.assertExhausted()
  }

  "a read of another caller" should "go out while edit waits for the slot, with one main permit" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      Seq(
        csrf,
        purgeStep,
        TestSession.readText("Other")(
          Reply.json(TestSession.pageJson("Other", PageId(8), RevisionId(20), T, "other"))
        ),
        read(10, "old"),
        write(10, "old!")(saved)
      ).map(_.anonymous)*
    )
    val held = Held(scripted)
    val (wiki, time, _) = concurrent(held, TestWiki.config.copy(maxConcurrent = 1))
    await(wiki.request(purge))
    val edit = wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!")
    time.nextSleep() shouldBe s10
    await(wiki.pages.text(PageTitle("Other"))).map(_.content) shouldBe Some("other")
    edit.isCompleted shouldBe false
    time.wake()
    await(edit) shouldBe a[EditResult.Saved]
    scripted.sent.map(label) shouldBe Vector("token/csrf", "purge", "read", "read", "edit")
    scripted.assertExhausted()
  }
