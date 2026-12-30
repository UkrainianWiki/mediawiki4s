package ua.org.wikimedia.mediawiki4s

import org.scalatest.Tag

/** Marks tests that need the disposable MediaWiki of `scripts/mediawiki-container.sh`. Excluded
  * unless MEDIAWIKI4S_CONTAINER=1.
  */
object Container extends Tag("ua.org.wikimedia.mediawiki4s.Container")
