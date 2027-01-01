package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark

/** How an entry is shown to a person: a line of `marks.tsv` with ` | ` between its cells, since a
  * tab cannot be seen. No title may hold a `|`.
  */
private[cli] object EntryText:

  private val Tab = "\t"
  private val Bar = " | "

  /** `mark` with bars for tabs. */
  def shown(mark: Mark): String = mark.line.replace(Tab, Bar)
