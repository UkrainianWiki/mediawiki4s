package ua.org.wikimedia.mediawiki4s.wikisource

/** How far the text of a scanned page is, from the lowest level on. ProofreadPage's number of a
  * level is its `ordinal`, 0 to 4.
  */
enum PageLevel:

  /** A page that has no text to proofread (an empty one, a plate); not a step on the way. */
  case WithoutText

  case NotProofread

  /** One where something is wrong or missing. */
  case Problematic

  case Proofread

  /** Proofread, and read again by another person. */
  case Validated

object PageLevel:

  /** The start of the tag that ProofreadPage puts on an edit that changes a page's level; the
    * level's number follows.
    */
  private val TagStart = "proofreadpage-quality"

  private val ByTag: Map[String, PageLevel] =
    values.map(level => s"$TagStart${level.ordinal.toString}" -> level).toMap

  /** The level of a number, `None` for one that is no level's. */
  def ofNumber(number: Int): Option[PageLevel] = values.lift(number)

  /** The level that an edit gave its page, by the edit's tags (`proofreadpage-quality3`), which the
    * API and the edit history files both give; the highest should there be several. `None` for an
    * edit without such a tag: it changed no level, or was made before the wiki had the tags.
    */
  def ofTags(tags: Iterable[String]): Option[PageLevel] =
    tags.iterator.flatMap(ByTag.get).maxByOption(_.ordinal)
