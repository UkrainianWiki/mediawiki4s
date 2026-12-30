package ua.org.wikimedia.mediawiki4s

import org.scalatest.Tag

/** Marks tests that call a live MediaWiki API. Excluded unless MEDIAWIKI4S_INTEGRATION=1. */
object Integration extends Tag("ua.org.wikimedia.mediawiki4s.Integration")
