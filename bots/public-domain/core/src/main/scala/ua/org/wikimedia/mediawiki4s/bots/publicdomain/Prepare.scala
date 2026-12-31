package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import java.time.Instant

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.pageviews.PageviewsApi

/** What `prepare` reads: the live services, or a spec's scripted ones. The wikis are uk.wikipedia,
  * uk.wikisource, Wikidata and Commons.
  */
trait Wikis:
  def wikipedia: Wiki[Identity]
  def wikisource: Wiki[Identity]
  def wikidata: Wiki[Identity]
  def commons: Wiki[Identity]
  def views: PageviewsApi

/** The reading of every source for the list of a year. */
object Prepare:

  /** Reads the candidates of the list of `year`, what is said of them, and the leads of Commons;
    * `tell` is given one line for each step. Only the `Include` decisions count here: they add
    * their items to the candidates.
    */
  def run(
      wikis: Wikis,
      year: Int,
      decisions: Vector[Decision],
      clock: () => Instant,
      tell: String => Unit
  ): Prepared =
    val made = clock()
    // The year of the deaths and rehabilitations whose authors are free from `year`.
    val counted = year - Term.Offset

    val died = WikiCandidates.died(wikis.wikipedia, counted)
    tell(s"uk.wikipedia, died in $counted: ${tally(died)}")
    val rehabilitated = WikiCandidates.rehabilitated(wikis.wikisource, counted)
    tell(
      s"uk.wikisource, rehabilitated in $counted: ${tally(rehabilitated)}, " +
        s"${rehabilitated.unconfirmed.size} unconfirmed"
    )
    val hinted = WikiCandidates.hinted(wikis.wikipedia, counted)
    tell(s"uk.wikipedia, posthumously rehabilitated: ${tally(hinted)}")
    val included = decisions.collect { case Decision.Include(item, _) =>
      Found(item, Vector(Source.Decided), None, None)
    }
    tell(s"decisions, include: ${included.size} items")

    val read = Vector(died, rehabilitated, hinted)
    val found = read.flatMap(_.found) ++ included
    val people = Facts.people(wikis.wikidata, wikis.views, found, year)
    tell(s"Wikidata: ${people.people.size} people, ${people.missing.size} items missing")
    val leads = CommonsLeads.leads(wikis.commons, year, people.people)
    tell(s"Commons: ${leads.leads.size} leads, ${leads.unread.size} requests unread")

    Prepared(
      year = year,
      made = made,
      people = people.people,
      withoutItem = read.flatMap(_.withoutItem).distinct,
      unconfirmed = read.flatMap(_.unconfirmed).distinct,
      missing = people.missing,
      leads = leads.leads,
      unread = leads.unread
    )

  private def tally(candidates: Candidates): String =
    s"${candidates.found.size} items, ${candidates.withoutItem.size} pages without an item"
