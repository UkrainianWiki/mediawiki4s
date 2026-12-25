package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.nio.file.{Files, Path}

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Mark, Rulebook}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Rule
import ua.org.wikimedia.mediawiki4s.cli.UsageError

/** How an entry is written on a command line: a rule as its file, a line of `marks.tsv` with ` | `
  * between its cells, since a tab is hard to type. No title may hold a `|`.
  */
private[cli] object EntryText:

  /** What the name of a rule's file ends with. */
  val RuleEnding: String = ".rq"

  private val Tab = "\t"
  private val Bar = " | "

  /** The rule in `file`, which is named by the file. */
  def rule(file: Path): Rule =
    if !Files.isRegularFile(file) then throw UsageError(s"no such file: ${file.toString}")
    Rulebook.rule(file).fold(error => throw BookErrors(Vector(error)), identity)

  /** `mark` with bars for tabs. */
  def shown(mark: Mark): String = mark.line.replace(Tab, Bar)

  /** The line that `typed` writes, with tabs or with bars. */
  def line(typed: String): String =
    if typed.contains(Tab) then typed else typed.split("\\|", -1).map(_.trim).mkString(Tab)
