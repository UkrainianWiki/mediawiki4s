package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

import java.io.IOException
import java.nio.file.{Files, Path}
import java.time.{Duration, Instant}
import java.util.Locale

/** Which table of expenses a file is, by its name. */
private[budget] enum ExpenseFormat(val ending: String):
  case Tsv extends ExpenseFormat(".tsv")
  case Csv extends ExpenseFormat(".csv")
  case Xlsx extends ExpenseFormat(".xlsx")

private[budget] object ExpenseFormat:

  /** How the files begin that office programs keep beside an open one. */
  private val Locks = Vector("~$", ".~lock")

  /** Of tables that nothing here reads. */
  private val Older = Vector(".xls", ".dbf")

  def of(name: String): Option[ExpenseFormat] = values.find(format => ends(name, format.ending))

  def isOlder(name: String): Boolean = Older.exists(ends(name, _))

  private def ends(name: String, ending: String): Boolean =
    name.toLowerCase(Locale.ROOT).endsWith(ending) && !Locks.exists(name.startsWith)

/** The whole of a file, which did not change while it was read. `isFresh` is whether it had been
  * written just before.
  */
private[budget] final class ExpenseBytes(val bytes: Array[Byte], val isFresh: Boolean)

/** Reads a file that another program may be writing. */
private[budget] object ExpenseFile:

  private val Megabyte = 1024L * 1024
  private val MostBytes = ExpenseProblem.MostMegabytes * Megabyte

  /** How long a program may take from one part of a file to the next. */
  private val Fresh = Duration.ofSeconds(10)

  private final case class Stamp(size: Long, changed: Instant)

  /** The bytes that `read` gives of the `file`. */
  def bytes(file: Path, read: Path => Array[Byte]): Either[ExpenseProblem, ExpenseBytes] =
    val name = file.getFileName.toString
    for
      before <- stamp(file).toRight(ExpenseProblem.NoFile(name))
      _ <- Either.cond(before.size <= MostBytes, (), ExpenseProblem.TooBig(name))
      bytes <- tried(read(file)).toRight(
        if stamp(file).contains(before) then ExpenseProblem.NoFile(name)
        else ExpenseProblem.Changing(name)
      )
      isSame = stamp(file).contains(before) && bytes.length == before.size
      _ <- Either.cond(isSame, (), ExpenseProblem.Changing(name))
    yield
      val age = Duration.between(before.changed, Instant.now).abs
      ExpenseBytes(bytes, age.compareTo(Fresh) < 0)

  /** `None` where there is no such file. */
  private def stamp(file: Path): Option[Stamp] =
    if Files.isRegularFile(file) then
      tried(Stamp(Files.size(file), Files.getLastModifiedTime(file).toInstant))
    else None

  private def tried[A](read: => A): Option[A] =
    try Some(read)
    catch case _: IOException => None
