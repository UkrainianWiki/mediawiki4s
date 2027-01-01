package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.{Canceled, Outcome, TestSuite}

/** The two local servers that `scripts/replica-container.sh up` runs on the loopback interface, as
  * the variables printed by its `env` describe them. No other server can be reached through it: a
  * tunnel's hosts are all on `127.0.0.1`.
  */
object ReplicaContainer:

  private val MainPort = "MEDIAWIKI4S_REPLICA_MAIN_PORT"
  private val LinksPort = "MEDIAWIKI4S_REPLICA_LINKS_PORT"
  private val User = "MEDIAWIKI4S_REPLICA_USER"
  private val Password = "MEDIAWIKI4S_REPLICA_PASSWORD"

  /** The account of the tests, which may only read the views. */
  def account: DbAccount = DbAccount(variable(User), variable(Password))

  /** The two servers as a tunnel's ports, for `account`. */
  def access(account: DbAccount): Access.Tunnel =
    val main = variable(MainPort).toInt
    Access.Tunnel(
      Map(
        "ukwiki" -> main,
        "commonswiki" -> main,
        "links.commonswiki" -> variable(LinksPort).toInt
      ),
      account
    )

  /** The main server as one of the caller's own, for the tests' account. */
  def server(tls: Tls): Access.Server =
    Access.Server("127.0.0.1", variable(MainPort).toInt, account, "_p", tls)

  /** The environment of a tool whose own databases are on the main server. */
  def tool: Map[String, String] = Map(
    "MEDIAWIKI4S_REPLICA_TUNNEL" -> s"toolsdb=${variable(MainPort)}",
    "TOOL_TOOLSDB_USER" -> variable(User),
    "TOOL_TOOLSDB_PASSWORD" -> variable(Password)
  )

  /** Replicas of `ukwiki` and `commonswiki`. */
  def replicas: Replicas = Replicas(access(account))

  /** Why there are no servers to ask, `None` when the variables name them. */
  def missing: Option[String] =
    Vector(MainPort, LinksPort, User, Password)
      .find(name => !sys.env.contains(name))
      .map(unset)

  private def unset(name: String): String =
    s"$name is not set: run scripts/replica-container.sh up and eval the output of its env"

  private def variable(name: String): String =
    sys.env.getOrElse(name, throw IllegalStateException(unset(name)))

/** Cancels every test of the suite when the local servers are not described, so that the MediaWiki
  * container alone, which runs the tests tagged `Container` too, does not fail them.
  */
trait NeedsReplicaContainer extends TestSuite:

  abstract override def withFixture(test: NoArgTest): Outcome =
    ReplicaContainer.missing.fold(super.withFixture(test))(Canceled(_))
