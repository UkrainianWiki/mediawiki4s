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

  private def fields: Vector[String] = labels.productIterator.map(_.toString).toVector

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
    val called = names.checked(fields)
    made(fields.zipWithIndex.map: (field, n) =>
      readerOf(n)
        .toRight(FieldError(field, None, "no reader"))
        .flatMap: reader =>
          val name = called.getOrElse(field, field)
          one(name, source.field(name), reader))

  /** The fields that `names` has, where `source` has a value for them; `before` has the others. */
  @publicInBinary private[wikitext] def over(
      source: Fields,
      before: Product,
      names: FieldNames
  ): Either[FieldErrors, A] =
    val called = names.checked(fields)
    val unread = fields.indices.filter(n => called.contains(fields(n)) && readerOf(n).isEmpty)
    require(
      unread.isEmpty,
      s"there is no FieldReader for the type of the field: ${unread.map(fields).mkString(", ")}"
    )
    made(fields.indices.toVector.map: n =>
      val told = for
        name <- called.get(fields(n))
        value <- source.field(name)
        reader <- readerOf(n)
      yield one(name, Some(value), reader)
      told.getOrElse(Right(before.productElement(n))))

  private def one(
      name: String,
      value: Option[FieldValue],
      reader: FieldReader[?]
  ): Either[FieldError, Any] =
    reader.read(value).left.map(reason => FieldError(name, value.map(_.shown), reason))

  private def made(fields: Vector[Either[FieldError, Any]]): Either[FieldErrors, A] =
    val (errors, values) = fields.partitionMap(identity)
    if errors.isEmpty then Right(make(Tuple.fromArray(values.toArray)))
    else Left(FieldErrors(errors))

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
