package ua.org.wikimedia.mediawiki4s.bots.topics.book

import ua.org.wikimedia.mediawiki4s.bots.topics.project.ProjectName
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Rule
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** What of a rulebook a graph does not have: the entry's file and line, and what is missing. */
final case class Note(file: String, line: Option[Long], message: String):

  /** `{file}:{line}: {message}`. */
  def text: String = line.fold(s"$file: $message")(at => s"$file:${at.toString}: $message")

/** A `share` of two categories of a graph. */
final case class ResolvedShare(a: CategoryNode, b: CategoryNode, ceiling: Percent)

/** A `nested` of two categories of a graph. */
final case class ResolvedNested(inner: CategoryNode, outer: CategoryNode)

/** A foreign pair of a graph. */
final case class ResolvedPair(subject: CategoryNode, category: CategoryNode)

/** A topic's file, its names found in a graph. */
final case class ResolvedTopic(
    topic: CategoryNode,
    exceptRules: Set[String],
    exceptLocks: Set[CategoryNode],
    links: Map[LinkId, Mark.OfLink],
    inside: Vector[Statement],
    outside: Vector[Statement],
    project: Option[OwnProject],
    beside: Option[ProjectName]
)

/** A [[Rulebook]] with the nodes and links of one graph in the place of titles.
  *
  * @param root
  *   the root category, `None` when the graph has none of its title
  * @param topics
  *   the topics' files, by their topic
  * @param local
  *   the `subjects` that are `local`
  * @param main
  *   the main subjects
  */
final case class ResolvedBook(
    root: Option[CategoryNode],
    rules: Vector[Rule],
    locks: Map[CategoryNode, Mark.Lock],
    links: Map[LinkId, Mark.OfLink],
    shares: Vector[ResolvedShare],
    nested: Vector[ResolvedNested],
    topics: Map[CategoryNode, ResolvedTopic],
    subjects: Vector[CategoryNode],
    local: Set[CategoryNode],
    main: Vector[CategoryNode],
    foreign: Vector[ResolvedPair],
    concepts: ResolvedConcepts
)

/** One resolving of `book` in `graph`. */
private[book] final class Resolution(book: Rulebook, graph: CategoryGraph):

  /** What was found, and the notes of what was not. */
  private final case class Found[A](values: Vector[A], notes: Vector[Note])

  def apply(): (ResolvedBook, Vector[Note]) =
    val root = found(Vector(book.wiki.root))(node(_, Entered.OfRoot))
    val locks = found(book.marks.collect { case lock: Mark.Lock => lock }) { lock =>
      node(lock.category, Entered.OfMark(lock)).map(_ -> lock)
    }
    val links = found(linksOf(book.marks)) { link =>
      linked(link, Entered.OfMark(link))
    }
    val shares = found(book.marks.collect { case share: Mark.Share => share }) { share =>
      val key = Entered.OfMark(share)
      for
        a <- node(share.a, key)
        b <- node(share.b, key)
      yield ResolvedShare(a, b, share.ceiling)
    }
    val nested = found(book.marks.collect { case nested: Mark.Nested => nested }) { nested =>
      val key = Entered.OfMark(nested)
      for
        inner <- node(nested.inner, key)
        outer <- node(nested.outer, key)
      yield ResolvedNested(inner, outer)
    }
    val topics = book.topics.map(topic)
    val subjects = found(book.subjects) { subject =>
      node(subject, Entered.OfSubject(subject)).map(subject -> _)
    }
    val main = found(book.main)(subject => node(subject, Entered.OfMain(subject)))
    val foreign = found(book.foreign) { pair =>
      val key = Entered.OfForeign(pair)
      for
        subject <- node(pair.subject, key)
        category <- node(pair.category, key)
      yield ResolvedPair(subject, category)
    }
    val concepts = found(book.concepts) {
      case Concept.Lock(_, _)            => Right(None)
      case own @ Concept.In(topic, _, _) =>
        node(topic, Entered.OfConcept(own)).map(at => Some(at -> own))
      case own @ Concept.Out(topic, _, _) =>
        node(topic, Entered.OfConcept(own)).map(at => Some(at -> own))
    }
    val resolved = ResolvedBook(
      root.values.headOption,
      book.rules,
      locks.values.toMap,
      links.values.toMap,
      shares.values,
      nested.values,
      topics.flatMap(_.values).map(t => t.topic -> t).toMap,
      subjects.values.map((_, node) => node),
      subjects.values.collect { case (name, node) if book.local(name) => node }.toSet,
      main.values,
      foreign.values,
      ResolvedConcepts(
        book.concepts.collect { case Concept.Lock(item, _) => item }.toSet,
        concepts.values.flatten.groupMap((topic, _) => topic)((_, concept) => concept).map {
          (topic, lines) =>
            topic -> TopicConcepts(
              lines.collect { case Concept.In(_, item, _) => item },
              lines.collect { case Concept.Out(_, item, _) => item }.toSet
            )
        }
      )
    )
    val notes = root.notes ++ locks.notes ++ links.notes ++ shares.notes ++ nested.notes ++
      topics.flatMap(_.notes) ++ subjects.notes ++ main.notes ++ foreign.notes ++
      concepts.notes
    (resolved, notes.sortBy(note => (note.file, note.line.getOrElse(0L))))

  private def topic(file: TopicFile): Found[ResolvedTopic] =
    node(file.topic, Entered.OfTopic(file.topic)) match
      case Left(note) => Found(Vector.empty, Vector(note))
      case Right(own) =>
        val rules = file.except.map(_.what).collect { case Excepted.OfRule(name) => name }
        val locks = found(file.except) { except =>
          except.what match
            case Excepted.OfLock(category) =>
              node(category, Entered.OfExcept(file.topic, except)).map(Some(_))
            case Excepted.OfRule(_) => Right(None)
        }
        val links = found(linksOf(file.marks)) { link =>
          linked(link, Entered.OfTopicMark(file.topic, link))
        }
        val resolved = ResolvedTopic(
          own,
          rules.toSet,
          locks.values.flatten.toSet,
          links.values.toMap,
          file.inside,
          file.outside,
          file.project,
          file.beside
        )
        Found(Vector(resolved), locks.notes ++ links.notes)

  private def found[A, B](entries: Vector[A])(find: A => Either[Note, B]): Found[B] =
    val results = entries.map(find)
    Found(
      results.collect { case Right(value) => value },
      results.collect { case Left(note) => note }
    )

  private def note(key: Entered, message: String): Note =
    val place = book.placed(key)
    Note(place.file, place.line, message)

  private def node(category: CategoryName, key: Entered): Either[Note, CategoryNode] =
    graph.category(category).toRight(note(key, s"no category ${category.value}"))

  private def linksOf(marks: Vector[Mark]): Vector[Mark.OfLink] =
    marks.collect { case link: (Mark.Link | Mark.Discuss) => link }

  private def linked(link: Mark.OfLink, key: Entered): Either[Note, (LinkId, Mark.OfLink)] =
    link match
      case Mark.Link(_, parent, child, _) => between(parent, child, key).map(_ -> link)
      case Mark.Discuss(parent, child, _) => between(parent, child, key).map(_ -> link)

  /** The link between two categories by their titles. */
  private def between(
      above: CategoryName,
      below: CategoryName,
      key: Entered
  ): Either[Note, LinkId] =
    for
      parent <- node(above, key)
      child <- node(below, key)
      id <- graph
        .linksFrom(parent)
        .map(LinkId(_))
        .find(graph.child(_) == child)
        .toRight {
          val ends = s"${above.value} to ${below.value}"
          note(key, s"no link from $ends")
        }
    yield id
