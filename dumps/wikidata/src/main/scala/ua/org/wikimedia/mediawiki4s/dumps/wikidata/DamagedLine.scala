package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import scala.util.control.NoStackTrace

/** A line of a dump that is not as it should be, on the way to where the place of the line in the
  * dump is known: [[ItemDump]] makes a `DumpError.Damaged` of it. It tells nothing of what the line
  * has.
  *
  * @param line
  *   which one it is of the lines that are read together, from 1 on; 0 as long as that is not known
  */
private[wikidata] final class DamagedLine(val what: String, val line: Long = 0)
    extends RuntimeException(what)
    with NoStackTrace
