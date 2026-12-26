package ua.org.wikimedia.mediawiki4s.replicas

import java.nio.file.Path
import javax.sql.DataSource

/** A tool's own databases on Toolforge's
  * [[https://wikitech.wikimedia.org/wiki/Help:Toolforge/ToolsDB ToolsDB]], from
  * [[ToolsDb.fromEnv]]. A database is made once, by the steps of that page: on Toolforge's login
  * host `become {tool}`, then `sql tools`, and there `CREATE DATABASE` with the name that
  * [[databaseName]] gives.
  */
final class ToolsDb private (
    account: DbAccount,
    ports: Option[Map[String, Int]],
    open: Open
):

  /** Connections to the tool's database `name` (`wlx` for `s1__wlx`), which has to be there, for
    * any library over JDBC. They may write, and take text as `utf8mb4` and times in UTC. Their
    * login timeout is that of [[WikiReplica.dataSource]].
    *
    * There is no pool, and ToolsDB
    * [[https://wikitech.wikimedia.org/wiki/Help:Wiki_Replicas allows none]] that keeps unused
    * connections open: the caller closes each connection as soon as its work is done. A connection
    * that cannot be opened is an `SQLException` with a [[ReplicaError]] as its cause; when it fails
    * because the thread was interrupted, `getConnection` throws an `InterruptedException` in its
    * place and clears the thread's flag.
    *
    * The errors of the caller's own SQL are the driver's, whose messages may hold the SQL, values
    * and the account's name: do not publish them. When the database is missing or forbidden the
    * driver also logs a text with its full name, which holds the account's, unless the JVM runs
    * with `-Dmariadb.logging.disable=true`.
    *
    * @throws IllegalArgumentException
    *   for a name with anything but Latin letters, digits and `_`, and for an account whose name
    *   cannot start a database's
    * @throws ReplicaError.NoPort
    *   when the tunnel has no port `toolsdb`
    */
  def dataSource(name: String): DataSource =
    val database = databaseName(name)
    val address = ports.fold(Address(ToolsDb.Service, DatabasePort, database)): local =>
      Address(LocalHost, forwarded(local, ToolsDb.Key, ToolsDb.Service), database)
    val settings = Settings(None, readOnly = false)
    Connections.dataSource(open, address, settings, s"${address.server}/$name")

  /** The full name of the tool's database `name`: the account's name, `__` and `name`. So it tells
    * the account's name, which no error and no `toString` of this library does. Everybody on
    * Toolforge may read a database whose name
    * [[https://wikitech.wikimedia.org/wiki/Help:Toolforge/ToolsDB ends with `_p`]].
    *
    * @throws IllegalArgumentException
    *   for a name with anything but Latin letters, digits and `_`
    */
  def databaseName(name: String): String =
    require(
      ToolsDb.Name.matches(name),
      "the name of a tool's database takes Latin letters, digits and _ only"
    )
    s"${account.user}__$name"

  override def toString: String = "ToolsDb"

object ToolsDb:

  private val Service = "tools.db.svc.wikimedia.cloud"

  /** What the tunnel's variable calls ToolsDB. */
  private val Key = "toolsdb"

  private val UserVariable = "TOOL_TOOLSDB_USER"
  private val PasswordVariable = "TOOL_TOOLSDB_PASSWORD"

  private val Name = "[A-Za-z0-9_]+".r

  /** ToolsDB as the environment describes it, with `replica.my.cnf` looked for in `$TOOL_DATA_DIR`
    * and the user's home folder.
    *
    * @throws IllegalArgumentException
    *   when the tunnel's variable does not read
    * @throws ReplicaError.NoAccount
    *   when there is no account
    */
  def fromEnv(): ToolsDb = fromEnv(sys.env, Path.of(sys.props("user.home")))

  /** ToolsDB as `env` describes it. It is reached through a tunnel when
    * `MEDIAWIKI4S_REPLICA_TUNNEL` is set, at the port it gives for `toolsdb`, else by its own name
    * on Toolforge. The account is that of `TOOL_TOOLSDB_USER` and `TOOL_TOOLSDB_PASSWORD`, else
    * that of `replica.my.cnf` in `$TOOL_DATA_DIR` or in `home`.
    *
    * @throws IllegalArgumentException
    *   when the tunnel's variable does not read
    * @throws ReplicaError.NoAccount
    *   when there is no account
    */
  def fromEnv(env: Map[String, String], home: Path): ToolsDb =
    over(env, home, Connections.driver(_, Tls.Off))

  /** ToolsDB over the connections that `open` gives for the account found. */
  private[replicas] def over(
      env: Map[String, String],
      home: Path,
      open: DbAccount => Open
  ): ToolsDb =
    val ports = Access.tunnel(env)
    val account = Access.account(env, home, UserVariable, PasswordVariable)
    new ToolsDb(account, ports, open(account))
