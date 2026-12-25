package ua.org.wikimedia.mediawiki4s.dumps.history

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, TitleText}
import ua.org.wikimedia.mediawiki4s.user.UserTarget

/** A part of an edit that an administrator has hidden from readers. */
enum HiddenPart:
  case Text, Summary, User

/** One edit, as a file of the edit history has it: names, titles and what is hidden are those of
  * the version's time, not of the edit's.
  *
  * @param at
  *   when the edit was saved
  * @param parent
  *   the revision it was made on; `None` for a page's first
  * @param page
  *   the page's id, which the file gives for every edit
  * @param namespace
  *   the page's namespace; `None` when the file does not say, and then it gives no title either:
  *   such a page is known by its id only
  * @param title
  *   the page's title without its namespace's name: with its `namespace` it is a `Title(ns, text)`;
  *   `None` when the file does not say, as `namespace`
  * @param pageBegun
  *   the time of the page's first edit, `None` when the file gives none
  * @param user
  *   who made it; `None` when the name is hidden or the file gives none
  * @param userId
  *   the account's id; `None` without an account, and when the name is hidden
  * @param summary
  *   the edit summary; `None` when it is hidden or empty
  * @param bytes
  *   the size of the page's text after the edit, `None` when the file gives none
  * @param delta
  *   the change in that size, `None` when the file gives none
  * @param reverted
  *   whether a later edit reverted it, by MediaWiki's tag `mw-reverted`
  * @param hidden
  *   the parts that are hidden: it tells a `user` or a `summary` that is `None` because it is
  *   hidden from one the file does not give
  */
final case class RevisionRow(
    at: Instant,
    revision: RevisionId,
    parent: Option[RevisionId],
    page: PageId,
    namespace: Option[Namespace],
    title: Option[TitleText],
    pageBegun: Option[Instant],
    user: Option[UserTarget.Actor],
    userId: Option[UserId],
    summary: Option[String],
    bytes: Option[Long],
    delta: Option[Long],
    tags: Set[String],
    reverted: Boolean,
    hidden: Set[HiddenPart]
)
