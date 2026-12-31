package ua.org.wikimedia.mediawiki4s.wikitext

import scala.NamedTuple.{AnyNamedTuple, DropNames, Names}
import scala.annotation.publicInBinary
import scala.compiletime.{constValueTuple, summonAll}
import scala.deriving.Mirror

/** What the compiler tells of a type `A`: the names of its fields, their readers and how a value is
  * made of them. The code of [[Fields]] that is written where it is called makes one; no one else
  * can. All the reading is here, once.
  */
final class FieldPlan[A] @publicInBinary private[wikitext] (
    labels: Tuple,
    readers: Tuple,
    make: Product => A
):

  private val size = labels.productArity

  private def label(n: Int): String = labels.productElement(n).toString

  /** `None` for a field without one. */
  private def readerOf(n: Int): Option[FieldReader[?]] = readers.productElement(n) match
    case reader: FieldReader[?] => Some(reader)
    case found: FoundReader[?]  => found.reader
    case _                      => None

  /** Every field, from the parameter or the column of its name. */
  @publicInBinary private[wikitext] def read(
      source: Fields,
      names: FieldNames
  ): Either[FieldErrors, A] =
    val called = calledBy(names)
    made: n =>
      readerOf(n)
        .toRight(FieldError(label(n), None, "no reader"))
        .flatMap: reader =>
          val name = called(n).getOrElse(label(n))
          one(name, source.field(name), reader).left.map: error =>
            val isLacking = error.reason == FieldReader.NoValue && !source.has(name)
            if isLacking then error.copy(reason = source.lacking) else error

  /** The fields that `names` has, where `source` has a value for them; `before` has the others. */
  @publicInBinary private[wikitext] def over(
      source: Fields,
      before: Product,
      names: FieldNames
  ): Either[FieldErrors, A] =
    require(names.pairs.nonEmpty, "no names are given, so nothing would be read")
    val called = calledBy(names)
    val unread = called.indices.filter(n => called(n).isDefined && readerOf(n).isEmpty)
    require(
      unread.isEmpty,
      s"there is no FieldReader for the type of the field: ${unread.map(label).mkString(", ")}"
    )
    made: n =>
      val told = for
        name <- called(n)
        value <- source.field(name)
        reader <- readerOf(n)
      yield one(name, Some(value), reader)
      told.getOrElse(Right(before.productElement(n)))

  /** The name that `names` has for each field; refused when it has one for what is no field. */
  private def calledBy(names: FieldNames): Vector[Option[String]] =
    names.checked(Vector.tabulate(size)(label))

  private def one(
      name: String,
      value: Option[FieldValue],
      reader: FieldReader[?]
  ): Either[FieldError, Any] =
    reader.read(value).left.map(reason => FieldError(name, value.map(_.told), reason))

  /** The value of the fields, each by its number. A page's rows are many, so this is a loop that
    * makes nothing but the values.
    */
  private def made(field: Int => Either[FieldError, Any]): Either[FieldErrors, A] =
    val values = new Array[Any](size)
    val errors = Vector.newBuilder[FieldError]
    for n <- 0 until size do
      field(n) match
        case Right(value) => values(n) = value
        case Left(error)  => errors += error
    val found = errors.result()
    if found.isEmpty then Right(make(Tuple.fromArray(values))) else Left(FieldErrors(found))

object FieldPlan:

  private[wikitext] inline def ofTuple[A <: AnyNamedTuple]: FieldPlan[A] =
    FieldPlan[A](
      constValueTuple[Names[A]],
      summonAll[Tuple.Map[DropNames[A], FieldReader]],
      _.asInstanceOf[A]
    )

  private[wikitext] inline def ofClass[A <: Product](using
      mirror: Mirror.ProductOf[A]
  ): FieldPlan[A] =
    FieldPlan[A](
      constValueTuple[mirror.MirroredElemLabels],
      summonAll[Tuple.Map[mirror.MirroredElemTypes, FieldReader]],
      mirror.fromProduct(_)
    )

  /** Of a class whose fields need no reader, but for those that are read. */
  private[wikitext] inline def ofSome[A <: Product](using
      mirror: Mirror.ProductOf[A]
  ): FieldPlan[A] =
    FieldPlan[A](
      constValueTuple[mirror.MirroredElemLabels],
      summonAll[Tuple.Map[mirror.MirroredElemTypes, FoundReader]],
      mirror.fromProduct(_)
    )

/** The reader of a type, if it has one; the compiler finds it for the code of [[Fields.over]]. */
final class FoundReader[A] private[wikitext] (private[wikitext] val reader: Option[FieldReader[A]])

object FoundReader extends NoReader:

  given [A] => (reader: FieldReader[A]) => FoundReader[A] = FoundReader(Some(reader))

/** What is taken for a type when it has no reader. */
sealed trait NoReader:

  given [A] => FoundReader[A] = FoundReader(None)
