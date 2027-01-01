package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.cache.KeptFile
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** Why a decision was not saved, or a table not put back. No case holds a name or a reason. */
enum NotSaved:

  /** There is no table to write in. */
  case NoTable

  /** The table is not the version asked for, or is gone. */
  case OtherVersion

  /** The table has nothing on that account for that rule of that activity. */
  case NoCard

  /** The table cannot be read, or is not opened. */
  case Unread

  /** A verdict on an editor whom the register names. */
  case OnNamed

  /** The table, written again, would not read as the same. */
  case WouldLose

  /** A table is in the place of the one to put back. */
  case IsThere

  /** No table was kept aside. */
  case NoneKept

  /** The file could not be written for `why`, the name of an error: it is as it was. */
  case NotWritten(why: String)

/** What an activity is called, `None` when nothing tells it, the id of its programme, empty when
  * nothing tells it, the wikis on which an account's edits are looked at and, for a named editor,
  * the lists that may name it.
  */
final case class AboutActivity(
    name: Option[String],
    programme: String,
    wikis: Vector[String],
    lists: Vector[EditorList]
)

/** The table of a year's differences as it was read, once: its `content`, or why there is none, and
  * the `version`, a SHA-256 of the same bytes, empty for a file that is not opened.
  */
final case class DecisionsTable private (
    file: Path,
    version: String,
    content: Checked[DifferencesFile]
):

  /** The file's new text with what is asked, when it is asked of this version and on a card of it.
    */
  def decided(asked: DecisionRequest): Either[NotSaved, String] =
    for
      _ <- Either.cond(asked.version == version, (), NotSaved.OtherVersion)
      held <- content.left.map(_ => NotSaved.Unread)
      decision <- DecisionsTable.onCard(held, asked).toRight(NotSaved.NoCard)
      _ <- Either.cond(
        decision.rule != RuleName.Named || decision.verdict.isEmpty,
        (),
        NotSaved.OnNamed
      )
      changed = held.decided(decision)
      _ <- Either.cond(isKept(changed), (), NotSaved.WouldLose)
    yield changed.text

  /** Whether the text of `changed` reads as `changed` again: a person's own table may hold what the
    * bot's columns, in their order, would not give back.
    */
  private def isKept(changed: DifferencesFile): Boolean =
    DecisionsTable
      .of(file, changed.text.getBytes(UTF_8))
      .content
      .exists(read =>
        read.mark == changed.mark && read.differences == changed.differences &&
          read.decisions.toSet == changed.decisions.toSet
      )

object DecisionsTable:

  /** The table that `file` held as `bytes`. */
  def of(file: Path, bytes: Array[Byte]): DecisionsTable =
    DecisionsTable(file, KeptFile.digest(bytes), Decisions.contents(file, bytes))

  /** One that is there and was not opened. */
  def notOpened(file: Path): DecisionsTable =
    val why = "the table cannot be opened: it, or its folder, is a link or cannot be read"
    DecisionsTable(file, "", Left(Vector(ReadError(file.toString, None, None, why))))

  /** What is asked, when `held` has a row on it. */
  private def onCard(held: DifferencesFile, asked: DecisionRequest): Option[Decision] =
    for
      rule <- RuleName.of(asked.rule)
      account <- AccountName.normal(asked.account)
      decision = Decision(asked.activity, rule, account, asked.verdict, asked.reason)
      key = Decisions.key(decision)
      if held.differences.exists(Decisions.key(_) == key) ||
        held.decisions.exists(Decisions.key(_) == key)
    yield decision
