package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** What `action=undelete` answered. */
enum UndeleteResult:

  /** Deleted revisions and file versions were restored; at least one of the two counts is above 0
    * (the server answers `undelete-no-results` or `cantundelete` when nothing was restored).
    */
  case Restored(title: PageTitle, revisions: Int, fileVersions: Int)

  /** `config.dryRun`: what would have been sent, with the token unresolved. */
  case DryRun(request: ApiRequest)
