package ua.org.wikimedia.mediawiki4s.session

import scala.collection.immutable.SortedMap

import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiResponse}
import ua.org.wikimedia.mediawiki4s.modules.generated.ClientLoginParams
import ua.org.wikimedia.mediawiki4s.{DecodeError, LoginFailed}

/** A login through `action=clientlogin`, the wiki's `AuthManager`: one request with the account's
  * password, then as many answers to the wiki's challenges (a second factor, a new password) as it
  * asks for, until it answers `PASS`, `FAIL` or `RESTART`.
  *
  * This object holds the pure parts: the answer of one request ([[decode]] to a [[Status]]), the
  * next step of the login ([[move]]) and the two requests. A session drives them: it sends
  * [[firstRequest]], and for each [[Move.Ask]] hands the [[Challenge]] to a responder and sends its
  * [[Answer.Submit]] with [[continueRequest]], counting the answers it submitted (`rounds`) and the
  * times it started over (`restarts`).
  *
  * What the wiki sends is decided from MediaWiki 1.43 and 1.47 (`ApiAuthManagerHelper.php`,
  * `AuthenticationResponse.php` and `AuthManager.php`, under `includes/api/` and `includes/auth/`
  * in 1.43, `includes/Api/` and `includes/Auth/` in 1.47). Both requests ask for
  * `loginmessageformat=wikitext`, for which `ApiAuthManagerHelper::formatMessage` always sets the
  * key of a message as a string; so every message below is a plain `String`.
  */
object ClientLogin:

  /** One input the wiki asks for, from `ApiAuthManagerHelper::formatFields`.
    *
    * @param name
    *   the field's name, which is also the name of the parameter that answers it
    * @param kind
    *   the field's `type`: `string`, `password`, `select`, `checkbox`, `multiselect`, `button`,
    *   `hidden` or `null` (`AuthenticationRequest::getFieldInfo`, which declares `type` required)
    * @param label
    *   always sent: `formatFields` formats `$field['label']` unconditionally; `getFieldInfo`
    *   declares it required, but 1.47 lets a `null` field leave it out, and `formatFields` then
    *   sends `""`
    * @param help
    *   always sent, for the same reason as `label`
    * @param optional
    *   always sent: `formatFields` sets `!empty($field['optional'])`
    * @param sensitive
    *   always sent: `formatFields` sets `!empty($field['sensitive'])`
    * @param value
    *   the value of a `hidden` field, which the answer must send back as it is (a captcha's id),
    *   the text of a `null` field, or the default of another kind. `Option`: `formatFields` copies
    *   `value` only when the field's info has one (`array_intersect_key` with `type` and `value`),
    *   and `getFieldInfo` declares it optional; a `null` the info holds reads as `None` too. A
    *   number or a boolean reads as its JSON text, which is what the answer sends back.
    * @param options
    *   the choices of a `select` or `multiselect` field, value -> label, in the order sent. Empty
    *   when the server sends none: `formatFields` sends `options` only when the field's info has
    *   them (`isset( $field['options'] )`), which `getFieldInfo` gives only for those two kinds; a
    *   field without choices and a choice list that is empty mean the same, so there is no
    *   `Option`.
    */
  final case class Field(
      name: String,
      kind: String,
      label: String,
      help: String,
      optional: Boolean,
      sensitive: Boolean,
      value: Option[String],
      options: Vector[(String, String)]
  )

  /** One authentication request the wiki needs answered, from
    * `ApiAuthManagerHelper::formatRequests`.
    *
    * @param id
    *   the request's unique id (`getUniqueId`, by default its class name)
    * @param required
    *   `required`, `optional` or `primary-required`: `formatRequests` maps each of the three values
    *   `AuthenticationRequest::$required` can hold
    * @param provider
    *   always sent: `formatRequests` formats `describeCredentials()['provider']` unconditionally,
    *   and `describeCredentials` returns a message for it
    * @param account
    *   always sent, for the same reason as `provider` (`describeCredentials()['account']`)
    * @param fields
    *   in the order sent; always sent, because neither request sets `loginmergerequestfields` (with
    *   it the wiki would merge the fields of every request into one top-level `fields`)
    */
  final case class AuthRequest(
      id: String,
      required: String,
      provider: String,
      account: String,
      fields: Vector[Field]
  )

  /** The answer to one `clientlogin` request, as `formatAuthenticationResponse` builds it. */
  enum Status:

    /** Logged in. `username` is always sent: `formatAuthenticationResponse` leaves it out only for
      * a `PASS` without a user name, and `AuthManager` gives a login `PASS` only through
      * `newPass($user->getName())` (a provider's `PASS` without a user becomes `RESTART`).
      */
    case Pass(username: String)

    /** Refused. `message` and `code` (`messagecode`) are always sent for `FAIL`: `newFail` takes a
      * message, and `formatAuthenticationResponse` sets both for `FAIL`, `UI` and `RESTART`.
      */
    case Fail(message: String, code: String)

    /** The wiki asks for more input. `message` is always sent: 1.43's `newUI` takes a message, and
      * 1.47's, whose message is optional, has `formatAuthenticationResponse` send `""` for none;
      * `requests` always for `UI`, `REDIRECT` and `RESTART`.
      */
    case Ui(message: String, requests: Vector[AuthRequest])

    /** The wiki asks the user to visit `target` (`redirecttarget`, always sent for `REDIRECT`) and
      * come back. A `REDIRECT` carries no message.
      */
    case Redirect(target: String, requests: Vector[AuthRequest])

    /** A third party authenticated the user, but no local account is known: start again. `message`
      * is always sent (`newRestart` takes a message).
      */
    case Restart(message: String)

    /** The status as the wiki spells it. */
    def name: String = this match
      case Pass(_)        => "PASS"
      case Fail(_, _)     => "FAIL"
      case Ui(_, _)       => "UI"
      case Redirect(_, _) => "REDIRECT"
      case Restart(_)     => "RESTART"

  /** What a responder is asked to answer. */
  type Challenge = Status.Ui | Status.Redirect

  /** A responder's answer to a [[Challenge]]. */
  enum Answer:

    /** The values of the challenge's fields, by field name. `toString` shows the names only: a
      * value can be a password or a one-time code.
      */
    case Submit(fields: Map[String, String])

    /** Give up the login. */
    case Abort

    override def toString: String = this match
      case Submit(fields) => fields.keys.toVector.sorted.mkString("Submit(", ", ", ")")
      case Abort          => "Abort"

  /** The next step of a login after a [[Status]]. */
  enum Move:

    /** Logged in as `username`; the session still checks who it is. */
    case Finish(username: String)

    /** Hand the challenge to the responder, then send its answer. */
    case Ask(challenge: Challenge)

    /** Start again with a new login token and [[firstRequest]]. */
    case StartOver

    /** The login failed. */
    case Stop(failure: LoginFailed)

  /** The most answers a session submits in one login; a challenge after them stops it. */
  val MaxRounds: Int = 5

  /** The most times one login starts over after `RESTART`. */
  val MaxRestarts: Int = 1

  /** Reads the object `clientlogin` of an answer to [[firstRequest]] or [[continueRequest]];
    * `DecodeError` for an unknown status or for a value the status always carries that is missing.
    */
  def decode(response: ApiResponse): Status =
    val login = response.body.objOpt
      .flatMap(_.get("clientlogin"))
      .flatMap(_.objOpt)
      .getOrElse(missing("clientlogin"))
    def string(key: String): String =
      login.get(key).flatMap(_.strOpt).getOrElse(missing(s"clientlogin.$key"))
    def requests: Vector[AuthRequest] =
      login
        .get("requests")
        .flatMap(_.arrOpt)
        .getOrElse(missing("clientlogin.requests"))
        .toVector
        .map(authRequest)
    string("status") match
      case "PASS"     => Status.Pass(string("username"))
      case "FAIL"     => Status.Fail(string("message"), string("messagecode"))
      case "UI"       => Status.Ui(string("message"), requests)
      case "REDIRECT" => Status.Redirect(string("redirecttarget"), requests)
      case "RESTART"  => Status.Restart(string("message"))
      case other      =>
        throw DecodeError(
          s"unknown clientlogin status ${ujson.write(ujson.Str(other.take(ShownStatus)))}",
          new NoSuchElementException(other.take(ShownStatus))
        )

  /** The next step: [[Move.Finish]] on `PASS`; [[Move.Stop]] on `FAIL`, with the message code as
    * the reason; [[Move.Ask]] on `UI` or `REDIRECT` while fewer than [[MaxRounds]] answers were
    * submitted, else [[Move.Stop]]; [[Move.StartOver]] on `RESTART` while fewer than
    * [[MaxRestarts]] restarts were made, else [[Move.Stop]] with the message as the reason.
    *
    * @param rounds
    *   the answers submitted so far in this login
    * @param restarts
    *   the times this login started over so far
    */
  def move(status: Status, rounds: Int, restarts: Int): Move = status match
    case Status.Pass(username)      => Move.Finish(username)
    case Status.Fail(_, code)       => Move.Stop(LoginFailed(status.name, Some(code)))
    case challenge: Status.Ui       => ask(challenge, rounds)
    case challenge: Status.Redirect => ask(challenge, rounds)
    case Status.Restart(message)    =>
      if restarts < MaxRestarts then Move.StartOver
      else Move.Stop(LoginFailed(status.name, Some(message)))

  private def ask(challenge: Challenge, rounds: Int): Move =
    if rounds < MaxRounds then Move.Ask(challenge)
    else Move.Stop(LoginFailed(challenge.name, Some(s"no PASS after $MaxRounds answers")))

  /** The first request of a login: the account's user name and password, the URL the wiki returns
    * to after a `REDIRECT`, and the login token last. A POST that is not a write and has no token
    * type (`ClientLoginParams.toRequest` of a session action), so dry run and write pacing do not
    * apply to it.
    */
  private[mediawiki4s] def firstRequest(
      account: Credentials.Account,
      token: String,
      returnUrl: String
  ): ApiRequest =
    tokenLast(
      ClientLoginParams(token)
        .param("username", Single(account.user))
        .param("password", Single(account.password))
        .returnurl(returnUrl)
        .messageformat(ClientLoginParams.Messageformat.Wikitext)
        .toRequest
    )

  /** The request that continues a login with a responder's answer: `logincontinue`, the answer's
    * fields in key order, and the login token last; posted like [[firstRequest]].
    * `IllegalArgumentException`, whose message starts with the field's name, for a field named
    * `action` or after a parameter of `clientlogin` itself, which it would replace.
    */
  private[mediawiki4s] def continueRequest(fields: Map[String, String], token: String): ApiRequest =
    fields.keys.toVector.sorted.find(Reserved).foreach { name =>
      throw IllegalArgumentException(
        s"$name: an answer's field must not be named after a parameter of clientlogin"
      )
    }
    val answered = SortedMap.from(fields).foldLeft(ClientLoginParams(token).continue()) {
      case (params, (name, value)) => params.param(name, Single(value))
    }
    tokenLast(answered.messageformat(ClientLoginParams.Messageformat.Wikitext).toRequest)

  /** The names an answer's field must not take: `action` and the parameters of `clientlogin`. */
  private val Reserved: Set[String] =
    ClientLoginParams.meta.parameters.map(_.wireName).toSet + "action"

  /** How much of an unknown status an error shows. */
  private val ShownStatus = 40

  private val TokenName: String =
    ClientLoginParams.meta.parameters.find(_.name == "token").fold("logintoken")(_.wireName)

  /** Moves the login token after the request's other parameters, so it follows the account and the
    * answer's fields. That is all it guarantees on the wire: `Pipeline.encode` appends `format`,
    * `formatversion` and `errorformat` after the caller's parameters and moves only a parameter
    * named `token` to the very end, so the body ends `logintoken`, then the fixed parameters, as
    * the bot-password login's `lgtoken` does.
    */
  private def tokenLast(request: ApiRequest): ApiRequest =
    val (token, others) = request.params.partition((name, _) => name == TokenName)
    request.copy(params = others ++ token)

  private def authRequest(value: ujson.Value): AuthRequest =
    val request = value.objOpt.getOrElse(missing("clientlogin.requests[]"))
    def string(key: String): String =
      request.get(key).flatMap(_.strOpt).getOrElse(missing(s"clientlogin.requests[].$key"))
    val fields = request
      .get("fields")
      .flatMap(_.objOpt)
      .getOrElse(missing("clientlogin.requests[].fields"))
    AuthRequest(
      string("id"),
      string("required"),
      string("provider"),
      string("account"),
      fields.iterator.map(field).toVector
    )

  private def field(name: String, json: ujson.Value): Field =
    val info = json.objOpt.getOrElse(missing("clientlogin.requests[].fields[]"))
    def string(key: String): String =
      info.get(key).flatMap(_.strOpt).getOrElse(missing(s"clientlogin.requests[].fields[].$key"))
    def flag(key: String): Boolean =
      info.get(key).flatMap(_.boolOpt).getOrElse(missing(s"clientlogin.requests[].fields[].$key"))
    val value = info.get("value").flatMap {
      case ujson.Null   => None
      case ujson.Str(v) => Some(v)
      case other        => Some(ujson.write(other))
    }
    val options = info.get("options") match
      case None          => Vector.empty
      case Some(choices) =>
        choices.objOpt
          .getOrElse(missing("clientlogin.requests[].fields[].options"))
          .iterator
          .map { (choice, label) =>
            choice -> label.strOpt.getOrElse(missing("clientlogin.requests[].fields[].options[]"))
          }
          .toVector
    Field(
      name,
      string("type"),
      string("label"),
      string("help"),
      flag("optional"),
      flag("sensitive"),
      value,
      options
    )

  private def missing(what: String): Nothing =
    throw DecodeError(s"no $what in the clientlogin response", new NoSuchElementException(what))
