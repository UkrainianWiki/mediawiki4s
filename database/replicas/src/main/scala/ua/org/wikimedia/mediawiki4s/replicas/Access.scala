package ua.org.wikimedia.mediawiki4s.replicas

import java.io.IOException
import java.nio.file.{Files, Path}

import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*
import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.dumps.DumpSource

/** Which of the two clusters of wiki replicas answers, on Toolforge and through a tunnel. */
enum Cluster:

  /** For queries that may run long. */
  case Analytics

  /** For a query that somebody waits for. */
  case Web

/** A database account. Its text shows neither the name nor the password. */
final class DbAccount(val user: String, private[mediawiki4s] val password: String):

  override def toString: String = "DbAccount(<redacted>)"

/** Whether a connection to a server of one's own is encrypted. */
enum Tls:

  /** Not encrypted, and the server not checked: only for a server on this machine or on a network
    * one trusts.
    */
  case Off

  /** Encrypted, and refused as [[ReplicaError.Unreachable]] unless the server has a certificate for
    * its host's name that the JVM trusts. A certificate that no public authority signed goes in a
    * trust store of one's own, named by the JVM's option `-Djavax.net.ssl.trustStore` (with
    * `javax.net.ssl.trustStorePassword`); it then replaces the JVM's.
    */
  case Verified

/** How a replica is reached, and with which account. */
enum Access:

  /** From inside Toolforge, by the replicas' own names. */
  case Toolforge(account: DbAccount)

  /** Through SSH tunnels: `ports` has the local port of each host, such as `ukwiki` or
    * `links.commonswiki`.
    */
  case Tunnel(ports: Map[String, Int], account: DbAccount)

  /** A server of one's own, for every host. A database is named by the wiki's database name and
    * then `suffix`. The replicas themselves take no TLS, and a tunnel is encrypted by SSH, so only
    * here is there a choice.
    *
    * `host` is a name or an address, an IPv6 one in brackets, and `suffix` takes Latin letters,
    * digits, `_`, `$` and `-`, or is empty. With any other sign in them each question fails with an
    * `IllegalArgumentException` before anything is opened.
    */
  case Server(host: String, port: Int, account: DbAccount, suffix: String, tls: Tls)

object Access:

  private val TunnelVariable = "MEDIAWIKI4S_REPLICA_TUNNEL"
  private val UserVariable = "TOOL_REPLICA_USER"
  private val PasswordVariable = "TOOL_REPLICA_PASSWORD"
  private val DataVariable = "TOOL_DATA_DIR"
  private val AccountFile = "replica.my.cnf"
  private val AccountSection = "client"

  /** What Toolforge sets for a job ([[https://wikitech.wikimedia.org/wiki/Help:Toolforge/Envvars
    * its variables]]). A login host sets none, but has the dumps mounted.
    */
  private val OfToolforge = Vector(DataVariable, "TOOL_TOOLFORGE_API_URL")

  private val Section = """\[([^\]]*)\].*""".r
  private val Setting = """([^=]+)=(.*)""".r
  private val Quoted = """'(.*)'|"(.*)"""".r
  private val Escape = """\\([btnrs\\"'])""".r
  private val Escaped = Map("b" -> "\b", "t" -> "\t", "n" -> "\n", "r" -> "\r", "s" -> " ")
  private val Forward = """\s*([^=\s]+)\s*=\s*([0-9]{1,5})\s*""".r

  /** The access that `env` describes. It is a tunnel when `MEDIAWIKI4S_REPLICA_TUNNEL` is set, such
    * as `ukwiki=3307,links.commonswiki=3309`, else Toolforge. The account is that of
    * `TOOL_REPLICA_USER` and `TOOL_REPLICA_PASSWORD`, else that of `replica.my.cnf` in
    * `$TOOL_DATA_DIR` or in `home`.
    *
    * @throws IllegalArgumentException
    *   when the tunnel's variable does not read
    * @throws ReplicaError.NoAccount
    *   when there is no account
    */
  def fromEnv(env: Map[String, String], home: Path): Access =
    val ports = tunnel(env)
    val found = account(env, home, UserVariable, PasswordVariable)
    ports.fold(Toolforge(found))(Tunnel(_, found))

  /** How the replicas can be reached from here, for a program that can do without them: through the
    * tunnel that `env` describes, else directly on Toolforge with an account; `None` when neither.
    * An account alone is no sign of Toolforge, since people set its variables for a tunnel too.
    *
    * A tunnel that does not read or lacks an account is an error, whose text it gives: who
    * described one wants the replicas. The account is looked for as [[fromEnv]] does.
    */
  def found(env: Map[String, String], home: Path): Either[String, Option[Access]] =
    found(env, home, DumpSource.Mounted)

  /** The same with Toolforge's dumps looked for at `mounted`. */
  private[mediawiki4s] def found(
      env: Map[String, String],
      home: Path,
      mounted: Path
  ): Either[String, Option[Access]] =
    def access = Some(fromEnv(env, home))
    if set(env, TunnelVariable).nonEmpty then
      try Right(access)
      catch case e: (ReplicaError.NoAccount | IllegalArgumentException) => Left(e.getMessage)
    else if OfToolforge.exists(set(env, _).nonEmpty) || Files.isDirectory(mounted) then
      try Right(access)
      catch case _: ReplicaError.NoAccount => Right(None)
    else Right(None)

  /** The local ports of the tunnel that `env` describes, `None` when it describes none. */
  private[replicas] def tunnel(env: Map[String, String]): Option[Map[String, Int]] =
    set(env, TunnelVariable).map(forwards)

  /** The account of the variables `user` and `password` of `env`, else that of `replica.my.cnf`. */
  private[replicas] def account(
      env: Map[String, String],
      home: Path,
      user: String,
      password: String
  ): DbAccount =
    fromVariables(env, user, password)
      .orElse(fromFiles(env, home))
      .getOrElse(throw ReplicaError.NoAccount(s"$user and $password"))

  private def set(env: Map[String, String], name: String): Option[String] =
    env.get(name).filter(_.nonEmpty)

  private def forwards(text: String): Map[String, Int] =
    def unread = IllegalArgumentException(
      s"$TunnelVariable does not read: it takes {host}={port} pairs with commas between them, " +
        "each host once"
    )
    val pairs = text
      .split(",", -1)
      .toVector
      .map {
        case Forward(key, port) if port.toInt >= 1 && port.toInt <= Address.MaxPort =>
          key -> port.toInt
        case _ => throw unread
      }
    val ports = pairs.toMap
    if ports.size != pairs.size then throw unread
    ports

  private def fromVariables(
      env: Map[String, String],
      user: String,
      password: String
  ): Option[DbAccount] =
    for
      name <- set(env, user)
      word <- set(env, password)
    yield DbAccount(name, word)

  private def fromFiles(env: Map[String, String], home: Path): Option[DbAccount] =
    (set(env, DataVariable).map(Path.of(_)).toList :+ home).iterator
      .flatMap(folder => fromFile(folder.resolve(AccountFile)))
      .nextOption()

  /** The account of the file's `[client]` section, `None` for a file that cannot be read. */
  private def fromFile(file: Path): Option[DbAccount] =
    val lines =
      try Files.readAllLines(file).asScala.toVector
      catch case _: IOException => Vector.empty
    val settings = clientSettings(lines)
    for
      user <- settings.get("user").filter(_.nonEmpty)
      password <- settings.get("password").filter(_.nonEmpty)
    yield DbAccount(user, password)

  /** The settings of the `[client]` section of an option file, read as MariaDB's own reader does
    * ([[https://github.com/MariaDB/server/blob/10.11/mysys/my_default.c my_default.c]]): a line
    * that starts with `#` or `;` is a comment, what follows a section's bracket does not count, and
    * a `#` outside quotes ends a setting's line.
    */
  private def clientSettings(lines: Vector[String]): Map[String, String] =
    lines
      .map(_.trim)
      .filterNot(line => line.startsWith("#") || line.startsWith(";"))
      .foldLeft((section = "", settings = Map.empty[String, String])) { (read, line) =>
        line match
          case Section(name)                       => (name.trim, read.settings)
          case _ if read.section != AccountSection => read
          case _                                   =>
            withoutComment(line) match
              case Setting(key, value) =>
                (read.section, read.settings.updated(key.trim, decoded(unquoted(value.trim))))
              case _ => read
      }
      .settings

  /** `line` up to its first `#` outside quotes. A quote anywhere in the line opens them, the same
    * one closes them, and a backslash escapes only inside them.
    */
  private def withoutComment(line: String): String =
    @tailrec
    def end(at: Int, open: Option[Char], escaped: Boolean): Int =
      if at == line.length then at
      else
        val char = line.charAt(at)
        val quotes = !escaped && (char == '\'' || char == '"')
        val now =
          if quotes && open.isEmpty then Some(char)
          else if quotes && open.contains(char) then None
          else open
        if now.isEmpty && char == '#' then at
        else end(at + 1, now, now.nonEmpty && char == '\\' && !escaped)
    line.take(end(0, None, false))

  /** `value` with the escapes of an
    * [[https://mariadb.com/docs/server/server-management/install-and-upgrade-mariadb/configuring-mariadb/configuring-mariadb-with-option-files option file]]
    * decoded; a backslash before any other character stays.
    */
  private def decoded(value: String): String =
    Escape.replaceAllIn(
      value,
      found => Regex.quoteReplacement(Escaped.getOrElse(found.group(1), found.group(1)))
    )

  private def unquoted(value: String): String = value match
    case Quoted(single, double) => Option(single).getOrElse(double)
    case other                  => other
