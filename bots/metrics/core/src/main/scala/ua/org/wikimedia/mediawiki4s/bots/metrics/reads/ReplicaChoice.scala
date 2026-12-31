package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.dumps.DumpSource
import ua.org.wikimedia.mediawiki4s.replicas.Access

/** Whether a run reads the wikis' replicas. */
object ReplicaChoice:

  /** How the replicas are reached by what `env` and the account's file in `home` say, as
    * [[Access.found]] tells it; `None` when they are not, so the wikis' API is to be asked.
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
    Access
      .found(env, home, mounted)
      .left
      .map(why => s"$why, or run with --no-replicas to ask the wikis' API instead")

  /** What a run tells of `access`. */
  def line(access: Access): String =
    val how = access match
      case Access.Tunnel(_, _) => " through the tunnel"
      case _                   => ""
    "accounts, categories, templates, who uploaded files and the edits that are not in the " +
      s"history files are read from the wikis' replicas$how"
