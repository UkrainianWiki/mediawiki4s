package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.InputFile.{filled, problem}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Checked, InputFile}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Label
import ua.org.wikimedia.mediawiki4s.tables.{Columns, ReadError, Record, Tsv}

/** By what a payment names its category, whatever that is called. */
opaque type CategoryKey = String

object CategoryKey:

  /** The key of a name without a letter or a digit. */
  private val Nameless = "category"

  /** The key that a cell has. */
  def read(text: String): Option[CategoryKey] = LineKey.read(text).map(_ => text)

  /** A key for the category of this `name` that is not one of those `taken`. */
  def of(name: String, taken: Set[CategoryKey]): CategoryKey =
    LineKey.free(LineKey.bare(name, Nameless), taken)

  extension (key: CategoryKey) def value: String = key

/** What payments are for, whatever line they are on: prizes, postage. */
final case class Category(key: CategoryKey, name: String)

/** The TSV file of a project's categories, `categories.tsv` in the budget's folder. A person may
  * edit it.
  */
object Category:

  val FileName: String = "categories.tsv"

  private val KeyColumn = "key"
  private val NameColumn = "name"

  private val Written = Columns[Category](
    KeptBudget.text(KeyColumn)(_.key.value),
    KeptBudget.text(NameColumn)(_.name)
  )

  /** The columns of the file. */
  val Header: Vector[String] = Written.headers

  /** The file's text. */
  def write(categories: Vector[Category]): String = Tsv.text(Written, categories)

  /** Those that a project without a list is offered, in the language of these `labels`. Their keys
    * are the same in every one.
    */
  def offered(labels: Messages): Vector[Category] =
    Offered.map((key, label) => Category(key, labels(label)))

  private val Offered: Vector[(CategoryKey, Label)] = Vector(
    "prizes" -> Label.CategoryPrizes,
    "souvenirs" -> Label.CategorySouvenirs,
    "travel" -> Label.CategoryTravel,
    "accommodation" -> Label.CategoryAccommodation,
    "food" -> Label.CategoryFood,
    "printing" -> Label.CategoryPrinting,
    "postage" -> Label.CategoryPostage,
    "services" -> Label.CategoryServices,
    "bank-fees" -> Label.CategoryBankFees
  ).map((key, label) => CategoryKey.of(key, Set.empty) -> label)

  /** Whether two of these have one name, in whatever case or spaces. */
  def haveOneName(categories: Vector[Category]): Boolean =
    categories.map(of => PublishedText.name(of.name)).distinct.sizeIs < categories.size

  /** The categories of the file's `bytes`, or every problem of it, which quotes no cell. */
  def read(bytes: Array[Byte]): Checked[Vector[Category]] =
    InputFile
      .kept(Path.of(FileName), bytes, Header, Vector.empty)
      .flatMap(KeptBudget.checked(_, row, givenAgain))

  private def row(record: Record): Checked[Category] =
    val key = filled(record, KeyColumn).flatMap(text =>
      CategoryKey
        .read(text)
        .toRight(problem(record, KeyColumn, "key is letters and digits with hyphens between them"))
    )
    val name = filled(record, NameColumn)
    (key, name) match
      case (Right(of), Right(called)) => Right(Category(of, called))
      case _                          => Left(Vector(key, name).flatMap(_.left.toOption))

  private def givenAgain(kept: InputFile.Kept): Vector[ReadError] =
    Vector(KeyColumn, NameColumn).flatMap { column =>
      kept.records
        .filter(InputFile.cell(_, column).nonEmpty)
        .groupBy(record => PublishedText.name(InputFile.cell(record, column)))
        .values
        .flatMap(_.drop(1))
        .map(problem(_, column, s"another category has this $column"))
    }
