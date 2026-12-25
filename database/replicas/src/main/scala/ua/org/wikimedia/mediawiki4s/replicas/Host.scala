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

  /** The host of most of a wiki's tables. `wiki` is a wiki's id (`uk.wikipedia`) or its database's
    * name (`ukwiki`).
    */
  def main(wiki: String): Host =
    val database = DatabaseDumps.database(wiki)
    Host(database, database)

  /** The host of the wiki's links tables, which is the main host for most wikis. */
  def links(wiki: String): Host =
    val host = main(wiki)
    if SplitDatabases(host.database) then host.copy(key = s"links.${host.key}") else host

  /** The host that has `table` of `wiki`. */
  def of(wiki: String, table: String): Host =
    if LinksTables(table) then links(wiki) else main(wiki)

/** Where a connection goes: the server and the database on it. */
private[replicas] final case class Address(host: String, port: Int, database: String):

  /** The server's host and port. */
  def server: String = s"$host:$port"

private val DatabasePort = 3306
private val LocalHost = "127.0.0.1"
private val ViewsSuffix = "_p"

extension (access: Access)

  /** Where `host` is reached. `cluster` does not matter for a server of one's own.
    *
    * @throws ReplicaError.NoPort
    *   when the tunnel has no port for the host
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
