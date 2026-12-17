package ua.org.wikimedia.mediawiki4s.oracle

import java.time.Instant

import scala.concurrent.duration.*
import scala.util.{Random, Try}

import sttp.client4.DefaultSyncBackend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.{ContainerWiki, Wiki}

/** The response oracle on the container's wiki: a seeding and the three readers. Every call checks
  * the sitename ([[ContainerWiki.requireExampleWiki]]) before its first login or write.
  */
object OracleContainer:

  private def loggedIn(credentials: Credentials): Wiki[Identity] =
    val wiki = ContainerWiki.wiki()
    ContainerWiki.requireExampleWiki(wiki)
    wiki.session.login(credentials)
    wiki

  /** `ExampleAdmin` with the account's own password: a full session of the `suppress` group. Its
    * bot password lacks `hideuser` (reading a hidden account) and `suppressionlog` (the suppression
    * log): no grant of the bot password holds them.
    */
  private def admin(): Wiki[Identity] = loggedIn(ContainerWiki.account)

  /** A seeding and how long it took, measured inside [[shared]], not by the spec that waited for
    * it.
    */
  final case class Seeding(seeded: Seeded, took: FiniteDuration)

  /** The one seeding of a JVM, for every container spec of the oracle (`SeedContainerSpec`,
    * `ObserverContainerSpec`, `ResponseOracleSpec`), made by the first that asks; its failure is
    * kept and given to every later spec, never seeded again. sbt runs the suites side by side, and
    * two seedings at once would interfere: each unblocks the persistent blocked and hidden accounts
    * for its edit (un-hiding the hidden name), which the other's reads could see, and each makes
    * two anonymous edits, which MediaWiki 1.43 counts twice against an IP address's limit (8 per 60
    * s).
    */
  private lazy val once: Try[Seeding] = Try {
    val started = System.nanoTime
    val seeded = seed()
    Seeding(seeded, (System.nanoTime - started).nanos)
  }

  /** The JVM's seeding ([[once]]), or its failure thrown again. */
  def shared: Seeding = once.get

  /** Seeds a run named by the current second and a random suffix ([[Seeder.runId]]). */
  private def seed(): Seeded =
    val anonymous = Wiki(ContainerWiki.config.copy(anonymousWrites = true), DefaultSyncBackend())
    Seeder(
      admin(),
      anonymous,
      loggedIn(ContainerWiki.oracle),
      loggedIn(ContainerWiki.oracleBlocked),
      loggedIn(ContainerWiki.oracleHidden)
    ).seed(Seeder.runId(Instant.now, Random()))

  /** The three readers: a wiki that never logged in, the sysop `ExamplePatroller` (bot password)
    * and the oversighter `ExampleAdmin` ([[admin]]).
    */
  def readers(): Map[Reader, Wiki[Identity]] =
    val anonymous = ContainerWiki.wiki()
    ContainerWiki.requireExampleWiki(anonymous)
    Map(
      Reader.Anonymous -> anonymous,
      Reader.Sysop -> loggedIn(ContainerWiki.patroller),
      Reader.Suppressor -> admin()
    )
