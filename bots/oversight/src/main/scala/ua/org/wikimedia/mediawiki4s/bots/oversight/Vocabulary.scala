package ua.org.wikimedia.mediawiki4s.bots.oversight

import ua.org.wikimedia.mediawiki4s.id.{AbuseLogId, PageId}
import ua.org.wikimedia.mediawiki4s.modules.generated.{LogEventsParams, RecentChangesParams}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}
import ua.org.wikimedia.mediawiki4s.user.UserName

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
  def deletePage(pageId: PageId): String = s"index.php?curid=${pageId.value}&action=delete"
  def history(pageId: PageId): String = s"index.php?curid=${pageId.value}&action=history"
  def abuseLog(id: AbuseLogId): String = s"Special:AbuseLog/${id.value}"

/** The account's own pages, `User:{name}` and `User talk:{name}`, under the canonical prefixes
  * every wiki reads.
  */
private[oversight] final case class AccountPages(name: UserName):

  /** `User:{name}`. */
  val user: TitleRef = page(Namespace.User)

  /** `User talk:{name}`. */
  val talk: TitleRef = page(Namespace.UserTalk)

  /** Both, the user page first. */
  val titles: Vector[TitleRef] = Vector(user, talk)

  private def page(ns: Namespace) = TitleRef(ns, s"${Namespace.CanonicalNames(ns)}:${name.value}")

  /** Whether the page `title` (prefixed, of namespace `ns`) is one of them, whatever the
    * namespace's local name.
    */
  def contains(ns: Namespace, title: String): Boolean =
    AccountPages.Namespaces.contains(ns) && UserName(Title.fromPrefixed(ns, title).text.value) == name

private[oversight] object AccountPages:
  val Namespaces: Vector[Namespace] = Vector(Namespace.User, Namespace.UserTalk)
