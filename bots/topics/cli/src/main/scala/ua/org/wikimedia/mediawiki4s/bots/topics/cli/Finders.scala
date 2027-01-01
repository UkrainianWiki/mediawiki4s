package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.*
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Lacking

/** The commands that find what to look at next. They change no file of the rulebook: their answer
  * goes to `stdout`, and `tell` is given what a person should know beside it.
  */
private[cli] final class Finders(stdout: String => Unit, tell: String => Unit):

  import Finders.Links

  def wrongs(work: Opening#Work, topic: String, most: Int): Unit =
    val at = work.subject(topic)
    val node = work.decider.book.subjects(at)
    val names = Names(work.graph)
    answer(
      if !work.isJudged(node) then WrongsText.unjudged(names.title(node))
      else
        val found = Wrongs.of(work.decider, work.judges, at, most)
        WrongsText(names, offers(work), node, found, most)
    )
    about(work, work.judgeNotes)

  def leaks(work: Opening#Work, most: Int): Unit =
    val declared = work.book.foreign.distinct.size
    answer(LeaksText(Names(work.graph), declared, Leaks.of(work.decider, most)))
    about(work, Vector.empty)

  def gaps(work: Opening#Work, most: Int): Unit =
    val found = Gaps.of(work.decider, work.judges, most, Links)
    answer(GapsText(Names(work.graph), offers(work), found, work.isJudged))
    about(work, work.judgeNotes)

  def overlaps(work: Opening#Work, most: Int): Unit =
    answer(OverlapsText(Names(work.graph), offers(work), Overlaps.of(work.decider, most, Links)))
    about(work, Vector.empty)

  def cuts(work: Opening#Work, most: Int): Unit =
    val found = Cuts.of(work.decider, work.judges, most, Links)
    answer(CutsText(Names(work.graph), offers(work), found))
    about(work, work.judgeNotes)

  def discuss(work: Opening#Work, most: Int, wikitext: Boolean): Unit =
    val found = Discussions.of(work.decider, work.judges)
    if wikitext then
      // What is to be pasted stays clean.
      if found.nonEmpty then stdout(DiscussText.wikitext(work.graph, found, most))
      DiscussText.besideWikitext(found, most).foreach(tell)
    else answer(DiscussText(work.graph, found, most))
    about(work, work.judgeNotes)

  private def offers(work: Opening#Work): OfferText = OfferText(work.graph, work.book.places)

  private def answer(lines: Vector[String]): Unit = stdout(lines.mkString("", "\n", "\n"))

  /** What is told after the answer, which a person should see first. */
  private def about(work: Opening#Work, judges: Vector[String]): Unit =
    work.warn()
    val notes = work.decider.notes ++ Lacking.notes(work.statements, work.book)
    (Words.notes(notes).filter(_.nonEmpty) ++ judges).foreach(tell)

private[cli] object Finders:

  /** How many links of a finding are named. */
  private val Links = 5
