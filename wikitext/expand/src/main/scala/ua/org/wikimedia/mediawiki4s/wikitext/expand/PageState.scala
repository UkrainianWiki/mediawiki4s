package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.id.RevisionId

/** Whether the text of a page is saved, which `{{REVISIONID}}` tells. Templates go by it to show an
  * editor more in a preview.
  */
enum PageState:

  /** A text that nobody has saved, as in a preview. */
  case Unsaved

  /** The text of the revision `revision`.
    *
    * @param size
    *   the bytes of the revision, for `{{REVISIONSIZE}}`, when the text that is given is not the
    *   whole of it or another; else they are those of the text
    * @param own
    *   what the page gets that asks for the size or the revision of itself
    * @param made
    *   when the revision was saved and by whom, for `{{REVISIONDAY}}`, `{{REVISIONUSER}}` and their
    *   like; without it they stay as they are written, with a [[Problem]]
    */
  case Saved(
      revision: RevisionId,
      size: Option[Long] = None,
      own: OwnRevision = OwnRevision.OfSource,
      made: Option[LastRevision] = None
  )

/** What a page gets that asks for the size or the revision of itself (`{{PAGESIZE:}}`). */
enum OwnRevision:

  /** Those of its newest text in the source, as of any other page. */
  case OfSource

  /** Those of the revision that is expanded, by a question that counts as one, as MediaWiki has it
    * for an older revision of the page.
    */
  case Older

  /** Those of the revision that is expanded, which is known to be the newest: no question. */
  case Newest
