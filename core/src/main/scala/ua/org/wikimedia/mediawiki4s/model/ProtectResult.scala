package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.api.ApiRequest

/** One restriction `action=protect` applied: the action (`edit`, `move`, `upload`, `create`), the
  * level a user needs for it (`sysop`, `autoconfirmed`), `None` when the action is now unrestricted
  * (the server sends `""` for the level `all`), and when the restriction ends (`infinite` or a
  * timestamp, as the server formats it).
  */
final case class AppliedProtection(action: String, level: Option[String], expiry: String)

/** What `action=protect` answered. */
enum ProtectResult:

  /** The page's restrictions were set: one entry per action of the request, in its order. */
  case Protected(title: PageTitle, protections: Vector[AppliedProtection])

  /** `config.dryRun`: what would have been sent, with the token unresolved. */
  case DryRun(request: ApiRequest)
