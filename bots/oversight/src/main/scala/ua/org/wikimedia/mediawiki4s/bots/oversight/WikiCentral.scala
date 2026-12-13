package ua.org.wikimedia.mediawiki4s.bots.oversight

import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.wikimedia.{
  GlobalStatusError,
  GlobalUserInfo,
  SetGlobalAccountStatus,
  SetGlobalAccountStatusParams
}
import ua.org.wikimedia.mediawiki4s.wikimedia.model.{GlobalStatusResult, HiddenLevel}

/** The [[Central]] port on the wiki where the operator acts on global accounts (CentralAuth), with
  * the Wikimedia pack's `GlobalUserInfo` and `SetGlobalAccountStatus`.
  */
final class WikiCentral[F[_]](wiki: Wiki[F]) extends Central[F]:
  import WikiCentral.*

  private given m: MonadError[F] = wiki.monad

  /** The global account: its lock, its global edit count, the wikis it is attached to (each a
    * `Site.wikimedia` of its database name and url) and the wikis where a local account of the name
    * is not attached (the server gives no url for those: a database name that
    * [[WikiCentral.wikimediaUrl]] cannot place is left out).
    */
  def account(name: String): F[Option[GlobalAccount]] =
    val fields =
      GlobalUserInfo.identity ++ GlobalUserInfo.merged ++ GlobalUserInfo.unattached ++
        GlobalUserInfo.editcount
    m.map(wiki.call(GlobalUserInfo.byName(name, fields)))(_.map { a =>
      GlobalAccount(
        a.locked,
        a.editcount,
        a.merged.map(w => Site.wikimedia(w.wiki, w.url)),
        a.unattached.flatMap(w => wikimediaUrl(w.wiki).map(Site.wikimedia(w.wiki, _)))
      )
    })

  /** The operator's rights on this wiki, the global groups' among them: what
    * `setglobalaccountstatus` checks.
    */
  def rights: F[Set[String]] = m.map(wiki.session.userInfo)(_.rights)

  /** Locks the account, and hides it (`suppressed`) when `hide`; `reason` is always sent. `Done`
    * when the server answers the state asked for. After a refusal the account is read again, and
    * the refusal's code carries the state that holds (`"{code}; now locked, not hidden"`), the
    * state sent with the refusal when it cannot be read, or `"{code}; state unknown"`: a refusal
    * may have left part of the change applied.
    */
  def lock(name: String, hide: Boolean, reason: String): F[Outcome] =
    val locking =
      SetGlobalAccountStatusParams(name).locked(SetGlobalAccountStatusParams.Locked.Lock)
    val params =
      (if hide then locking.hidden(SetGlobalAccountStatusParams.Hidden.Suppressed) else locking)
        .reason(reason)
    def sent = m.map(wiki.call(SetGlobalAccountStatus(params))) {
      case GlobalStatusResult.Changed(locked, hidden) =>
        val state = State(locked, hidden.contains(HiddenLevel.Suppressed))
        if state.locked && (!hide || state.hidden) then Outcome.Done
        else Outcome.Refused(s"notapplied; ${state.text}")
      case GlobalStatusResult.DryRun(_) => Outcome.Refused("dryrun")
    }
    m.handleError(sent) { case e: GlobalStatusError =>
      val code = WikiSiteWriter.refusal(e)
      val sentWith = e.stateAfter.map(s => State(s.locked, s.hidden.isDefined))
      m.map(stateNow(name, sentWith)) { state =>
        Outcome.Refused(s"$code; ${state.fold("state unknown")(_.text)}")
      }
    }

  /** The account's lock and hide as the server reads them now; `fallback` when it cannot be read.
    */
  private def stateNow(name: String, fallback: Option[State]): F[Option[State]] =
    def read = m.map(wiki.call(GlobalUserInfo.byName(name, GlobalUserInfo.identity)))(
      _.map(a => State(a.locked, a.hidden)).orElse(fallback)
    )
    m.handleError(read) { case _: Exception => m.unit(fallback) }

object WikiCentral:

  /** A global account's lock and hide (at any level). */
  private final case class State(locked: Boolean, hidden: Boolean):
    def text: String =
      s"now ${if locked then "locked" else "unlocked"}, ${
          if hidden then "hidden" else "not hidden"
        }"

  /** The wikis named apart from their project's rule, by database name. */
  private val Special: Map[String, String] = Map(
    "commonswiki" -> "commons.wikimedia.org",
    "metawiki" -> "meta.wikimedia.org",
    "specieswiki" -> "species.wikimedia.org",
    "incubatorwiki" -> "incubator.wikimedia.org",
    "outreachwiki" -> "outreach.wikimedia.org",
    "wikimaniawiki" -> "wikimania.wikimedia.org",
    "loginwiki" -> "login.wikimedia.org",
    "foundationwiki" -> "foundation.wikimedia.org",
    "strategywiki" -> "strategy.wikimedia.org",
    "votewiki" -> "vote.wikimedia.org",
    "testcommonswiki" -> "test-commons.wikimedia.org",
    "wikidatawiki" -> "www.wikidata.org",
    "testwikidatawiki" -> "test.wikidata.org",
    "mediawikiwiki" -> "www.mediawiki.org",
    "wikifunctionswiki" -> "www.wikifunctions.org",
    "sourceswiki" -> "wikisource.org"
  )

  /** The project of a database-name suffix, longest suffix first. */
  private val Projects: Vector[(String, String)] = Vector(
    "wiktionary" -> "wiktionary.org",
    "wikiquote" -> "wikiquote.org",
    "wikibooks" -> "wikibooks.org",
    "wikisource" -> "wikisource.org",
    "wikinews" -> "wikinews.org",
    "wikiversity" -> "wikiversity.org",
    "wikivoyage" -> "wikivoyage.org",
    "wikimedia" -> "wikimedia.org",
    "wiki" -> "wikipedia.org"
  )

  private val Language = "[a-z0-9_]+".r

  /** The url of a Wikimedia wiki from its database name (Wikimedia's naming: a language code with
    * `_` for `-`, then the project, `wiki` for Wikipedia), or a wiki named apart; `None` for a name
    * that fits neither.
    */
  def wikimediaUrl(database: String): Option[String] =
    Special
      .get(database)
      .orElse(Projects.collectFirst {
        case (suffix, domain)
            if database.endsWith(suffix) &&
              Language.matches(database.dropRight(suffix.length)) =>
          s"${database.dropRight(suffix.length).replace('_', '-')}.$domain"
      })
      .map("https://" + _)
