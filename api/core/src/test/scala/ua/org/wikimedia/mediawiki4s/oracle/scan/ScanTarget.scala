package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.nio.file.Path

import scala.concurrent.duration.Duration
import scala.util.matching.Regex

import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.ContainerWiki
import ua.org.wikimedia.mediawiki4s.RepositoryRoot
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki

/** The wiki a version scan reads and where it writes: the scan's container on its own loopback
  * port, and `target/version-scan/{version}/` of the repository.
  *
  * The version pattern is also kept in `codegen` (`ScanPaths.Version`) and in the scan's scripts:
  * `codegen` depends on no project of the build and a script cannot share Scala, so each copy is
  * pinned by its own test.
  */
object ScanTarget:

  /** The variable the scan's script names the version in. */
  val VersionVariable = "MEDIAWIKI4S_SCAN_VERSION"

  /** A minor version of the scan: 1.27 to 1.48. */
  val Version: Regex = raw"1\.(2[7-9]|3[0-9]|4[0-8])".r

  /** The loopback port of the scan's container, by default [[DefaultPort]]. */
  val PortVariable = "MEDIAWIKI4S_SCAN_PORT"
  val DefaultPort = 8090
  private val MaxPort = 65535
  private val PortPattern = "[1-9][0-9]{0,4}".r

  /** What a MediaWiki's `generator` starts with, before its version. */
  private val Product = "MediaWiki "

  /** How much of a reported generator an error shows. */
  private val Shown = 100

  /** The version, if it is one of the scan; else an `IllegalArgumentException`. */
  def requireVersion(version: String): String =
    if Version.matches(version) then version
    else
      throw IllegalArgumentException(
        s"not a version of the scan: ${version.take(Shown)} (1.27 to 1.48)"
      )

  /** `target/version-scan` of the repository. */
  def root: Path = RepositoryRoot.find().resolve("target").resolve("version-scan")

  /** `target/version-scan/{version}` of the repository; a version outside the scan is refused
    * before the path is built.
    */
  def directory(version: String): Path = root.resolve(requireVersion(version))

  /** The endpoint the scan reads: the argument, else `http://localhost:{MEDIAWIKI4S_SCAN_PORT}/
    * api.php` (8090); either must be on a loopback host. `MEDIAWIKI4S_CONTAINER_URL` is never read:
    * after the everyday container's `env` it names the everyday wiki on 8080 (1.47 by default), not
    * the scan's.
    */
  def endpoint(argument: Option[String], env: Map[String, String]): Uri =
    ContainerWiki.requireLoopback(
      Uri.unsafeParse(argument.getOrElse(s"http://localhost:${port(env)}/api.php"))
    )

  private def port(env: Map[String, String]): Int = env.get(PortVariable) match
    case None                                                    => DefaultPort
    case Some(p) if PortPattern.matches(p) && p.toInt <= MaxPort => p.toInt
    case Some(p) => throw IllegalArgumentException(s"$PortVariable is not a port: ${p.take(Shown)}")

  /** The scan's configuration: no `maxlag`, no pause between writes, and warnings left to the
    * caller, which records them.
    */
  def config(endpoint: Uri): WikiConfig =
    WikiConfig(
      endpoint,
      TestWiki.userAgent,
      maxLag = None,
      writeInterval = Duration.Zero,
      onWarning = _ => ()
    )

  /** The version the wiki reports (`1.39.10` of `MediaWiki 1.39.10`), read from the raw `siteinfo`
    * body rather than through the binding, so that a binding's difference on an old version is a
    * finding and not a stop; an `IllegalStateException` unless it starts with `{version}.`, so that
    * nothing is recorded from a container of another version (the everyday wiki, 1.47 by default,
    * or a leftover scan).
    */
  def requireGenerator(wiki: Wiki[Identity], version: String): String =
    requireVersion(version)
    val generator = wiki
      .request(
        ApiRequest("query", "meta" -> Multi(Seq("siteinfo")), "siprop" -> Multi(Seq("general")))
      )
      .body
      .objOpt
      .flatMap(_.get("query"))
      .flatMap(_.objOpt)
      .flatMap(_.get("general"))
      .flatMap(_.objOpt)
      .flatMap(_.get("generator"))
      .flatMap(_.strOpt)
    generator match
      case Some(text)
          if text.startsWith(Product) && text.drop(Product.length).startsWith(s"$version.") =>
        text.drop(Product.length)
      case Some(text) =>
        throw IllegalStateException(
          s"the wiki reports ${text.take(Shown)}, not MediaWiki $version"
        )
      case None => throw IllegalStateException("the wiki reports no generator")
