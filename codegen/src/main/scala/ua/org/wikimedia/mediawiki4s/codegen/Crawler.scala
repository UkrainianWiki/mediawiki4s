package ua.org.wikimedia.mediawiki4s.codegen

import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger

import scala.collection.immutable.TreeSet
import scala.collection.mutable

import sttp.client4.*
import sttp.model.Uri

/** The two help module objects of one path: `helpformat=raw` and `helpformat=wikitext`. */
final case class HelpReply(raw: ujson.Value, wikitext: ujson.Value)

/** What a crawl read: the version the wiki reports, every module object (each path once), and the
  * help replies of every one of those paths that the crawl asked help for (`Crawler.crawl`'s
  * `helpFor`).
  */
final case class Crawl(
    mediawiki: String,
    modules: Vector[ujson.Value],
    help: Map[String, HelpReply]
)

/** A step of a tolerant crawl that failed: `siteinfo`, `paraminfo of main` or `paraminfo of
  * {path}`, and why (the reason alone, without the step's name).
  */
final case class CrawlFailure(what: String, message: String)

/** What a tolerant crawl read (`Crawler.crawlTolerant`): the version the wiki reports (`None` when
  * `siteinfo` failed), every module object it could read (each path once) and the steps that
  * failed.
  */
final case class TolerantCrawl(
    mediawiki: Option[String],
    modules: Vector[ujson.Value],
    failures: Vector[CrawlFailure]
)

/** The bounds of one crawl; exceeding one fails the crawl, and nothing is written.
  *
  * @param maxRequests
  *   the `paraminfo` requests of a crawl, the module pass and both help passes together. A
  *   Wikimedia wiki answers `main+**` in one; the container needs a few rounds of 50 modules; each
  *   help pass then asks every held path the set keeps again, in batches of 50.
  * @param maxModules
  *   the modules a crawl may collect (Wikidata and Commons have a few hundred)
  * @param maxBodyBytes
  *   the bytes of one response body, read no further than this (the wildcard answer of a large wiki
  *   is a few MiB)
  */
final case class CrawlLimits(maxRequests: Int, maxModules: Int, maxBodyBytes: Int):
  require(maxRequests > 0 && maxModules > 0 && maxBodyBytes > 0, "every crawl cap is positive")

object CrawlLimits:
  val Default: CrawlLimits =
    CrawlLimits(maxRequests = 100, maxModules = 5000, maxBodyBytes = 32 * 1024 * 1024)

  /** The bounds of a version scan's crawl (`Crawler.crawlTolerant`): more requests, since a batch
    * that fails is asked again module by module, on a local container only.
    */
  val Scan: CrawlLimits =
    CrawlLimits(maxRequests = 1000, maxModules = 5000, maxBodyBytes = 32 * 1024 * 1024)

/** A crawl or snapshot that cannot go on; the command prints the message alone. */
final class CrawlError(message: String) extends RuntimeException(message)

/** Reads `paraminfo` of every module of a wiki with plain GET requests. */
object Crawler:

  val BatchSize: Int = 50

  private val GeneratorPrefix = "MediaWiki "

  private val Version = raw"[0-9]+\.[0-9]+\.[0-9]+[0-9A-Za-z.+-]*".r

  /** A release (`1.43.13`) or a pre-release (`1.46.0-wmf.3`): the whole string, no whitespace. */
  def isVersion(text: String): Boolean = text.length <= MaxVersionLength && Version.matches(text)

  /** The longest version string taken as one. */
  private val MaxVersionLength = 40

  /** Reads a body of at most `max` bytes, and no more than `max + 1` of a longer one. */
  private[codegen] def readLimited(in: InputStream, max: Int): String =
    val bytes = in.readNBytes(math.min(max.toLong + 1, Int.MaxValue.toLong).toInt)
    if bytes.length > max then throw CrawlError(s"a response is over the cap maxBodyBytes = $max")
    new String(bytes, StandardCharsets.UTF_8)

  /** The message of a request to `address` that got no answer. */
  private[codegen] def unreachable(address: Uri, e: SttpClientException): String =
    val reason = Option(e.cause).fold(e.getClass.getSimpleName)(c =>
      s"${c.getClass.getSimpleName}: ${c.getMessage}"
    )
    s"cannot reach $address: ${Shown(reason, Shown.ListLength)}"

  /** The version of the wiki, then `main` and every module reachable through `submodules`, with the
    * help of every module.
    */
  def crawl(
      endpoint: Uri,
      userAgent: String,
      backend: SyncBackend,
      limits: CrawlLimits = CrawlLimits.Default
  ): Crawl = crawl(endpoint, userAgent, backend, limits, _ => true)

  /** The same, asking help only for the modules `helpFor` keeps (`Snapshot.keeps` of the set's
    * module sources): a module the set leaves out costs no help request, and a help pass that
    * leaves it out does not stop the crawl.
    */
  def crawl(
      endpoint: Uri,
      userAgent: String,
      backend: SyncBackend,
      limits: CrawlLimits,
      helpFor: ujson.Value => Boolean
  ): Crawl =
    val wiki = Requests(endpoint, userAgent, backend, limits)
    def stop(what: String)(reason: String): Nothing = throw CrawlError(s"$what: $reason")

    val mediawiki =
      wiki.get(SiteInfo*).flatMap(versionOf).fold(stop(SiteInfoStep), identity)
    val held = mutable.LinkedHashMap.empty[String, ujson.Value]

    /** Asks `paraminfo` for `modules` in `format`; the module objects of the reply, with its raw
      * body for the warnings. Counts against `maxRequests`.
      */
    def ask(modules: Seq[String], format: String): (ujson.Value, Vector[ujson.Value]) =
      val shownList = Shown(modules.mkString("|"), Shown.ListLength)
      wiki.paraminfo(modules, format).fold(stop(s"paraminfo of $shownList"), identity)

    def pathOf(module: ujson.Value, shownList: String): String =
      Requests.pathOf(module).getOrElse {
        throw CrawlError(s"paraminfo of $shownList: a module without a path")
      }

    /** Asks for `modules`; every path of `expected` must be in the reply. */
    def paraminfo(modules: Seq[String], expected: Seq[String]): Unit =
      val (reply, returned) = ask(modules, NoHelp)
      val shownList = Shown(modules.mkString("|"), Shown.ListLength)
      val paths = returned.map { module =>
        val path = pathOf(module, shownList)
        hold(held, path, module, limits)
        path
      }.toSet
      val missing = expected.filterNot(paths.contains)
      if missing.nonEmpty then
        throw CrawlError(s"paraminfo did not return ${Shown.list(missing)}${warnings(reply)}")

    paraminfo(MainModules, expected = Seq(MainModule))
    Iterator
      .continually(absent(held))
      .takeWhile(_.nonEmpty)
      .foreach(_.grouped(BatchSize).foreach(batch => paraminfo(batch, expected = batch)))
    // Help only for the modules the set keeps: another module's help would cost requests, and a
    // help pass that left it out would stop the crawl.
    val paths =
      TreeSet.from(held.collect { case (path, module) if helpFor(module) => path }).toVector
    val raw = helpPass(paths, RawHelp, ask, pathOf)
    val wikitext = helpPass(paths, WikitextHelp, ask, pathOf)
    val help = paths.map(path => path -> HelpReply(raw(path), wikitext(path))).toMap
    Crawl(mediawiki, held.values.toVector, help)

  /** The version of the wiki, then `main` and every module reachable through `submodules`, without
    * help, going on past a module the wiki will not describe.
    *
    * A failed `siteinfo` (no answer, or no MediaWiki version in it) fails the whole crawl: no
    * version, no modules and that one failure. When `main|main+**` fails or leaves `main` out,
    * `main` is asked alone; only when that fails too does the crawl fail, keeping the version it
    * read, so that its caller can still refuse a wiki of another version. A batch that fails, or
    * whose reply leaves a module out, is asked again module by module, and each module that still
    * fails is a `CrawlFailure("paraminfo of {path}", why)`. The caps stop the crawl as they stop
    * `crawl`, with a `CrawlError`.
    */
  def crawlTolerant(
      endpoint: Uri,
      userAgent: String,
      backend: SyncBackend,
      limits: CrawlLimits
  ): TolerantCrawl =
    val wiki = Requests(endpoint, userAgent, backend, limits)
    wiki.get(SiteInfo*).flatMap(versionOf) match
      case Left(reason) =>
        TolerantCrawl(None, Vector.empty, Vector(CrawlFailure(SiteInfoStep, reason)))
      case Right(mediawiki) =>
        val held = mutable.LinkedHashMap.empty[String, ujson.Value]
        val failed = mutable.LinkedHashMap.empty[String, String]

        /** Asks for `modules` and holds what the reply has of them; the reason of each one asked
          * and not held.
          */
        def attempt(modules: Seq[String]): Map[String, String] =
          wiki.paraminfo(modules, NoHelp) match
            case Left(reason)             => modules.map(_ -> reason).toMap
            case Right((reply, returned)) =>
              returned.foreach { module =>
                Requests.pathOf(module).foreach(path => hold(held, path, module, limits))
              }
              val why = s"the reply does not hold it${warnings(reply)}"
              modules.filterNot(held.contains).map(_ -> why).toMap

        /** A batch, then each module of a failed batch alone. */
        def batch(modules: Seq[String]): Unit =
          val missing = attempt(modules)
          if modules.size == 1 then failed ++= missing
          else
            modules.filter(missing.contains).foreach { path =>
              failed ++= attempt(Seq(path))
            }

        // A module that fails while the wiki describes it fails the whole wildcard request, so
        // `main` is asked again alone; the walk below then reaches the other modules.
        val main = attempt(MainModules)
          .get(MainModule)
          .flatMap(_ => attempt(Seq(MainModule)).get(MainModule))
        main match
          case Some(reason) =>
            TolerantCrawl(
              Some(mediawiki),
              Vector.empty,
              Vector(CrawlFailure(s"paraminfo of $MainModule", reason))
            )
          case None =>
            Iterator
              .continually(absent(held).filterNot(failed.contains))
              .takeWhile(_.nonEmpty)
              .foreach(_.grouped(BatchSize).foreach(batch))
            val failures = failed.toVector.map((path, reason) =>
              CrawlFailure(s"paraminfo of ${Shown(path)}", reason)
            )
            TolerantCrawl(Some(mediawiki), held.values.toVector, failures)

  /** The step that reads the version, as a failure names it. */
  private val SiteInfoStep = "siteinfo"
  private val SiteInfo =
    Seq("action" -> "query", "meta" -> "siteinfo", "siprop" -> "general")
  private val MainModule = "main"
  private val MainModules = Seq(MainModule, "main+**")

  /** Holds a module under its path, unless one is held already; past `maxModules`, stops. */
  private def hold(
      held: mutable.LinkedHashMap[String, ujson.Value],
      path: String,
      module: ujson.Value,
      limits: CrawlLimits
  ): Unit =
    if !held.contains(path) then
      if held.size >= limits.maxModules then
        throw CrawlError(
          s"the wiki has more than ${limits.maxModules} modules (cap maxModules = " +
            s"${limits.maxModules})"
        )
      held(path) = module

  /** ` (warnings: …)` when the reply has warnings, else nothing. */
  private def warnings(reply: ujson.Value): String =
    reply.objOpt
      .flatMap(_.get("warnings"))
      .fold("")(w => s" (warnings: ${Shown(ujson.write(w), Shown.ListLength)})")

  /** The version in `siteinfo`'s generator string, or why there is none. */
  private[codegen] def versionOf(general: ujson.Value): Either[String, String] =
    val generator = general.objOpt
      .flatMap(_.get("query"))
      .flatMap(_.objOpt)
      .flatMap(_.get("general"))
      .flatMap(_.objOpt)
      .flatMap(_.get("generator"))
      .collect { case ujson.Str(s) => s }
    generator match
      case Some(g) if g.startsWith(GeneratorPrefix) =>
        val rest = g.stripPrefix(GeneratorPrefix)
        if isVersion(rest) then Right(rest)
        else Left(s"the generator string is not a version: ${Shown(rest)}")
      case other =>
        Left(s"no MediaWiki version in generator ${Shown(other.getOrElse("(none)"))}")

  /** The GET requests of one crawl: each gives the reply's JSON or why it failed (without the
    * step's name), and a cap exceeded throws a `CrawlError`. `paraminfo` counts against
    * `maxRequests`.
    */
  private final class Requests(
      endpoint: Uri,
      userAgent: String,
      backend: SyncBackend,
      limits: CrawlLimits
  ):
    private val requests = AtomicInteger(0)

    def get(params: (String, String)*): Either[String, ujson.Value] =
      val uri = endpoint.addParams((params :+ ("format" -> "json") :+ ("formatversion" -> "2"))*)
      val sent =
        try
          Right(
            basicRequest
              .get(uri)
              .header("User-Agent", userAgent)
              .followRedirects(false)
              .response(asInputStreamAlways(readLimited(_, limits.maxBodyBytes)))
              .send(backend)
          )
        catch case e: SttpClientException => Left(unreachable(endpoint, e))
      for
        response <- sent
        body <- answered(response)
        json <- parsed(body)
        _ <- errors(json)
          .map(codes => s"the wiki answered with ${Shown(codes, Shown.ListLength)}")
          .toLeft(())
      yield json

    private def answered(response: Response[String]): Either[String, String] =
      if response.code.isRedirect then
        // only the host: a redirect's path or query may carry anything
        val target = response.header("Location").flatMap(Uri.parse(_).toOption).flatMap(_.host)
        Left(
          s"HTTP ${response.code.code}, a redirect" +
            target.fold("")(host => s" to host ${Shown(host)}") + " (not followed)"
        )
      else if !response.code.isSuccess then Left(s"HTTP ${response.code.code}")
      else Right(response.body)

    private def parsed(body: String): Either[String, ujson.Value] =
      try Right(ujson.read(body))
      catch case _: Exception => Left("the reply is not JSON")

    /** Asks `paraminfo` for `modules` in `format`: the reply and its module objects. */
    def paraminfo(
        modules: Seq[String],
        format: String
    ): Either[String, (ujson.Value, Vector[ujson.Value])] =
      if requests.incrementAndGet() > limits.maxRequests then
        throw CrawlError(
          s"the crawl needs more than ${limits.maxRequests} paraminfo requests " +
            s"(cap maxRequests = ${limits.maxRequests}); the wiki keeps naming modules"
        )
      val query =
        Seq("action" -> "paraminfo", "modules" -> modules.mkString("|"), "helpformat" -> format) ++
          (if format == NoHelp then Seq.empty else Seq("uselang" -> HelpLanguage))
      get(query*).map { reply =>
        val returned = reply.objOpt
          .flatMap(_.get("paraminfo"))
          .flatMap(_.objOpt)
          .flatMap(_.get("modules"))
          .flatMap(_.arrOpt)
          .fold(Vector.empty[ujson.Value])(_.toVector)
        (reply, returned)
      }

  private object Requests:
    /** The `path` of a module object, if it is a string. */
    def pathOf(module: ujson.Value): Option[String] =
      module.objOpt.flatMap(_.get("path")).collect { case ujson.Str(p) => p }

  private val NoHelp = "none"
  private val RawHelp = "raw"
  private val WikitextHelp = "wikitext"
  private val HelpLanguage = "en"

  /** The module object of every path, asked in sorted batches in `format`. */
  private def helpPass(
      paths: Vector[String],
      format: String,
      ask: (Seq[String], String) => (ujson.Value, Vector[ujson.Value]),
      pathOf: (ujson.Value, String) => String
  ): Map[String, ujson.Value] =
    val found = mutable.Map.empty[String, ujson.Value]
    paths.grouped(BatchSize).foreach { batch =>
      val (_, returned) = ask(batch, format)
      val shown = Shown(batch.mkString("|"), Shown.ListLength)
      returned.foreach(module => found(pathOf(module, shown)) = module)
      val missing = batch.filterNot(found.contains)
      if missing.nonEmpty then
        throw CrawlError(
          s"help ($format) did not return ${Shown.list(missing)}"
        )
    }
    found.toMap

  /** The `error` code or the `errors` codes of a reply, if it has any. */
  private def errors(json: ujson.Value): Option[String] =
    def code(error: ujson.Value): String =
      error.objOpt.flatMap(_.get("code")).collect { case ujson.Str(c) => c }.getOrElse("an error")
    json.objOpt.flatMap { obj =>
      val listed = obj.get("errors").flatMap {
        case ujson.Arr(items) if items.isEmpty => None
        case ujson.Arr(items)                  => Some(items.map(code).mkString(", "))
        case _                                 => Some("an error")
      }
      listed orElse obj.get("error").map(code)
    }

  /** The submodule paths named by the held modules that are not held, sorted. */
  private def absent(held: mutable.LinkedHashMap[String, ujson.Value]): Vector[String] =
    val named = for
      module <- held.values
      key <- Seq("parameters", "templatedparameters")
      parameters <- module.obj.get(key).flatMap(_.arrOpt).toSeq
      parameter <- parameters
      submodules <- parameter.objOpt.flatMap(_.get("submodules")).flatMap(_.objOpt).toSeq
      case ujson.Str(path) <- submodules.values
    yield path
    TreeSet.from(named).filterNot(held.contains).toVector
