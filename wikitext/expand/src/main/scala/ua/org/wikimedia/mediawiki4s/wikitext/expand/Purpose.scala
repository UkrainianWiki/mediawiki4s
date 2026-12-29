package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** What a page is expanded for (`Parser::$mOutputType`). */
private[wikitext] enum Purpose:

  /** For its HTML: its headings get their marks. */
  case Html

  /** For its text. MediaWiki leaves the comments in it when it is told to. */
  case Text(keepsComments: Boolean)

  /** To be saved: only what is called by `subst:` or `safesubst:` is put in. */
  case Saving
