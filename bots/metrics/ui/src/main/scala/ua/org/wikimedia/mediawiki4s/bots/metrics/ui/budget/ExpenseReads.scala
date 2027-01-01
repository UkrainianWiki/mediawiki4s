package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget

import java.util.concurrent.atomic.AtomicReference

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.{ChosenTable, TableOfExpenses}
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.{
  Columns,
  ExpenseProblem,
  ExpenseTable,
  ExpensesRead
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.{FileStamp, ProjectFolder}

/** A table that a person chose with what it gave, or why it gives nothing. */
private[ui] final case class TableGave(
    asked: ExpenseTableAsked,
    gave: Either[ExpenseProblem, ExpensesRead]
):

  /** The rows as the budget is told of them, none where the table did not read. */
  def chosen: ChosenTable =
    ChosenTable(
      TableOfExpenses(
        asked.name,
        asked.fund,
        asked.currency,
        asked.replaces.toSet,
        ExpenseTable.isPlainText(asked.file),
        asked.columns.line.isDefined,
        gave.fold(_ => Vector.empty, _.rows)
      ),
      gave.isRight,
      asked.columns.fund.isDefined
    )

/** The tables of expenses of a project. A table is read again only when its file has another size
  * or time, or it was chosen otherwise; until then its rows are kept in memory, and never in a
  * file. Whom somebody paid, and for what, is read by [[described]] alone, and not kept.
  */
private[ui] final class ExpenseReads(project: ProjectFolder):
  import ExpenseReads.*

  private val kept = AtomicReference(Map.empty[Key, Kept])

  /** What each of the `tables` gives now. Those that are not among them are forgotten. */
  def read(tables: Vector[ExpenseTableAsked]): Vector[TableGave] =
    val before = kept.get()
    val offered = this.offered
    val now = tables.map { asked =>
      val key = Key(asked.file, asked.sheet, asked.columns)
      stampOf(asked, offered).fold(
        why => Read(asked, None, Left(why)),
        of =>
          val gave =
            before
              .get(key)
              .filter(_.stamp == of)
              .fold(readOf(asked, _.withoutPeople))(old => old.gave)
          Read(asked, Some(key -> Kept(of, gave)), gave)
      )
    }
    kept.set(now.flatMap(_.kept).filter((_, of) => isSettled(of.gave)).toMap)
    now.map(of => TableGave(of.asked, of.gave))

  /** The same with the words by which a person knows a payment, read anew. A table whose columns of
    * these are not there any more gives its rows without them, beside the problem.
    */
  def described(
      tables: Vector[ExpenseTableAsked]
  ): Vector[(TableGave, Option[ExpenseProblem])] =
    val offered = this.offered
    tables.map { asked =>
      val whole = stampOf(asked, offered).flatMap(_ => readOf(asked, identity))
      val problem = whole.left.toOption
      val gave = problem.fold(whole) {
        case _: ExpenseProblem.NoHeading | _: ExpenseProblem.HeadingTwice =>
          readOf(asked, _.withoutPeople)
        case _ => whole
      }
      TableGave(asked, gave) -> problem
    }

  /** The files that may be tables, `None` where nobody can tell. */
  private def offered: Option[Set[String]] = project.tables.map(_.toSet)

  private def stampOf(
      asked: ExpenseTableAsked,
      offered: Option[Set[String]]
  ): Either[ExpenseProblem, FileStamp] =
    for
      files <- offered.toRight(ExpenseProblem.NotLookedAt(asked.file))
      of <- Some(asked.file)
        .filter(files)
        .flatMap(project.stamp)
        .toRight(ExpenseProblem.NoFile(asked.file))
    yield of

  private def readOf(
      asked: ExpenseTableAsked,
      only: Columns => Columns
  ): Either[ExpenseProblem, ExpensesRead] =
    asked.columns.columns
      .toRight(ExpenseProblem.NotTable(asked.file))
      .filterOrElse(_ => !asked.columns.isAgain, ExpenseProblem.ColumnsAgain(asked.file))
      .flatMap(of => ExpenseTable.source(project.inRoot(asked.file), asked.sheet, only(of)).read())

private object ExpenseReads:

  private final case class Key(file: String, sheet: Option[String], columns: ColumnsView)

  /** What a file gave when it had this `stamp`. */
  private final case class Kept(stamp: FileStamp, gave: Either[ExpenseProblem, ExpensesRead])

  private final case class Read(
      asked: ExpenseTableAsked,
      kept: Option[(Key, Kept)],
      gave: Either[ExpenseProblem, ExpensesRead]
  )

  /** Whether the same file gives the same again: not while another program writes it. */
  private def isSettled(gave: Either[ExpenseProblem, ExpensesRead]): Boolean = gave match
    case Left(ExpenseProblem.Changing(_) | ExpenseProblem.NoFile(_)) => false
    case _                                                           => true
