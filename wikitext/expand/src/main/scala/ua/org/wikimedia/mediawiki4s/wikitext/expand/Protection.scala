package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.format.DateTimeFormatter
import java.time.{Instant, ZoneOffset}
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}

/** The protections of a page (`RestrictionStore`).
  *
  * @param own
  *   those that have not ended
  * @param hasEnded
  *   whether there was one that has
  * @param isThere
  *   whether the page is there; asked for only when it is needed
  */
private[expand] final class Protection(
    title: Title,
    own: Vector[OwnProtection],
    hasEnded: Boolean,
    isThere: => Boolean
):
  import Protection.*

  private lazy val actions: Vector[String] =
    if !mayHaveOne(title) then Vector.empty
    else if isThere then OfPages ++ Option.when(title.ns == Namespace.File)(Upload)
    else Vector(Create)

  /** Whether `action` is done with such a page, or the wiki protects this one from it. */
  def has(action: String): Boolean =
    own.exists(_.action == action) || actions.contains(action)

  /** Who may still do `action`, empty when everybody may. */
  def levels(action: String): Vector[String] =
    own.filter(_.action == action).lastOption.toVector.flatMap(_.level.trim.split(','))

  /** When the protection from `action` ends, for a page that anybody may do it with too; `None` for
    * what is not done with such a page, and for a page that may be made again.
    */
  def expiry(action: String): Option[String] =
    own
      .filter(_.action == action)
      .lastOption
      .map(_.expiry.fold(Endless)(Stamp.format))
      .orElse(Option.when(actions.contains(action) && !(action == Create && hasEnded))(Endless))

  /** The levels of each action, as modules get them. */
  def all: Vector[(String, Vector[String])] =
    actions
      .map(action => action -> levels(action))
      .filter((action, levels) => action != Create || levels.nonEmpty)

private[expand] object Protection:

  /** The actions that MediaWiki lets protect from (`$wgRestrictionTypes`). */
  private val OfPages = Vector("edit", "move")
  private val Upload = "upload"
  private val Create = "create"

  private val Endless = "infinity"
  private val Stamp =
    DateTimeFormatter.ofPattern("uuuuMMddHHmmss", Locale.ROOT).withZone(ZoneOffset.UTC)

  val ById: Map[String, PlainCall => Result] = Map(
    "protectionlevel" -> (call => shown(call, _.has(actionOf(call)))(_.levels(_).mkString(","))),
    "protectionexpiry" -> (call => shown(call, _ => true)(_.expiry(_).getOrElse("")))
  )

  private def shown(call: PlainCall, reads: Protection => Boolean)(
      tell: (Protection, String) => String
  ): Result =
    val run = call.run
    val title = run.titles.read(call(1)).getOrElse(run.page)
    Result.Text(of(run, title, reads).fold("")(tell(_, actionOf(call))))

  private def actionOf(call: PlainCall): String = call.first.toLowerCase(Locale.ROOT)

  /** That of `title`; `None` when the page may ask no more. The first question about a page counts,
    * and each about what is no page. So does each before one that `reads` it: MediaWiki does not
    * look for the levels of an action that is not done with such a page.
    */
  def of(run: Run, title: Title, reads: Protection => Boolean = _ => true): Option[Protection] =
    val isPage = mayHaveOne(title)
    Option.when(isPage && run.pages.isProtectionRead(title) || run.mayAsk()):
      val own = if isPage then run.pages.protections(title) else Vector.empty
      val (inForce, ended) = own.partition(isInForce(run, _))
      val found =
        Protection(title, inForce, ended.nonEmpty, run.isPage(title.copy(fragment = None)))
      if isPage && reads(found) then run.pages.readProtection(title)
      found

  /** Whether the time has to be known for it: only one with an end makes the page depend on it. */
  private def isInForce(run: Run, one: OwnProtection): Boolean =
    one.expiry.forall((end: Instant) => end.isAfter(run.now))

  private def mayHaveOne(title: Title): Boolean =
    title.interwiki.isEmpty && title.ns.value >= Namespace.Main.value && title.text.value.nonEmpty
