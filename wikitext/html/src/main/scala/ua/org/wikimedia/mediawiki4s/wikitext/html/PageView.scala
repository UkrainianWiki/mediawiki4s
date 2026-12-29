package ua.org.wikimedia.mediawiki4s.wikitext.html

/** What a skin adds to the HTML of a page, as `action=parse` gives it.
  *
  * @param hasEditLinks
  *   whether each section has its link for editing
  * @param wrapper
  *   the class of the `<div>` around the page, `mw-parser-output` in MediaWiki; none without it
  */
final case class PageView(
    contents: PageView.Contents,
    hasEditLinks: Boolean,
    wrapper: Option[String]
)

object PageView:

  /** The contents box of a page that has one: by its number of headings, or by `__TOC__`. */
  enum Contents:
    case Box

    /** Only its place, `<meta property="mw:PageProp/toc" />`, as for a skin that shows the contents
      * beside the page.
      */
    case Place
    case Nothing

  /** The page as `action=parse` gives it when it is asked for nothing else, in a skin that has the
    * contents box in the page.
    */
  val Default: PageView =
    PageView(Contents.Box, hasEditLinks = true, Some("mw-parser-output"))
