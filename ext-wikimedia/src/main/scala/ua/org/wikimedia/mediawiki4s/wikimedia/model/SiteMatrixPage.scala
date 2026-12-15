package ua.org.wikimedia.mediawiki4s.wikimedia.model

/** One answer of `action=sitematrix` (SiteMatrix): its wikis, those of the language groups first
  * and then the special ones, and the value of `continue` for the next answer, `None` when this is
  * the last. SiteMatrix continues with the older `query-continue`, so the binding gives one answer
  * at a time: ask again with `SiteMatrixParams.continue(page.next.get)` until `next` is `None`.
  */
final case class SiteMatrixPage[+A](sites: Vector[A], next: Option[String])
