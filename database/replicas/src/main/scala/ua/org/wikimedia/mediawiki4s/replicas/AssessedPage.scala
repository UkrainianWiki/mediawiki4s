package ua.org.wikimedia.mediawiki4s.replicas

/** A page that a project of the wiki has rated, from [[WikiReplica.pagesOfProject]].
  *
  * @param quality
  *   the project's word for how good the page is, as the wiki writes it, such as `B`; `None` when
  *   the wiki has none noted, and it may be empty
  * @param importance
  *   the project's word for how much the page matters, likewise, such as `High`
  * @param item
  *   the page's Wikidata item, such as `Q718`
  */
final case class AssessedPage(
    page: Page,
    quality: Option[String],
    importance: Option[String],
    item: Option[String]
)
