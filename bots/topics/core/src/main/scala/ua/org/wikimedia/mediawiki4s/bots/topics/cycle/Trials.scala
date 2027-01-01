package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark, Rulebook}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{Decider, State}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{AtOnce, LinkSet}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.*
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.LinkId

/** Tries entries on the rulebook of `decider`, each alone. What they all need, the lists and the
  * numbers of that rulebook and the judges, is worked out once and changed by none of them; a trial
  * owns the rest. So the answer to an entry is the same whichever others are tried, and however
  * many at once.
  *
  * @param judges
  *   asked for once, while links are decided
  * @param run
  *   the day of the graph's run, which with an entry's text chooses the links to show: the same
  *   ones each time
  * @param shown
  *   how many links to show at most
  */
final class Trials(decider: Decider, judges: => Judges, run: LocalDate, shown: Int):

  private lazy val asked: Judges = judges

  private val today = Subjects(decider)

  /** Tries each of `entries`, as many at a time as the memory has room for, and gives what `use`
    * makes of it, in their order: what else a trial found is not held.
    */
  def all[A](entries: Vector[Entry])(use: Tested => A): Vector[A] =
    // They are made before the room beside them is measured.
    AtOnce.both(asked, today.all): Unit
    val room = Trials.room(decider.facts.graph.categories, today.topics.size)
    all(entries, room)(use)

  /** The same, at most `most` at a time. */
  private[cycle] def all[A](entries: Vector[Entry], most: Int)(use: Tested => A): Vector[A] =
    AtOnce(entries, most)(entry => use(apply(entry)))

  /** Tries `entry`, whether the rulebook has it already or not. */
  def apply(entry: Entry): Tested =
    val (before, after) = sides(entry)
    val (judging, _) = AtOnce.both(asked, (before.all, after.all))
    val (trial, blame) =
      AtOnce.both(Trial.of(before, after, entry, judging), Blame.of(before, after))
    val selected = selection(after.decider, entry)
    val links = selected.toVector
    // Without the entry, and without what it takes the place of: a mark is in `before` still.
    val rest =
      if decider.entered.replaced(entry).isEmpty then before.decider
      else after.decider.without(entry)
    val was = rest.wiki
    val is = after.decider.wiki
    val decided = links.filter(link => is.by(link).exists(_.entry == entry.name))
    Tested(
      entry = entry,
      selects = links.size,
      decides = decided.size,
      settles = decided.count(was.state(_) == State.Undecided),
      against = against(rest, entry, selected),
      trial = trial,
      blame = blame,
      discussed = entry match
        case Entry.OfMark(mark: Mark.Discuss) =>
          Discussions.of(after, judging).find(_.mark == mark)
        case _ => None
      ,
      topics = before.all.zip(after.all).map(SubjectChange.of),
      weighed = weighed(before, after, entry, judging),
      shown = Drawn(links, s"${VerdictLog.sha256(entry)} ${run.format(BASIC_ISO_DATE)}", shown)
        .map(link => ShownLink(link, Decided(is.state(link), is.by(link))))
    )

  /** The lists without the entry and with it. The rulebook as it is is mostly one of the two. */
  private def sides(entry: Entry): (Subjects, Subjects) =
    val without = decider.without(entry)
    val having = decider.withEntry(entry)
    if isToday(without) then (today, today.by(having))
    else if isToday(having) then (today.by(without), today)
    else
      val before = Subjects(without)
      (before, before.by(having))

  private def isToday(other: Decider): Boolean =
    val held: Rulebook = decider.entered
    other.entered == held

  /** What the judges say of what comes and goes, silent about what is behind a link to discuss, as
    * for the verdict.
    */
  private def weighed(
      before: Subjects,
      after: Subjects,
      entry: Entry,
      judges: Judges
  ): Option[Weighed] = Tested.judging(entry).map { direction =>
    val certain = direction == Direction.Follow
    def articles(list: SubjectList): ArticleSet = if certain then list.certain else list.possible
    val each = before.all.zip(after.all).zipWithIndex.map { case ((was, is), at) =>
      val judgement =
        judges.of(Judge.Joined, at).map(_.without(SubjectList.behind(was, is)))
      def told(moved: ArticleSet): Judged =
        judgement.fold(Judged.none.copy(articles = moved.size))(Judged.in(moved, _))
      Weighed(certain, told(articles(is) - articles(was)), told(articles(was) - articles(is)))
    }
    Weighed(
      certain,
      each.map(_.come).foldLeft(Judged.none)(_ + _),
      each.map(_.go).foldLeft(Judged.none)(_ + _)
    )
  }

  /** The links that `entry` speaks of, one of the decider's rulebook. */
  private def selection(decider: Decider, entry: Entry): LinkSet =
    val graph = decider.facts.graph
    val book = decider.book
    entry match
      case Entry.OfRule(rule)                             => decider.selects(rule)
      case Entry.OfMark(mark: (Mark.Link | Mark.Discuss)) =>
        LinkSet.of(graph.links, book.links.collect { case (link, `mark`) => link })
      case Entry.OfMark(mark: Mark.Lock) =>
        val nodes = book.locks.collect { case (node, `mark`) => node }
        LinkSet.of(graph.links, nodes.flatMap(graph.linksFrom(_).map(LinkId(_))))
      case Entry.OfMark(_) => LinkSet.empty(graph.links)

  private def against(decider: Decider, entry: Entry, selected: LinkSet): Vector[Against] =
    val book = decider.book
    val others = book.rules.map(Entry.OfRule(_)) ++
      (book.locks.values ++ book.links.values).map(Entry.OfMark(_))
    others
      .filter(other =>
        Tested.direction(other).exists(way => !Tested.direction(entry).contains(way))
      )
      .map(other => Against(other.name, (selection(decider, other) & selected).size))
      .filter(_.links > 0)
      .sortBy(one => (-one.links, one.entry))

object Trials:

  /** What a trial owns at most for a topic and a category of the graph, in bytes: of the 18 rules
    * of uk.wikipedia the one that owns the most has 471 MB, for 24 topics and 425,493 categories.
    */
  private val Owned = 48L

  /** Of the memory that is free the part that trials may own: they make and drop as much again. */
  private val Part = 2

  /** How many trials have room at once, one at least and no more than there are processors. */
  private def room(categories: Int, topics: Int): Int =
    val machine = Runtime.getRuntime
    // Without it what was dropped already counts as held.
    machine.gc()
    val free = machine.maxMemory - (machine.totalMemory - machine.freeMemory)
    room(free, categories, topics, machine.availableProcessors)

  private[cycle] def room(free: Long, categories: Int, topics: Int, processors: Int): Int =
    val owned = (Owned * categories * topics).max(1L)
    (free / Part / owned).min(processors.toLong).max(1L).toInt
