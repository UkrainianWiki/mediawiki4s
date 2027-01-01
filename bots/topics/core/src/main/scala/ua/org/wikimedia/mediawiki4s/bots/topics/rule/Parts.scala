package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import scala.annotation.tailrec

/** The clauses of a rule in two parts that share no variable but `?topic`, so that the rule selects
  * a link for a topic when each part has a solution.
  *
  * @param topic
  *   what the rule says of the topic whatever the link: the clauses that shared variables join to
  *   `?topic` and to neither `?parent` nor `?child`
  * @param link
  *   the others, which may use `?topic` too
  */
private[topics] final case class Parts(topic: Vector[Clause], link: Vector[Clause])

private[topics] object Parts:

  def apply(rule: Rule): Parts =
    val clauses = rule.where.map(clause => clause -> Clause.variables(Vector(clause)))
    // The link's ends and the topic join nothing: they have their values before the search.
    val shared = Clause.shared(rule.where) -- Planner.Given

    /** `names` and every variable that a chain of clauses joins to one of them. */
    @tailrec def joined(names: Set[String]): Set[String] =
      val more = names ++ clauses.collect {
        case (_, own) if own.exists(names) => own.intersect(shared)
      }.flatten
      if more == names then names else joined(more)

    val ofLink = joined(Set(RuleVocabulary.Parent, RuleVocabulary.Child))
    val ofTopic = joined(Set(RuleVocabulary.Topic))
    val (topic, link) = clauses.partition { (_, own) =>
      own.exists(ofTopic) && !own.exists(ofLink)
    }
    Parts(topic.map((clause, _) => clause), link.map((clause, _) => clause))
