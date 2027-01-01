package ua.org.wikimedia.mediawiki4s.replicas

import java.io.PrintWriter
import java.nio.file.{Files, Path}
import java.sql.{
  Connection,
  PreparedStatement,
  ResultSet,
  SQLException,
  SQLFeatureNotSupportedException
}
import java.util.Properties
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}
import java.util.concurrent.{Semaphore, TimeUnit}
import java.util.logging.Logger
import javax.sql.DataSource

import scala.annotation.tailrec
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.util.control.NonFatal

import org.mariadb.jdbc.Driver
import ua.org.wikimedia.mediawiki4s.dumps.RowView

/** What a session is told before its first query. When its queries are stopped after `seconds`, the
  * driver waits `margin` longer for the server and then takes the connection as dead.
  */
private[replicas] final case class Settings(
    seconds: Option[Long],
    readOnly: Boolean,
    margin: FiniteDuration
):

  /** How long, in milliseconds, one read may wait for the server. A caller that is slow to take
    * rows does not count, since nothing is read meanwhile.
    */
  def readTimeout: Option[Int] = seconds.map: limit =>
    (TimeUnit.SECONDS.toMillis(limit) + margin.toMillis).min(Int.MaxValue).toInt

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

  /** How much longer than a query's time limit its answer is waited for: enough for the server to
    * stop the query and say so, over a slow network too.
    */
  private val Margin = 30.seconds

  def apply(seconds: Option[Long], readOnly: Boolean): Settings =
    Settings(seconds, readOnly, Margin)

/** Opens a connection to an address, waiting for the server no longer than the time given: for the
  * connecting, and then for each answer until the login is done.
  */
private[replicas] type Open = (Address, FiniteDuration) => Connection

/** The connections of lookups: one for each, opened for it and ended with it, and no more at once
  * than there are `permits`. A lookup inside another on the same thread takes no permit, since
  * threads that each hold one could else wait for each other for ever. `settings` gives those of a
  * session whose queries are stopped after so many seconds.
  */
private[replicas] final class Connections(
    permits: Semaphore,
    open: Open,
    settings: Option[Long] => Settings
):

  def this(permits: Semaphore, open: Open) = this(permits, open, Settings(_, readOnly = true))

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
    Connections.dataSource(open, address, settings(seconds))

  private def over[A](address: Address, seconds: Option[Long])(f: Session => A): A =
    val connection = Connections.opened(
      open(_, Connections.LoginWait),
      address,
      settings(seconds)
    ): (e, about) =>
      Connections.failure(e, about, address, started = false)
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

  /** How long a server is waited for unless a data source says less. */
  private val LoginWait = 10.seconds

  private val Login = "the login"
  private val SetUp = "the session's settings"

  /** Connections of which at most `limit` are open at once. */
  def apply(limit: Int, open: Open): Connections =
    require(limit > 0, "at least one connection has to be allowed")
    new Connections(Semaphore(limit, true), open)

  /** The JDBC address, which does not hold the account. A `tinyint(1)` is a number here. */
  def url(address: Address, tls: Tls, wait: FiniteDuration): String =
    val mode = tls match
      case Tls.Off      => "disable"
      case Tls.Verified => "verify-full"
    s"jdbc:mariadb://${address.server}/${address.database}" +
      s"?sslMode=$mode&connectTimeout=${wait.toMillis}&tinyInt1isBit=false"

  /** Opens connections with MariaDB's driver. */
  def driver(account: DbAccount, tls: Tls): Open =
    (address, wait) => driver(account, tls, sys.props.toMap)(address, wait)

  /** As the other, with the JVM's properties given. */
  def driver(account: DbAccount, tls: Tls, jvm: Map[String, String]): Open = (address, wait) =>
    val properties = Properties()
    if tls == Tls.Verified then
      trustStore(jvm).foreach((name, value) => properties.setProperty(name, value))
    properties.setProperty("user", account.user): Unit
    properties.setProperty("password", account.password): Unit
    Driver().connect(url(address, tls, wait), properties)

  /** The driver's settings for the trust store that the JVM uses, given the JVM's `properties`.
    * Without a named store the driver uses the same one but accepts a certificate that is not in
    * it, to check it after the login by the password, which it may by then have sent in clear to
    * whoever answered. So a store is always named, and the driver's way without one is turned off.
    *
    * An empty name is no name, for the driver and the JVM alike: the JVM's own store is used. An
    * empty password or type is passed on, and the driver takes it as not set: no password, as for
    * the JVM, and the JVM's default type, where the JVM itself would refuse the store.
    */
  def trustStore(properties: Map[String, String]): Map[String, String] =
    val security = Path.of(properties.getOrElse("java.home", ""), "lib", "security")
    val local = security.resolve("jssecacerts")
    val stock = if Files.exists(local) then local else security.resolve("cacerts")
    val named = properties.get("javax.net.ssl.trustStore").filter(_.nonEmpty)
    Map(
      "trustStore" -> named.getOrElse(stock.toString),
      "fallbackToSystemTrustStore" -> "false"
    ) ++
      properties.get("javax.net.ssl.trustStorePassword").map("trustStorePassword" -> _) ++
      properties.get("javax.net.ssl.trustStoreType").map("trustStoreType" -> _)

  /** A source of connections with `settings`, which the caller closes. Its failures are
    * `SQLException`s, as JDBC's users expect, with the server's code and state and the
    * [[ReplicaError]] as the cause, and without the driver's message.
    */
  def dataSource(open: Open, address: Address, settings: Settings): DataSource =
    dataSource(open, address, settings, s"${address.server}/${address.database}")

  /** As the other, with a text to show in place of the database's name, which may hold the
    * account's.
    */
  def dataSource(
      open: Open,
      address: Address,
      settings: Settings,
      shown: String
  ): DataSource =
    SettledDataSource(
      shown,
      wait =>
        opened(open(_, wait), address, settings): (e, about) =>
          failure(e, about, address, started = false) match
            case error: ReplicaError =>
              SQLException(error.getMessage, e.getSQLState, e.getErrorCode, error)
            case other => other
    )

  /** How long a login may wait at a data source whose login timeout is `seconds`, 0 for none. */
  private[replicas] def loginWait(seconds: Int): FiniteDuration =
    if seconds == 0 then LoginWait else seconds.seconds.min(LoginWait)

  /** A connection with `settings`, whose read timeout holds for the setting up too. One that cannot
    * be set up is aborted. `failed` gives what is thrown for the driver's failure of what its
    * second argument says.
    */
  private def opened(open: Address => Connection, address: Address, settings: Settings)(
      failed: (SQLException, String) => Throwable
  ): Connection =
    val connection =
      try open(address)
      catch case e: SQLException => throw failed(e, Login)
    try
      settings.readTimeout.foreach(connection.setNetworkTimeout(_.run(), _))
      settings.statements.foreach(run(connection, _))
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

/** Gives what `open` opens, waiting no longer than it is told. Its text is `name` alone. */
private final class SettledDataSource(name: String, open: FiniteDuration => Connection)
    extends DataSource:

  /** In seconds; 0 when none was set. */
  private val loginTimeout = AtomicInteger(0)

  def getConnection: Connection = open(Connections.loginWait(loginTimeout.get))

  /** Not supported: the account is the source's own. */
  def getConnection(user: String, password: String): Connection =
    throw SQLFeatureNotSupportedException("the account of the connections is fixed")

  def getLogWriter: PrintWriter = Option.empty[PrintWriter].orNull

  def setLogWriter(out: PrintWriter): Unit = ()

  def getLoginTimeout: Int = loginTimeout.get

  /** Limits the wait of the connections opened after it, which is never longer than without it. */
  def setLoginTimeout(seconds: Int): Unit =
    if seconds < 0 then throw SQLException("a login timeout cannot be negative")
    loginTimeout.set(seconds)

  def getParentLogger: Logger =
    throw SQLFeatureNotSupportedException("the driver has no parent logger")

  def isWrapperFor(kind: Class[?]): Boolean = kind.isInstance(this)

  def unwrap[A](kind: Class[A]): A =
    if isWrapperFor(kind) then kind.cast(this)
    else throw SQLException("the data source wraps nothing")

  override def toString: String = s"DataSource($name)"
