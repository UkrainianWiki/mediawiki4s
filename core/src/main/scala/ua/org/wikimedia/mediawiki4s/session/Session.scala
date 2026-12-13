package ua.org.wikimedia.mediawiki4s.session

/** The login of one [[ua.org.wikimedia.mediawiki4s.Wiki Wiki]] (`wiki.session`).
  *
  * From the first `login` until `logout`, every request of the wiki carries `assert=user` (or
  * `bot`, by `WikiConfig.assertAs`), also after a login that failed, so a lost or refused session
  * makes requests fail instead of going out anonymously; while a user is logged in it also carries
  * `assertuser` with that user's name, so a request that reaches the wiki in another account's
  * session fails too.
  */
trait Session[F[_]]:

  /** Logs in and returns who the wiki says the session is; never stays anonymous. Fails with
    * [[ua.org.wikimedia.mediawiki4s.LoginFailed LoginFailed]] when the wiki refuses a bot-password
    * or account login or, after the login, reports an anonymous user or another account. An OAuth 2
    * access token the wiki does not accept is more likely to fail the identity request itself, with
    * an [[ua.org.wikimedia.mediawiki4s.ApiError ApiError]] or an
    * [[ua.org.wikimedia.mediawiki4s.HttpError HttpError]]; so does any failure of the login's
    * requests. After any failure the earlier session is gone and the credentials stay set.
    *
    * An [[Credentials.Account Account]] logs in as [[clientLogin]] does with a responder that gives
    * up: a wiki that asks for more than the password (a second factor, a new password, a visit
    * elsewhere) fails the login with `LoginFailed("Aborted", Some(status))`, the status being `UI`
    * or `REDIRECT`.
    */
  def login(credentials: Credentials): F[UserInfo]

  /** Logs in with the account's own password through `action=clientlogin`, and returns who the wiki
    * says the session is, as [[login]] does. Each time the wiki asks for more (`UI` or `REDIRECT`),
    * `respond` gets the challenge, with the fields of that answer, and its
    * [[ClientLogin.Answer.Submit Submit]] is sent; [[ClientLogin.Answer.Abort Abort]] fails the
    * login with `LoginFailed("Aborted", Some(status))`. After [[ClientLogin.MaxRounds]] answers
    * without `PASS` the next challenge fails it with `LoginFailed(status, …)`; `FAIL` fails it with
    * the wiki's message code; `RESTART` starts over with a new login token once
    * ([[ClientLogin.MaxRestarts]]), then fails. A failure of `respond` fails the login with it.
    * After any failure, as after one of [[login]], the earlier session is gone and the credentials
    * stay set, so later requests still carry `assert`.
    *
    * `respond` runs inside the session's login limiter, so the whole `Wiki` waits for it. Every
    * request of the same `Wiki` sent while the login runs carries `assert` without a logged-in
    * session, so the wiki refuses it; it then waits in its repair until the login ends and goes out
    * again as the account. A slow responder (a person typing a code) therefore stalls every request
    * of the `Wiki`, at one wasted round trip each; other logins and `logout` wait as well.
    * `respond` must not call `login`, `clientLogin` or `logout` of the same session, nor wait for a
    * request of the same `Wiki`: either would wait for itself. A lost account session is not logged
    * in again: its requests fail with the wiki's assertion failure.
    */
  def clientLogin(account: Credentials.Account)(
      respond: ClientLogin.Challenge => F[ClientLogin.Answer]
  ): F[UserInfo]

  /** Name, id, groups and rights (`apihighlimits` among them): the logged-in user without a
    * request, else what the wiki reports, not kept.
    */
  def userInfo: F[UserInfo]

  /** A token of the type (`csrf`, `rollback`, ...), fetched on first use and kept. */
  def token(tokenType: String): F[String]

  /** Ends the session: a bot-password or account session is logged out on the wiki; then the user,
    * the credentials, the tokens, the cookies and the bearer token are forgotten, also when the
    * logout request failed.
    */
  def logout: F[Unit]
