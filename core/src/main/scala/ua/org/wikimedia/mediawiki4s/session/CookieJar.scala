package ua.org.wikimedia.mediawiki4s.session

import java.time.Instant
import java.util.Locale

import scala.collection.immutable.SortedMap
import scala.util.Try

import sttp.model.Uri
import sttp.model.headers.CookieWithMeta

/** The cookies of one API endpoint. It serves exactly one URL, so it honours only what a MediaWiki
  * session needs: one cookie per name, expiry by `Max-Age` (which wins) or `Expires`, a `Domain`
  * that is the endpoint's host or a parent of it, a `Path` that covers the endpoint's path, and
  * `Secure`. It holds at most `MaxNames` cookies. `toString` names the cookies but never shows a
  * value.
  *
  * `epoch` counts the clears: `cleared` starts a new one and `updated` keeps it. The pipeline
  * applies an answer's cookies only while the jar is still in the epoch its request was sent in, so
  * an answer that lands after a clear cannot bring back the session the clear ended. The epoch is
  * part of equality: an empty jar after a clear is not equal to the fresh one, and nothing compares
  * jars across a clear.
  */
private[mediawiki4s] final case class CookieJar private (
    host: String,
    path: String,
    secure: Boolean,
    cookies: Map[String, CookieJar.Stored],
    epoch: Long
):

  /** The jar after the response's `Set-Cookie` values, received at `now`. Never throws: a value
    * that does not parse, has no name, holds a control character or does not apply to the endpoint
    * is skipped, and so is a new name once the jar is full; a value that has expired removes the
    * cookie of its name.
    */
  def updated(setCookie: Seq[String], now: Instant): CookieJar =
    val live = cookies.filter((_, stored) => stored.liveAt(now))
    copy(cookies = setCookie.foldLeft(live) { (jar, value) =>
      Try(CookieWithMeta.parse(value)).toOption.flatMap(_.toOption) match
        case Some(c) if c.name.nonEmpty && printable(c.name) && printable(c.value) && applies(c) =>
          Try(expiry(c, now)).toOption match
            case Some(Some(at)) if !at.isAfter(now) => jar - c.name
            case Some(expires) if jar.contains(c.name) || jar.size < CookieJar.MaxNames =>
              jar.updated(c.name, CookieJar.Stored(c.value, expires))
            case _ => jar
        case _ => jar
    })

  /** The `Cookie` header value, `"a=1; b=2"` in name order; `None` when no cookie is live. */
  def header(now: Instant): Option[String] =
    val live = SortedMap.from(cookies).filter((_, stored) => stored.liveAt(now))
    Option.when(live.nonEmpty)(live.map((name, stored) => s"$name=${stored.value}").mkString("; "))

  /** No cookie, in a new epoch. */
  def cleared: CookieJar = copy(cookies = Map.empty, epoch = epoch + 1)

  override def toString: String =
    val names = cookies.keys.toVector.sorted.mkString(", ")
    s"CookieJar($host, $path, secure = $secure, epoch = $epoch, cookies: $names)"

  /** When the cookie stops being sent: `Max-Age` (capped) wins over `Expires`; `None` for a session
    * cookie.
    */
  private def expiry(c: CookieWithMeta, now: Instant): Option[Instant] =
    c.maxAge.map(s => now.plusSeconds(s.max(0L).min(CookieJar.MaxAgeLimit))).orElse(c.expires)

  /** No control character, which would break the `Cookie` header or inject another one. */
  private def printable(text: String): Boolean = text.forall(ch => ch >= ' ' && ch != '\u007f')

  private def applies(c: CookieWithMeta): Boolean =
    domainMatches(c.domain.filter(_.nonEmpty)) && pathMatches(c.path.filter(_.nonEmpty)) &&
      (secure || !c.secure)

  private def domainMatches(domain: Option[String]): Boolean = domain.forall { d =>
    val name = d.stripPrefix(".").toLowerCase(Locale.ROOT)
    name.nonEmpty && (host == name || host.endsWith("." + name))
  }

  private def pathMatches(cookiePath: Option[String]): Boolean = cookiePath.forall { p =>
    path == p || (path.startsWith(p) && (p.endsWith("/") || path.charAt(p.length) == '/'))
  }

private[mediawiki4s] object CookieJar:

  /** The longest `Max-Age` honoured, 400 days, as browsers cap it; it also keeps the arithmetic on
    * `Instant` in range.
    */
  private val MaxAgeLimit: Long = 400L * 24 * 60 * 60

  /** The most cookies one jar holds; a MediaWiki session needs a handful. */
  val MaxNames: Int = 50

  /** A cookie's value and the instant from which it is no longer sent. */
  final case class Stored(value: String, expires: Option[Instant]):
    def liveAt(now: Instant): Boolean = expires.forall(now.isBefore)
    override def toString: String = s"Stored(***, ${expires.toString})"

  /** The empty jar of the one URL it serves: that URL's host, path and scheme. */
  def forEndpoint(endpoint: Uri): CookieJar =
    CookieJar(
      endpoint.host.getOrElse("").toLowerCase(Locale.ROOT),
      endpoint.path.mkString("/", "/", ""),
      !endpoint.scheme.exists(_.equalsIgnoreCase("http")),
      Map.empty,
      epoch = 0
    )
