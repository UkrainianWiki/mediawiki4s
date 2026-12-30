package ua.org.wikimedia.mediawiki4s.wikimedia.model

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.UserId

/** A block of a local account, as CentralAuth's `meta=globaluserinfo` reports it: `expiry` is
  * `infinity` or an ISO 8601 timestamp (`Language::formatExpiry` with `TS_ISO_8601`), `reason` the
  * block's reason as given. A block hidden by an oversighter is not reported.
  */
final case class LocalBlock(expiry: String, reason: String)

/** A local account attached to the global account (`guiprop=merged`). CentralAuth's
  * `ApiQueryGlobalUserInfo::execute` (master) sends every field but three for each attached
  * account:
  *
  * @param wiki
  *   the wiki's database name (`examplewiki`)
  * @param url
  *   the wiki's canonical server (`WikiMap::getWiki(...)->getCanonicalServer()`; an attachment to a
  *   wiki the farm does not know is dropped before, in `queryAttachedBasic`)
  * @param localId
  *   the account's id on `wiki` (`id`, `intval`)
  * @param attached
  *   when the account was attached (`timestamp`); `wfTimestamp` turns an attachment without a
  *   recorded time into the time of the request, so the key is always a timestamp
  * @param method
  *   how it was attached (`primary`, `empty`, `mail`, `password`, `admin`, `new`, `login`); `None`
  *   for an attachment whose method is not recorded (`lu_attachment_method` is nullable and is then
  *   sent as null)
  * @param editCount
  *   the edits on that wiki (`editcount`, `intval`)
  * @param registration
  *   when the account was created on that wiki; for an account without a recorded date
  *   `wfTimestamp` sends the time of the request, as for `attached`
  * @param groups
  *   the account's local groups; the server leaves the key out for an account without any, which
  *   reads as empty
  * @param blocked
  *   the account's block on that wiki; `None` when it is not blocked or its block is hidden (the
  *   server sends `blocked` only for a block it may disclose)
  */
final case class MergedAccount(
    wiki: String,
    url: String,
    localId: UserId,
    attached: Instant,
    method: Option[String],
    editCount: Long,
    registration: Instant,
    groups: Vector[String],
    blocked: Option[LocalBlock]
)

/** A local account with the global account's name that is not attached to it
  * (`guiprop=unattached`); it has no url, id, attachment time or method. The fields as in
  * [[MergedAccount]]; `editCount` arrives as the database gives it, a number or a string of digits,
  * because the server does not convert it.
  */
final case class UnattachedAccount(
    wiki: String,
    editCount: Long,
    registration: Instant,
    groups: Vector[String],
    blocked: Option[LocalBlock]
)
