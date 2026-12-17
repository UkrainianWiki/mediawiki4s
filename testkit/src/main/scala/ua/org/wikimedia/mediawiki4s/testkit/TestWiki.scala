package ua.org.wikimedia.mediawiki4s.testkit

import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.WikiConfig

/** A neutral configuration for offline tests: `example.org`, a User-Agent with a contact, no
  * `maxlag` and warnings ignored.
  */
object TestWiki:
  val userAgent: UserAgent = UserAgent("ExampleBot/1.0 (https://example.org/ExampleBot)")

  val config: WikiConfig = WikiConfig(
    uri"https://example.org/w/api.php",
    userAgent,
    maxLag = None,
    onWarning = _ => ()
  )
