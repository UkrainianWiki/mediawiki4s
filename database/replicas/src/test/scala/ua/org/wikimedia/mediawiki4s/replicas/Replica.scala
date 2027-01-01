package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.Tag

/** Marks tests that ask Wikimedia's own replicas, with a person's Toolforge account. Excluded
  * unless MEDIAWIKI4S_REPLICA=1.
  */
object Replica extends Tag("ua.org.wikimedia.mediawiki4s.Replica")
