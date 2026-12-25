package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.util.Random

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{MadeGraph, MadeJudgement}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction

/** Small graphs with loops, rulebooks and judges, the same for the same `seed`. */
final class MadeAtRandom(seed: Long):

  private val random = Random(seed)
  private val Words = Vector("red", "blue", "green")

  /** Up to a dozen categories, whose names share a word now and then, and 20 articles. */
  def graph(): MadeGraph =
    val count = 3 + random.nextInt(10)
    val titles = Vector.tabulate(count) { at =>
      s"${Words(random.nextInt(Words.size)).capitalize}_c${at.toString}"
    }
    def any(): String = titles(random.nextInt(count))
    val links = Vector.fill(random.nextInt(4 * count))(any() -> any()).distinct
    MadeGraph(
      titles,
      links,
      Vector.fill(20)(Vector.fill(1 + random.nextInt(2))(any()).distinct)
    )

  def locks(made: MadeGraph): Vector[Mark] =
    made.categories.filter(_ => random.nextInt(5) == 0).map(Mark.Lock(_, "made up"))

  def stops(made: MadeGraph): Vector[Mark] = marks(made, Direction.Stop)

  /** Marks that follow some links and stop others. */
  def marks(made: MadeGraph): Vector[Mark] =
    val (some, others) = made.links.partition(_ => random.nextBoolean())
    marks(made.copy(links = some), Direction.Follow) ++
      marks(made.copy(links = others), Direction.Stop)

  private def marks(made: MadeGraph, direction: Direction): Vector[Mark] =
    MadeTopic.marks(direction, made.links.filter(_ => random.nextInt(3) == 0))

  /** Of each article one of the judges' words, or none. */
  def judgement(articles: Int): MadeJudgement =
    val words = Vector.fill(articles)(random.nextInt(4))
    def of(word: Int): Set[Int] = words.indices.filter(words(_) == word).toSet
    MadeJudgement(of(0) + 0, of(1) - 0, of(2) - 0)
