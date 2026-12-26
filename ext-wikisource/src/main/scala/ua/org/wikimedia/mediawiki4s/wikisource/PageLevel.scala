package ua.org.wikimedia.mediawiki4s.wikisource

/** How far the text of a scanned page is, from the lowest level on.
  *
  * @param number
  *   ProofreadPage's number of the level, 0 to 4
  */
enum PageLevel(val number: Int):

  /** A page that has no text to proofread (an empty one, a plate); not a step on the way. */
  case WithoutText extends PageLevel(0)

  case NotProofread extends PageLevel(1)

  /** One where something is wrong or missing. */
  case Problematic extends PageLevel(2)

  case Proofread extends PageLevel(3)

  /** Proofread, and read again by another person. */
  case Validated extends PageLevel(4)

object PageLevel:

  /** The start of the tag that ProofreadPage puts on an edit that changes a page's level, or who is
    * named as having set it (`PageRevisionTagger::getTagsForIds`); the level's number follows.
    */
  private val TagStart = "proofreadpage-quality"

  private val ByTag: Map[String, PageLevel] =
    values.map(level => s"$TagStart${level.number.toString}" -> level).toMap

  /** The level of a number, `None` for one that is no level's. */
  def ofNumber(number: Int): Option[PageLevel] = values.find(_.number == number)

  /** The level that an edit gave its page, by the edit's tags (`proofreadpage-quality3`), which the
    * API and the edit history files both give; the highest should there be several. `None` for an
    * edit without such a tag: it left the level as it was, or the wiki did not tag levels then (the
    * tags are a setting of the wiki, `$wgProofreadPageUseStatusChangeTags`, off by default).
    */
  def ofTags(tags: Iterable[String]): Option[PageLevel] =
    tags.iterator.flatMap(ByTag.get).maxByOption(_.number)
