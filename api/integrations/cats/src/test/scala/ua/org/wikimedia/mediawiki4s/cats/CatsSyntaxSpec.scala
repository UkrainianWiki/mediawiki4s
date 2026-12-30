package ua.org.wikimedia.mediawiki4s.cats

import _root_.cats.effect.IO
import ua.org.wikimedia.mediawiki4s.CatsEffectTestHelpers
import ua.org.wikimedia.mediawiki4s.api.{ApiRuntime, Pager, PagerAdapterBehaviours}
import ua.org.wikimedia.mediawiki4s.cats.syntax.{*, given}

class CatsSyntaxSpec extends PagerAdapterBehaviours[IO] with CatsEffectTestHelpers:

  type Adapted[A] = fs2.Stream[IO, A]

  val runtime: ApiRuntime[IO] = summon[ApiRuntime[IO]]

  def adapt[A](pager: Pager[IO, A]): Adapted[A] = pager.stream
  def take[A](stream: Adapted[A], n: Int): Adapted[A] = stream.take(n.toLong)
  def collect[A](stream: Adapted[A]): List[A] = run(stream.compile.toList)

  def emissions[A](stream: Adapted[A], probe: () => Int): List[(List[A], Int)] =
    run(stream.chunks.evalMap(chunk => IO((chunk.toList, probe()))).compile.toList)

  val emitsBatches = true
