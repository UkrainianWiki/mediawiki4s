package ua.org.wikimedia.mediawiki4s.replicas

import java.lang.reflect.{InvocationHandler, Method, Proxy}
import java.lang.{Boolean as JBoolean, Long as JLong}
import java.math.{BigDecimal, BigInteger}
import java.nio.charset.StandardCharsets.UTF_8
import java.sql.{
  Connection,
  PreparedStatement,
  ResultSet,
  ResultSetMetaData,
  SQLDataException,
  SQLException,
  Types
}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}

import scala.collection.mutable
import scala.reflect.ClassTag

/** A JDBC connection made of proxies. `answers` gives the rows of a prepared text, or throws the
  * `SQLException` that running it throws. A value of a row is a `String`, a `java.lang.Long`, a
  * `BigInteger`, a `java.math.BigDecimal`, a `java.lang.Boolean`, an `Array[Byte]`, an
  * `SQLException`, which reading the value throws, or `FakeJdbc.Null`. The row
  * `FakeJdbc.ends(failure)` makes `next` throw, and `FakeJdbc.endsAfter(run)` makes it run `run`.
  * `failing` names the calls among `abort` and `close` of the connection that throw, after they are
  * recorded. A method that the kit does not know does nothing when it returns nothing, and else
  * throws.
  */
final class FakeJdbc(answers: String => Vector[Vector[AnyRef]], failing: Set[String]):

  def this(answers: String => Vector[Vector[AnyRef]]) = this(answers, Set.empty)

  /** The texts prepared, in order. */
  val prepared: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty

  /** For each statement run, its bound values in the order of their places. */
  val bound: mutable.ArrayBuffer[Vector[AnyRef]] = mutable.ArrayBuffer.empty

  val fetchSizes: mutable.ArrayBuffer[Int] = mutable.ArrayBuffer.empty

  /** The network timeouts set, in milliseconds. */
  val networkTimeouts: mutable.ArrayBuffer[Int] = mutable.ArrayBuffer.empty

  /** The names of the methods that read a value, in the order of the calls. */
  val reads: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty

  /** The calls of `abort` and `close` on the connection, in order. */
  val ended: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty

  val connection: Connection = proxy[Connection]:
    case ("prepareStatement", args)  => statement(args.head.toString)
    case ("abort", _)                => noted("abort")
    case ("close", _)                => noted("close")
    case ("setNetworkTimeout", args) =>
      networkTimeouts += number(args(1))
      FakeJdbc.nothing
    case ("isClosed", _) => Boolean.box(ended.nonEmpty)

  /** A result on its own, before its first row. */
  def result(rows: Vector[Vector[AnyRef]]): ResultSet =
    val width = rows.headOption.fold(0)(_.size)
    val types = Vector.tabulate(width)(column => typeOf(rows.flatMap(_.lift(column))))
    val at = AtomicInteger(-1)
    val absent = AtomicBoolean()
    def read(method: String, args: Vector[AnyRef]): Option[AnyRef] =
      reads += method
      val value = rows(at.get)(number(args.head) - 1)
      value match
        case failure: SQLException => throw failure
        case _                     => absent.set(value == FakeJdbc.Null)
      Option.when(!absent.get)(value)
    val meta = proxy[ResultSetMetaData]:
      case ("getColumnCount", _)   => Int.box(width)
      case ("getColumnType", args) => Int.box(types(number(args.head) - 1))
    proxy[ResultSet]:
      case ("next", _) =>
        rows.lift(at.incrementAndGet()) match
          case Some(Vector(FakeJdbc.End(next))) => next()
          case row                              => Boolean.box(row.nonEmpty)
      case ("getMetaData", _)  => meta
      case ("wasNull", _)      => Boolean.box(absent.get)
      case ("getObject", args) => read("getObject", args).orNull
      case ("getString", args) => read("getString", args).map(string).orNull
      case ("getBytes", args)  => read("getBytes", args).map(bytes).orNull
      case ("getLong", args)   => Long.box(read("getLong", args).fold(0L)(long))

  private def statement(text: String): PreparedStatement =
    prepared += text
    val values = mutable.Map.empty[Int, AnyRef]
    proxy[PreparedStatement]:
      case ("setString" | "setLong" | "setObject", args) =>
        values(number(args.head)) = args(1)
        FakeJdbc.nothing
      case ("setFetchSize", args) =>
        fetchSizes += number(args.head)
        FakeJdbc.nothing
      case ("execute", _) =>
        answers(text): Unit
        Boolean.box(false)
      case ("executeQuery", _) =>
        bound += values.toVector.sortBy((place, _) => place).map((_, value) => value)
        result(answers(text))

  private def noted(call: String): AnyRef =
    ended += call
    if failing(call) then throw SQLException(s"the made-up $call failed")
    FakeJdbc.nothing

  private def number(value: AnyRef): Int = value.toString.toInt

  private def typeOf(column: Vector[AnyRef]): Int =
    column.find(_ != FakeJdbc.Null) match
      case Some(_: JLong | _: BigInteger | _: SQLException) => Types.BIGINT
      case Some(_: BigDecimal)                              => Types.DECIMAL
      case Some(_: Array[Byte])                             => Types.VARBINARY
      case Some(_: JBoolean)                                => Types.BOOLEAN
      case _                                                => Types.VARCHAR

  private def string(value: AnyRef): String = value match
    case array: Array[Byte] => String(array, UTF_8)
    case other              => other.toString

  private def bytes(value: AnyRef): Array[Byte] = value match
    case array: Array[Byte] => array.clone()
    case other              => other.toString.getBytes(UTF_8)

  /** As Connector/J does, a number that no `Long` holds is refused with the value in the message.
    */
  private def long(value: AnyRef): Long = value match
    case flag: JBoolean => if flag then 1L else 0L
    case other          =>
      other.toString.toLongOption
        .getOrElse(throw SQLDataException(s"value '$other' cannot be decoded as Long"))

  private def proxy[A](
      answer: PartialFunction[(String, Vector[AnyRef]), AnyRef]
  )(using tag: ClassTag[A]): A =
    val handler: InvocationHandler = (self: AnyRef, method: Method, args: Array[AnyRef]) =>
      val arguments = Option(args).fold(Vector.empty[AnyRef])(_.toVector)
      answer.applyOrElse(
        (method.getName, arguments),
        _ =>
          method.getName match
            case "toString" => s"fake ${method.getDeclaringClass.getSimpleName}"
            case "hashCode" => Int.box(System.identityHashCode(self))
            case "equals"   => Boolean.box(arguments.headOption.exists(_ eq self))
            case _ if method.getReturnType == Void.TYPE => FakeJdbc.nothing
            case name                                   => throw UnsupportedOperationException(name)
      )
    Proxy
      .newProxyInstance(getClass.getClassLoader, Array(tag.runtimeClass), handler)
      .asInstanceOf[A]

object FakeJdbc:

  private final case class End(next: () => AnyRef)

  /** What stands for a row where the answer breaks off with `failure`. */
  def ends(failure: SQLException): Vector[AnyRef] = Vector(End(() => throw failure))

  /** What stands for a row where the answer ends, after `run`, while the driver asks for more. */
  def endsAfter(run: => Unit): Vector[AnyRef] =
    Vector(End { () =>
      run
      Boolean.box(false)
    })

  /** The `NULL` of a row. */
  val Null: AnyRef = None

  /** What a method that returns nothing answers. */
  private def nothing: AnyRef = Option.empty[AnyRef].orNull
