package ua.org.wikimedia.mediawiki4s.query

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.api.ApiResponse

/** A key of an answer that a hand-written decoder reads, with the type read from it: what a field
  * is to a selection ([[Fields]]).
  *
  * A binding object declares its keys as members of its own, `private[mediawiki4s]`, a model that
  * bindings read in its `keys`, and core's test `IdKeyCheck` holds each to `id-keys.tsv` by its
  * [[path]] and its [[kind]], as it holds the fields. A failure to read is a [[KeyFailure]], an
  * `IllegalArgumentException` with the whole path and the row. A title, a name or a user is read
  * from a JSON string only.
  *
  * @param path
  *   the key's place in the answer object, as `id-keys.tsv` writes it: `[]` after a key for the
  *   elements of its array, `*` for the values of an object whose keys vary (`merged[].id`)
  * @param kind
  *   what the value is, by [[ValueKind]]
  */
private[mediawiki4s] final class DeclaredKey[A] private (
    val path: String,
    reader: FieldReader[A],
    val kind: Option[String]
):

  /** The last part of the path, without `[]`: the key in the object that holds it, which is the
    * object the reads below take.
    */
  val key: String = path.drop(path.lastIndexOf('.') + 1).stripSuffix(DeclaredKey.Elements)

  private val isText = kind.exists(name => ValueKind.TitleNames(name) || ValueKind.UserNames(name))

  /** The value; an absent or `null` key fails. */
  def required(obj: ujson.Obj): A =
    optional(obj).getOrElse(
      throw KeyFailure.absent(path, ApiResponse.shown(obj))
    )

  /** The value, `None` for an absent or `null` key. */
  def optional(obj: ujson.Obj): Option[A] =
    obj.value.get(key) match
      case None | Some(ujson.Null) => None
      case Some(value)             => Some(read(value, obj))

  /** An id for which the wiki sends 0 to mean none: `None` for 0 too. */
  def optionalId(obj: ujson.Obj)(using id: IdNumber[A]): Option[A] =
    optional(obj).filter(value => id.number(value) != 0L)

  /** A value taken out of its object already: an element of the array of a path ending in `[]`. */
  def read(value: ujson.Value): A = read(value, value)

  /** The value, a failure showing `row`, which holds it. */
  private def read(value: ujson.Value, row: ujson.Value): A =
    try
      // upickle's reader of a text takes a number and a boolean too
      if isText && value.strOpt.isEmpty then
        throw IllegalArgumentException(s"not a string: ${ApiResponse.shown(value)}")
      reader.read(value)
    catch case NonFatal(cause) => throw KeyFailure.mistyped(path, cause, ApiResponse.shown(row))

  /** The same key at its place in a larger answer: `title` at `links[]` is `links[].title`. */
  def at(prefix: String): DeclaredKey[A] = new DeclaredKey(s"$prefix.$path", reader, kind)

  override def toString: String = s"DeclaredKey($path, ${kind.getOrElse("no kind")})"

private[mediawiki4s] object DeclaredKey:

  private val Elements = "[]"

  /** The kind is a `using` clause of its own, so a reader given explicitly (`(using
    * BindingSupport.wholeNumber.map(PageId(_)))`) leaves it summoned.
    */
  def apply[A](path: String)(using
      reader: FieldReader[A]
  )(using
      kind: ValueKind[A]
  ): DeclaredKey[A] = new DeclaredKey(path, reader, kind.name)
