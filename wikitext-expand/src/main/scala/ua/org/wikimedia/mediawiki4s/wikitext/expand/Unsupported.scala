package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.util.control.NoStackTrace

/** Ends the outermost call that is being expanded, since what it needs is not here. It never leaves
  * an [[Expander]].
  */
private[wikitext] final class Unsupported(val kind: Problem.Kind)
    extends RuntimeException(kind.toString)
    with NoStackTrace

private[wikitext] object Unsupported:

  /** For a text that is too long to be held, and that is no template's, which would be left out. */
  def TooLong: Unsupported = Unsupported(Problem.Kind.OverLimit("includeBytes"))
