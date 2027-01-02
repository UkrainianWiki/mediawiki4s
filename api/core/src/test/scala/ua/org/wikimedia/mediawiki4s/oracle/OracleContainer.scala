package ua.org.wikimedia.mediawiki4s.oracle

import java.time.Instant

import scala.concurrent.duration.*
import scala.util.{Random, Try}

import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.oracle.scan.SeedAttempts
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.{ContainerWiki, Wiki}

/** The response oracle on the container's wiki: a seeding and the three readers. Every call checks
  * the sitename ([[ContainerWiki.requireExampleWiki]]) before its first login or write.
  */
object OracleContainer:

  private def loggedIn(backend: Backend[Identity], credentials: Credentials): Wiki[Identity] =
    val wiki = ContainerWiki.wiki(backend)
    ContainerWiki.requireExampleWiki(wiki)
    wiki.session.login(credentials)
    wiki

  /** `ExampleAdmin` with the account's own password: a full session of the `suppress` group. Its
    * bot password lacks `hideuser` (reading a hidden account) and `suppressionlog` (the suppression
    * log): no grant of the bot password holds them.
    */
  private def admin(backend: Backend[Identity]): Wiki[Identity] =
    loggedIn(backend, ContainerWiki.account)

  /** A seeding and how long it took, measured inside [[shared]], not by the spec that waited for
    * it.
    */
  final case class Seeding(seeded: Seeded, took: FiniteDuration)

  /** The one seeding of a JVM, for every container spec of the oracle (`SeedContainerSpec`,
    * `ObserverContainerSpec`, `ResponseOracleSpec`), made by the first that asks; its failure is
    * kept and given to every later spec, never seeded again. sbt runs the suites side by side, and
    * two seedings at once would interfere: each unblocks the persistent blocked and hidden accounts
    * for its edit (un-hiding the hidden name), which the other's reads could see, and each makes
    * two anonymous edits, which MediaWiki 1.43 counted twice against an IP address's limit (8 per
    * 60 s; not re-checked on 1.47).
    */
  private lazy val once: Try[Seeding] = Try {
    val started = System.nanoTime
    val seeded = seed(DefaultSyncBackend(), SeedAttempts.strict())
    Seeding(seeded, (System.nanoTime - started).nanos)
  }

  /** The JVM's seeding ([[once]]), or its failure thrown again. */
  def shared: Seeding = once.get

  /** Seeds a run named by the current second and a random suffix ([[Seeder.runId]]), every wiki of
    * the seeding on `backend`, a failed step taken as `attempts` says. The logins before the
    * seeding are not steps: their failure is thrown.
    */
  def seed(backend: Backend[Identity], attempts: SeedAttempts): Seeded =
    seeder(backend, attempts).seed(Seeder.runId(Instant.now, Random()))

  /** The seeder of [[seed]], its accounts logged in on `backend`: a failed login is thrown, before
    * anything is seeded.
    */
  def seeder(backend: Backend[Identity], attempts: SeedAttempts): Seeder =
    val anonymous = Wiki(ContainerWiki.config.copy(anonymousWrites = true), backend)
    Seeder(
      admin(backend),
      anonymous,
      loggedIn(backend, ContainerWiki.oracle),
      loggedIn(backend, ContainerWiki.oracleBlocked),
      loggedIn(backend, ContainerWiki.oracleHidden),
      loggedIn(backend, ContainerWiki.oraclePartial),
      loggedIn(backend, ContainerWiki.patroller),
      attempts
    )

  /** The three readers: a wiki that never logged in, the sysop `ExamplePatroller` (bot password)
    * and the oversighter `ExampleAdmin` ([[admin]]).
    */
  def readers(): Map[Reader, Wiki[Identity]] = readers(DefaultSyncBackend())

  /** The three readers of [[readers]], on `backend`. */
  def readers(backend: Backend[Identity]): Map[Reader, Wiki[Identity]] =
    val anonymous = ContainerWiki.wiki(backend)
    ContainerWiki.requireExampleWiki(anonymous)
    Map(
      Reader.Anonymous -> anonymous,
      Reader.Sysop -> loggedIn(backend, ContainerWiki.patroller),
      Reader.Suppressor -> admin(backend)
    )
