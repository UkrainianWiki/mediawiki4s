package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark

/** How a line of `marks.tsv` is written on a command line, where a tab is hard to type: with ` | `
  * between its cells. No title may hold a `|`.
  */
private[cli] object EntryText:

  private val Tab = "\t"
  private val Bar = " | "

  /** `mark` with bars for tabs. */
  def shown(mark: Mark): String = mark.line.replace(Tab, Bar)

  /** The line that `typed` writes, with tabs or with bars. */
  def line(typed: String): String =
    if typed.contains(Tab) then typed else typed.split('|').map(_.trim).mkString(Tab)
