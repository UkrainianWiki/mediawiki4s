package ua.org.wikimedia.mediawiki4s.query

import java.time.Instant

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.api.ApiResponse

/** Which prop values make the server send a field. */
enum Gate:
  /** Sent whatever is requested; adds no prop value. */
  case Always

  /** Sent when any of these is requested; never empty. */
  case AnyOf(props: Seq[String])

  /** Sent when every one of these is requested (a recent change's kind, read from its ids and its
    * log data); never empty.
    */
  case AllOf(props: Seq[String])

  /** Sent whole when one of each of these is requested (that something of an entry is kept from
    * administrators, which its title, its user and its comment each tell of their own share); never
    * empty, nor is a part.
    */
  case Parts(parts: Seq[Seq[String]])

object Gate:
  def anyOf(prop: String, alternatives: String*): Gate = AnyOf(prop +: alternatives)

  def allOf(prop: String, more: String*): Gate = AllOf(prop +: more)

  def parts(part: Seq[String], more: Seq[String]*): Gate = Parts(part +: more)

/** How a field's value is read from its JSON value. */
trait FieldReader[A]:
  def read(value: ujson.Value): A

  /** The value read, then turned by `f` (a number read as an id). */
  def map[B](f: A => B): FieldReader[B] = value => f(read(value))

private[query] trait LowPriorityFieldReaders:
  given fromUpickle[A](using reader: upickle.default.Reader[A]): FieldReader[A] =
    // without the trace, the failure carries upickle's own message rather than only a JSON path
    value => upickle.default.read[A](value, trace = false)

object FieldReader extends LowPriorityFieldReaders:
  given instant: FieldReader[Instant] = value => Instant.parse(value.str)

  given json: FieldReader[ujson.Value] = value => value

  given vector[A](using reader: FieldReader[A]): FieldReader[Vector[A]] =
    value =>
      value.arr.iterator.zipWithIndex
        .map((item, index) => KeyFailure.row(index)(reader.read(item)))
        .toVector

  given map[A](using reader: FieldReader[A]): FieldReader[Map[String, A]] =
    value => value.obj.iterator.map((key, item) => key -> reader.read(item)).toMap

/** A selection of response fields: the API prop values to send and how to read each field.
  *
  * `N` holds the labels and `V` the types of the selected fields; a decoded row is a named tuple
  * with exactly those fields. Values come only from the DSL in the companion and from `++`, which
  * rejects a label selected twice at compile time.
  */
final class Fields[N <: Tuple, V <: Tuple] private[mediawiki4s] (
    private[mediawiki4s] val specs: Vector[Fields.Spec]
):
  type Row = RowOf[N, V]

  /** The slice row: every cell an `Option`, `None` when the object did not carry the field. */
  type Slice = SliceOf[N, V]

  val labels: Vector[String] = specs.map(_.label)

  /** The prop values to send: each single-prop gate's value, every prop of an all-of gate, and for
    * a gate with alternatives, as for each part of one with parts, its first prop unless one of them
    * is already sent.
    */
  def values: Set[String] =
    // what each gate needs one of
    val needed: Vector[Seq[String]] = specs.map(_.gate).flatMap {
      case Gate.Always       => Seq.empty
      case Gate.AnyOf(props) => Seq(props)
      case Gate.AllOf(props) => props.map(Seq(_))
      case Gate.Parts(parts) => parts
    }
    val definite = needed.collect { case Seq(one) => one }.toSet
    needed.foldLeft(definite)((acc, one) => if one.exists(acc) then acc else acc + one.head)

  def decode(obj: ujson.Obj): Row =
    RowOf.build[N, V](labels, specs.iterator.map(_.read(obj).asInstanceOf[Object]).toArray)

  /** The slice row of `obj`: a cell is `None` when none of its field's keys is present and not
    * `null`, else the field read from `obj`; a computed field, which names no key, is always read.
    * A present key that does not read fails as [[decode]] does.
    */
  def decodeSlice(obj: ujson.Obj): Slice =
    val cells = specs.iterator.map { spec =>
      val carried = spec.keys.isEmpty || spec.keys.exists(key =>
        obj.value.get(key).exists(value => value != ujson.Null)
      )
      Option.when(carried)(spec.read(obj)).asInstanceOf[Object]
    }
    RowOf.build[N, Tuple.Map[V, Option]](labels, cells.toArray)

  /** Decodes the array under `key` of `holder` item by item: an absent or `null` key is empty; a
    * value that is not an array, or an item that is not an object, fails naming the key.
    */
  def decodeArray(holder: ujson.Value, key: String): Vector[Row] =
    holder.obj.get(key) match
      case None | Some(ujson.Null) => Vector.empty
      case Some(ujson.Arr(items))  =>
        items.iterator.map {
          case item: ujson.Obj => decode(item)
          case other => throw IllegalArgumentException(s"$key: not an object: ${show(other)}")
        }.toVector
      case Some(other) => throw IllegalArgumentException(s"$key is not an array: ${show(other)}")

  /** A value as an error message shows it. */
  private def show(value: ujson.Value): String = ApiResponse.shown(value)

  def ++[N2 <: Tuple, V2 <: Tuple](that: Fields[N2, V2])(using
      Fields.Distinct[N, N2]
  ): Fields[Tuple.Concat[N, N2], Tuple.Concat[V, V2]] =
    new Fields(specs ++ that.specs)

  override def toString: String = labels.mkString("Fields(", ", ", ")")

object Fields:

  /** One selected field: its label, gate, how it is read from the object holding it, the keys it
    * reads (none for a computed field), which [[Fields.decodeSlice]] looks for, and the kind of the
    * value ([[ValueKind]]; `None` for a value of no kind, a flag and a computed field): that of the
    * first key when it reads several (a user's `user`, then its flags).
    */
  private[mediawiki4s] final case class Spec(
      label: String,
      gate: Gate,
      read: ujson.Obj => Any,
      keys: Vector[String],
      kind: Option[String]
  )

  /** Evidence that no label of `A` is in `B`.
    *
    * It is decided only for known labels: a generic method whose row labels are a type parameter
    * declares the evidence it needs, `(using Fields.Distinct[N, M])`, and its callers are checked.
    */
  sealed trait Distinct[A <: Tuple, B <: Tuple]

  object Distinct:
    private val instance = new Distinct[EmptyTuple, EmptyTuple] {}
    type Common[A <: Tuple, B <: Tuple] = Tuple.Filter[A, [x] =>> Tuple.Contains[B, x]]
    type FirstCommon[A <: Tuple, B <: Tuple] = Common[A, B] match
      case h *: t => h
    inline given distinct[A <: Tuple, B <: Tuple]: Distinct[A, B] =
      compiletime.summonFrom {
        case _: (Tuple.Disjoint[A, B] =:= true) => instance.asInstanceOf[Distinct[A, B]]
        case _                                  =>
          // no common label can be named when a label tuple is abstract
          inline compiletime.constValueOpt[FirstCommon[A, B]] match
            case Some(_) =>
              compiletime.error(
                "selected twice: " + compiletime.constValue[FirstCommon[A, B]] +
                  ". A field or prop may be selected once."
              )
            case None =>
              compiletime.error(
                "cannot check that fields are selected once for an abstract row type: " +
                  "declare (using Fields.Distinct[N, M]) on the generic method, " +
                  "with N and M as your method names them."
              )
      }

  /** Members every named tuple has: a field with such a label would compile on a row that lacks it.
    */
  val Reserved: Set[String] = Set(
    "toTuple",
    "size",
    "apply",
    "head",
    "tail",
    "last",
    "init",
    "take",
    "drop",
    "splitAt",
    "map",
    "reverse",
    "zip",
    "toList",
    "toArray",
    "toIArray",
    "toSeqMap"
  )

  val empty: Fields[EmptyTuple, EmptyTuple] = new Fields(Vector.empty)

  /** A field the server always sends; an absent or `null` key fails the decoding. */
  def required[A]: Define[A, A] = new Define(readRequired)

  /** A field the server may omit: `None` for an absent or `null` key. */
  def optional[A]: Define[A, Option[A]] = new Define(readOptional)

  /** An id for which MediaWiki sends 0 to mean "none" (a page creation's `parentid`, an anonymous
    * edit's `userid`): `None` for an absent or `null` key and for 0.
    */
  def optionalId[A](using id: IdNumber[A]): Define[A, Option[A]] =
    new Define((label, key, reader) =>
      obj => readOptional(label, key, reader)(obj).filter(value => id.number(value) != 0L)
    )

  /** A presence flag: `true` when the key is present and neither `false` nor `null`. */
  def flag(
      label: String & Singleton,
      gate: Gate
  ): Fields[label.type *: EmptyTuple, Boolean *: EmptyTuple] =
    flag(label, gate, label)

  def flag(
      label: String & Singleton,
      gate: Gate,
      key: String
  ): Fields[label.type *: EmptyTuple, Boolean *: EmptyTuple] =
    single(label, gate, readFlag(key), Vector(key), None)

  /** A field read by `read` from the whole object; it names no key, so a slice always reads it. */
  def computed[T](label: String & Singleton, gate: Gate)(
      read: ujson.Obj => T
  ): Fields[label.type *: EmptyTuple, T *: EmptyTuple] =
    single(label, gate, obj => reading(s"field $label")(read(obj)), Vector.empty, None)

  /** A field read by `read` from the whole object that names the keys it reads, so a slice reads it
    * when one of them is present and not null ([[decodeSlice]]); `read` names the field and the key
    * in its own failures. Its value has no kind ([[ValueKind]]), so the response checks see no
    * single key of it.
    */
  private[mediawiki4s] def keyed[T](label: String & Singleton, gate: Gate, keys: Vector[String])(
      read: ujson.Obj => T
  ): Fields[label.type *: EmptyTuple, T *: EmptyTuple] =
    single(label, gate, read, keys, None)

  /** As the other, for a value of `kind` whose text is the first of `keys`: a user read from its
    * name and the flags or the id beside it.
    */
  private[mediawiki4s] def keyed[T](
      label: String & Singleton,
      gate: Gate,
      keys: Vector[String],
      kind: ValueKind[?]
  )(read: ujson.Obj => T): Fields[label.type *: EmptyTuple, T *: EmptyTuple] =
    single(label, gate, read, keys, kind.name)

  /** The definition of a field of one kind: how a value of `A` read from a key becomes a cell of
    * `T`.
    *
    * The label's type is the singleton type of the label argument (`label.type`) rather than a type
    * parameter: a type parameter that occurs only invariantly in the result stays uninstantiated
    * until the enclosing expression is typed, and a field selected right away on such a row, as in
    * `Fields.optional[String]("user").decode(obj).user`, then fails with "Malformed NamedTuple".
    */
  final class Define[A, T] private[Fields] (
      reading: (String, String, FieldReader[A]) => ujson.Obj => T
  ):
    /** The gate and the key are the label. */
    def apply(label: String & Singleton)(using
        FieldReader[A]
    )(using ValueKind[A]): Fields[label.type *: EmptyTuple, T *: EmptyTuple] =
      apply(label, Gate.anyOf(label), label)

    /** The key is the label. */
    def apply(label: String & Singleton, gate: Gate)(using
        FieldReader[A]
    )(using ValueKind[A]): Fields[label.type *: EmptyTuple, T *: EmptyTuple] =
      apply(label, gate, label)

    /** The kind of the value is a `using` clause of its own, so a reader given explicitly (`(using
      * BindingSupport.wholeNumber.map(PageId(_)))`) leaves it summoned.
      */
    def apply(label: String & Singleton, gate: Gate, key: String)(using
        reader: FieldReader[A]
    )(using kind: ValueKind[A]): Fields[label.type *: EmptyTuple, T *: EmptyTuple] =
      single(label, gate, reading(label, key, reader), Vector(key), kind.name)

  private def readRequired[A](label: String, key: String, reader: FieldReader[A])(
      obj: ujson.Obj
  ): A =
    obj.value.get(key) match
      case None | Some(ujson.Null) =>
        throw new NoSuchElementException(s"field $label: key $key is absent")
      case Some(value) => read(label, key, reader, value)

  private def readOptional[A](label: String, key: String, reader: FieldReader[A])(
      obj: ujson.Obj
  ): Option[A] =
    obj.value.get(key) match
      case None | Some(ujson.Null) => None
      case Some(value)             => Some(read(label, key, reader, value))

  private def read[A](label: String, key: String, reader: FieldReader[A], value: ujson.Value): A =
    reading(s"field $label: key $key")(KeyFailure.within(key)(reader.read(value)))

  /** Runs `read`; a failure becomes an `IllegalArgumentException` that names the field, but for a
    * [[KeyFailure]], which names its place itself.
    */
  private def reading[A](field: String)(read: => A): A =
    try read
    catch
      case failure: KeyFailure => throw failure
      case NonFatal(cause)     =>
        throw IllegalArgumentException(s"$field: $cause", cause)

  private def readFlag(key: String)(obj: ujson.Obj): Boolean =
    obj.value.get(key) match
      case None | Some(ujson.Null) | Some(ujson.False) => false
      case Some(_)                                     => true

  private def single[N <: Tuple, T](
      label: String,
      gate: Gate,
      read: ujson.Obj => T,
      keys: Vector[String],
      kind: Option[String]
  ): Fields[N, T *: EmptyTuple] =
    if Reserved(label) then
      throw IllegalArgumentException(
        s"$label is a member of every named tuple; give the field another label"
      )
    gate match
      case Gate.AnyOf(props) if props.isEmpty =>
        throw IllegalArgumentException(s"field $label: a gate needs at least one prop value")
      case Gate.AllOf(props) if props.isEmpty =>
        throw IllegalArgumentException(s"field $label: a gate needs at least one prop value")
      case Gate.Parts(parts) if parts.isEmpty || parts.exists(_.isEmpty) =>
        throw IllegalArgumentException(s"field $label: a gate needs at least one prop value")
      case _ => ()
    new Fields(Vector(Spec(label, gate, read, keys, kind)))
