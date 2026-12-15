package ua.org.wikimedia.mediawiki4s.pekko

import org.apache.pekko.NotUsed
import org.apache.pekko.stream.scaladsl.Source
import scala.concurrent.Future
import ua.org.wikimedia.mediawiki4s.PekkoTestHelpers
import ua.org.wikimedia.mediawiki4s.api.{ApiRuntime, Pager, PagerAdapterBehaviours}
import ua.org.wikimedia.mediawiki4s.pekko.syntax.*

class PekkoSyntaxSpec extends PagerAdapterBehaviours[Future] with PekkoTestHelpers:

  type Adapted[A] = Source[A, NotUsed]

  lazy val runtime: ApiRuntime[Future] = summon[ApiRuntime[Future]]

  def adapt[A](pager: Pager[Future, A]): Adapted[A] = pager.source
  def take[A](stream: Adapted[A], n: Int): Adapted[A] = stream.take(n.toLong)
  def collect[A](stream: Adapted[A]): List[A] = runSource(stream)

  // a Source has no chunks: each item is its own emission
  def emissions[A](stream: Adapted[A], probe: () => Int): List[(List[A], Int)] =
    runSource(stream.map(item => (List(item), probe())))

  val emitsBatches = false
