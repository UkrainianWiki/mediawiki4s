package ua.org.wikimedia.mediawiki4s.ox

import scala.annotation.tailrec

import _root_.ox.flow.Flow
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.Continuation
import ua.org.wikimedia.mediawiki4s.api.Pager

/** Ox support: `import ua.org.wikimedia.mediawiki4s.ox.syntax.*`. The runtime is core's
  * `ApiRuntime.identityRuntime`: ox code calls the blocking API directly, on the sync backend.
  */
object syntax:

  extension [A](pager: Pager[Identity, A])
    /** The pager's items. The flow is cold: nothing is requested until it runs, and each run starts
      * from the first page. The next response is requested only once every item of the previous one
      * has been emitted, and none once downstream has stopped (`take`) or failed. Ox's `take(0)`
      * still requests the first page, and more until an item arrives: ox checks the count only
      * then, and the flow cannot see it sooner. A throw while building a request fails the run. An
      * interrupt (how ox cancels a fork) stops it: the wiki's permits and write slot are released,
      * and the failure it causes is not retried.
      */
    def flow: Flow[A] =
      Flow.usingEmit { emit =>
        @tailrec def from(position: Option[Continuation]): Unit =
          val batch = pager.step(position)
          batch.items.foreach(emit.apply)
          if batch.next.isDefined then from(batch.next)
        from(None)
      }
