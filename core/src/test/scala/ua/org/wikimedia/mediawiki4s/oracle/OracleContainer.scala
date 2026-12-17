package ua.org.wikimedia.mediawiki4s.oracle

import java.time.Instant

import scala.util.Random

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

  /** One seeding for the specs of one JVM that only read it (`ObserverContainerSpec`,
    * `ResponseOracleSpec`), made by the first that asks: sbt runs the suites side by side, and each
    * seeding makes two anonymous edits, which MediaWiki 1.43 counts twice against an IP address's
    * limit (8 per 60 s), so three seedings at once (with `SeedContainerSpec`'s) would wait out
    * `ratelimited` retries for over a minute.
    */
  lazy val shared: Seeded = seed()

  /** Seeds a run named by the current second and a random suffix ([[Seeder.runId]]). */
  def seed(): Seeded =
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
