package ua.org.wikimedia.mediawiki4s.bots.oversight

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title, UserName}

/** The user rights the bot checks or shows. */
private[oversight] object Rights:
  val Edit = "edit"
  val Block = "block"
  val SuppressRevision = "suppressrevision"
  val DeletedText = "deletedtext"
  val NoRateLimit: String = ua.org.wikimedia.mediawiki4s.bots.Sites.NoRateLimit
  val ApiHighLimits = "apihighlimits"
  val CentralAuthLock = "centralauth-lock"
  val CentralAuthSuppress = "centralauth-suppress"

/** The user groups the bot reads. */
private[oversight] object Groups:
  val Bot = "bot"

/** The log types and actions the bot reads. */
private[oversight] object LogTypes:
  val Upload = "upload"
  val NewUsers = "newusers"
  val Delete = "delete"

  /** A deletion made with suppression is logged under this type. */
  val Suppress = "suppress"

  /** The actions of a page deletion (`delete`, also as `suppress`). */
  val PageDeletions: Set[String] = Set("delete", "delete_redir", "delete_redir2")

  /** A page deletion, also one made with suppression. */
  def isPageDeletion(logType: String, action: String): Boolean =
    PageDeletions(action) && (logType == Delete || logType == Suppress)

/** The kinds of a window row ([[Change.kind]]) the bot writes itself; the recent changes give
  * theirs as the wiki names them.
  */
private[oversight] object ChangeKinds:
  val New = "new"
  val Edit = "edit"
  val Log = "log"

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
