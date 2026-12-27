package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.LocalDate

/** A row of a table with what it tells by itself: its `fund` and `year`, or its table's, its
  * `money` as it was paid, else in that fund's currency, how it names its line, its `way`, and the
  * `line` with the day in its fund, or why it is on none. `tableAt` and `at` are the places of its
  * table and of itself among all.
  */
private[budget] final case class ReadRow(
    table: TableOfExpenses,
    tableAt: Int,
    at: Int,
    row: ExpenseRow,
    fund: Option[Fund],
    year: Option[Int],
    way: WrittenLine,
    money: Option[Money],
    line: Either[UnusedReason, (LineAt, LocalDate)]
) extends Unshown:

  /** `None` for a row whose day or money is not known: nobody can choose for it. */
  val id: Option[PaymentId] =
    row.date.zip(money).map((day, sum) => PaymentId.of(day, sum, row.document))

  /** By what the same payment is known for certain in another table. */
  val same: Option[SamePayment] = id.flatMap(SamePayment.of(_, row.accounts))

  /** What it says of its line, `None` where it names none. */
  def says: Option[Either[String, LineAt]] = line match
    case Right((at, _)) => Some(Right(at))
    case Left(_)        => Option.unless(way.isNothing)(Left(way.key))

/** A payment that has a document's number and both accounts. Another with all the same is the same
  * payment where it stands in another table.
  */
private[budget] final case class SamePayment private (id: PaymentId, accounts: PaymentAccounts)
    extends Unshown

private[budget] object SamePayment:

  /** `None` where one of them is not there, or the number has no digit but 0: `none`. */
  def of(id: PaymentId, accounts: PaymentAccounts): Option[SamePayment] =
    val isNumbered = id.document.exists(letter => letter.isDigit && letter != '0')
    Option.when(isNumbered && accounts.own.nonEmpty && accounts.other.nonEmpty)(
      SamePayment(id, accounts)
    )

/** One payment, by its `rows`, one of a table at most, in the order of the tables. */
private[budget] final case class RowsOfOne(rows: Vector[ReadRow], paid: Option[NumberedPayment])
    extends Unshown

/** Finds the payments of all `rows`, which come in the order of their tables. */
private[budget] object EqualPayments:

  /** In the order of their first rows. Of rows that are equal in all of [[SamePayment]] there are
    * as many payments as the table with most of them has: within a table each is one of its own.
    */
  def of(rows: Vector[ReadRow]): Vector[RowsOfOne] =
    val (known, others) = rows.partition(_.same.isDefined)
    val joined = known.groupBy(_.same).values.flatMap(joinedOf).toVector
    numbered((joined ++ others.map(Vector(_))).sortBy(_.head.at))

  /** The payments of `equal` rows. */
  private def joinedOf(equal: Vector[ReadRow]): Vector[Vector[ReadRow]] =
    byTable(equal)(_.tableAt).foldLeft(Vector.empty[Vector[ReadRow]])(withTable)

  /** The `payments` with the rows of one more table. Those that name the same line go together,
    * then those of which one names none, and only then the others.
    */
  private def withTable(
      payments: Vector[Vector[ReadRow]],
      rows: Vector[ReadRow]
  ): Vector[Vector[ReadRow]] =
    def names(payment: Vector[ReadRow]) = payment.flatMap(_.says)
    val fits = Vector[(ReadRow, Vector[ReadRow]) => Boolean](
      (row, payment) => row.says.exists(names(payment).contains),
      (row, payment) => row.says.isEmpty || names(payment).isEmpty,
      (_, _) => true
    )
    val (left, found) = fits.foldLeft((rows, Map.empty[Int, ReadRow])) {
      case ((waiting, taken), fit) =>
        waiting.foldLeft((Vector.empty[ReadRow], taken)) { case ((still, now), row) =>
          payments.indices
            .find(at => !now.contains(at) && fit(row, payments(at)))
            .fold((still :+ row, now))(at => (still, now + (at -> row)))
        }
    }
    payments.zipWithIndex.map((payment, at) => payment ++ found.get(at)) ++ left.map(Vector(_))

  private def numbered(payments: Vector[Vector[ReadRow]]): Vector[RowsOfOne] =
    val numbers = payments
      .flatMap(rows => rows.head.id.map(_ -> rows))
      .groupMap((id, _) => id)((_, rows) => rows)
      .values
      .flatMap(linked(_).flatMap(numbersOf))
      .toMap
    payments.map(rows =>
      RowsOfOne(rows, rows.head.id.zip(numbers.get(rows.head.at)).map(NumberedPayment(_, _)))
    )

  /** The payments of one [[PaymentId]] by the tables that share some of them, directly or by way of
    * a third: only these are numbered together.
    */
  private def linked(equal: Vector[Vector[ReadRow]]): Vector[Vector[Vector[ReadRow]]] =
    val groups =
      equal.map(_.map(_.tableAt).toSet).foldLeft(Vector.empty[Set[Int]]) { (groups, tables) =>
        val (touched, apart) = groups.partition(_.exists(tables))
        apart :+ touched.foldLeft(tables)(_ ++ _)
      }
    groups.map(tables => equal.filter(rows => tables(rows.head.tableAt)))

  /** Which each payment is, by the place of its first row: by the order of the table that has most
    * of them, so that they are numbered as with that table alone. After these come those of the
    * other tables. A row that may be any of them has a number that its own table has not.
    */
  private def numbersOf(equal: Vector[Vector[ReadRow]]): Vector[(Int, Nth)] =
    val most = byTable(equal.flatten)(_.tableAt).maxBy(_.size)
    val base = most.map(_.at).sorted.zipWithIndex.toMap
    val (inBase, others) = equal.partition(_.exists(row => base.contains(row.at)))
    val (known, open) = others.partition(_.head.same.isDefined)
    val first =
      inBase.flatMap(rows => rows.flatMap(row => base.get(row.at)).headOption.map(rows -> _))
    val certain = first ++ known.zipWithIndex.map((rows, at) => rows -> (most.size + at))
    val usedBy = certain
      .flatMap((rows, number) => rows.map(_.tableAt -> number))
      .groupMap((table, _) => table)((_, number) => number)
    val rest = byTable(open)(_.head.tableAt).flatMap { rows =>
      val used = usedBy.getOrElse(rows.head.head.tableAt, Vector.empty).toSet
      rows.zip(Iterator.from(0).filterNot(used))
    }
    val all = certain ++ rest
    val number = all.map((_, before) => before).max + 1
    all.map((rows, before) => rows.head.at -> Nth(before + 1, number))

  private def byTable[A](of: Vector[A])(tableAt: A => Int): Vector[Vector[A]] =
    of.groupBy(tableAt).toVector.sortBy((at, _) => at).map((_, same) => same)
