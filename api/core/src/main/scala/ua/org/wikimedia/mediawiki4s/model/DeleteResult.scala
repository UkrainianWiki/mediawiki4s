package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.id.LogId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** What `action=delete` answered. */
enum DeleteResult:

  /** The page was deleted; `logId` is the id of the deletion's log entry. */
  case Deleted(title: PageTitle, logId: LogId)

  /** The page has so many revisions that the wiki queued its deletion as a job: the answer has
    * `scheduled` and no log id, since the log entry is written when the job runs
    * (`ApiDelete::execute`).
    */
  case Scheduled(title: PageTitle)

  /** `config.dryRun`: what would have been sent, with the token unresolved. */
  case DryRun(request: ApiRequest)
