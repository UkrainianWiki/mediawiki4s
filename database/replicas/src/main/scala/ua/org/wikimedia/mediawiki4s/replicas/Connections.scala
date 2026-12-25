package ua.org.wikimedia.mediawiki4s.replicas

import java.io.PrintWriter
import java.sql.{
  Connection,
  PreparedStatement,
  ResultSet,
  SQLException,
  SQLFeatureNotSupportedException
}
import java.util.Properties
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Logger
import javax.sql.DataSource

import scala.annotation.tailrec
import scala.util.control.NonFatal

import org.mariadb.jdbc.Driver
import ua.org.wikimedia.mediawiki4s.dumps.RowView

/** What a session is told before its first query. */
private[replicas] final case class Settings(seconds: Option[Long], readOnly: Boolean):

  /** The statements that set it, in order. */
  def statements: Vector[String] =
    Vector(
      "SET NAMES utf8mb4",
      s"SET SESSION time_zone = '+00:00', net_write_timeout = ${Settings.WriteTimeout}"
    ) ++
      Option.when(readOnly)("SET SESSION TRANSACTION READ ONLY") ++
      seconds.map(limit => s"SET SESSION max_statement_time = $limit")

private[replicas] object Settings:

  /** How long, in seconds, the server waits for a caller that does not read. */
  private val WriteTimeout = 600

/** The connections of lookups: one for each, opened for it and ended with it, and no more at once
  * than there are `permits`. A lookup inside another on the same thread takes no permit, since
  * threads that each hold one could else wait for each other for ever.
  */
private[replicas] final class Connections(permits: Semaphore, open: Address => Connection):

  /** How many lookups the thread is inside of. */
  private val depth: ThreadLocal[Int] = ThreadLocal.withInitial(() => 0)

  /** Runs `f` over a session of its own at `address`, whose queries the server stops after
    * `seconds`. When `f` fails or leaves an answer unread the connection is aborted, and the
    * statement is left open, since closing it would read the rest.
    *
    * @throws ReplicaError
    *   when the server cannot be reached or refuses
    * @throws InterruptedException
    *   when the thread was interrupted, whose flag is then cleared
    */
  def use[A](address: Address, seconds: Option[Long])(f: Session => A): A =
    val outer = depth.get
    if outer == 0 then permits.acquire()
    depth.set(outer + 1)
    try over(address, seconds)(f)
    finally
      if outer == 0 then
        depth.remove()
        permits.release()
      else depth.set(outer)

  /** The connections of a caller's own SQL, which take no permit. */
  def dataSource(address: Address, seconds: Option[Long]): DataSource =
    Connections.dataSource(open, address, Settings(seconds, readOnly = true))

  private def over[A](address: Address, seconds: Option[Long])(f: Session => A): A =
    val connection = Connections.opened(open, address, Settings(seconds, readOnly = true)):
      (e, about) => Connections.failure(e, about, address, started = false)
    val session = Session(connection, address)
    val result =
      try f(session)
      catch
        case failure: Throwable =>
          Connections.abort(connection)
          throw failure
    if session.isRead then Connections.quietly(connection.close())
    else Connections.abort(connection)
    result

private[replicas] object Connections:

  private val Login = "the login"
  private val SetUp = "the session's settings"

  /** Connections of which at most `limit` are open at once. */
  def apply(limit: Int, open: Address => Connection): Connections =
    require(limit > 0, "at least one connection has to be allowed")
    new Connections(Semaphore(limit, true), open)

  /** The JDBC address, which does not hold the account. The replicas refuse TLS, and a `tinyint(1)`
    * is a number here.
    */
  def url(address: Address): String =
    s"jdbc:mariadb://${address.server}/${address.database}" +
      "?sslMode=disable&connectTimeout=10000&tinyInt1isBit=false"

  /** Opens connections with MariaDB's driver. */
  def driver(account: DbAccount): Address => Connection = address =>
    val properties = Properties()
    properties.setProperty("user", account.user): Unit
    properties.setProperty("password", account.password): Unit
    Driver().connect(url(address), properties)

  /** A source of connections with `settings`, which the caller closes. Its failures are
    * `SQLException`s, as JDBC's users expect, with the server's code and state and the
    * [[ReplicaError]] as the cause, and without the driver's message.
    */
  def dataSource(open: Address => Connection, address: Address, settings: Settings): DataSource =
    dataSource(open, address, settings, s"${address.server}/${address.database}")

  /** As the other, with a text to show in place of the database's name, which may hold the
    * account's.
    */
  def dataSource(
      open: Address => Connection,
      address: Address,
      settings: Settings,
      shown: String
  ): DataSource =
    SettledDataSource(
      shown,
      () =>
        opened(open, address, settings): (e, about) =>
          failure(e, about, address, started = false) match
            case error: ReplicaError =>
              SQLException(error.getMessage, e.getSQLState, e.getErrorCode, error)
            case other => other
    )

  /** A connection with `settings`. One that cannot be set up is aborted. `failed` gives what is
    * thrown for the driver's failure of what its second argument says.
    */
  private def opened(open: Address => Connection, address: Address, settings: Settings)(
      failed: (SQLException, String) => Throwable
  ): Connection =
    val connection =
      try open(address)
      catch case e: SQLException => throw failed(e, Login)
    try settings.statements.foreach(run(connection, _))
    catch
      case e: Throwable =>
        val failure = e match
          case sql: SQLException => failed(sql, SetUp)
          case other             => other
        abort(connection)
        throw failure
    connection

  private def run(connection: Connection, text: String): Unit =
    val statement = connection.prepareStatement(text)
    statement.execute(): Unit
    statement.close()

  /** What the driver's failure `e` is to the caller. When the thread was interrupted that is an
    * `InterruptedException`, and the thread's flag is cleared, as the dumps' readers do.
    */
  def failure(e: SQLException, about: String, address: Address, started: Boolean): Throwable =
    if Thread.interrupted() then InterruptedException()
    else ReplicaError.of(e, about, address.server, started)

  /** Ends the connection without reading what is left of an answer. The driver needs an executor
    * but gives it nothing to do; JDBC lets another driver hand it the closing, which then happens
    * on this thread, before the permit is given back.
    */
  private def abort(connection: Connection): Unit = quietly(connection.abort(_.run()))

  /** Ends something whose failure changes nothing: the answer is there, or a failure before it is
    * the one to tell.
    */
  def quietly(end: => Unit): Unit =
    try end
    catch case NonFatal(_) => ()

/** One connection's queries, one after another, each read before the next is asked. */
private[replicas] final class Session(connection: Connection, address: Address):

  private val read = AtomicBoolean(true)

  /** Whether the last answer was read to its end. */
  private[replicas] def isRead: Boolean = read.get

  /** Asks `sql` and gives each row to `use` until it answers `false`; how many rows it gave. A row
    * is valid only during its call. `about` says in an error what was asked. A failure of `use`
    * passes as it is.
    *
    * @throws InterruptedException
    *   when the thread was interrupted, also when the query succeeds, since the driver does not
    *   look at it on a platform thread; the flag is cleared and no further row given
    */
  def rows(sql: Sql, about: String)(use: RowView => Boolean): Long =
    read.set(false)
    val statement = asking(about)(prepared(sql))
    val answer = asking(about)(statement.executeQuery())
    val row = ResultRow(answer, Connections.failure(_, about, address, started = true))
    @tailrec
    def loop(count: Long): Long =
      if !hasNext(answer, about) then
        read.set(true)
        Connections.quietly(statement.close())
        count
      else if use(row) then loop(count + 1)
      else count + 1
    loop(0)

  /** Every row of `sql`, each as `row` gives it. */
  def all[A](sql: Sql, about: String)(row: RowView => A): Vector[A] =
    val found = Vector.newBuilder[A]
    rows(sql, about) { read =>
      found += row(read)
      true
    }: Unit
    found.result()

  private def prepared(sql: Sql): PreparedStatement =
    val statement = connection.prepareStatement(sql.text)
    statement.setFetchSize(Session.FetchSize)
    sql.values.zipWithIndex.foreach { (value, index) =>
      value match
        case text: String => statement.setString(index + 1, text)
        case number: Long => statement.setLong(index + 1, number)
    }
    statement

  /** Moves to the next row. The thread's interrupt is looked for before, so that no more rows are
    * fetched after one, and after, since the fetch may have waited for the server.
    */
  private def hasNext(answer: ResultSet, about: String): Boolean =
    checkInterrupt()
    val more = asking(about)(answer.next())
    checkInterrupt()
    more

  private def checkInterrupt(): Unit =
    if Thread.interrupted() then throw InterruptedException()

  /** The connection is open and set up here, so one that ends is lost, whether or not a row came.
    */
  private def asking[A](about: String)(ask: => A): A =
    try ask
    catch case e: SQLException => throw Connections.failure(e, about, address, started = true)

private[replicas] object Session:

  /** How many rows are held at a time, so an answer never is as a whole. */
  private val FetchSize = 1000

/** Gives what `open` opens. Its text is `name` alone. */
private final class SettledDataSource(name: String, open: () => Connection) extends DataSource:

  def getConnection: Connection = open()

  /** Not supported: the account is the source's own. */
  def getConnection(user: String, password: String): Connection =
    throw SQLFeatureNotSupportedException("the account of the connections is fixed")

  def getLogWriter: PrintWriter = Option.empty[PrintWriter].orNull

  def setLogWriter(out: PrintWriter): Unit = ()

  def getLoginTimeout: Int = 0

  def setLoginTimeout(seconds: Int): Unit = ()

  def getParentLogger: Logger =
    throw SQLFeatureNotSupportedException("the driver has no parent logger")

  def isWrapperFor(kind: Class[?]): Boolean = kind.isInstance(this)

  def unwrap[A](kind: Class[A]): A =
    if isWrapperFor(kind) then kind.cast(this)
    else throw SQLException("the data source wraps nothing")

  override def toString: String = s"DataSource($name)"
