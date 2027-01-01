package ua.org.wikimedia.mediawiki4s.container

import org.scalatest.Canceled
import org.scalatest.Outcome
import org.scalatest.TestSuite
import scala.sys.process.*
import scala.util.Try

/** The host's bash, which runs the container scripts in their trace mode. They need bash 4.4 or
  * newer (`${name^^}`, an empty array under `set -u`); macOS ships 3.2.
  */
object HostBash:

  /** The oldest bash the scripts run on, as (major, minor). */
  private val OldestMajor = 4
  private val OldestMinor = 4

  private val Version = """([0-9]+)\.([0-9]+)""".r

  /** The host's bash as `{major}.{minor}`, `None` when there is no bash on the `PATH`. */
  lazy val version: Option[String] =
    Try(Seq("bash", "-c", "echo \"${BASH_VERSINFO[0]}.${BASH_VERSINFO[1]}\"").!!.trim).toOption

  /** Whether a `{major}.{minor}` version is 4.4 or newer. */
  def supports(version: String): Boolean = version match
    case Version(major, minor) =>
      major.toInt > OldestMajor || (major.toInt == OldestMajor && minor.toInt >= OldestMinor)
    case _ => false

  /** Why the scripts cannot run here, `None` when they can. */
  def unsupported: Option[String] = version match
    case Some(v) if supports(v) => None
    case Some(v)                => Some(s"the host's bash is $v; the container scripts need 4.4")
    case None                   => Some("bash is not on the PATH")

/** Cancels every test of the suite when the host's bash cannot run the container scripts. */
trait NeedsHostBash extends TestSuite:

  abstract override def withFixture(test: NoArgTest): Outcome =
    HostBash.unsupported match
      case Some(reason) => Canceled(reason)
      case None         => super.withFixture(test)
