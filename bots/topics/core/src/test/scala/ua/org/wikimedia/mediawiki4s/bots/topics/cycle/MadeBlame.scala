package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.Subjects

/** The links behind the change from one rulebook to another, for the subjects of the second. */
object MadeBlame:

  def of(before: Decider, after: Decider): Blame =
    Blame.of(Subjects(before, after.book.subjects), Subjects(after))
