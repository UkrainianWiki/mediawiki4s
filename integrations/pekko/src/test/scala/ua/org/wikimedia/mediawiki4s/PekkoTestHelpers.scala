package ua.org.wikimedia.mediawiki4s

import org.apache.pekko.actor.ActorSystem
import org.apache.pekko.stream.{Materializer, SystemMaterializer}
import org.apache.pekko.stream.scaladsl.{Sink, Source}
import org.apache.pekko.NotUsed
import org.scalatest.{BeforeAndAfterAll, Suite}
import scala.concurrent.{Await, ExecutionContext}
import scala.concurrent.duration._
import scala.concurrent.Future
import sttp.monad.FutureMonad

trait PekkoTestHelpers extends BeforeAndAfterAll { self: Suite =>
  implicit val system: ActorSystem = ActorSystem("mediawiki4s-test")
  implicit val mat: Materializer = SystemMaterializer(system).materializer
  implicit val ec: ExecutionContext = system.dispatcher

  /** The sttp monad of `Future`, for a scripted backend. */
  val monad: FutureMonad = new FutureMonad

  /** Waits for the future and rethrows its failure. */
  def run[A](fa: => Future[A]): A = Await.result(fa, 5.seconds)

  protected def runSource[A](source: Source[A, NotUsed]): List[A] =
    Await.result(source.runWith(Sink.seq), 5.seconds).toList

  override protected def afterAll(): Unit = {
    Await.result(system.terminate(), 10.seconds)
    super.afterAll()
  }
}
