package ua.org.wikimedia.mediawiki4s.bots.oversight

import ua.org.wikimedia.mediawiki4s.modules.generated.LogEventsParams
import ua.org.wikimedia.mediawiki4s.modules.generated.RecentChangesParams
import ua.org.wikimedia.mediawiki4s.title.Namespace
import ua.org.wikimedia.mediawiki4s.title.Title
import ua.org.wikimedia.mediawiki4s.title.UserName

/** The log types and actions the bot reads, the types as the wiki enumerates them
  * (`LogEventsParams.Type`).
  */
private[oversight] object LogTypes:
  val Upload: String = LogEventsParams.Type.Upload.wire
  val NewUsers: String = LogEventsParams.Type.Newusers.wire
  val Delete: String = LogEventsParams.Type.Delete.wire

  /** A deletion made with suppression is logged under this type. */
  val Suppress: String = LogEventsParams.Type.Suppress.wire

  /** The actions of a page deletion (`delete`, also as `suppress`). */
  val PageDeletions: Set[String] = Set("delete", "delete_redir", "delete_redir2")

  /** A page deletion, also one made with suppression. */
  def isPageDeletion(logType: String, action: String): Boolean =
    PageDeletions(action) && (logType == Delete || logType == Suppress)

/** The kinds of a window row ([[Change.kind]]) the bot writes itself, as the wiki enumerates them
  * (`RecentChangesParams.Type`); the recent changes give theirs as the wiki names them.
  */
private[oversight] object ChangeKinds:
  val New: String = RecentChangesParams.Type.New.wire
  val Edit: String = RecentChangesParams.Type.Edit.wire
  val Log: String = RecentChangesParams.Type.Log.wire

/** The links of a hand-off, made of ids only: never a title. */
private[oversight] object Links:
  def deletePage(pageId: Long): String = s"index.php?curid=$pageId&action=delete"
  def history(pageId: Long): String = s"index.php?curid=$pageId&action=history"
  def abuseLog(id: Long): String = s"Special:AbuseLog/$id"

/** The account's own pages, `User:{name}` and `User talk:{name}`, under the canonical prefixes
  * every wiki reads.
  */
private[oversight] final case class AccountPages(name: String):

  /** `User:{name}`. */
  val user: TitleRef = page(Namespace.User)

  /** `User talk:{name}`. */
  val talk: TitleRef = page(Namespace.UserTalk)

  /** Both, the user page first. */
  val titles: Vector[TitleRef] = Vector(user, talk)

  private def page(ns: Int) = TitleRef(ns, s"${Namespace.CanonicalNames(ns)}:$name")

  /** Whether the page `title` (prefixed, of namespace `ns`) is one of them, whatever the
    * namespace's local name.
    */
  def contains(ns: Int, title: String): Boolean =
    AccountPages.Namespaces.contains(ns) && UserName.same(Title.fromPrefixed(ns, title).text, name)

private[oversight] object AccountPages:
  val Namespaces: Vector[Int] = Vector(Namespace.User, Namespace.UserTalk)
