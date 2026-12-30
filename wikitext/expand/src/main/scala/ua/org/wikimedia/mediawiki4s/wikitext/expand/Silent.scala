package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** The functions of Wikimedia's extensions that write nothing in the page: they tell the wiki of
  * it, or the skin (`shortdesc` of Wikibase, `isin` of GeoCrumbs, `assessment` of PageAssessments,
  * `related` of RelatedArticles, `insider` of Insider, `PAGEBANNER` of WikidataPageBanner and
  * `noexternallanglinks` of Wikibase, which is a variable too). What they tell is not kept. Their
  * arguments are read as those of any function, so a sort key that is given there counts.
  */
private[expand] object Silent:

  private val NoLanguageLinks = "noexternallanglinks"

  val ById: Map[String, PlainCall => Result] =
    Vector("shortdesc", "isin", "assessment", "related", "insider", "PAGEBANNER", NoLanguageLinks)
      .map(id => id -> ((_: PlainCall) => Result.Text("")))
      .toMap

  val Variables: Map[String, Run => String] = Map(NoLanguageLinks -> (_ => ""))
