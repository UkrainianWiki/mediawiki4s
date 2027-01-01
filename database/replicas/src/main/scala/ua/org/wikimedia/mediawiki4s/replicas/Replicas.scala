package ua.org.wikimedia.mediawiki4s.replicas

import java.nio.file.Path

import scala.concurrent.duration.{Duration, DurationLong, FiniteDuration}

/** Wikimedia's [[https://wikitech.wikimedia.org/wiki/Help:Wiki_Replicas wiki replicas]], the live
  * copies of the wikis' databases.
  *
  * There is no pool. Each run of a lookup opens a connection, asks over it and closes it, and at
  * most a set number, 4 unless given, are open at once; more lookups wait. The replicas allow an
  * account 10, over all its programs.
  *
  * '''A lookup inside another''', in the `foreach` of its [[Rows]], goes through without waiting
  * when it is on the same thread, and is then open beyond that number. One that the `foreach`
  * starts on another thread and waits for may wait for ever: collect a batch first, then ask.
  *
  * '''Time limits.''' The cluster stops a long query by its own limit, or by a shorter one given
  * with [[within]]. An interrupt ends a lookup with an `InterruptedException`, and the thread's
  * flag is cleared: at once on a virtual thread, but on a platform thread only when the server has
  * answered or given the next rows, so there use [[within]] too. An interrupt that comes when the
  * caller has already stopped the answer, as [[Rows.take]] does at its last row, ends nothing: the
  * answer is given, and the flag stays set.
  *
  * '''A dead network''' is noticed only under a limit of [[within]]: when the server is silent for
  * half a minute longer than the limit, the lookup fails as [[ReplicaError.Lost]]. Without a limit
  * a connection whose other end is gone without a word may hold a lookup, and its place among the
  * connections, for hours. So set a limit, and open a tunnel with `ssh -o ServerAliveInterval=30`,
  * which then ends by itself, and its connections with it.
  *
  * '''Errors''' of the lookups are [[ReplicaError]]s, which hold no value, no account and no SQL;
  * those of a caller's own SQL are the driver's, see [[WikiReplica.dataSource]]. The driver itself
  * logs the text of each error that a server sends, which names the account when a login is refused
  * and may hold a piece of a query, unless the JVM runs with `-Dmariadb.logging.disable=true`.
  */
final class Replicas private (
    access: Access,
    cluster: Cluster,
    connections: Connections,
    seconds: Option[Long]
):

  /** The replica of a wiki, named by its id (`uk.wikipedia`) or its database's name (`ukwiki`).
    * Nothing is opened yet. The name may come from a user of a tool: one that is no wiki's name is
    * refused and never leads to another server, and one of a wiki that does not exist fails at the
    * first question.
    *
    * @throws IllegalArgumentException
    *   for a name whose database would have anything but `a` to `z`, digits and `_` in its name;
    *   the message does not repeat it
    */
  def wiki(name: String): WikiReplica =
    WikiReplica(Host.main(name), Host.links(name), access.address(_, cluster), connections, seconds)

  /** The same replicas, sharing these connections and their number, with each query stopped by the
    * server after `limit`, rounded up to whole seconds. A query stopped fails as
    * [[ReplicaError.TimedOut]], and one whose server is silent for half a minute longer as
    * [[ReplicaError.Lost]]. The limit replaces an earlier one.
    *
    * @throws IllegalArgumentException
    *   for a limit that is not positive
    */
  def within(limit: FiniteDuration): Replicas =
    require(limit > Duration.Zero, "a time limit has to be positive")
    val whole = limit.toSeconds
    val rounded = if whole.seconds < limit then whole + 1 else whole
    new Replicas(access, cluster, connections, Some(rounded))

  override def toString: String = s"Replicas($cluster)"

object Replicas:

  /** How many connections are open at once unless the caller says otherwise. */
  private val DefaultConnections = 4

  /** The replicas for queries that may run long ([[Cluster.Analytics]]). */
  def apply(access: Access): Replicas = apply(access, Cluster.Analytics)

  def apply(access: Access, cluster: Cluster): Replicas =
    apply(access, cluster, DefaultConnections)

  /** The replicas with at most `connections` open at once.
    *
    * @throws IllegalArgumentException
    *   when `connections` is less than 1
    */
  def apply(access: Access, cluster: Cluster, connections: Int): Replicas =
    over(
      access,
      cluster,
      Connections(connections, Connections.driver(accountOf(access), access.tls))
    )

  /** The replicas as the environment describes them, see [[Access.fromEnv]], with `replica.my.cnf`
    * looked for in `$TOOL_DATA_DIR` and the user's home folder.
    *
    * @throws IllegalArgumentException
    *   when the tunnel's variable does not read
    * @throws ReplicaError.NoAccount
    *   when there is no account
    */
  def fromEnv(): Replicas = apply(Access.fromEnv(sys.env, Path.of(sys.props("user.home"))))

  /** The replicas over `connections`. */
  private[replicas] def over(
      access: Access,
      cluster: Cluster,
      connections: Connections
  ): Replicas = new Replicas(access, cluster, connections, None)

  private def accountOf(access: Access): DbAccount = access match
    case Access.Toolforge(account)          => account
    case Access.Tunnel(_, account)          => account
    case Access.Server(_, _, account, _, _) => account
