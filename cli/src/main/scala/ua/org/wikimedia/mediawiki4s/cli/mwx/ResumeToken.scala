package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HexFormat
import java.util.Locale

import scala.util.Try

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.Continuation
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.session.Credentials

/** Where a stopped read goes on: the `continue` object of the request whose answer was being read
  * (`{}` for the first request), the read it belongs to and how many of that answer's rows were
  * already given, so a resume asks that answer again and skips them.
  *
  * @param continue
  *   the continuation's keys, each with its value as a string
  * @param read
  *   the digest of the read ([[ResumeToken.Read]]): a token resumes only the read that printed it
  * @param skip
  *   the rows of the answer already given, at least 0
  */
private[mediawiki4s] final case class ResumeToken(continue: ujson.Obj, read: String, skip: Int):

  /** The token as compact JSON, `{"continue":{…},"read":"…","skip":k}`, which
    * [[ResumeToken.decode]] reads.
    */
  def encode: String =
    ujson.write(
      ujson.Obj(
        ResumeToken.ContinueKey -> continue,
        ResumeToken.ReadKey -> read,
        ResumeToken.SkipKey -> skip
      )
    )

  /** The continuation the request is asked with: none for `{}`, the request as given. */
  private[mwx] def continuation: Option[Continuation] =
    Option.when(continue.value.nonEmpty)(
      Continuation(continue.value.iterator.map((key, value) => key -> value.str).toMap)
    )

  /** Whether the token is the read's very start: it would only run the read again. */
  private[mwx] def atStart: Boolean = continue.value.isEmpty && skip == 0

private[mediawiki4s] object ResumeToken:

  private val ContinueKey = "continue"
  private val ReadKey = "read"
  private val SkipKey = "skip"

  /** How many hex digits of the SHA-256 a token keeps. */
  val DigestLength: Int = 16

  private val DigestAlgorithm = "SHA-256"
  private val DigestPattern = s"[0-9a-f]{$DigestLength}".r

  /** The parameters a read's digest leaves out: those the library adds (the pipeline's, the
    * session's assertion and token) and `maxlag`, which configures the wiki.
    */
  private val NotOfTheRead: Set[String] = Replay.Dropped + Replay.MaxLagName

  private val Unreadable =
    UsageError("--resume takes the token a read printed, in its quotes: it is not JSON")
  private val NotAToken = UsageError(
    """--resume takes the token a read printed: {"continue":{…},"read":"…","skip":n}, nothing else"""
  )
  private val BadContinue =
    UsageError("the resume token's continue must be an object of strings, as a read prints it")
  private val SecretKey = UsageError(
    "the resume token's continue names a parameter that holds a secret: a read never prints one"
  )
  private val BadSkip =
    UsageError("the resume token's skip must be a whole number of rows, 0 or more")

  /** Said when a token is given to a read other than the one that printed it. */
  val OtherRead: UsageError = UsageError(
    "the resume token belongs to another read: resume with the same wiki, account, action and " +
      "parameters"
  )

  /** The default port of each scheme, which an address may name or leave out. */
  private val DefaultPorts = Map("https" -> 443, "http" -> 80)

  /** `endpoint` as a read's digest names it: its scheme and host in lower case, without a default
    * port, a fragment or user info, so the spellings of one address name one wiki; http and https,
    * another port or another path stay other wikis.
    */
  private def canonical(endpoint: Uri): Uri =
    val scheme = endpoint.scheme.map(_.toLowerCase(Locale.ROOT))
    val lowered = endpoint.host.fold(endpoint)(host => endpoint.host(host.toLowerCase(Locale.ROOT)))
    val port = endpoint.port.filterNot(port => scheme.flatMap(DefaultPorts.get).contains(port))
    lowered.scheme(scheme).port(port).fragment(None).userInfo(None)

  /** The account a read's digest names for an OAuth 2 login: the token is never part of it. */
  private val OAuth2Account = "oauth2"

  /** The account `credentials` log in as, by its kind and its user name (an OAuth 2 login by its
    * kind alone): never a password or a token.
    */
  private def accountOf(credentials: Credentials): String = credentials match
    case Credentials.BotPassword(user, _) => s"bot:$user"
    case Credentials.Account(user, _)     => s"account:$user"
    case Credentials.OAuth2(_)            => OAuth2Account

  /** A read as its tokens name it: the wiki's endpoint (the api.php address, [[canonical]]), the
    * account the credentials name (none for an anonymous read), the action and the parameters of
    * `request` as sent (wire names and values, sorted by name; of a name in `secrets` the name
    * alone, so a digest cannot be searched for a password) and the row mode, without the parameters
    * the library adds, `maxlag` and the keys a token's `continue` sets (a resume replaces them).
    * The output format and the row limit are not part of it, so a token of one wiki or account does
    * not resume the same words on another.
    */
  private[mwx] final class Read(
      request: ApiRequest,
      mode: RowMode,
      secrets: Set[String],
      endpoint: Uri,
      credentials: Option[Credentials]
  ):

    /** The token of a request asked with `continuation` (none: the first request), `skip` rows of
      * its answer given; the keys in order, so one position always prints as one token.
      */
    def at(continuation: Option[Continuation], skip: Int): ResumeToken =
      val keys =
        continuation.fold(Map.empty[String, String])(_.params).toVector.sortBy((key, _) => key)
      val continue = ujson.Obj.from(keys.map((key, value) => key -> ujson.Str(value)))
      ResumeToken(continue, digest(continue.value.keySet.toSet), skip)

    /** Whether `token` was printed by this read. */
    def owns(token: ResumeToken): Boolean =
      token.read == digest(token.continue.value.keySet.toSet)

    private def digest(continued: Set[String]): String =
      val params = request.params
        .filterNot((name, _) => NotOfTheRead(name) || continued(name))
        .sortBy((name, _) => name)
        .map { (name, value) =>
          if secrets(name) then ujson.Arr(name)
          else ujson.Arr(name, Replay.wire(value))
        }
      val wiki = canonical(endpoint).toString
      val account = credentials.fold[ujson.Value](ujson.Null)(c => ujson.Str(accountOf(c)))
      val text = ujson.write(
        ujson.Arr(wiki, account, request.action, modeName, ujson.Arr.from(params))
      )
      val bytes =
        MessageDigest.getInstance(DigestAlgorithm).digest(text.getBytes(StandardCharsets.UTF_8))
      HexFormat.of().formatHex(bytes).take(DigestLength)

    private def modeName: String = mode match
      case RowMode.ListItems(key) => s"list:$key"
      case RowMode.Pages          => "pages"
      case RowMode.Responses      => "responses"

  /** The token `text` holds; a usage error that never shows the text when it is not one. */
  def decode(text: String): Either[UsageError, ResumeToken] =
    for
      value <- Try(ujson.read(text)).toOption.toRight(Unreadable)
      fields <- value.objOpt
        .filter(_.keySet == Set(ContinueKey, ReadKey, SkipKey))
        .toRight(NotAToken)
      read <- fields(ReadKey).strOpt.filter(DigestPattern.matches).toRight(NotAToken)
      continue <- fields(ContinueKey) match
        case keys: ujson.Obj if keys.value.keys.exists(ApiRequest.isSecret)  => Left(SecretKey)
        case keys: ujson.Obj if keys.value.values.forall(_.strOpt.isDefined) => Right(keys)
        case _                                                               => Left(BadContinue)
      skip <- fields(SkipKey).numOpt
        .filter(n => n >= 0 && n.isWhole && n <= Int.MaxValue)
        .map(_.toInt)
        .toRight(BadSkip)
    yield ResumeToken(continue, read, skip)
