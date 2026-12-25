package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.{Decider, LinkSet, Titles}
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** What a judge says of a topic's list, or the means of several topics.
  *
  * @param right
  *   of the certain articles that are judged, the share that belongs; 0 when none is judged
  * @param found
  *   of the articles that belong, the share that is certain
  * @param score
  *   F0.5 of the two: a wrong article costs more than a missing one
  * @param kept
  *   of the articles that belong, the share that is still in the list, certain or not: what a wrong
  *   stop takes away
  * @param wrongCertain
  *   of the certain articles that are judged, the share that is clearly wrong ([[Judgement]])
  * @param wrongPossible
  *   the same of all in the list, certain or not
  */
final case class Voted(
    right: Double,
    found: Double,
    score: Double,
    kept: Double,
    wrongCertain: Double,
    wrongPossible: Double
)

object Voted:

  // The weights of F0.5.
  private val RightWeight = 0.25
  private val Whole = 1 + RightWeight

  /** What a judge says of the list whose articles are `certain`, and `possible` with the undecided
    * ones too; one article at least belongs to the topic.
    */
  private[measure] def of(
      certain: ArticleSet,
      possible: ArticleSet,
      judgement: Judgement
  ): Voted =
    val judged = judgement.judged
    val belonging = judgement.belonging
    def wrong(list: ArticleSet): Double =
      Shares.of(list.shared(judgement.wrong), list.shared(judged))
    val both = certain.shared(belonging)
    val right = Shares.of(both, certain.shared(judged))
    val found = Shares.of(both, belonging.size)
    val score = if both == 0 then 0.0 else Whole * right * found / (RightWeight * right + found)
    Voted(
      right = right,
      found = found,
      score = score,
      kept = Shares.of(possible.shared(belonging), belonging.size),
      wrongCertain = wrong(certain),
      wrongPossible = wrong(possible)
    )

  /** The means of `topics`, `None` without one. */
  private[measure] def mean(topics: Vector[Voted]): Option[Voted] =
    def of(number: Voted => Double): Double = topics.map(number).sum / topics.size
    Option.when(topics.nonEmpty) {
      Voted(
        right = of(_.right),
        found = of(_.found),
        score = of(_.score),
        kept = of(_.kept),
        wrongCertain = of(_.wrongCertain),
        wrongPossible = of(_.wrongPossible)
      )
    }

/** The numbers of one topic.
  *
  * @param title
  *   its category's title, with spaces
  * @param certain
  *   how many articles its list has for certain
  * @param possible
  *   those and the undecided ones
  * @param judged
  *   how many of the certain ones the joined judges judge
  * @param wrong
  *   how many of the possible ones are clearly wrong
  * @param voted
  *   what the joined judges say ([[Judges]]), `None` when they do not judge it. This decides
  * @param wikidata
  *   what Wikidata's statements alone say
  * @param wikis
  *   what the vote of the other wikis alone says
  * @param contradicted
  *   how many articles those two contradict each other in for the topic, whether it holds them or
  *   not
  * @param leftOut
  *   how many articles are behind links to discuss ([[Behind]]), on either side of a trial: whether
  *   they belong is not known, so all that the judges say here is said without them
  * @param leftOutJudged
  *   how many of these the joined judges would judge
  */
final case class TopicScore(
    topic: CategoryNode,
    title: String,
    local: Boolean,
    certain: Int,
    possible: Int,
    judged: Int,
    wrong: Int,
    voted: Option[Voted],
    wikidata: Option[Voted],
    wikis: Option[Voted],
    contradicted: Int,
    leftOut: Int,
    leftOutJudged: Int
)

/** A subject that lies inside another over followed links, both by their titles. */
final case class Inside(inner: String, outer: String)

/** The numbers of a rulebook. What is certain is counted over followed links, what is possible over
  * all that are not stopped. The root and the main subjects are walked by the wiki's decisions, a
  * topic by its own.
  *
  * @param settled
  *   the share of the links that are followed or stopped
  * @param contested
  *   the share that is stopped because two rules disagree
  * @param overlapCertain
  *   the overlap of the general topics' lists; a local topic, such as a country's music, crosses
  *   them by design and is not compared
  * @param loops
  *   the sets of two or more categories that lie below each other over followed links, by their
  *   titles
  * @param inside
  *   the general topics that lie inside another over followed links and are not `nested` there
  * @param leaks
  *   how many of the foreign pairs are still reached over links that are not stopped
  * @param perTopic
  *   the book's topics, in its order
  */
final case class Scores(
    settled: Double,
    contested: Double,
    reachCertain: Reach,
    reachPossible: Reach,
    overlapCertain: OverlapResult,
    overlapPossible: OverlapResult,
    loops: Vector[Vector[String]],
    inside: Vector[Inside],
    leaks: Int,
    perTopic: Vector[TopicScore]
):

  /** The means over the topics that the joined judges judge, `None` when they judge none; so also
    * [[general]] and [[local]].
    */
  def all: Option[Voted] = mean(perTopic)

  def general: Option[Voted] = mean(perTopic.filterNot(_.local))

  def local: Option[Voted] = mean(perTopic.filter(_.local))

  /** How many judged articles are left out of [[general]], being behind links to discuss, one for
    * each general topic it is left out of. The numbers of two rulebooks are to be compared only
    * when the same are left out of both, as [[Trial]] does.
    */
  def leftOutJudged: Int = perTopic.filterNot(_.local).map(_.leftOutJudged).sum

  /** The judged topic with the lowest score. */
  def worst: Option[TopicScore] =
    perTopic
      .flatMap(topic => topic.voted.map(topic -> _.score))
      .minByOption((_, score) => score)
      .map((topic, _) => topic)

  private def mean(topics: Vector[TopicScore]): Option[Voted] = Voted.mean(topics.flatMap(_.voted))

object Scores:

  /** The numbers of the rulebook of `decider`.
    *
    * @param judges
    *   the judges for the book's subjects in their order ([[References.vote]], [[Typed.of]])
    */
  def of(decider: Decider, judges: Judges): Scores = of(Subjects(decider), judges)

  /** The numbers of the rulebook whose subjects' lists are worked out already. */
  private[topics] def of(lists: Subjects, judges: Judges): Scores =
    of(lists, judges, lists.all.map(_.behind.all))

  /** The same, the judges silent about the articles `out`, a set for each subject. */
  private[measure] def of(lists: Subjects, judges: Judges, out: Vector[ArticleSet]): Scores =
    Scoring(lists, judges, out).result()

  private final class Scoring(lists: Subjects, judges: Judges, out: Vector[ArticleSet]):

    private val decider = lists.decider
    private val graph = decider.facts.graph
    private val book = decider.book
    private val walks = lists.walks
    private val every = LinkSet.all(graph.links)

    def result(): Scores =
      require(
        judges.topics == 0 || judges.topics == book.subjects.size,
        "the judges are not for the rulebook's subjects"
      )
      val wiki = decider.wiki
      val notStopped = every - wiki.stopped
      val subjects = lists.all
      val general = subjects.filterNot(subject => book.local(subject.topic))
      Scores(
        settled = Shares.of(wiki.followed.size + wiki.stopped.size, graph.links),
        contested = Shares.of(wiki.contested.size, graph.links),
        reachCertain = Reach.of(walks, book.root, book.main, wiki.followed),
        reachPossible = Reach.of(walks, book.root, book.main, notStopped),
        overlapCertain = Overlap.general(subjects, book)(_.certain),
        overlapPossible = Overlap.general(subjects, book)(_.possible),
        loops = Checks.loops(graph, wiki.followed).filter(_.sizeIs > 1).map(_.map(title)),
        inside =
          Checks.subjectInside(general.map(_.certainWalk), book.nested).map { (outer, inner) =>
            Inside(title(inner), title(outer))
          },
        leaks = leaks(subjects),
        perTopic = subjects.zipWithIndex.map(score)
      )

    private def title(node: CategoryNode): String = Titles.spaced(graph.title(node))

    private def leaks(subjects: Vector[SubjectList]): Int =
      val walked = subjects.map(subject => subject.topic -> subject.possibleWalk).toMap
      book.foreign.count(pair => walked.get(pair.subject).exists(_.reaches(pair.category)))

    private def score(subject: SubjectList, at: Int): TopicScore =
      // A topic of which nothing that belongs is left is not judged.
      def says(judge: Judge): Option[Judgement] =
        judges.of(judge, at).map(_.without(out(at))).filter(_.belonging.size > 0)
      def voted(judge: Judge): Option[Voted] =
        says(judge).map(Voted.of(subject.certain, subject.possible, _))
      val joined = says(Judge.Joined)
      TopicScore(
        topic = subject.topic,
        title = title(subject.topic),
        local = book.local(subject.topic),
        certain = subject.certain.size,
        possible = subject.possible.size,
        judged = joined.fold(0)(found => subject.certain.shared(found.judged)),
        wrong = joined.fold(0)(found => subject.possible.shared(found.wrong)),
        voted = voted(Judge.Joined),
        wikidata = voted(Judge.Wikidata),
        wikis = voted(Judge.Wikis),
        contradicted = judges.contradicted(at),
        leftOut = out(at).size,
        leftOutJudged = judges.of(Judge.Joined, at).fold(0)(says => out(at).shared(says.judged))
      )
