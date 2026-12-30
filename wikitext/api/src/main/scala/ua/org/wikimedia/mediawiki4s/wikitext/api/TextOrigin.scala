package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{OwnRevision, PageState}

/** Where the text of a request comes from. */
private[api] enum TextOrigin:

  /** The newest text of a page that the request names. */
  case ByPage

  /** The text of a revision that it names. */
  case ByRevision

  /** The request itself, which may name a revision that the text is of. */
  case Sent

  /** What the text is a state of. MediaWiki forgets the revision of a section when it was asked by
    * the page, and not of one that was asked by the revision.
    */
  def state(page: Option[SavedPage], isWhole: Boolean): PageState = this match
    case ByPage =>
      page.filter(_ => isWhole).fold(PageState.Unsaved)(_.state(OwnRevision.Newest))
    case ByRevision if isWhole => page.fold(PageState.Unsaved)(_.state(OwnRevision.Older))
    case _                     => page.fold(PageState.Unsaved)(_.state(OwnRevision.OfSource))
