package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.file.{Files, Path}

import ua.org.wikimedia.mediawiki4s.dumps.DumpSource
import ua.org.wikimedia.mediawiki4s.replicas.{Access, ReplicaError}

/** Whether a run reads the wikis' replicas. */
object ReplicaChoice:

  private val Tunnel = "MEDIAWIKI4S_REPLICA_TUNNEL"

  /** What Toolforge sets for a job ([[https://wikitech.wikimedia.org/wiki/Help:Toolforge/Envvars
    * its variables]]). A login host sets none, but has the dumps mounted. The account's own
    * variables are no sign: people set them for a tunnel too.
    */
  private val OfToolforge = Vector("TOOL_DATA_DIR", "TOOL_TOOLFORGE_API_URL")

  /** How the replicas are reached by what `env` and the account's file in `home` say: through the
    * tunnel that is described, else directly on Toolforge with an account; `None` when neither, so
    * the wikis' API is to be asked. An account alone is no sign of Toolforge.
    *
    * A tunnel that does not read or lacks an account is why nothing is to be counted.
    */
  def of(env: Map[String, String], home: Path): Either[String, Option[Access]] =
    of(env, home, DumpSource.Mounted)

  /** The same with Toolforge's dumps looked for at `mounted`. */
  private[mediawiki4s] def of(
      env: Map[String, String],
      home: Path,
      mounted: Path
  ): Either[String, Option[Access]] =
    def isSet(name: String) = env.get(name).exists(_.nonEmpty)
    def access = Some(Access.fromEnv(env, home))
    if isSet(Tunnel) then
      try Right(access)
      catch
        case e: (ReplicaError.NoAccount | IllegalArgumentException) =>
          Left(s"${e.getMessage}, or run with --no-replicas to ask the wikis' API instead")
    else if OfToolforge.exists(isSet) || Files.isDirectory(mounted) then
      try Right(access)
      catch case _: ReplicaError.NoAccount => Right(None)
    else Right(None)

  /** What a run tells of `access`. */
  def line(access: Access): String =
    val how = access match
      case Access.Tunnel(_, _) => " through the tunnel"
      case _                   => ""
    "accounts, categories, templates, who uploaded files and the edits that are not in the " +
      s"history files are read from the wikis' replicas$how"
