package ua.org.wikimedia.mediawiki4s.wikimedia.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** A project's rating of a page, in the wiki's own words, as sent: `Unknown` and `NA` are words as
  * the others, and an empty text is no word at all.
  *
  * @param quality
  *   the API's `class` (`FA`, `B`, `Stub`, …)
  * @param importance
  *   how much the page matters to the project (`Top`, `High`, …)
  */
final case class Assessment(quality: String, importance: String)

/** A page that a project has marked as its own, of any namespace.
  *
  * @param assessment
  *   `None` when the wiki has kept no quality or no importance, not even an empty one
  */
final case class ProjectPage(
    id: PageId,
    ns: Namespace,
    title: PageTitle,
    assessment: Option[Assessment]
)
