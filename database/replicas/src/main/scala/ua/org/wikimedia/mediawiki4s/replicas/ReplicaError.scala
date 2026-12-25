package ua.org.wikimedia.mediawiki4s.replicas

import java.sql.SQLException

/** Why a replica could not answer. The messages name hosts, tables and columns, never a value, an
  * account or the SQL, and no error has the driver's exception as its cause, since its message may.
  */
sealed abstract class ReplicaError(message: String) extends RuntimeException(message)

object ReplicaError:

  /** No account was found for the replicas. */
  final case class NoAccount()
      extends ReplicaError(
        "no account for the replicas: set TOOL_REPLICA_USER and TOOL_REPLICA_PASSWORD, or keep " +
          "them in replica.my.cnf"
      )

  /** The tunnel has no port for the host `key`; `option` is what SSH needs for one. */
  final case class NoPort(key: String, option: String)
      extends ReplicaError(s"no port for $key in the tunnel: open one with ssh $option")

  /** The connection to the host failed before any answer. */
  final case class Unreachable(host: String) extends ReplicaError(s"cannot reach $host")

  /** The server stopped the query, which ran too long. `about` says what was asked. */
  final case class TimedOut(about: String)
      extends ReplicaError(s"the query of $about was stopped by the server")

  /** The connection ended during an answer. */
  final case class Lost(about: String)
      extends ReplicaError(s"the connection ended during the answer about $about")

  /** The server has no view of a table, or a broken one. */
  final case class NoTable(about: String) extends ReplicaError(s"no table for $about")

  /** The server's table lacks a column. */
  final case class NoColumn(about: String) extends ReplicaError(s"no column for $about")

  /** A value is not of its column's type. */
  final case class Unreadable(about: String, column: String)
      extends ReplicaError(s"$about: the column $column does not read")

  /** The server refused, with its error code and SQL state. */
  final case class Refused(about: String, code: Int, state: String)
      extends ReplicaError(s"the server refused the query of $about: error $code, state $state")

  // MariaDB's error codes.
  private val StatementTimeout = 1969
  private val QueryInterrupted = 1317
  private val UnknownTable = 1146
  private val BrokenView = 1356
  private val UnknownColumn = 1054
  private val ServerLost = 2013
  private val ConnectionKilled = 1927

  private val LostCodes = Set(ServerLost, ConnectionKilled)

  /** The SQL state class of a connection's failure. */
  private val ConnectionState = "08"

  /** The error that `e` stands for. `about` says what was asked, `host` where, and `started`
    * whether an answer had begun to come. Nothing of `e`'s message is kept.
    */
  private[replicas] def of(
      e: SQLException,
      about: String,
      host: String,
      started: Boolean
  ): ReplicaError =
    val state = Option(e.getSQLState).getOrElse("")
    e.getErrorCode match
      case StatementTimeout | QueryInterrupted                          => TimedOut(about)
      case UnknownTable | BrokenView                                    => NoTable(about)
      case UnknownColumn                                                => NoColumn(about)
      case code if LostCodes(code) || state.startsWith(ConnectionState) =>
        if started then Lost(about) else Unreachable(host)
      case code => Refused(about, code, state)
