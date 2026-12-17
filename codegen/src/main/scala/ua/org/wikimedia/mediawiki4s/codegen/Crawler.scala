package ua.org.wikimedia.mediawiki4s.codegen

import scala.collection.immutable.TreeSet
import scala.collection.mutable
import sttp.client4.*
import sttp.model.Uri

/** What a crawl read: the version the wiki reports, and every module object, each path once. */
final case class Crawl(mediawiki: String, modules: Vector[ujson.Value])

/** The bounds of one crawl; exceeding one fails the crawl, and nothing is written.
  *
  * @param maxRequests
  *   the `paraminfo` requests of a crawl. A Wikimedia wiki answers `main+**` in one; the container
  *   needs a few rounds of 50 modules; 100 requests is room for 5,000 modules.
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

/** A crawl or snapshot that cannot go on; the command prints the message alone. */
final class CrawlError(message: String) extends RuntimeException(message)

/** Reads `paraminfo` of every module of a wiki with plain GET requests. */
object Crawler:

  val BatchSize: Int = 50

  private val GeneratorPrefix = "MediaWiki "

  private val Version = raw"[0-9]+\.[0-9]+\.[0-9]+[0-9A-Za-z.+-]*".r

  /** A release (`1.43.13`) or a pre-release (`1.46.0-wmf.3`): the whole string, no whitespace. */
  def isVersion(text: String): Boolean = text.length <= 40 && Version.matches(text)

  /** Reads a body of at most `max` bytes, and no more than `max + 1` of a longer one. */
  private[codegen] def readLimited(in: java.io.InputStream, max: Int): String =
    val out = new java.io.ByteArrayOutputStream
    val buffer = new Array[Byte](8192)
    var total = 0L
    var n = in.read(buffer, 0, math.min(buffer.length.toLong, max.toLong + 1 - total).toInt)
    while n >= 0 do
      total += n
      if total > max then throw CrawlError(s"a response is over the cap maxBodyBytes = $max")
      out.write(buffer, 0, n)
      n = in.read(buffer, 0, math.min(buffer.length.toLong, max.toLong + 1 - total).toInt)
    out.toString(java.nio.charset.StandardCharsets.UTF_8)

  /** The version of the wiki, then `main` and every module reachable through `submodules`. */
  def crawl(
      endpoint: Uri,
      userAgent: String,
      backend: SyncBackend,
      limits: CrawlLimits = CrawlLimits.Default
  ): Crawl =
    def get(what: String, params: (String, String)*): ujson.Value =
      val uri = endpoint.addParams((params :+ ("format" -> "json") :+ ("formatversion" -> "2"))*)
      val response =
        try
          basicRequest
            .get(uri)
            .header("User-Agent", userAgent)
            .followRedirects(false)
            .response(asInputStreamAlways(readLimited(_, limits.maxBodyBytes)))
            .send(backend)
        catch
          case e: SttpClientException =>
            val reason = Option(e.cause).fold(e.getClass.getSimpleName)(c =>
              s"${c.getClass.getSimpleName}: ${c.getMessage}"
            )
            throw CrawlError(
              s"$what: cannot reach ${endpoint.toString}: ${Shown(reason, Shown.ListLength)}"
            )
      if response.code.isRedirect then
        // only the host: a redirect's path or query may carry anything
        val target = response.header("Location").flatMap(Uri.parse(_).toOption).flatMap(_.host)
        throw CrawlError(
          s"$what: HTTP ${response.code.code}, a redirect" +
            target.fold("")(host => s" to host ${Shown(host)}") + " (not followed)"
        )
      if !response.code.isSuccess then throw CrawlError(s"$what: HTTP ${response.code.code}")
      val json =
        try ujson.read(response.body)
        catch case _: Exception => throw CrawlError(s"$what: the reply is not JSON")
      errors(json).foreach(codes =>
        throw CrawlError(s"$what: the wiki answered with ${Shown(codes, Shown.ListLength)}")
      )
      json

    val general = get("siteinfo", "action" -> "query", "meta" -> "siteinfo", "siprop" -> "general")
    val generator = general.objOpt
      .flatMap(_.get("query"))
      .flatMap(_.objOpt)
      .flatMap(_.get("general"))
      .flatMap(_.objOpt)
      .flatMap(_.get("generator"))
      .collect { case ujson.Str(s) => s }
    val mediawiki = generator match
      case Some(g) if g.startsWith(GeneratorPrefix) =>
        val rest = g.stripPrefix(GeneratorPrefix)
        if !isVersion(rest) then
          throw CrawlError(s"siteinfo: the generator string is not a version: ${Shown(rest)}")
        rest
      case other =>
        throw CrawlError(
          s"siteinfo: no MediaWiki version in generator ${Shown(other.getOrElse("(none)"))}"
        )

    var requests = 0
    val held = mutable.LinkedHashMap.empty[String, ujson.Value]

    /** Asks for `modules`; every path of `expected` must be in the reply. */
    def paraminfo(modules: Seq[String], expected: Seq[String]): Unit =
      val list = modules.mkString("|")
      val shownList = Shown(list, Shown.ListLength)
      requests += 1
      if requests > limits.maxRequests then
        throw CrawlError(
          s"the crawl needs more than ${limits.maxRequests} paraminfo requests " +
            s"(cap maxRequests = ${limits.maxRequests}); the wiki keeps naming modules"
        )
      val reply = get(
        s"paraminfo of $shownList",
        "action" -> "paraminfo",
        "modules" -> list,
        "helpformat" -> "none"
      )
      val returned = reply.objOpt
        .flatMap(_.get("paraminfo"))
        .flatMap(_.objOpt)
        .flatMap(_.get("modules"))
        .flatMap(_.arrOpt)
        .fold(Vector.empty[ujson.Value])(_.toVector)
      val paths = returned.map { module =>
        val path =
          module.objOpt.flatMap(_.get("path")).collect { case ujson.Str(p) => p }.getOrElse {
            throw CrawlError(s"paraminfo of $shownList: a module without a path")
          }
        if !held.contains(path) then
          if held.size >= limits.maxModules then
            throw CrawlError(
              s"the wiki has more than ${limits.maxModules} modules (cap maxModules = " +
                s"${limits.maxModules})"
            )
          held(path) = module
        path
      }.toSet
      val missing = expected.filterNot(paths.contains)
      if missing.nonEmpty then
        val warnings =
          reply.objOpt
            .flatMap(_.get("warnings"))
            .fold("")(w => s" (warnings: ${Shown(ujson.write(w), Shown.ListLength)})")
        throw CrawlError(s"paraminfo did not return ${Shown.list(missing)}$warnings")

    paraminfo(Seq("main", "main+**"), expected = Seq("main"))
    var missing = absent(held)
    while missing.nonEmpty do
      missing.grouped(BatchSize).foreach(batch => paraminfo(batch, expected = batch))
      missing = absent(held)
    Crawl(mediawiki, held.values.toVector)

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
