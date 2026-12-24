package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.book.ResolvedTopic
import ua.org.wikimedia.mediawiki4s.bots.topics.{ArticleStatements, Decider, LinkSet, Titles}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}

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
    contradicted: Int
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
  def of(decider: Decider, judges: Judges): Scores = Scoring(decider, judges).result()

  /** A general or local topic's list, by its walks. */
  private final case class Subject(
      topic: CategoryNode,
      certainWalk: Walked,
      possibleWalk: Walked,
      certain: ArticleSet,
      possible: ArticleSet
  )

  private final class Scoring(decider: Decider, judges: Judges):

    private val graph = decider.facts.graph
    private val book = decider.book
    private val walks = Walks(graph)
    private val every = LinkSet.of(graph.links, (0 until graph.links).map(LinkId(_)))

    def result(): Scores =
      require(
        judges.topics == 0 || judges.topics == book.subjects.size,
        "the judges are not for the rulebook's subjects"
      )
      val wiki = decider.wiki
      val notStopped = every - wiki.stopped
      val subjects = book.subjects.map(subject)
      val general = subjects.filterNot(subject => book.local(subject.topic))
      Scores(
        settled = Shares.of(wiki.followed.size + wiki.stopped.size, graph.links),
        contested = Shares.of(wiki.contested.size, graph.links),
        reachCertain = Reach.of(walks, book.root, book.main, wiki.followed),
        reachPossible = Reach.of(walks, book.root, book.main, notStopped),
        overlapCertain = overlap(general)(_.certain),
        overlapPossible = overlap(general)(_.possible),
        loops = Checks.loops(graph, wiki.followed).filter(_.sizeIs > 1).map(_.map(title)),
        inside =
          Checks.subjectInside(general.map(_.certainWalk), book.nested).map { (outer, inner) =>
            Inside(title(inner), title(outer))
          },
        leaks = leaks(subjects),
        perTopic = subjects.zipWithIndex.map(score)
      )

    private def title(node: CategoryNode): String = Titles.spaced(graph.title(node))

    private def subject(topic: CategoryNode): Subject =
      val decisions = decider.topic(topic)
      val certain = walks.walk(topic, decisions.followed)
      val possible = walks.walk(topic, every - decisions.stopped)
      book.topics.get(topic).filter(file => (file.inside ++ file.outside).nonEmpty) match
        case None       => Subject(topic, certain, possible, certain.articles, possible.articles)
        case Some(file) => lined(topic, certain, possible, file)

    /** The list with the topic's `inside` and `outside` lines, as [[TopicList]] applies them: an
      * article that both speak of is undecided.
      */
    private def lined(
        topic: CategoryNode,
        certain: Walked,
        possible: Walked,
        file: ResolvedTopic
    ): Subject =
      val statements = decider.facts.statements
      val taken = spoken(ArticleStatements(graph, statements, file.inside))
      val leftOut = spoken(ArticleStatements(graph, statements, file.outside))
      Subject(
        topic,
        certain,
        possible,
        (certain.articles | taken) - leftOut,
        (possible.articles - leftOut) | taken
      )

    private def spoken(lines: Array[Int]): ArticleSet =
      ArticleSet.where(graph.articles)(at => lines(at.value) != ArticleStatements.NoLine)

    private def overlap(subjects: Vector[Subject])(articles: Subject => ArticleSet): OverlapResult =
      Overlap.of(subjects.map(s => Held(s.topic, articles(s))), book.shares, book.nested)

    private def leaks(subjects: Vector[Subject]): Int =
      val walked = subjects.map(subject => subject.topic -> subject.possibleWalk).toMap
      book.foreign.count(pair => walked.get(pair.subject).exists(_.reaches(pair.category)))

    private def score(subject: Subject, at: Int): TopicScore =
      def voted(judge: Judge): Option[Voted] =
        judges.of(judge, at).map(Voted.of(subject.certain, subject.possible, _))
      val joined = judges.of(Judge.Joined, at)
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
        contradicted = judges.contradicted(at)
      )
