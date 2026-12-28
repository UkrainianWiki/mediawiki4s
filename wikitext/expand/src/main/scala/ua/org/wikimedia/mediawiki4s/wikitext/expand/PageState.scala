package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.id.RevisionId

/** Whether the text of a page is saved, which `{{REVISIONID}}` tells. Templates go by it to show an
  * editor more in a preview.
  */
enum PageState:

  /** A text that nobody has saved, as in a preview. */
  case Unsaved

  /** The text of the revision `revision`. */
  case Saved(revision: RevisionId)
