package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.util.Locale

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.cli.Suggest
import ua.org.wikimedia.mediawiki4s.cli.UsageError

/** Where `--wiki` (or `MWX_WIKI`) points: an alias, an api.php address or a host. */
private[mediawiki4s] object Endpoints:

  private val SchemeEnd = "://"
  private val Schemes = Set("http", "https")
  private val Slash = "/"

  /** A host name of at least two labels, with an optional port. */
  private val Host =
    "[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)+(?::[0-9]{1,5})?".r

  /** What an alias may be called: a word without a dot. */
  private val AliasName = "[A-Za-z0-9_-]+".r

  /** A host of one label with a port (`localhost:8080`), which needs its address. */
  private val SingleLabel = "[A-Za-z0-9-]+:[0-9]{1,5}".r

  private val OneLabel =
    "a host without a dot is given as its address, such as http://localhost:8080/api.php"

  private val Http = "http"
  private val Localhost = "localhost"

  /** An IPv4 address of the loopback network 127.0.0.0/8, written as four decimal octets. */
  private val LoopbackV4 = "127(?:\\.(?:25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])){3}".r
  private val LoopbackV6 = Set("::1", "[::1]")

  private val Forms = "give a host (example.org), an api.php address or an alias"

  /** The endpoint of `wiki`: the value of the alias of that name first (read by the rules below);
    * an `http` or `https` address as given, a trailing `/` removed; a host (`example.org`, with an
    * optional port) as `https://{host}/w/api.php`. Anything else is a usage error, which names an
    * unknown alias but never shows an address, since one may hold a password: an address with a
    * user name or password, or with a query, is refused.
    */
  def resolve(wiki: String, aliases: Map[String, String]): Either[UsageError, Uri] =
    aliases.get(wiki) match
      case Some(endpoint) =>
        direct(endpoint).left.map(_ =>
          UsageError(
            s"the alias $wiki names no endpoint: give a host (example.org) or an api.php address"
          )
        )
      case None if AliasName.matches(wiki) =>
        Left(
          UsageError(
            s"unknown wiki alias $wiki; $OneLabel",
            Suggest.nearest(wiki, aliases.keys.toVector.sorted)
          )
        )
      case None => direct(wiki)

  /** An address or a host, without aliases. */
  private def direct(text: String): Either[UsageError, Uri] =
    val trimmed = text.strip.stripSuffix(Slash)
    trimmed.indexOf(SchemeEnd) match
      case -1 if Host.matches(trimmed)        => parse(s"https://$trimmed/w/api.php")
      case -1 if SingleLabel.matches(trimmed) => Left(UsageError(OneLabel))
      case -1                                 => Left(UsageError(s"cannot read the wiki: $Forms"))
      case at                                 =>
        if !Schemes(trimmed.substring(0, at).toLowerCase(Locale.ROOT)) then
          Left(UsageError("a wiki address starts with http or https"))
        else
          parse(trimmed).flatMap { uri =>
            if uri.userInfo.isDefined then
              Left(UsageError("a wiki address holds no user name or password"))
            else if uri.params.toSeq.nonEmpty then
              Left(UsageError("a wiki address is the api.php address alone, without a query"))
            else if uri.host.forall(_.isEmpty) then
              Left(UsageError(s"cannot read the wiki: $Forms"))
            else Right(uri)
          }

  private def parse(text: String): Either[UsageError, Uri] =
    Uri.parse(text).left.map(_ => UsageError(s"cannot read the wiki: $Forms"))

  /** Whether a login may go to `endpoint`: over https, or over http to a loopback host, which is
    * `localhost`, an IPv4 address of 127.0.0.0/8 or `::1`, read from the host's text: no name is
    * resolved, so `127.example.org` is not loopback.
    */
  def secure(endpoint: Uri): Boolean =
    !endpoint.scheme.exists(_.equalsIgnoreCase(Http)) ||
      endpoint.host.exists { host =>
        val lower = host.toLowerCase(Locale.ROOT)
        lower == Localhost || LoopbackV4.matches(lower) || LoopbackV6(lower)
      }
