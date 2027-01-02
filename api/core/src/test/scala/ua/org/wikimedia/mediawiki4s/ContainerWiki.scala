package ua.org.wikimedia.mediawiki4s

import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle}
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import javax.imageio.ImageIO
import scala.concurrent.duration.Duration
import scala.util.Random
import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki

/** The disposable MediaWiki that `scripts/mediawiki-container.sh up` runs on the loopback
  * interface. Every endpoint passes through [[requireLoopback]], so a Container test cannot reach
  * any other wiki.
  */
object ContainerWiki:
  val LoopbackHosts: Set[String] = Set("localhost", "127.0.0.1", "::1")

  /** The endpoint itself, or an `IllegalStateException` when its host is not a loopback host. */
  def requireLoopback(endpoint: Uri): Uri =
    endpoint.host match
      case Some(host) if LoopbackHosts.contains(host) => endpoint
      case host                                       =>
        throw IllegalStateException(
          s"the container endpoint must be on a loopback host, not ${host.getOrElse("(none)")}"
        )

  /** MEDIAWIKI4S_CONTAINER_URL, by default `http://localhost:8080/api.php`. */
  def endpoint: Uri =
    requireLoopback(
      Uri.unsafeParse(
        sys.env.getOrElse("MEDIAWIKI4S_CONTAINER_URL", "http://localhost:8080/api.php")
      )
    )

  /** No `maxlag` and no pause between writes: the container serves one test run. */
  def config: WikiConfig =
    WikiConfig(endpoint, TestWiki.userAgent, maxLag = None, writeInterval = Duration.Zero)

  def wiki(backend: Backend[Identity] = DefaultSyncBackend()): Wiki[Identity] =
    Wiki(config, backend)

  /** The variables `scripts/mediawiki-container.sh env` exports for the generated bot password. */
  val BotUserVariable = "MEDIAWIKI4S_CONTAINER_BOT_USER"
  val BotPasswordVariable = "MEDIAWIKI4S_CONTAINER_BOT_PASSWORD"

  /** The variables `scripts/mediawiki-container.sh env` exports for the main account's password,
    * generated at install.
    */
  val AdminUserVariable = "MEDIAWIKI4S_CONTAINER_ADMIN_USER"
  val AdminPasswordVariable = "MEDIAWIKI4S_CONTAINER_ADMIN_PASSWORD"

  /** The variables of the vandal and patroller accounts `setup.sh` creates. */
  val VandalUserVariable = "MEDIAWIKI4S_CONTAINER_VANDAL_USER"
  val VandalPasswordVariable = "MEDIAWIKI4S_CONTAINER_VANDAL_PASSWORD"
  val PatrollerUserVariable = "MEDIAWIKI4S_CONTAINER_PATROLLER_USER"
  val PatrollerPasswordVariable = "MEDIAWIKI4S_CONTAINER_PATROLLER_PASSWORD"

  /** The variables of the response oracle's own accounts `setup.sh` creates: `ExampleOracle`, which
    * edits, `ExampleOracleBlocked`, which the oracle blocks, `ExampleOracleHidden`, which it blocks
    * with the name hidden, and `ExampleOraclePartial`, which it blocks partially.
    */
  val OracleUserVariable = "MEDIAWIKI4S_CONTAINER_ORACLE_USER"
  val OraclePasswordVariable = "MEDIAWIKI4S_CONTAINER_ORACLE_PASSWORD"
  val OracleBlockedUserVariable = "MEDIAWIKI4S_CONTAINER_ORACLE_BLOCKED_USER"
  val OracleBlockedPasswordVariable = "MEDIAWIKI4S_CONTAINER_ORACLE_BLOCKED_PASSWORD"
  val OracleHiddenUserVariable = "MEDIAWIKI4S_CONTAINER_ORACLE_HIDDEN_USER"
  val OracleHiddenPasswordVariable = "MEDIAWIKI4S_CONTAINER_ORACLE_HIDDEN_PASSWORD"
  val OraclePartialUserVariable = "MEDIAWIKI4S_CONTAINER_ORACLE_PARTIAL_USER"
  val OraclePartialPasswordVariable = "MEDIAWIKI4S_CONTAINER_ORACLE_PARTIAL_PASSWORD"

  private def botPassword(
      userVariable: String,
      passwordVariable: String
  ): Credentials.BotPassword =
    Credentials.BotPassword(required(userVariable), required(passwordVariable))

  /** The container's bot password (the oversighter `ExampleAdmin`), from the environment; an
    * `IllegalStateException` names a variable that is unset or blank, never a value.
    */
  def credentials: Credentials.BotPassword = botPassword(BotUserVariable, BotPasswordVariable)

  /** The account `ExampleVandal`, which has no rights beyond a user's. With [[patroller]] it stages
    * the edits of `RevisionDeleteContainerSpec` and of the oversight bot's end-to-end run.
    */
  def vandal: Credentials.BotPassword = botPassword(VandalUserVariable, VandalPasswordVariable)

  /** The sysop `ExamplePatroller`. */
  def patroller: Credentials.BotPassword =
    botPassword(PatrollerUserVariable, PatrollerPasswordVariable)

  /** The oracle's editing account `ExampleOracle`, which has no rights beyond a user's. */
  def oracle: Credentials.BotPassword = botPassword(OracleUserVariable, OraclePasswordVariable)

  /** The oracle's account `ExampleOracleBlocked`, which the seeding blocks. */
  def oracleBlocked: Credentials.BotPassword =
    botPassword(OracleBlockedUserVariable, OracleBlockedPasswordVariable)

  /** The oracle's account `ExampleOracleHidden`, which the seeding blocks with the name hidden. */
  def oracleHidden: Credentials.BotPassword =
    botPassword(OracleHiddenUserVariable, OracleHiddenPasswordVariable)

  /** The oracle's account `ExampleOraclePartial`, which the seeding blocks partially. */
  def oraclePartial: Credentials.BotPassword =
    botPassword(OraclePartialUserVariable, OraclePartialPasswordVariable)

  /** The container's main account and its password, for `clientlogin`, from the environment; an
    * `IllegalStateException` names a variable that is unset or blank, never a value. Log in with it
    * only after [[requireExampleWiki]].
    */
  def account: Credentials.Account =
    Credentials.Account(required(AdminUserVariable), required(AdminPasswordVariable))

  private def required(name: String): String =
    sys.env
      .get(name)
      .filterNot(_.isBlank)
      .getOrElse(throw IllegalStateException(s"$name is not set"))

  /** The name `setup.sh` gives the container's wiki. */
  val SiteName = "ExampleWiki"

  /** Fails unless the endpoint answers as the container's wiki, so that a login or a write never
    * reaches another service listening on the same port. Call it before the first of either.
    */
  def requireExampleWiki(wiki: Wiki[Identity]): Unit = requireSiteName(wiki, SiteName)

  /** Fails unless the endpoint answers with the sitename `expected` (one of the container's wikis),
    * so that a login or a write never reaches another service listening on the same port.
    */
  def requireSiteName(wiki: Wiki[Identity], expected: String): Unit =
    val general = wiki
      .request(ApiRequest("query", "meta" -> Multi(Seq("siteinfo"))))
      .body
      .objOpt
      .flatMap(_.get("query"))
      .flatMap(_.objOpt)
      .flatMap(_.get("general"))
      .flatMap(_.objOpt)
    val name = general.flatMap(_.get("sitename")).flatMap(_.strOpt)
    if !name.contains(expected) then
      throw IllegalStateException(s"the endpoint does not answer as $expected")

  /** A wiki on the container, checked by [[requireExampleWiki]] and logged in with [[credentials]].
    */
  def loggedIn(backend: Backend[Identity] = DefaultSyncBackend()): Wiki[Identity] =
    val logged = wiki(backend)
    requireExampleWiki(logged)
    logged.session.login(credentials)
    logged

  /** A page title no earlier run has used. */
  def uniqueTitle(prefix: String): PageTitle = PageTitle(s"$prefix ${System.nanoTime}")

  /** A PNG of `side` x `side` random RGB pixels, built in memory: about 12 kB for the default side,
    * and different on every call.
    */
  def randomPng(side: Int = 64): Array[Byte] =
    val image = BufferedImage(side, side, BufferedImage.TYPE_INT_RGB)
    for x <- 0 until side; y <- 0 until side do image.setRGB(x, y, Random.nextInt(0x1000000))
    val out = ByteArrayOutputStream()
    if !ImageIO.write(image, "png", out) then throw IllegalStateException("no PNG writer")
    out.toByteArray

  /** A file name no earlier run has used, which MediaWiki keeps as it is. */
  def name(): FileName = FileName(s"Example${System.nanoTime}.png")

  /** The lower-case hex SHA-1 of `bytes`, as `action=upload` reports it. */
  def sha1(bytes: Array[Byte]): String =
    MessageDigest.getInstance("SHA-1").digest(bytes).map(b => f"${b & 0xff}%02x").mkString
