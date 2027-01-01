package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleNode, CategoryNode}

/** Who says what belongs to a topic. */
enum Judge:

  /** Wikidata's word, and the wikis' where Wikidata is silent. */
  case Joined

  /** Wikidata's statements alone ([[Typed]]). */
  case Wikidata

  /** The vote of the other wikis alone ([[Vote]]). */
  case Wikis

/** What a judge says of the articles of a graph and one topic.
  *
  * @param judged
  *   the articles it judges
  * @param belonging
  *   those of them that belong
  * @param wrong
  *   those of them that are clearly wrong; of the others that do not belong the wikis differ
  */
final case class Judgement(judged: ArticleSet, belonging: ArticleSet, wrong: ArticleSet):

  /** The same, the judge silent about the articles `out`. */
  private[topics] def without(out: ArticleSet): Judgement =
    if out.size == 0 then this else Judgement(judged - out, belonging - out, wrong - out)

/** What the reference wikis say of an article where Wikidata says the opposite. */
enum WikisSay(val text: String):
  case Belongs extends WikisSay("most of the reference wikis that have it have it there")
  case Wrong extends WikisSay("none of the reference wikis that have it has it there")

/** An article of which the two judges say the opposite: in and clearly wrong, or out and belonging.
  */
final case class Contradiction(article: ArticleNode, wikidata: Said, wikis: WikisSay)

/** Why an article is clearly wrong for a topic. */
enum WhyWrong:

  /** Wikidata has it in the general topic `other`, for the reason `why`. */
  case Elsewhere(other: CategoryNode, why: Reason)

  /** The reference wikis `having` have it, and none of them has it there. */
  case Nowhere(having: Vector[String])

/** The two judges of what belongs to the topics: Wikidata first, whose statements are typed and
  * give their reasons, and the vote of the other wikis where Wikidata is silent. Where the two
  * contradict each other Wikidata's word counts, and the article is a find for whoever edits
  * either.
  *
  * A judge judges a topic when it judges [[Judges.Fewest]] articles or more for it, of which one at
  * least belongs. That does not depend on the rulebook that is measured, so two rulebooks are
  * always judged in the same topics.
  *
  * @param subjects
  *   the topics that are judged, numbered as in the vote and in [[Typed]]; empty without a judge
  */
final class Judges private (
    val subjects: Vector[CategoryNode],
    typed: Option[Typed],
    vote: Option[Vote],
    judgements: Map[Judge, Vector[Option[Judgement]]],
    opposite: Vector[Option[ArticleSet]]
):

  /** What `judge` says of `topic`, `None` when it does not judge it. */
  def of(judge: Judge, topic: Int): Option[Judgement] =
    judgements.get(judge).flatMap(_.lift(topic)).flatten

  /** How many articles the two judges contradict each other in, for `topic`. */
  def contradicted(topic: Int): Int = contradictedOf(topic).fold(0)(_.size)

  /** Those articles, `None` when there are not two judges. */
  def contradictedOf(topic: Int): Option[ArticleSet] = opposite.lift(topic).flatten

  /** What each judge says of `article`, when they contradict each other for `topic`. */
  def contradiction(topic: Int, article: ArticleNode): Option[Contradiction] =
    for
      wikidata <- typed
      wikis <- vote
      _ <- contradictedOf(topic).filter(_.contains(article))
    yield
      val say = if wikis.belongs(topic, article) then WikisSay.Belongs else WikisSay.Wrong
      Contradiction(article, wikidata.said(topic, article), say)

  /** Why `article` is clearly wrong for `topic` by the joined judges, `None` when it is not. */
  def whyWrong(topic: Int, article: ArticleNode): Option[WhyWrong] =
    of(Judge.Joined, topic).filter(_.wrong.contains(article)).flatMap { _ =>
      typed.map(_.said(topic, article)) match
        case Some(Said.Out(other, why)) => Some(WhyWrong.Elsewhere(other, why))
        case _ => vote.map(wikis => WhyWrong.Nowhere(wikis.having(topic, article)))
    }

object Judges:

  /** A judge that judges fewer articles for a topic does not judge the topic. */
  val Fewest: Int = 100

  /** The judges there are, both of the same topics in the same order, those of one rulebook; of
    * others is an `IllegalArgumentException`.
    */
  def of(vote: Option[Vote], typed: Option[Typed]): Judges = of(vote, typed, Fewest)

  private[measure] def of(vote: Option[Vote], typed: Option[Typed], fewest: Int): Judges =
    val each = vote.map(_.subjects).toVector ++ typed.map(_.topics)
    require(each.distinct.sizeIs <= 1, "the judges are of other topics, or in another order")
    val subjects = each.headOption.getOrElse(Vector.empty)
    val topics = subjects.indices.toVector
    val wikidata = typed.map(judge => topics.map(at => spoken(judge.in(at), judge.out(at))))
    val wikis = vote.map { judge =>
      topics.map(at => Judgement(judge.judgedOf(at), judge.belongingOf(at), judge.wrongOf(at)))
    }
    val both = wikidata.zip(wikis).map((first, second) => first.zip(second))
    val joined = both.map(_.map(join)).orElse(wikidata).orElse(wikis)
    def judging(of: Option[Vector[Judgement]]): Vector[Option[Judgement]] =
      of.getOrElse(Vector.empty).map { judgement =>
        Some(judgement).filter(j => j.judged.size >= fewest && j.belonging.size > 0)
      }
    Judges(
      subjects,
      typed,
      vote,
      Map(
        Judge.Joined -> judging(joined),
        Judge.Wikidata -> judging(wikidata),
        Judge.Wikis -> judging(wikis)
      ),
      both.fold(Vector.empty)(_.map((first, second) => Some(contradictions(first, second))))
    )

  private def spoken(in: ArticleSet, out: ArticleSet): Judgement = Judgement(in | out, in, out)

  private def join(wikidata: Judgement, wikis: Judgement): Judgement =
    Judgement(
      wikidata.judged | wikis.judged,
      wikidata.belonging | (wikis.belonging - wikidata.wrong),
      wikidata.wrong | (wikis.wrong - wikidata.belonging)
    )

  private def contradictions(wikidata: Judgement, wikis: Judgement): ArticleSet =
    (wikidata.belonging & wikis.wrong) | (wikidata.wrong & wikis.belonging)
