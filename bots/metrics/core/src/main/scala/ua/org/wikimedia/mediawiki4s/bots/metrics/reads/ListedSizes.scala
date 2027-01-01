package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

/** How much the lists of an activity have, each thing once, before any of it is counted: an article
  * or a person here may still not count. It names no account.
  *
  * @param named
  *   the people whom the lists name as editors
  * @param objects
  *   those of the pages of its contests; `None` without a contest, or where a page does not tell
  * @param hashtags
  *   whose edits are still to be looked for
  * @param proofread
  *   the wikis whose proofread pages are still to be looked for
  * @param nothing
  *   whether there were lists to read and all were empty, with nothing more to look for; the
  *   numbers typed are no list, and a contest's page that does not tell is not empty
  */
final case class ListedSizes(
    articles: Int,
    files: Int,
    signedUp: Int,
    named: Int,
    objects: Option[Long],
    hashtags: Vector[String],
    proofread: Vector[String],
    nothing: Boolean
)
