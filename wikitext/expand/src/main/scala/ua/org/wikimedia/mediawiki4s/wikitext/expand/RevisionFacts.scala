package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.format.DateTimeFormatter
import java.time.{Instant, ZonedDateTime}
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.title.Title

import Problem.Kind

/** When the text of a page was saved and by whom (`{{REVISIONDAY}}`, `{{REVISIONUSER:…}}`). */
private[expand] object RevisionFacts:

  /** What each gives of the time. */
  private val OfTime: Map[String, ZonedDateTime => String] = Map(
    "revisiontimestamp" -> written("uuuuMMddHHmmss"),
    "revisionday" -> written("d"),
    "revisionday2" -> written("dd"),
    "revisionmonth" -> written("MM"),
    "revisionmonth1" -> written("M"),
    "revisionyear" -> written("uuuu")
  )

  private def written(form: String): ZonedDateTime => String =
    val formatter = DateTimeFormatter.ofPattern(form, Locale.ROOT)
    _.format(formatter)

  /** Those that are numbers for MediaWiki, which gives 0 for a page that is not there. */
  private val AreNumbers = Set("revisionday", "revisionmonth1")

  private val OfUser = "revisionuser"

  private val Ids: Vector[String] = OfTime.keys.toVector :+ OfUser

  val Variables: Map[String, Run => String] = Ids.map(id => id -> ownFact(id)).toMap

  val ById: Map[String, PlainCall => Result] =
    Ids.map(id => id -> ((call: PlainCall) => Result.Text(factOf(id, call)))).toMap

  private def factOf(id: String, call: PlainCall): String =
    val run = call.run
    run.titles
      .read(call.first)
      .filter(title => title.interwiki.isEmpty)
      .fold(""): title =>
        if run.isOfPage(title) then ownFact(id)(run)
        else
          lastOf(run, title).fold(if AreNumbers(id) then "0" else ""): made =>
            if id == OfUser then nameIn(made) else timeOf(id, made.at, run)

  /** `None` too when the page may ask no more. */
  private def lastOf(run: Run, title: Title): Option[LastRevision] =
    if run.pages.isRead(title) || run.mayAsk() then run.pages.lastRevision(title) else None

  private def nameIn(made: LastRevision): String = made.user.fold("")(_.wire)

  private def timeOf(id: String, at: Instant, run: Run): String =
    if !Clock.hasFourDigits(at) then throw Unsupported(Kind.NoVariable(id))
    OfTime(id)(at.atZone(run.presentOffset))

  /** Of the page itself: of the revision that is expanded, whatever is saved since. A text that
    * nobody has saved is of now; who will have saved it is not known.
    */
  private def ownFact(id: String)(run: Run): String =
    def notKnown = throw Unsupported(Kind.NoVariable(id))
    run.state match
      case Some(saved: PageState.Saved) =>
        val made = saved.made.getOrElse(notKnown)
        if id == OfUser then nameIn(made) else timeOf(id, made.at, run)
      case Some(PageState.Unsaved) if id != OfUser => timeOf(id, run.now, run)
      case _                                       => notKnown
