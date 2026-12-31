package ua.org.wikimedia.mediawiki4s.wikitext

import scala.NamedTuple.AnyNamedTuple
import scala.collection.immutable.VectorMap
import scala.deriving.Mirror

/** Texts by names, which are read into a named tuple or a class: the parameters of a
  * [[TemplateCall]] or a row of a table, a [[TableRecord]].
  * {{{
  * for row <- call.as[(name: String, area: Option[BigDecimal])]
  * yield row.name
  *
  * call.to[Site](FieldNames("id" -> "ID", "photo" -> "фото"))
  * }}}
  * The type tells which fields there are, and a [[FieldReader]] for the type of each makes it from
  * the text. A parameter that is absent, empty or only blanks has no value: `None` for an `Option`,
  * for any other type an error, also where the class has a default value, which is not looked at.
  * [[FieldErrors]] has every field that could not be read. The names are those of the fields, or as
  * [[FieldNames]] tells; a parameter without a name has its number.
  *
  * The text of a parameter is what [[TemplateCall.value]] gives, links and calls as they are
  * written, and that of a cell its [[TableCell.words]].
  *
  * A class that refuses a value in its constructor, as with `require`, throws out of [[to]] and
  * [[over]]. A private constructor does not keep them from making one, as with any `Mirror`.
  *
  * Only the library implements this trait.
  */
trait Fields:

  /** What there is for `name`, `None` where that is nothing. */
  private[wikitext] def field(name: String): Option[FieldValue]

  /** Whether the page has a parameter or a column of that name, empty or not. */
  private[wikitext] def has(name: String): Boolean

  /** Why there is no value for a name that it does not have. */
  private[wikitext] def lacking: String

  /** The names for which there may be a value, in the order of the text. */
  private[wikitext] def fieldNames: Iterable[String]

  /** A named tuple, each field by its own name. */
  inline def as[A <: AnyNamedTuple]: Either[FieldErrors, A] = as[A](FieldNames.Same)

  /** A named tuple by the wiki's names. Names for what is no field are refused with an
    * `IllegalArgumentException`, and so is a field told twice.
    */
  inline def as[A <: AnyNamedTuple](names: FieldNames): Either[FieldErrors, A] =
    FieldPlan.ofTuple[A].read(this, names)

  /** A case class, each field by its own name. */
  inline def to[A <: Product](using Mirror.ProductOf[A]): Either[FieldErrors, A] =
    to[A](FieldNames.Same)

  /** A case class by the wiki's names, which are refused as in [[as]]. */
  inline def to[A <: Product](names: FieldNames)(using
      Mirror.ProductOf[A]
  ): Either[FieldErrors, A] =
    FieldPlan.ofClass[A].read(this, names)

  /** `value` with the fields that `names` has as the page tells them. Every other field keeps its
    * value, also when there is a parameter of its name, and so does one for which the page has
    * nothing. So only the fields in `names` need a [[FieldReader]]: a name for another is refused
    * with an `IllegalArgumentException`, as those that [[as]] refuses, and so are `names` without
    * any.
    */
  inline def over[A <: Product](value: A, names: FieldNames)(using
      Mirror.ProductOf[A]
  ): Either[FieldErrors, A] =
    FieldPlan.ofSome[A].over(this, value, names)

  /** The texts that `names` has no field for, by the wiki's names and in the order of the text,
    * without those that are empty. A field that is read by its own name is not in `names`, so its
    * text is given too. A cell without words that is not empty, as one with a picture only, is
    * given by its source.
    */
  def others(names: FieldNames): Map[String, String] =
    val named = names.byField.values.toSet
    val rest = for
      name <- fieldNames.iterator
      if !named(name)
      value <- field(name)
    yield name -> value.shown
    rest.to(VectorMap)
