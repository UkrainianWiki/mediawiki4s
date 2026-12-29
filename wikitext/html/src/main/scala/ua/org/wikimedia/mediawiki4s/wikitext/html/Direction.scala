package ua.org.wikimedia.mediawiki4s.wikitext.html

/** Which way the languages of wikis are written. */
private[html] object Direction:

  /** `rtl` or `ltr`, as the attribute `dir` of HTML has it, for MediaWiki's language `code`. */
  def of(code: String): String = if FromRight(code) then "rtl" else "ltr"

  /** By `$rtl` of the messages of MediaWiki 1.47, their fallbacks counted. */
  private val FromRight: Set[String] =
    """acm aeb aeb-arab aii apc ar arc arq ary arz ayh azb bcc bft bgc-arab bgn bqi ckb dv
      |fa fuc glk he hno khw kk-arab kk-cn ks ks-arab ku-arab lad-hebr lki lrc luz mey ms-
      |arab mzn nqo ota phr pnb prs ps sd sdh skr skr-arab tmr trw ug ug-arab ur uzs yi""".stripMargin
      .split("\\s+")
      .toSet
