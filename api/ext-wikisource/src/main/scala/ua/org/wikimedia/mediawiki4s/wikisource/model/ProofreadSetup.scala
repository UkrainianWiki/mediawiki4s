package ua.org.wikimedia.mediawiki4s.wikisource.model

import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace}
import ua.org.wikimedia.mediawiki4s.wikisource.PageLevel

/** How a wiki has ProofreadPage set up.
  *
  * @param pageNamespace
  *   the namespace of the scanned pages (`Page:`), whose number and name differ between wikis
  * @param workNamespace
  *   the namespace of the works that the scanned pages belong to (`Index:`)
  * @param categories
  *   the category of the pages of each level
  */
final case class ProofreadSetup(
    pageNamespace: Namespace,
    workNamespace: Namespace,
    categories: Map[PageLevel, CategoryName]
)
