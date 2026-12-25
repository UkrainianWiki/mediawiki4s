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

/** One edit that is deleted at the file's version, with its page or because its page is: what the
  * file has of it. Beside a [[RevisionRow]] it lacks `summary`, which the file leaves out of an
  * edit deleted with its page, and `reverted`, which is whether `tags` has `mw-reverted`; its
  * `page` may be missing, and its `namespace` and `title` may be those of the edit's time, which
  * `titleIsOfEditTime` tells.
  *
  * @param at
  *   when the edit was saved, not when it was deleted
  * @param parent
  *   the revision it was made on; `None` for a page's first
  * @param page
  *   the id that the page had. `None` when the file gives none, as for many edits of 2004 to 2007:
  *   MediaWiki kept no page's id with a deleted edit in its first years. A page restored or made
  *   again since may have this id and stand, and the edit be deleted all the same
  * @param namespace
  *   the namespace of `title`, `None` when there is none
  * @param title
  *   the page's title without its namespace's name: that of the version's time or, for a page of
  *   which the file has none, with its `namespace` that of the edit's time, which the page may have
  *   lost by a move since; `None` when the file has neither
  * @param titleIsOfEditTime
  *   whether `namespace` and `title` are those of the edit's time and not of the version's; `false`
  *   when there are none
  * @param pageBegun
  *   the time of the page's first edit, `None` when the file gives none
  * @param user
  *   who made it, by the name at the version's time; `None` when the name is hidden or the file
  *   gives none
  * @param userId
  *   the account's id; `None` without an account, and when the name is hidden
  * @param bytes
  *   the size of the page's text after the edit, `None` when the file gives none
  * @param delta
  *   the change in that size, `None` when the file gives none
  * @param tags
  *   as in [[RevisionRow]]
  * @param hidden
  *   the parts hidden by themselves, as in [[RevisionRow]]; the deletion hides none
  */
final case class DeletedRow(
    at: Instant,
    revision: RevisionId,
    parent: Option[RevisionId],
    page: Option[PageId],
    namespace: Option[Namespace],
    title: Option[TitleText],
    titleIsOfEditTime: Boolean,
    pageBegun: Option[Instant],
    user: Option[UserTarget.Actor],
    userId: Option[UserId],
    bytes: Option[Long],
    delta: Option[Long],
    tags: Set[String],
    hidden: Set[HiddenPart]
)
