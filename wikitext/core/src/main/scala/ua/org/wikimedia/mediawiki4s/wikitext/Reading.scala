package ua.org.wikimedia.mediawiki4s.wikitext

/** What a page is read for. It decides which tags are no part of its text: the element `leftOut`
  * goes with all that is in it, while the `marks` go alone and what stands between them stays.
  */
private[wikitext] enum Reading(val leftOut: String, val marks: Set[String]):

  /** The page as it is viewed. */
  case Viewed
      extends Reading(
        "includeonly",
        Set("noinclude", "/noinclude", "onlyinclude", "/onlyinclude")
      )

  /** What the pages get that call this one as a template. If it has `<onlyinclude>` and
    * `</onlyinclude>`, they get only what stands between the two.
    */
  case Transcluded extends Reading("noinclude", Set("includeonly", "/includeonly"))
