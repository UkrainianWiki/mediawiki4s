package ua.org.wikimedia.mediawiki4s.zio

import _root_.zio.{Task, ZIO}
import _root_.zio.stream.ZStream
import ua.org.wikimedia.mediawiki4s.ZioEffectTestHelpers
import ua.org.wikimedia.mediawiki4s.api.{ApiRuntime, Pager, PagerAdapterBehaviours}
import ua.org.wikimedia.mediawiki4s.zio.syntax.{*, given}

class ZioSyntaxSpec extends PagerAdapterBehaviours[Task] with ZioEffectTestHelpers:

  type Adapted[A] = ZStream[Any, Throwable, A]

  val runtime: ApiRuntime[Task] = summon[ApiRuntime[Task]]

  def adapt[A](pager: Pager[Task, A]): Adapted[A] = pager.zstream
  def take[A](stream: Adapted[A], n: Int): Adapted[A] = stream.take(n.toLong)

  /** Rethrows a typed failure only: `either` does not catch a defect, which surfaces as a
    * `FiberFailure` and so fails a case that expects a particular exception.
    */
  def collect[A](stream: Adapted[A]): List[A] =
    runZIO(stream.runCollect.either).fold(e => throw e, _.toList)

  def emissions[A](stream: Adapted[A], probe: () => Int): List[(List[A], Int)] =
    collect(stream.chunks.mapZIO(chunk => ZIO.succeed((chunk.toList, probe()))))

  val emitsBatches = true
