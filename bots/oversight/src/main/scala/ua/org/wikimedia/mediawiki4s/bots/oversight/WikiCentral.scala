package ua.org.wikimedia.mediawiki4s.bots.oversight

import sttp.monad.MonadError
import sttp.monad.syntax.*
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.wikimedia.GlobalStatusError
import ua.org.wikimedia.mediawiki4s.wikimedia.GlobalUserInfo
import ua.org.wikimedia.mediawiki4s.wikimedia.SetGlobalAccountStatus
import ua.org.wikimedia.mediawiki4s.wikimedia.SetGlobalAccountStatusParams
import ua.org.wikimedia.mediawiki4s.wikimedia.SiteMatrix
import ua.org.wikimedia.mediawiki4s.wikimedia.SiteMatrixParams
import ua.org.wikimedia.mediawiki4s.wikimedia.model.GlobalStatusResult
import ua.org.wikimedia.mediawiki4s.wikimedia.model.HiddenLevel

/** The [[Central]] port on the wiki where the operator acts on global accounts (CentralAuth), with
  * the Wikimedia pack's `GlobalUserInfo`, `SetGlobalAccountStatus` and `SiteMatrix`.
  */
final class WikiCentral[F[_]](wiki: Wiki[F]) extends Central[F]:
  import WikiCentral.*

  private given m: MonadError[F] = wiki.monad

  /** The global account: its lock and hide, its global edit count, the wikis it is attached to and
    * the wikis where a local account of the name is not attached, each a `Site.wikimedia` of its
    * database name and the url the central wiki's site matrix gives (one `action=sitematrix` read;
    * an attached wiki the matrix lacks keeps the url CentralAuth sent). An unattached wiki the
    * matrix cannot place is in `unplaced`, never dropped. A closed or private wiki is placed like
    * any other: the account's edits are still there, and the operator's rights there decide what
    * can be done.
    */
  def account(name: String): F[Option[GlobalAccount]] =
    val fields =
      GlobalUserInfo.identity ++ GlobalUserInfo.merged ++ GlobalUserInfo.unattached ++
        GlobalUserInfo.editcount
    wiki.call(GlobalUserInfo.byName(name, fields)).flatMap {
      case None    => m.unit(None)
      case Some(a) =>
        siteMatrix.map { matrix =>
          def site(wiki: String, url: String) = Site.wikimedia(wiki, url)
          val (placed, unplaced) = a.unattached.map(_.wiki).partition(matrix.contains)
          Some(
            GlobalAccount(
              a.locked,
              a.editcount,
              a.merged.map(w => site(w.wiki, matrix.getOrElse(w.wiki, w.url))),
              placed.map(w => site(w, matrix(w))),
              unplaced,
              a.hidden
            )
          )
        }
    }

  /** Every wiki of the farm, its url by its database name: the Wikimedia pack's `SiteMatrix`, every
    * answer of it (SiteMatrix continues with its own key, which the pager does not follow).
    */
  private def siteMatrix: F[Map[String, String]] =
    def from(
        params: SiteMatrixParams,
        read: Vector[MatrixFields.Row]
    ): F[Vector[MatrixFields.Row]] =
      for
        page <- wiki.call(SiteMatrix(MatrixFields, params))
        all = read ++ page.sites
        rest <- page.next.fold(m.unit(all))(next => from(params.continue(next), all))
      yield rest
    from(SiteMatrixParams(), Vector.empty).map(_.map(s => s.dbname -> s.url).toMap)

  /** The operator's rights on this wiki, the global groups' among them: what
    * `setglobalaccountstatus` checks.
    */
  def rights: F[Set[String]] = wiki.session.userInfo.map(_.rights)

  /** Locks the account, and hides it (`suppressed`) when `hide`; `reason` is always sent. `Done`
    * when the server answers the state asked for, else `Refused("notapplied; {state}")`. After a
    * refusal the account is read again, and the refusal's code carries the state that holds
    * (`"{code}; now locked, hidden (lists)"`), the state sent with the refusal when it cannot be
    * read, or `"{code}; state unknown"`: a refusal may have left part of the change applied. The
    * hide level comes from the server's answer; a read that shows the account hidden takes the
    * level the refusal sent, else says the level is unknown.
    */
  def lock(name: String, hide: Boolean, reason: String): F[Outcome] =
    val locking =
      SetGlobalAccountStatusParams(name).locked(SetGlobalAccountStatusParams.Locked.Lock)
    val params =
      (if hide then locking.hidden(SetGlobalAccountStatusParams.Hidden.Suppressed) else locking)
        .reason(reason)
    def sent = wiki.call(SetGlobalAccountStatus(params)).map {
      case GlobalStatusResult.Changed(locked, hidden) =>
        if locked && (!hide || hidden.contains(HiddenLevel.Suppressed)) then Outcome.Done
        else Outcome.Refused(s"notapplied; ${State(locked, hidden.isDefined, hidden).text}")
      case GlobalStatusResult.DryRun(_) => Outcome.Refused("dryrun")
    }
    m.handleError(sent) { case e: GlobalStatusError =>
      val code = WikiSiteWriter.refusal(e)
      val sentWith = e.stateAfter.map(s => State(s.locked, s.hidden.isDefined, s.hidden))
      stateNow(name, sentWith).map { state =>
        Outcome.Refused(s"$code; ${state.fold("state unknown")(_.text)}")
      }
    }

  /** The account's lock and hide as the server reads them now; `fallback` when it cannot be read.
    */
  private def stateNow(name: String, fallback: Option[State]): F[Option[State]] =
    def read = wiki
      .call(GlobalUserInfo.byName(name, GlobalUserInfo.identity))
      .map(
        _.map { a =>
          val level = fallback.filter(_ => a.hidden).flatMap(_.level)
          State(a.locked, a.hidden, level)
        }.orElse(fallback)
      )
    m.handleError(read) { case _: Exception => m.unit(fallback) }

object WikiCentral:

  /** A global account's lock and hide; `level` when the server told it. */
  private final case class State(locked: Boolean, hidden: Boolean, level: Option[HiddenLevel]):
    def text: String =
      val hide =
        if !hidden then "not hidden"
        else
          level.fold("hidden (level unknown)") {
            case HiddenLevel.Lists      => "hidden (lists)"
            case HiddenLevel.Suppressed => "hidden (suppressed)"
          }
      s"now ${if locked then "locked" else "unlocked"}, $hide"

  /** What the bot reads of each wiki of the site matrix. */
  private val MatrixFields = SiteMatrix.dbname ++ SiteMatrix.url
