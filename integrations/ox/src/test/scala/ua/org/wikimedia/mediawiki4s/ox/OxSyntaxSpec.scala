package ua.org.wikimedia.mediawiki4s.ox

import ua.org.wikimedia.mediawiki4s.title.Category
import _root_.ox.flow.Flow
import sttp.monad.{IdentityMonad, MonadError}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.{ApiRuntime, Pager, PagerAdapterBehaviours}
import ua.org.wikimedia.mediawiki4s.modules.CategoryMembers
import ua.org.wikimedia.mediawiki4s.ox.syntax.*
import ua.org.wikimedia.mediawiki4s.testkit.{Reply, ScriptedBackend, Step, TestWiki}

class OxSyntaxSpec extends PagerAdapterBehaviours[Identity]:

  type Adapted[A] = Flow[A]

  def runtime: ApiRuntime[Identity] = ApiRuntime.identityRuntime
  def monad: MonadError[Identity] = IdentityMonad
  def run[A](fa: => Identity[A]): A = fa

  def adapt[A](pager: Pager[Identity, A]): Adapted[A] = pager.flow
  def take[A](stream: Adapted[A], n: Int): Adapted[A] = stream.take(n)
  def collect[A](stream: Adapted[A]): List[A] = stream.runToList()

  // a Flow has no chunks: each item is its own emission
  def emissions[A](stream: Adapted[A], probe: () => Int): List[(List[A], Int)] =
    stream.map(item => (List(item), probe())).runToList()

  val emitsBatches = false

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

  private def members(backend: ScriptedBackend[Identity]) =
    Wiki(TestWiki.config, backend).pager(CategoryMembers(Category("Test"))).flow

  "pager.flow" should "start over when it is run again" in {
    val backend = ScriptedBackend.sync(
      first(page("page1")),
      second(page("page2")),
      first(page("page1")),
      second(page("page2"))
    )
    val flow = members(backend)
    flow.runToList().map(_.title) shouldBe flow.runToList().map(_.title)
    backend.sent should have size 4
    backend.assertExhausted()
  }

  it should "stop requesting when downstream fails, and surface that failure" in {
    val boom = new IllegalStateException("downstream")
    val backend = ScriptedBackend.sync(first(page("page1")))
    val failing = members(backend).map(_ => throw boom)
    (the[IllegalStateException] thrownBy failing.runToList()) should be theSameInstanceAs boom
    backend.assertExhausted()
  }

  it should "request nothing when it is built" in {
    val backend = ScriptedBackend.sync()
    val _ = members(backend)
    backend.sent shouldBe empty
  }
