package ua.org.wikimedia.mediawiki4s.bots

import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.{UserAgent, WikiConfig}

/** The wiki configuration of a bot: nothing the wiki or the bot sent reaches its output but a code
  * and a module. A Wikimedia host without an operator contact in the User-Agent is a
  * [[UsageError]].
  */
object BotConfig:

  /** The User-Agent of the tool `mediawiki4s-{tool}`: that of `MEDIAWIKI4S_USER_AGENT` in `env`,
    * else one that names the project's page as the contact. For a tool that people run for
    * themselves; one whose operator the wikis must be able to reach asks for a contact of theirs
    * (`UserAgent.from`, which [[forSite]] then refuses).
    */
  def userAgent(tool: String, env: Map[String, String]): UserAgent =
    UserAgent.from(env) match
      case UserAgent.Default => UserAgent(s"mediawiki4s-$tool/$Version ($ProjectPage)")
      case own               => own

  private val Version = "0.1"

  private val ProjectPage = "https://github.com/UkrainianWiki/mediawiki4s"

  def forSite(site: Site, userAgent: UserAgent, print: String => Unit): WikiConfig =
    if site.endpoint.host.exists(Site.isWikimediaHost) && !userAgent.hasContact then
      throw UsageError("set MEDIAWIKI4S_USER_AGENT with an operator contact")
    WikiConfig(
      endpoint = site.endpoint,
      userAgent = userAgent,
      dryRun = false,
      onWarning = m =>
        print(
          s"warning ${SafeError.code(m.code)}${m.module.fold("")(" from " + SafeError.code(_))}"
        ),
      onDryRun = _ => ()
    )
