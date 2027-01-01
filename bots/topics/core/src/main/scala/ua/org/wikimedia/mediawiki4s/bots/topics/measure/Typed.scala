package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Note, ResolvedBook, TopicConcepts}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.ArticleStatements
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{
  AtOnce,
  Facts,
  Property,
  Scope,
  StatementSource,
  Statements,
  Wanted
}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleNode,
  CategoryGraph,
  CategoryNode,
  ItemId
}

/** Why an article belongs to a topic: one statement of its item, or its item itself, and the chain
  * from there to what the topic is about.
  *
  * @param statement
  *   the statement's property, `None` when the item itself is a concept of the topic
  * @param chain
  *   from the statement's value, or the item, to the topic; never empty
  */
final case class Reason(statement: Option[Property], chain: Vector[ChainLink]):

  /** The items that [[text]] names. */
  def items: Vector[ItemId] = chain.map(_.concept)

  /** Such as `occupation: chemist, works in chemistry`, each item by `name`. */
  def text(name: ItemId => String): String =
    val start = statement.fold(Reason.Itself)(p => Reason.words.getOrElse(p, p.text))
    // Each step stands before the concept it leads to; that of the last leads to none.
    val steps = chain.map(_.step.text).zipAll(chain.drop(1).map(link => name(link.concept)), "", "")
    val rest = steps.map((step, concept) => s"$step $concept".trim).filter(_.nonEmpty)
    s"$start: ${(chain.take(1).map(link => name(link.concept)) ++ rest).mkString(", ")}"

object Reason:

  private val Itself = "itself"

  private val words: Map[Property, String] = Map(
    Property.InstanceOf -> "class",
    Property.Occupation -> "occupation",
    Property.FieldOfWork -> "field of work",
    Property.Genre -> "genre",
    Property.MainSubject -> "main subject",
    Property.Sport -> "sport",
    Property.SubclassOf -> Step.KindOf.text,
    Property.PartOf -> Step.PartOf.text,
    Property.FacetOf -> Step.FacetOf.text,
    Property.StudiedBy -> "studied by"
  )

/** What Wikidata says of an article and a topic. */
enum Said:

  /** It belongs. */
  case In(why: Reason)

  /** It does not: it is in the general topic `other`, for the reason `why`. */
  case Out(other: CategoryNode, why: Reason)

  /** Nothing: no statement is no evidence. */
  case Silent

/** A concept that brings articles to a topic.
  *
  * @param step
  *   how it is joined to the topic
  * @param articles
  *   how many articles come in by it or by what is below it
  * @param alone
  *   how many of them come in by no other concept one step from the topic
  */
final case class Wide(concept: ItemId, step: Step, articles: Int, alone: Int)

/** Which articles belong to the topics by Wikidata's statements.
  *
  * A topic is about the main topic (P301) of its category's item. Its concepts are those that one
  * step joins to it, a "kind of" (P279), "part of" (P361), "facet of" (P1269) or, for an
  * occupation, its field (P425); the kinds of all these; and the occupations of its kinds and
  * parts. The lines of `concepts.tsv` correct that ([[book.Concept]]): what "studied by" (P2579)
  * joins to a topic is as wide as the world, so such a concept is only taken when a line names it.
  *
  * An article is '''in''' a topic when its item is a concept of the topic or a statement of it
  * names one: its class, occupation, field of work, genre, main subject or sport, what it is a
  * kind, a part or a facet of; or when it is studied by what the topic is about. It is '''out''' of
  * a general topic when it is not in it and is in another general one, unless one of the two lies
  * in the other (`nested`) or they may share articles (`share`). A local topic, such as a country's
  * music, crosses the general ones, so nothing is out of it. Otherwise Wikidata is silent.
  *
  * Only the bits are kept for the articles; a reason is made when it is asked for.
  */
final class Typed private (
    graph: CategoryGraph,
    statements: Statements,
    values: ArticleValues,
    locked: Set[ItemId],
    private val subjects: Vector[Typed.Subject]
):

  /** The topics, in the order in which they are numbered: that of the rulebook. */
  def topics: Vector[CategoryNode] = subjects.map(_.topic)

  /** The articles that are in the topic. */
  def in(topic: Int): ArticleSet = subjects(topic).in

  /** The articles that are out of it. */
  def out(topic: Int): ArticleSet = subjects(topic).out

  /** The articles of which a statement that is read says anything at all. */
  def speaking: ArticleSet = values.speaking

  /** What is said of `article` and `topic`, with the reason. */
  def said(topic: Int, article: ArticleNode): Said =
    val subject = subjects(topic)
    val said =
      if subject.in.contains(article) then reason(subject, article).map(Said.In(_))
      else if subject.out.contains(article) then
        for
          other <- subject.rivals.map(subjects).find(_.in.contains(article))
          why <- reason(other, article)
        yield Said.Out(other.topic, why)
      else None
    said.getOrElse(Said.Silent)

  /** The shortest of the reasons for which `article` is in the topic; of several as short the item
    * itself comes first, then the statements in the order of [[Typed.Read]].
    */
  private def reason(subject: Typed.Subject, article: ArticleNode): Option[Reason] =
    val reasons = graph.articleItem(article).toVector.flatMap { item =>
      val itself =
        Option.when(subject.concepts.holds(item))(Reason(None, subject.concepts.chain(item)))
      val stated =
        for
          property <- Typed.Read
          value <- statements.values(property, item).toVector
          if subject.concepts.leads(value)
        yield Reason(Some(property), subject.concepts.chain(value))
      val studied = statements
        .values(Property.StudiedBy, item)
        .toVector
        .filter(subject.about.contains)
        .map(field => Reason(Some(Property.StudiedBy), subject.concepts.chain(field)))
      itself.toVector ++ stated ++ studied
    }
    reasons.minByOption(_.chain.size)

  /** The concepts one step from the topic, those given to it among them, that bring the most
    * articles, at most `count`: where a topic holds what it should not, one of the first is too
    * vague and wants a line in `concepts.tsv`. Two vague ones may hide each other's [[Wide.alone]],
    * so they are ordered by all that each brings.
    */
  def widest(topic: Int, count: Int): Vector[Wide] =
    val subject = subjects(topic)
    // Those that name the topic itself come in without any of the concepts.
    val itself =
      values.of(Concepts.alone(statements, subject.about)) | values.about(subject.studied)
    val brought = subject.concepts.oneStep.map { start =>
      val through = Concepts.through(start, statements, subject.about, subject.own, locked)
      // Not the article about a concept taken from the topic.
      start -> (values.of(through) & subject.in)
    }
    val nothing = itself - itself
    val (_, twice) = brought.foldLeft((itself, nothing)) { case ((once, twice), (_, held)) =>
      (once | held, twice | (once & held))
    }
    brought
      .map((start, held) => Wide(start.concept, start.step, held.size, (held - twice).size))
      .sortBy(wide => (-wide.articles, wide.concept.value))
      .take(count)

object Typed:

  /** The properties of which a value that is a concept of a topic brings an article in, the most
    * telling first.
    */
  private val Read = Vector(
    Property.InstanceOf,
    Property.Occupation,
    Property.FieldOfWork,
    Property.Genre,
    Property.MainSubject,
    Property.Sport,
    Property.SubclassOf,
    Property.PartOf,
    Property.FacetOf
  )

  /** Every property that the judge reads: those of the articles, and what joins concepts. */
  private val Needed =
    (Read ++ Vector(Property.StudiedBy, Property.FieldOfOccupation, Property.MainTopic)).toSet

  /** The sets that the judge reads for `wiki`: chains go through items without a page there. */
  private def needed(wiki: String): Vector[Wanted] =
    (StatementSource.forRules(wiki) ++ StatementSource.forJudging(wiki))
      // Only the rules ask what the topics of the categories are.
      .filter(set => Needed(set.property) && set.scope != Scope.TopicsOf(wiki))
      .sortBy(_.property)

  /** One topic.
    *
    * @param about
    *   the items it is about, without those that `own` takes from it
    * @param studied
    *   the items studied by one of them
    * @param rivals
    *   the numbers of the topics that an article of this one is not expected in
    */
  private final case class Subject(
      topic: CategoryNode,
      about: Vector[ItemId],
      own: TopicConcepts,
      studied: Set[ItemId],
      concepts: Concepts,
      in: ArticleSet,
      out: ArticleSet,
      rivals: Vector[Int]
  )

  /** What the statements of `facts` say of the subjects of `book`, with a note for each of them of
    * which they can say nothing; or no judge, and a note for each set of statements that was not
    * fetched.
    */
  def of(facts: Facts, book: ResolvedBook): (Option[Typed], Vector[Note]) =
    val lacking = needed(facts.statements.wiki).filterNot(facts.statements.isFetched(_))
    if lacking.nonEmpty then
      (None, lacking.map(set => Note("wikidata", None, ArticleStatements.fetchMore(set))))
    else
      val typed = Making(facts, book).typed
      val notes = typed.subjects.filter(_.concepts.size == 0).map { subject =>
        val why =
          if facts.graph.item(subject.topic).isEmpty then "its category has no item"
          else if mainTopics(facts, subject.topic).nonEmpty then
            "concepts.tsv takes its main topic from it"
          else "its category's item has no main topic (P301)"
        val name = facts.graph.name(subject.topic).value
        Note(s"topic $name", None, s"Wikidata says nothing of it: $why")
      }
      (Some(typed), notes)

  private def mainTopics(facts: Facts, topic: CategoryNode): Vector[ItemId] =
    facts.graph.item(topic).toVector.flatMap(facts.statements.values(Property.MainTopic, _))

  private final class Making(facts: Facts, book: ResolvedBook):

    private val graph = facts.graph
    private val statements = facts.statements
    private val nested = Nested(book.nested)
    private val shared = book.shares.map(share => Set(share.a, share.b)).toSet

    def typed: Typed =
      val values = ArticleValues.of(graph, statements, Read)
      val inside = AtOnce(book.subjects)(subject(values, _))
      val subjects = inside.map { subject =>
        val rivals = inside.indices.toVector.filter(at => apart(subject.topic, inside(at).topic))
        val elsewhere = rivals.map(inside(_).in)
        subject.copy(
          out = elsewhere.foldLeft(subject.out)(_ | _) - subject.in,
          rivals = rivals
        )
      }
      Typed(graph, statements, values, book.concepts.locked, subjects)

    /** The topic with nothing out of it. */
    private def subject(values: ArticleValues, topic: CategoryNode): Subject =
      val own = book.concepts.topics.getOrElse(topic, TopicConcepts.none)
      val about = mainTopics(facts, topic).filterNot(own.out)
      val studied = about.flatMap(statements.subjects(Property.StudiedBy, _)).toSet
      val concepts = Concepts.of(statements, about, own, book.concepts.locked)
      // A concept taken from the topic takes its own article along, whose statement may name it.
      val in = (values.of(concepts) | values.about(studied)) - values.about(own.out)
      Subject(topic, about, own, studied, concepts, in, in - in, Vector.empty)

    /** Whether an article in `other` is not expected in `topic`. */
    private def apart(topic: CategoryNode, other: CategoryNode): Boolean =
      topic != other && !book.local(topic) && !book.local(other) &&
        !nested.either(topic, other) && !shared(Set(topic, other))
