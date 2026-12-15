package ua.org.wikimedia.mediawiki4s.ox

import _root_.ox.flow.Flow
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.{Continuation, Pager}

/** Ox support: `import ua.org.wikimedia.mediawiki4s.ox.syntax.*`. The runtime is core's
  * `ApiRuntime.identityRuntime`: ox code calls the blocking API directly, on the sync backend.
  */
object syntax:

  extension [A](pager: Pager[Identity, A])
    /** The pager's items. The flow is cold: nothing is requested until it runs, and each run starts
      * from the first page. The next response is requested only once every item of the previous one
      * has been emitted, and none once downstream has stopped (`take`) or failed. A throw while
      * building a request fails the run. An interrupt (how ox cancels a fork) stops it: the wiki's
      * permits and write slot are released, and the failure it causes is not retried.
      */
    def flow: Flow[A] =
      Flow.usingEmit { emit =>
        var next: Option[Option[Continuation]] = Some(None)
        while next.isDefined do
          val batch = pager.step(next.get)
          batch.items.foreach(emit.apply)
          next = batch.next.map(Some(_))
      }
