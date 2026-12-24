package ua.org.wikimedia.mediawiki4s.bots.popular.publish

/** What became of the list's page. */
enum ListSaved:
  /** The list was saved. */
  case Saved

  /** The page held this list already: nothing was saved. */
  case Unchanged

  /** Nothing was sent: the page's text as it is (`None`: there is no page) and as it would be. */
  case DryRun(before: Option[String], after: String)

  /** The page was not saved, `why` saying why (a page without the markers, a refusal). */
  case Refused(why: String)

/** What became of a card's file. */
enum CardUploaded:
  /** The file was uploaded. */
  case Uploaded

  /** Commons holds these bytes under the name already: nothing was uploaded. */
  case Unchanged

  /** Nothing was sent. */
  case DryRun

  /** The upload stopped, `why` naming the wiki's warnings or refusal. */
  case Stopped(why: String)

/** Where the list and the cards are published: the counted wiki and Wikimedia Commons in a real
  * run, a fake in the specs. A failure whose outcome is not known (an answer lost) is thrown.
  */
trait Publishing:

  /** The account that publishes; `None` for a dry run without a login. */
  def account: Option[String]

  /** Saves `list` on `page` with `summary`: between the markers of a page that has them
    * ([[ListPage.replaced]]), or as a new page ([[ListPage.created]]).
    */
  def saveList(page: String, list: String, summary: String): ListSaved

  /** Which of the files `names` Commons holds already. */
  def cardsExisting(names: Vector[String]): Set[String]

  /** Uploads `svg` as `file`, over a file of that name when `replace`. */
  def uploadCard(file: CardFile, svg: Array[Byte], replace: Boolean): CardUploaded
