package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.topics.book.TopicConcepts
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Property, Statements}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.LongSet
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId

/** How a concept leads to the next one of a chain, in the words of a reason. */
enum Step(val text: String):

  /** It is what the topic is about: the chain ends. */
  case Topic extends Step("")

  /** A line of `concepts.tsv` gives it to the topic: the chain ends. */
  case Given extends Step("which concepts.tsv gives to the topic")
  case KindOf extends Step("kind of")
  case PartOf extends Step("part of")
  case FacetOf extends Step("facet of")

  /** It is an occupation, and the next is its field. */
  case WorksIn extends Step("works in")

  /** Whether the occupations that work in the concept belong to the topic too. */
  def brings: Boolean = this != FacetOf && this != WorksIn

/** A concept of a chain, and how it leads to the next. */
final case class ChainLink(concept: ItemId, step: Step)

/** The concepts of one topic, each with how it was reached.
  *
  * @param items
  *   the concepts, in the order in which they were reached first
  * @param next
  *   for each, the place of the one that it was reached from; its own when the chain ends with it
  * @param steps
  *   for each, how it leads there
  * @param direct
  *   of those that a longer way reached first, the steps that join them to what the topic is about,
  *   in the order in which they were found
  * @param locked
  *   those of them below which nothing belongs
  */
private[measure] final class Concepts private (
    items: LongSet,
    next: Array[Int],
    steps: Array[Step],
    direct: Map[Int, Vector[Concepts.Joined]],
    locked: Set[ItemId]
):

  def size: Int = items.size

  /** Whether `item` itself belongs to the topic. */
  def holds(item: ItemId): Boolean = items.contains(item.value)

  /** Whether what is below `item`, and so what has a statement of it, belongs to the topic. */
  def leads(item: ItemId): Boolean = holds(item) && !locked(item)

  /** Gives `use` each concept, and whether what is below it belongs to the topic. */
  def foreach(use: (ItemId, Boolean) => Unit): Unit =
    (0 until size).foreach { place =>
      val item = ItemId(items(place))
      use(item, !locked(item))
    }

  /** The way from `item`, one of the concepts, to what the topic is about: by the step that joins
    * one of its concepts to that, though a longer way may have reached it first. An occupation
    * works in a concept that brings occupations, so its way goes on by no step that brings none.
    */
  def chain(item: ItemId): Vector[ChainLink] =
    @tailrec def from(
        place: Int,
        working: Boolean,
        before: Vector[ChainLink]
    ): Vector[ChainLink] =
      val joined = direct.get(place).flatMap(_.find(by => !working || by.step.brings))
      val (step, to) = joined.fold((steps(place), next(place)))(by => (by.step, by.to))
      val chain = before :+ ChainLink(ItemId(items(place)), step)
      if to == place then chain else from(to, working || step == Step.WorksIn, chain)
    items.place(item.value).fold(Vector.empty)(from(_, false, Vector.empty))

  /** The concepts one step from what the topic is about, and those it is given. */
  private[measure] def oneStep: Vector[ChainLink] =
    (0 until size).toVector.flatMap { place =>
      val found = Option.when(
        steps(place) == Step.Given || (next(place) != place && ends(next(place)))
      )(steps(place))
      found
        .orElse(direct.get(place).flatMap(_.headOption).map(_.step))
        .map(ChainLink(ItemId(items(place)), _))
    }

  private def ends(place: Int): Boolean = steps(place) == Step.Topic

private[measure] object Concepts:

  /** The concepts of a topic that is about `about`: what is one step below it, by "kind of", "part
    * of", "facet of" and "works in", and what `own` gives to it; the kinds of all these; and the
    * occupations that work in its kinds, its parts and what it is given, with their kinds. Below a
    * concept of `locked` there is none, unless the topic is about it or is given it; what `own`
    * takes from the topic is not reached at all.
    */
  def of(
      statements: Statements,
      about: Vector[ItemId],
      own: TopicConcepts,
      locked: Set[ItemId]
  ): Concepts =
    val gathering = Gathering(statements, locked -- about -- own.in, own.out)
    about.foreach(gathering.end(_, Step.Topic))
    val subjects = gathering.size
    own.in.foreach(gathering.end(_, Step.Given))
    gathering.below(0 until subjects, Property.SubclassOf, Step.KindOf)
    gathering.below(0 until subjects, Property.PartOf, Step.PartOf)
    gathering.kinds(0)
    // The facets come after, so that only the occupations of the topic's kinds and parts are taken.
    val narrow = gathering.size
    gathering.occupations()
    gathering.below(0 until subjects, Property.FacetOf, Step.FacetOf)
    gathering.kinds(narrow)
    gathering.result()

  /** What a topic is about alone. */
  def alone(statements: Statements, about: Vector[ItemId]): Concepts =
    val gathering = Gathering(statements, Set.empty, Set.empty)
    about.foreach(gathering.end(_, Step.Topic))
    gathering.result()

  /** The concepts that `start`, one of [[Concepts.oneStep]] of the topic that is about `about`,
    * brings to it.
    */
  def through(
      start: ChainLink,
      statements: Statements,
      about: Vector[ItemId],
      own: TopicConcepts,
      locked: Set[ItemId]
  ): Concepts =
    // A loop of classes may come back to the topic: what is below that is not this concept's.
    val gathering = Gathering(statements, locked -- about -- own.in, own.out ++ about)
    gathering.end(start.concept, start.step)
    gathering.kinds(0)
    if start.step.brings then
      val narrow = gathering.size
      gathering.occupations()
      gathering.kinds(narrow)
    gathering.result()

  /** The concepts found so far, each once. Nothing is added below one of `locked`, and nothing of
    * `without` is added.
    */
  private final class Gathering(
      statements: Statements,
      locked: Set[ItemId],
      without: Set[ItemId]
  ):
    private val items = LongSet()
    private val next = mutable.ArrayBuilder.ofInt()
    private val steps = mutable.ArrayBuilder.make[Step]
    // The places of what the topic is about, and the steps that lead there from concepts that were
    // reached already, each with the two places.
    private val about = mutable.HashSet.empty[Int]
    private val joined = mutable.ArrayBuffer.empty[Joined]

    def size: Int = items.size

    /** Adds a concept with which a chain ends. */
    def end(item: ItemId, step: Step): Unit =
      add(item, step, size)
      if step == Step.Topic then items.place(item.value).foreach(about += _)

    private def add(item: ItemId, step: Step, to: Int): Unit =
      if !without(item) then
        if items.add(item.value) then
          next += to
          steps += step
        else if about(to) then
          items.place(item.value).foreach(place => joined += Joined(place, step, to))

    /** Adds the items that name one of the concepts at `places` with `property`. */
    def below(places: Range, property: Property, step: Step): Unit = places.foreach { place =>
      val concept = ItemId(items(place))
      if !locked(concept) then statements.subjects(property, concept).foreach(add(_, step, place))
    }

    /** Adds the kinds of the concepts from the place `from` on, of those that this adds too. */
    @tailrec def kinds(from: Int): Unit =
      val end = size
      if from < end then
        below(from until end, Property.SubclassOf, Step.KindOf)
        kinds(end)

    /** Adds the occupations that work in one of the concepts. */
    def occupations(): Unit = below(0 until size, Property.FieldOfOccupation, Step.WorksIn)

    def result(): Concepts =
      val (to, by) = (next.result(), steps.result())
      // A chain that ends, or is one step long, stays as it was found.
      val longer =
        joined.filterNot(found => to(found.place) == found.place || about(to(found.place)))
      Concepts(items, to, by, longer.toVector.groupBy(_.place), locked)

  /** That the concept at `place` leads by `step` to the one at `to`. */
  private[measure] final case class Joined(place: Int, step: Step, to: Int)
