package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.util.control.NoStackTrace

/** Ends the outermost call that is being expanded, since what it needs is not here. It never leaves
  * an [[Expander]].
  */
private[expand] final class Unsupported(val kind: Problem.Kind)
    extends RuntimeException(kind.toString)
    with NoStackTrace
