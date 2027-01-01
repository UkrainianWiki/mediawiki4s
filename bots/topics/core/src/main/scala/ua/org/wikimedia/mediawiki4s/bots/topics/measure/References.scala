package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.nio.file.Files
import java.time.LocalDate
import java.time.temporal.ChronoUnit.DAYS

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Note
import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.{Checking, Kept, Prepared}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, ItemId}
import ua.org.wikimedia.mediawiki4s.id.PageId

/** The graph of a reference wiki that votes: the kept one of the run of the day `run`. */
final case class ReferenceRun(wiki: String, run: LocalDate)

/** The reference wikis' graphs, of those that are kept, and their vote. */
object References:

  /** For each of `wikis`, one that is named twice counted once, the kept graph of the run of `day`,
    * else of the run nearest to it, with a note that says so, a warning when that is more than
    * [[Prepared.Near]] days away; a graph whose run's files nothing is known of has a note too, one
    * of a mounted copy of the site not, and a wiki without a kept graph has one that says how to
    * make one.
    */
  def find(
      wikis: Vector[String],
      day: LocalDate,
      kept: Kept
  ): (Vector[ReferenceRun], Vector[Note]) =
    val found = wikis.distinct.map { wiki =>
      def note(message: String): Note = Note(s"reference $wiki", None, message)
      kept.graphs(wiki).minByOption(apart(_, day)) match
        case None =>
          val command = s"prepare --graph-only --wiki $wiki --run ${Kept.stamp(day)}"
          (None, Vector(note(s"no graph is kept; make one with: $command")))
        case Some(run) =>
          val other = Option.when(run != day) {
            val used = s"the run ${Kept.stamp(run)} is used, as none of ${Kept.stamp(day)} is kept"
            val warning = Prepared.apart(day, run).fold("") { days =>
              s"; warning: it is ${days.toString} days from it, more than ${Prepared.Near.toString}"
            }
            note(used + warning)
          }
          val unchecked =
            Option.when(kept.checking(wiki, run) == Checking.Unchecked) {
              note(Prepared.unchecked(run))
            }
          (Some(ReferenceRun(wiki, run)), other.toVector ++ unchecked)
    }
    (found.flatMap((run, _) => run), found.flatMap((_, notes) => notes))

  private def apart(run: LocalDate, day: LocalDate): Long = math.abs(DAYS.between(run, day))

  /** The graphs of `runs`, each read when it is asked for. A kept graph that cannot be read is
    * [[ua.org.wikimedia.mediawiki4s.bots.topics.prepare.PrepareError.NoGraph]].
    */
  def graphs(runs: Vector[ReferenceRun], kept: Kept): Iterator[CategoryGraph] =
    runs.iterator.map(reference => Prepared.graph(reference.wiki, Some(reference.run), kept))

  /** The vote of `wikis`, the references, on the articles and categories of `main` for `topics`
    * ([[Vote]]), with the notes of [[find]] and of the topics that are not judged; no vote, and a
    * note that says so, when the graphs of fewer than two references are kept.
    *
    * The vote is kept beside the graphs, when it can be, since it takes long to make, and is used
    * again while the references' runs and the size and time of their graphs' files, the topics'
    * items and which of them are local, the cut and the articles and categories of `main` are the
    * same; then no reference's graph is read. One vote is kept for a wiki and a run, so a caller
    * gives the rulebook's whole list of topics every time: with a part of it, each call would make
    * the vote again in the other's place.
    *
    * @param local
    *   those of `topics` that are local
    * @param wikis
    *   more kept ones than a vote takes ([[Vote.of]]) are an `IllegalArgumentException`
    */
  def vote(
      main: CategoryGraph,
      topics: Vector[CategoryNode],
      local: Set[CategoryNode],
      wikis: Vector[String],
      kept: Kept
  ): (Option[Vote], Vector[Note]) =
    val (runs, notes) = find(wikis, main.date, kept)
    if runs.size < Vote.Needed then
      val why = s"there is no vote: graphs of ${runs.size.toString} reference wikis are kept, " +
        "and two are needed"
      (None, notes :+ Note("vote", None, why))
    else
      // Before the graphs are read, which takes long.
      Vote.holds(runs.size)
      val file = kept.voteFile(main.wiki, main.date)
      val header = VoteFile.Header(
        runs.map(identified(_, kept)),
        topics.map(main.item),
        topics.map(local),
        Vote.Cut,
        main.articles,
        main.categories,
        fingerprint(main)
      )
      val vote = VoteFile.load(file, header, topics).getOrElse {
        val (made, _) = Vote.of(main, topics, local, graphs(runs, kept))
        VoteFile.save(made, header, file)
        made
      }
      (Some(vote), notes ++ Vote.notes(main, topics, vote))

  private def identified(reference: ReferenceRun, kept: Kept): VoteFile.ReferenceFile =
    val file = kept.graphFile(reference.wiki, reference.run)
    VoteFile.ReferenceFile(reference, Files.size(file), Files.getLastModifiedTime(file).toInstant)

  /** An odd number, so that no page's part of the fingerprint is lost in the next one's. */
  private val Mix = 1000003L

  private def fingerprint(graph: CategoryGraph): Long =
    def mixed(held: Long, id: PageId, item: Option[ItemId]): Long =
      (held * Mix + id.value) * Mix + item.fold(0L)(_.value)
    val articles = graph.allArticles.foldLeft(0L) { (held, article) =>
      mixed(held, graph.articleId(article), graph.articleItem(article))
    }
    graph.allCategories.foldLeft(articles) { (held, category) =>
      mixed(held, graph.pageId(category), graph.item(category))
    }
