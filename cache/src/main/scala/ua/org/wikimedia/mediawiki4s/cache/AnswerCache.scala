package ua.org.wikimedia.mediawiki4s.cache

import java.nio.file.Path
import java.time.Instant

import scala.concurrent.duration.FiniteDuration

import sttp.client4.Backend
import sttp.client4.caching.{CachingBackend, CachingConfig}
import sttp.shared.Identity

/** A wiki's answers to reads, kept in `folder` as they came, so that a program that asks the same
  * again within `maxAge` is answered without a request. Give a wiki the backend that [[over]]
  * makes:
  *
  * {{{
  * val answers = AnswerCache(folder, 1.day)
  * val wiki = Wiki(WikiConfig.forHost("en.wikipedia.org"), answers.over(DefaultSyncBackend()))
  * }}}
  *
  * Kept is the JSON answer to a read, unless it is an error. Never kept are a write, a login or
  * logout, a request with a token or a password, and what a wiki says of the session
  * (`meta=tokens`, `meta=userinfo`), nor `list=random`. An answer to an account is given to that
  * account only, whatever the grants it is logged in with. A session's cookies are not kept.
  *
  * Do not edit through such a wiki: `wiki.pages.edit` and `save` read the page first, and a kept
  * read is the page as it was. No edit of others is overwritten, but the wiki may refuse the edit
  * as a conflict until the answer is too old.
  *
  * An answer is given for the very same request only: the same endpoint and parameters, whatever
  * their order. A listing that takes several requests is kept request by request, so when some have
  * grown too old and others have not it is put together of two times, and a page that moved between
  * them may be missing or there twice; no part is older than `maxAge`.
  *
  * The files are readable by their owner only, since answers name accounts, and nothing removes
  * them: an old one is replaced when its request is sent again. The folder may be shared with other
  * files and other programs, and is safe to delete. An answer that cannot be kept is given all the
  * same.
  *
  * @param maxAge
  *   how long an answer is given, from just before it was asked for; `None` for good
  * @param now
  *   the clock. Without a `maxAge` an answer is given also when the clock is behind it.
  */
final class AnswerCache(folder: Path, maxAge: Option[FiniteDuration], now: () => Instant):

  def this(folder: Path, maxAge: FiniteDuration) = this(folder, Some(maxAge), () => Instant.now)

  private val answers = AnswerFolder(folder, maxAge, now)

  /** `backend`, asked only for what is not kept. Closing it closes `backend`. */
  def over(backend: Backend[Identity]): Backend[Identity] =
    CachingBackend[Identity](backend, answers, AnswerCache.config)

  /** What `read` gives, and when the oldest of the kept answers it was given was asked for; `None`
    * when it was given none. It sees the answers that this thread asks for, not those of other
    * threads that `read` starts, nor those that a pager asks for after `read` has given it.
    */
  def timed[A](read: => A): (A, Option[Instant]) = answers.timed(read)

  /** What `read` gives, its answers left out of what a [[timed]] read around it tells: for what
    * does not make the rest older, such as the names of a wiki's namespaces.
    */
  def untimed[A](read: => A): A = answers.untimed(read)

object AnswerCache:

  private val config = CachingConfig(
    eligibleForCaching = AskedRead.of(_).isDefined,
    cacheDuration = (_, response) => Option.when(AnswerRules.isKept(response))(AnswerFolder.Unused),
    cacheKey = request => AskedRead.of(request).fold(Array.empty[Byte])(_.key),
    serializeResponse = AnswerRules.packed,
    deserializeResponse = AnswerRules.unpacked
  )
