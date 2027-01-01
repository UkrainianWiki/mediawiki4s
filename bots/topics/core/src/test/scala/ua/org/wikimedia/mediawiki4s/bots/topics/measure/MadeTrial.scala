package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Entry
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider

/** A trial that shares nothing between its two sides. */
object MadeTrial:

  def of(decider: Decider, entry: Entry, judges: Judges): Trial =
    Trial.of(
      Subjects(decider.without(entry)),
      Subjects(decider.withEntry(entry)),
      entry,
      judges
    )
