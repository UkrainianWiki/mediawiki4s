package ua.org.wikimedia.mediawiki4s.session

/** How a session logs in. Credentials come from the environment ([[Credentials.fromEnv]]), never
  * from code, configuration or a file. `toString` shows the kind and the user name, never the
  * password or the access token.
  */
enum Credentials:

  /** A bot password made on `Special:BotPasswords`; `user` is `{account}@{bot name}`. */
  case BotPassword(user: String, password: String)

  /** An OAuth 2 access token, sent as a bearer header. */
  case OAuth2(accessToken: String)

  /** The password of the account itself (not a bot password), for `action=clientlogin`: the wiki
    * may ask for more (a second factor, a new password) through a responder
    * (`Session.clientLogin`).
    */
  case Account(user: String, password: String)

  override def toString: String = this match
    case BotPassword(user, _) => s"BotPassword($user, ***)"
    case OAuth2(_)            => "OAuth2(***)"
    case Account(user, _)     => s"Account($user, ***)"

object Credentials:

  private[mediawiki4s] val BotUserVariable = "MEDIAWIKI4S_BOT_USER"
  private[mediawiki4s] val BotPasswordVariable = "MEDIAWIKI4S_BOT_PASSWORD"
  private[mediawiki4s] val OAuth2TokenVariable = "MEDIAWIKI4S_OAUTH2_TOKEN"
  private[mediawiki4s] val AccountUserVariable = "MEDIAWIKI4S_ACCOUNT_USER"
  private[mediawiki4s] val AccountPasswordVariable = "MEDIAWIKI4S_ACCOUNT_PASSWORD"

  /** `MEDIAWIKI4S_BOT_USER` with `MEDIAWIKI4S_BOT_PASSWORD`, else `MEDIAWIKI4S_OAUTH2_TOKEN`, else
    * `MEDIAWIKI4S_ACCOUNT_USER` with `MEDIAWIKI4S_ACCOUNT_PASSWORD`, else `None`. Each value is
    * trimmed (a trailing newline would otherwise cost a failed login against the wiki's throttle);
    * a variable that is absent or blank is unset, so a bot user without a password falls through to
    * the token, and an account user without a password gives nothing.
    */
  def from(env: Map[String, String]): Option[Credentials] =
    def set(name: String): Option[String] = env.get(name).map(_.trim).filterNot(_.isEmpty)
    val botPassword =
      for
        user <- set(BotUserVariable)
        password <- set(BotPasswordVariable)
      yield BotPassword(user, password)
    val account =
      for
        user <- set(AccountUserVariable)
        password <- set(AccountPasswordVariable)
      yield Account(user, password)
    botPassword.orElse(set(OAuth2TokenVariable).map(OAuth2(_))).orElse(account)

  /** [[from]] the process environment. */
  def fromEnv: Option[Credentials] = from(sys.env)
