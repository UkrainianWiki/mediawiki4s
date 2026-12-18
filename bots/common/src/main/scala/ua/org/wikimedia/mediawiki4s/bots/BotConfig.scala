package ua.org.wikimedia.mediawiki4s.bots

import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.cli.UsageError

/** The wiki configuration of a bot: nothing the wiki or the bot sent reaches its output but a code
  * and a module. A Wikimedia host without an operator contact in the User-Agent is a
  * [[UsageError]].
  */
object BotConfig:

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
