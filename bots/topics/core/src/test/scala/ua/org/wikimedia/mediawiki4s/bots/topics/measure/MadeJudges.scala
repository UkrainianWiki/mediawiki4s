package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** What the judges are to say of one topic, the articles by their numbers. */
final case class MadeJudgement(belong: Set[Int], differ: Set[Int], wrong: Set[Int])

/** Judges that say what a test wants: a vote of two references that have every article. */
object MadeJudges:

  def of(articles: Int, topics: Vector[(CategoryNode, MadeJudgement)]): Judges =
    def set(numbers: Set[Int]): ArticleSet =
      ArticleSet.where(articles)(article => numbers(article.value))
    val counts = Vote.CategoryCounts(IArray.empty[Byte], IArray.empty[Byte])
    val votes = topics.map { (_, says) =>
      val judged = set(says.belong ++ says.differ ++ says.wrong)
      Vote.OfTopic(2, judged, set(says.belong), set(says.wrong), counts, Vector.empty)
    }
    val references = Vector("de.example", "fr.example")
      .map(Vote.Reference(_, ArticleSet.all(articles), topics.indices.toSet))
    Judges.of(Some(Vote(topics.map((topic, _) => topic), votes, references)), None, 1)
