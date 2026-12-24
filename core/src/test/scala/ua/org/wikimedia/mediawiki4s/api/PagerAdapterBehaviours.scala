package ua.org.wikimedia.mediawiki4s.api

import ua.org.wikimedia.mediawiki4s.title.Category
import java.util.concurrent.atomic.AtomicInteger
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.duration.*
import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki}
import ua.org.wikimedia.mediawiki4s.modules.{CategoryMembers, Revisions}
import ua.org.wikimedia.mediawiki4s.testkit.*

/** Cases every adapter from `Pager` to a stream type must pass; each stream module's spec extends
  * this and supplies only what differs per library.
  */
abstract class PagerAdapterBehaviours[F[_]] extends AnyFlatSpec with Matchers:

  /** The library's stream of `A`. */
  type Adapted[A]

  def runtime: ApiRuntime[F]
  def monad: MonadError[F]

  /** Runs the effect and rethrows its failure. */
  def run[A](fa: => F[A]): A

  def adapt[A](pager: Pager[F, A]): Adapted[A]
  def take[A](stream: Adapted[A], n: Int): Adapted[A]

  /** Runs the stream and rethrows its failure. */
  def collect[A](stream: Adapted[A]): List[A]

  /** Runs the stream, giving one entry per emission (a chunk, or a single item where the library
    * has no chunks) together with what `probe` returned when it was emitted.
    */
  def emissions[A](stream: Adapted[A], probe: () => Int): List[(List[A], Int)]

  /** Whether an emission is a whole batch (a chunk) rather than a single item. */
  def emitsBatches: Boolean

  private val firstParams = Seq(
    "action" -> "query",
    "list" -> "categorymembers",
    "cmtitle" -> "Category:Test",
    "cmlimit" -> "max"
  )
  private def first(reply: Reply) = Step.api(firstParams*)(reply)
  private def second(reply: Reply) =
    Step.api(firstParams ++ Seq("cmcontinue" -> "page|TOKEN123|456", "continue" -> "||")*)(reply)

  private def page(name: String) = Reply.fixture("/categorymembers", name)

  private def script(steps: Step*) = ScriptedBackend(monad)(steps*)
  private def wiki(backend: ScriptedBackend[F]) = Wiki(TestWiki.config, backend)(using runtime)

  "the adapter" should "emit every item across the continuation in order" in {
    val backend = script(first(page("page1")), second(page("page2")))
    collect(adapt(wiki(backend).pager(CategoryMembers(Category("Test"))))).map(_.title) shouldBe
      List("Article One", "Article Two", "Article Three", "Category:Subcategory")
    backend.assertExhausted()

    // one batch per chunk, and the next request only once the previous batch is consumed
    val again = script(first(page("page1")), second(page("page2")))
    val batches = List(
      List("Article One", "Article Two") -> 1,
      List("Article Three", "Category:Subcategory") -> 2
    )
    emissions(adapt(wiki(again).pager(CategoryMembers(Category("Test")))), () => again.sent.size)
      .map((members, sent) => (members.map(_.title), sent)) shouldBe
      (if emitsBatches then batches
       else batches.flatMap((titles, sent) => titles.map(title => (List(title), sent))))
  }

  it should "not request a page that is not consumed" in {
    val backend = script(first(page("page1")))
    val stream = take(adapt(wiki(backend).pager(CategoryMembers(Category("Test")))), 2)
    backend.sent shouldBe empty
    collect(stream).map(_.title) shouldBe List("Article One", "Article Two")
    backend.sent should have size 1
  }

  it should "fail the stream, not its construction, when the request cannot be built" in {
    val backend = script()
    val stream = adapt(wiki(backend).query.prop(Revisions(Revisions.ids)).pages)
    an[IllegalArgumentException] should be thrownBy collect(stream)
    backend.sent shouldBe empty

    // a pager whose step throws instead of failing inside F
    val boom = new IllegalStateException("step threw")
    val calls = new AtomicInteger(0)
    val throwing = new Pager[F, Int]:
      def step(continuation: Option[Continuation]): F[Batch[Int]] =
        calls.incrementAndGet()
        throw boom
      def all: F[Vector[Int]] = unused
      def take(n: Int): F[Vector[Int]] = unused
      def foldLeft[B](zero: B)(f: (B, Int) => B): F[B] = unused
      def map[B](f: Int => B): Pager[F, B] = unused
    val built = adapt(throwing)
    calls.get shouldBe 0
    the[IllegalStateException] thrownBy collect(built) should be theSameInstanceAs boom
    calls.get shouldBe 1
  }

  it should "surface an API error as the stream's failure" in {
    val backend = script(first(Reply.fixture("/errors", "invalidcategory")))
    val error =
      intercept[ApiError](collect(adapt(wiki(backend).pager(CategoryMembers(Category("Test"))))))
    error.code shouldBe "invalidcategory"
  }

  "Wiki" should "retry inside the effect with the module's runtime" in {
    val time = VirtualTime[F](using runtime)
    val backend = script(
      Step.api("action" -> "query")(Reply.status(429)),
      Step.api("action" -> "query")(Reply.json("{}"))
    )
    val retrying = Wiki(TestWiki.config, backend)(using time)
    run(retrying.request(ApiRequest("query"))).body shouldBe ujson.Obj()
    run(time.slept) shouldBe Vector(5.seconds)
  }

  private def unused: Nothing = throw new UnsupportedOperationException("not used by an adapter")
