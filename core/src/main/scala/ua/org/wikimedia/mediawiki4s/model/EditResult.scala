package ua.org.wikimedia.mediawiki4s.model

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.api.ApiRequest

/** What `action=edit` answered. */
enum EditResult:

  /** The text was saved: `oldRevId` is `None` for a created page, `created` says so. */
  case Saved(
      pageId: Long,
      title: String,
      oldRevId: Option[Long],
      newRevId: Long,
      timestamp: Instant,
      created: Boolean
  )

  /** The wiki reported nochange, or a transform returned its input. */
  case Unchanged(pageId: Long, title: String)

  /** `config.dryRun`: what would have been sent, with the token unresolved. */
  case DryRun(request: ApiRequest)
