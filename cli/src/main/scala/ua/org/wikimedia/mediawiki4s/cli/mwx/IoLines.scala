package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.io.Writer

/** A writer that gives [[Io.out]] each line at its `\n`, without it, so the shared tables' formats
  * write to stdout through `Io` alone; used by one thread. With `quoted` (CSV) a `\n` inside a
  * quoted field stays in its line, so `Io.out`'s platform line end never changes a field.
  */
private[mwx] final class IoLines(io: Io, quoted: Boolean) extends Writer:
  private val pending = StringBuilder()
  // Inside a quoted field: CSV doubles a quote within one, so each quote turns this over.
  private var inQuotes = false // scalafix:ok DisableSyntax.var

  def write(chars: Array[Char], offset: Int, length: Int): Unit =
    chars.slice(offset, offset + length).foreach { c =>
      if quoted && c == '"' then inQuotes = !inQuotes
      if c == '\n' && !inQuotes then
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
