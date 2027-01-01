package ua.org.wikimedia.mediawiki4s.wikitext.html.text

/** How the headings stand in the text of a page. */
enum HeadingForm:

  /** As in wikitext, `== heading ==`. */
  case Wiki

  /** Without marks, on a line of its own. */
  case Plain

  private[text] def written(level: Int, heading: String): String = this match
    case Plain => heading
    case Wiki  =>
      val bars = "=" * level
      s"$bars $heading $bars"
