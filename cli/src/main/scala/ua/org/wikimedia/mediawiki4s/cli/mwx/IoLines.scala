package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.io.Writer

/** A writer that gives [[Io.out]] each line at its `\n`, without it, so the shared tables' formats
  * write to stdout through `Io` alone; used by one thread.
  */
private[mwx] final class IoLines(io: Io) extends Writer:
  private val pending = StringBuilder()

  def write(chars: Array[Char], offset: Int, length: Int): Unit =
    chars.slice(offset, offset + length).foreach { c =>
      if c == '\n' then
        io.out(pending.result())
        pending.clear()
      else
        val _ = pending.append(c)
    }

  /** Nothing to flush: a line is given at its end. */
  def flush(): Unit = ()

  /** Gives a line left without its `\n`. */
  def close(): Unit =
    if pending.nonEmpty then
      io.out(pending.result())
      pending.clear()
