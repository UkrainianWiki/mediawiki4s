package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.ApiMessage
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** One page of `action=purge`'s page set, as `ApiPurge::execute` and
  * `ApiPageSet::getInvalidTitlesAndRevisions` report it.
  */
enum PurgedPage:

  /** An existing page. `purged` is `false` when the wiki refused to purge it (a rate limit or a
    * missing right: the reason is a warning of the response); `linkUpdate` is `true` when its links
    * were updated, which happens only with `forcelinkupdate` or `forcerecursivelinkupdate` and the
    * right to do so.
    */
  case Found(ns: Namespace, title: PageTitle, purged: Boolean, linkUpdate: Boolean)

  /** No page of this title exists (also a title the wiki knows without a page, such as a
    * `MediaWiki:` message at its default).
    */
  case Missing(ns: Namespace, title: PageTitle)

  /** No page has this id (`pageids`). */
  case MissingId(pageId: PageId)

  /** No revision has this id (`revids`). */
  case MissingRevision(revId: RevisionId)

  /** The title names no page; `reason` is the server's explanation as a message (`code`, such as
    * `title-invalid-characters`, and `text`): `ApiPageSet::processTitlesArray` always sets
    * `invalidreason` with the error formatter, which under the library's `errorformat=plaintext`
    * gives an object, not a string.
    */
  case Invalid(title: PageTitle, reason: ApiMessage)

  /** A special page, which has nothing to purge. */
  case Special(title: PageTitle)

  /** A title of another wiki, with its interwiki prefix. */
  case Interwiki(title: PageTitle, prefix: String)

/** What `action=purge` answered. */
enum PurgeResult:

  /** Each page of the request's page set, in the server's order: invalid titles, special pages,
    * missing ids, missing revision ids, missing titles, interwiki titles, then the existing pages.
    */
  case Purged(pages: Vector[PurgedPage])

  /** `config.dryRun`: what would have been sent. */
  case DryRun(request: ApiRequest)
