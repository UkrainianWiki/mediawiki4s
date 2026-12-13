package ua.org.wikimedia.mediawiki4s.record

/** Which parts an administrator has hidden; tells "hidden" from "empty" and "not asked for". */
final case class Visibility(
    contentHidden: Boolean = false,
    commentHidden: Boolean = false,
    contributorHidden: Boolean = false
)
