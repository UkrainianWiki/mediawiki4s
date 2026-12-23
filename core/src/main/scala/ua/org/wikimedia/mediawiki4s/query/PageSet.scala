package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

/** The pages a query asks about: explicit titles, page ids or revision ids, or a generator. */
private[mediawiki4s] enum PageSet:
  case Unset
  case Titles(values: Seq[String])
  case PageIds(values: Seq[PageId])
  case RevIds(values: Seq[RevisionId])
  case Generated(module: GeneratorModule)
