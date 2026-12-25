package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8

import ua.org.wikimedia.mediawiki4s.bots.ui.Response

/** The files of the built page. */
trait Assets:

  /** The answer to a GET of `path`, `None` when the page has no such file. */
  def file(path: Vector[String]): Option[Response]

object Assets:

  private val Ok = 200
  private val Unavailable = 503

  /** Where the page's build puts its files among the resources (`bots/metrics/web`). */
  private val Root = "ua/org/wikimedia/mediawiki4s/bots/metrics/ui/web"

  private val NotBuilt = "the page was not built: npm run build in bots/metrics/web"

  /** The page loads only files of this server, runs no script written in the page, and is shown in
    * no other page. Codex's stylesheet has images as `data:` addresses.
    */
  private val Policy = "Content-Security-Policy" ->
    ("default-src 'self'; img-src 'self' data:; object-src 'none'; base-uri 'none'; " +
      "frame-ancestors 'none'")

  /** The licences of the packages in the page, written by its build. */
  private val Licences = "licences.txt"

  private val PlainName = "[A-Za-z0-9._-]+".r

  /** The kinds of files a built page has; a file of another kind is not served. */
  private val ContentTypes = Map(
    "js" -> "text/javascript; charset=utf-8",
    "css" -> "text/css; charset=utf-8",
    "svg" -> "image/svg+xml",
    "json" -> "application/json; charset=utf-8",
    "txt" -> "text/plain; charset=utf-8",
    "woff2" -> "font/woff2"
  )

  /** The page among the bot's own resources. It is at the empty path and says how it is built when
    * it was not; its other files are at `assets/{file}`.
    */
  val resources: Assets = of(getClass.getClassLoader)

  /** The page among the resources that `loader` finds. */
  private[ui] def of(loader: ClassLoader): Assets =
    case Vector()               => Some(page(loader))
    case Vector("assets", name) => file(loader, name, s"assets/$name")
    case Vector(Licences)       => file(loader, Licences, Licences)
    case _                      => None

  /** The file at `path` of the page, by the kind that its `name` tells. */
  private def file(loader: ClassLoader, name: String, path: String): Option[Response] =
    for
      contentType <- contentType(name)
      bytes <- read(loader, path)
    yield Response.asset(contentType, bytes)

  private def page(loader: ClassLoader): Response =
    read(loader, "index.html").fold(Response.refused(Unavailable, NotBuilt))(bytes =>
      Response.html(Ok, String(bytes, UTF_8)).copy(headers = Vector(Policy))
    )

  /** The content type of a file by its extension; `None` for a name that is not plain, `..` among
    * them, or has no extension of the page's files.
    */
  private def contentType(name: String): Option[String] =
    Option
      .when(PlainName.matches(name) && name != "..")(name.split('.'))
      .filter(_.length > 1)
      .flatMap(_.lastOption)
      .flatMap(ContentTypes.get)

  private def read(loader: ClassLoader, file: String): Option[Array[Byte]] =
    Option(loader.getResourceAsStream(s"$Root/$file")).map { stream =>
      try stream.readAllBytes
      finally stream.close()
    }
