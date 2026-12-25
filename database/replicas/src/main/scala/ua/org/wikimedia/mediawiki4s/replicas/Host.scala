package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.dumps.DatabaseDumps

/** One of the replicas' hosts: the `key` that names it (`ukwiki`, `links.commonswiki`) and the
  * database asked there.
  */
private[replicas] final case class Host(key: String, database: String)

private[replicas] object Host:

  /** The tables that Commons keeps on a host of their own. */
  val LinksTables: Set[String] = Set(
    "linktarget",
    "externallinks",
    "pagelinks",
    "templatelinks",
    "categorylinks",
    "collation",
    "imagelinks",
    "globalimagelinks",
    "iwlinks",
    "existencelinks",
    "langlinks"
  )

  /** The databases whose links tables are on a host of their own. */
  private val SplitDatabases = Set("commonswiki", "testcommonswiki")

  /** The name of a wiki's database. */
  private val Database = "[a-z0-9_]+".r

  /** The host of most of a wiki's tables. `wiki` is a wiki's id (`uk.wikipedia`) or its database's
    * name (`ukwiki`). Every wiki's name comes through here, maybe from somebody's request, and
    * becomes a part of a server's name: so one with any other sign is refused.
    *
    * @throws IllegalArgumentException
    *   for what is no wiki's name, which the message does not repeat
    */
  def main(wiki: String): Host =
    val database = DatabaseDumps.database(wiki)
    require(
      Database.matches(database),
      "a wiki is named by its id, such as uk.wikipedia, or its database's name, such as ukwiki"
    )
    Host(database, database)

  /** The host of the wiki's links tables, which is the main host for most wikis. */
  def links(wiki: String): Host =
    val host = main(wiki)
    if SplitDatabases(host.database) then host.copy(key = s"links.${host.key}") else host

  /** The host that has `table` of `wiki`. */
  def of(wiki: String, table: String): Host =
    if LinksTables(table) then links(wiki) else main(wiki)

/** Where a connection goes: the server and the database on it. The parts are joined into the
  * driver's address, so a sign that has a meaning there is refused.
  *
  * @throws IllegalArgumentException
  *   for a part that cannot be one, which the message does not repeat
  */
private[replicas] final case class Address(host: String, port: Int, database: String):

  require(
    Address.Server.matches(host),
    "a server is named by its host's name or address, an IPv6 one in brackets"
  )
  require(port >= 1 && port <= Address.MaxPort, s"a port is a number from 1 to ${Address.MaxPort}")
  require(
    Address.Database.matches(database),
    "a database's name takes Latin letters, digits, _, $ and - only"
  )

  /** The server's host and port. */
  def server: String = s"$host:$port"

private[replicas] object Address:

  /** The highest port. */
  val MaxPort: Int = 65535

  private val Server = """[A-Za-z0-9._-]+|\[[0-9A-Fa-f:.]+\]""".r
  private val Database = "[A-Za-z0-9_$-]+".r

private val DatabasePort = 3306
private val LocalHost = "127.0.0.1"
private val ViewsSuffix = "_p"

extension (access: Access)

  /** Where `host` is reached. `cluster` does not matter for a server of one's own.
    *
    * @throws ReplicaError.NoPort
    *   when the tunnel has no port for the host
    * @throws IllegalArgumentException
    *   as [[Address]]
    */
  private[replicas] def address(host: Host, cluster: Cluster): Address =
    val views = host.database + ViewsSuffix
    access match
      case Access.Toolforge(_)     => Address(service(host, cluster), DatabasePort, views)
      case Access.Tunnel(ports, _) =>
        Address(LocalHost, forwarded(ports, host.key, service(host, cluster)), views)
      case Access.Server(server, port, _, suffix, _) =>
        Address(server, port, host.database + suffix)

  /** The TLS of the access's connections. */
  private[replicas] def tls: Tls = access match
    case Access.Toolforge(_) | Access.Tunnel(_, _) => Tls.Off
    case Access.Server(_, _, _, _, chosen)         => chosen

/** The tunnel's local port for `key`, whose server is `service`. */
private def forwarded(ports: Map[String, Int], key: String, service: String): Int =
  ports.getOrElse(key, throw ReplicaError.NoPort(key, s"-L {port}:$service:$DatabasePort"))

/** The name of `host` in the cluster, as Toolforge resolves it. */
private def service(host: Host, cluster: Cluster): String =
  val name = cluster match
    case Cluster.Analytics => "analytics"
    case Cluster.Web       => "web"
  s"${host.key}.$name.db.svc.wikimedia.cloud"
