package ua.org.wikimedia.mediawiki4s.model

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** What `action=edit` answered. */
enum EditResult:

  /** The text was saved: `oldRevId` is `None` for a created page, `created` says so. */
  case Saved(
      pageId: PageId,
      title: PageTitle,
      oldRevId: Option[RevisionId],
      newRevId: RevisionId,
      timestamp: Instant,
      created: Boolean
  )

  /** The wiki reported nochange, or a transform returned its input. */
  case Unchanged(pageId: PageId, title: PageTitle)

  /** `config.dryRun`: what would have been sent, with the token unresolved. */
  case DryRun(request: ApiRequest)
