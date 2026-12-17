package ua.org.wikimedia.mediawiki4s.pekko

import scala.concurrent.ExecutionContext
import scala.concurrent.Future
import scala.util.control.NonFatal

import org.apache.pekko.NotUsed
import org.apache.pekko.stream.scaladsl.Source
import ua.org.wikimedia.mediawiki4s.api.Batch
import ua.org.wikimedia.mediawiki4s.api.Continuation
import ua.org.wikimedia.mediawiki4s.api.Pager

/** Pekko Streams support: `import ua.org.wikimedia.mediawiki4s.pekko.syntax.*`. The runtime is
  * core's `ApiRuntime.futureRuntime`.
  */
object syntax:

  extension [A](pager: Pager[Future, A])
    /** The pager's items. Nothing is requested until the source runs, the next response only once
      * the previous one's items are consumed, and none after downstream cancels. No thread blocks.
      */
    def source: Source[A, NotUsed] =
      // the state is the next step to run: Some(continuation), or None once the last is done
      Source
        .unfoldAsync[Option[Option[Continuation]], Vector[A]](Some(None)) {
          case None               => Future.successful(None)
          case Some(continuation) =>
            step(pager, continuation).map { batch =>
              Some((batch.next.map(Some(_)), batch.items))
            }(using ExecutionContext.parasitic)
        }
        .mapConcat(identity)

  /** A throw while building the request fails the source, as a failed future does. */
  private def step[A](
      pager: Pager[Future, A],
      continuation: Option[Continuation]
  ): Future[Batch[A]] =
    try pager.step(continuation)
    catch case NonFatal(e) => Future.failed(e)
