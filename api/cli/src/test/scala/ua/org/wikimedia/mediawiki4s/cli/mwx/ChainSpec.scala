package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.{ApiRuntime, RetryPolicy}
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.testkit.{Reply, ScriptedBackend, Step, TestWiki, VirtualTime}

class ChainSpec extends AnyFlatSpec with Matchers:

  private given ApiRuntime[Identity] = VirtualTime[Identity]

  private val OneAttempt = RetryPolicy(maxAttempts = 1)
  private val Limit = 50
  private val Lines = 60
  private val Plenty = 10000

  private def info(titles: Seq[String]): Step =
    Step.api("action" -> "query", "prop" -> "info", "titles" -> titles.mkString("|"))(
      Reply.json(
        """{"batchcomplete":true,"query":{"pages":[{"pageid":1,"ns":0,"title":"A"}]}}"""
      )
    )

  private def titles: StepTemplate =
    StepTemplate
      .of(
        "query",
        Vector(Word.of("prop=info"), Word.of("titles={}")),
        Facts.default,
        Map.empty,
        false
      )
      .fold(error => fail(error.toString), identity)

  private def lines(texts: Seq[String]): Iterator[Row] =
    texts.iterator.zipWithIndex.map((text, index) => Row.Line(text, index + 1))

  private def numbered(count: Int): Vector[String] = (1 to count).map(i => s"T$i").toVector

  private final case class Ran(result: ChainResult, printed: Vector[ujson.Value])

  private def run(
      backend: ScriptedBackend[Identity],
      input: Iterator[Row],
      extent: Extent,
      stop: StopSignal = StopSignal(),
      outFailed: () => Boolean = () => false,
      step: StepTemplate = titles
  ): Ran =
    val wiki = Wiki[Identity](TestWiki.config.copy(retry = OneAttempt), backend)
    val printed = Vector.newBuilder[ujson.Value]
    val result = Chain.run(
      wiki,
      Vector(step),
      Some(input),
      extent,
      stop,
      request => TestReads.anonymous(request, Rows.mode(request, raw = false), Set.empty),
      row => printed += row,
      outFailed,
      raw = false
    )
    Ran(result, printed.result())

  "Chain" should "send stdin's lines in batches of the wiki's limit" in {
    val all = numbered(Lines)
    val backend = ScriptedBackend.sync(info(all.take(Limit)), info(all.drop(Limit)))
    val ran = run(backend, lines(all), Extent.All)
    backend.assertExhausted()
    ran.result.end shouldBe ChainEnd.Complete
    ran.result.counts shouldBe Vector(StepCount(1, "query", 2, 2, 0))
    ran.printed should have size 2
  }

  it should "send no more values in a request than the limit, literals counted" in {
    val all = numbered(Lines)
    val withKyiv = StepTemplate
      .of(
        "query",
        Vector(Word.of("prop=info"), Word.of("titles=Kyiv|{}")),
        Facts.default,
        Map.empty,
        false
      )
      .fold(error => fail(error.toString), identity)
    val backend = ScriptedBackend.sync(info("Kyiv" +: all.take(Limit - 1)))
    run(backend, lines(all), Extent.FirstAnswer, step = withKyiv).result.end shouldBe ChainEnd.Cut
    backend.assertExhausted()
  }

  it should "send a value once across batches" in {
    val first = "A" +: numbered(Limit - 1)
    val backend = ScriptedBackend.sync(info(first), info(Vector("C")))
    val ran = run(backend, lines(first ++ Vector("A", "C")), Extent.All)
    backend.assertExhausted()
    ran.result.end shouldBe ChainEnd.Complete
  }

  it should "stop after the last step's first answer and say it was cut" in {
    val all = numbered(Lines)
    val backend = ScriptedBackend.sync(info(all.take(Limit)))
    val ran = run(backend, lines(all), Extent.FirstAnswer)
    backend.assertExhausted()
    ran.result.end shouldBe ChainEnd.Cut
  }

  it should "end complete when the first answer is all there is" in {
    val backend = ScriptedBackend.sync(info(Vector("A", "B")))
    run(backend, lines(Vector("A", "B")), Extent.FirstAnswer).result.end shouldBe
      ChainEnd.Complete
    backend.assertExhausted()
  }

  it should "end complete when the input ends at a full batch" in {
    val all = numbered(Limit)
    val backend = ScriptedBackend.sync(info(all))
    run(backend, lines(all), Extent.FirstAnswer).result.end shouldBe ChainEnd.Complete
    backend.assertExhausted()
  }

  it should "say cut when a line follows a full batch, without sending it" in {
    val all = numbered(Limit + 1)
    val backend = ScriptedBackend.sync(info(all.take(Limit)))
    run(backend, lines(all), Extent.FirstAnswer).result.end shouldBe ChainEnd.Cut
    backend.assertExhausted()
  }

  it should "say cut when the bound comes inside a row's values" in {
    val all = numbered(Lines)
    val inArray = StepTemplate
      .of(
        "query",
        Vector(Word.of("prop=info"), Word.of("titles={t[]}")),
        Facts.default,
        Map.empty,
        false
      )
      .fold(error => fail(error.toString), identity)
    val row = Row.Json(ujson.Obj("t" -> ujson.Arr.from(all.map(ujson.Str(_)))), 1)
    val backend = ScriptedBackend.sync(info(all.take(Limit)))
    run(backend, Iterator(row), Extent.FirstAnswer, step = inArray).result.end shouldBe ChainEnd.Cut
    backend.assertExhausted()
  }

  it should "not look ahead in stdin when the answer has more" in {
    val all = numbered(Limit)
    val source = lines(all)
    val guarded = new Iterator[Row]:
      def hasNext: Boolean = source.hasNext || fail("stdin was looked at past the batch")
      def next(): Row = source.next()
    val more = Step.api("action" -> "query", "prop" -> "info", "titles" -> all.mkString("|"))(
      Reply.json(
        """{"batchcomplete":true,"continue":{"incontinue":"x","continue":"||"},""" +
          """"query":{"pages":[{"pageid":1,"ns":0,"title":"A"}]}}"""
      )
    )
    val backend = ScriptedBackend.sync(more)
    run(backend, guarded, Extent.FirstAnswer).result.end shouldBe ChainEnd.Cut
    backend.assertExhausted()
  }

  it should "take blank lines after a full batch as no more" in {
    val all = numbered(Limit)
    val backend = ScriptedBackend.sync(info(all))
    val input = Run.stdinRows((all ++ Vector(" ", "")).iterator, whole = true)
    run(backend, input, Extent.FirstAnswer).result.end shouldBe ChainEnd.Complete
    backend.assertExhausted()
  }

  it should "read stdin only as far as the batch it fills" in {
    val all = numbered(Plenty)
    var taken = 0 // scalafix:ok DisableSyntax.var
    val counted = lines(all).map { row =>
      taken += 1
      row
    }
    val backend = ScriptedBackend.sync(info(all.take(Limit)))
    run(backend, counted, Extent.FirstAnswer).result.end shouldBe ChainEnd.Cut
    backend.assertExhausted()
    taken should be <= (Limit + 1)
  }

  it should "send no request for empty stdin" in {
    val backend = ScriptedBackend.sync()
    val ran = run(backend, Iterator.empty, Extent.All)
    ran.result.end shouldBe ChainEnd.Complete
    ran.result.counts shouldBe Vector(StepCount(1, "query", 0, 0, 0))
  }

  it should "stop when stdout fails, sending nothing more" in {
    val all = numbered(Lines)
    var failed = false // scalafix:ok DisableSyntax.var
    val backend = ScriptedBackend.sync(info(all.take(Limit)))
    val wiki = Wiki[Identity](TestWiki.config.copy(retry = OneAttempt), backend)
    val result = Chain.run(
      wiki,
      Vector(titles),
      Some(lines(all)),
      Extent.All,
      StopSignal(),
      request => TestReads.anonymous(request, Rows.mode(request, raw = false), Set.empty),
      _ => failed = true,
      () => failed,
      raw = false
    )
    backend.assertExhausted()
    result.end shouldBe ChainEnd.OutputLost
  }

  it should "stop before the next batch at a stop signal" in {
    val all = numbered(Lines)
    val stop = StopSignal()
    val backend = ScriptedBackend.sync(info(all.take(Limit)))
    val wiki = Wiki[Identity](TestWiki.config.copy(retry = OneAttempt), backend)
    val result = Chain.run(
      wiki,
      Vector(titles),
      Some(lines(all)),
      Extent.All,
      stop,
      request => TestReads.anonymous(request, Rows.mode(request, raw = false), Set.empty),
      _ => stop.requestStop(),
      () => false,
      raw = false
    )
    backend.assertExhausted()
    result.end shouldBe ChainEnd.Stopped
  }

  it should "name a line that is not JSON for a field" in {
    val pageIds = StepTemplate
      .of(
        "query",
        Vector(Word.of("prop=info"), Word.of("pageids={pageid}")),
        Facts.default,
        Map.empty,
        false
      )
      .fold(error => fail(error.toString), identity)
    val backend = ScriptedBackend.sync()
    val input = Iterator(Row.Json(ujson.read("""{"pageid":1}"""), 1), Row.Line("not json", 2))
    run(backend, input, Extent.All, step = pageIds).result.end shouldBe
      ChainEnd.BadRow(1, RowProblem.NotJson(2))
  }

  it should "give the step, the error and the request that failed" in {
    val failing =
      Step.api("action" -> "query", "prop" -> "info", "titles" -> "A|B")(
        Reply.json("""{"errors":[{"code":"badtitles","text":"bad"}]}""")
      )
    val backend = ScriptedBackend.sync(failing)
    run(backend, lines(Vector("A", "B")), Extent.All).result.end match
      case ChainEnd.Failed(step, error, sent) =>
        step shouldBe 1
        error shouldBe a[ApiError]
        sent.params.map((name, _) => name) should contain("titles")
      case other => fail(s"not a failure: $other")
  }
