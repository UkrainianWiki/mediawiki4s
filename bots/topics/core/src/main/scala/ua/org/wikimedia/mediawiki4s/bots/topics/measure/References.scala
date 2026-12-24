package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.time.LocalDate
import java.time.temporal.ChronoUnit.DAYS

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Note
import ua.org.wikimedia.mediawiki4s.bots.topics.{Kept, Prepared}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode}

/** The graph of a reference wiki that votes: the kept one of the run of the day `run`. */
final case class ReferenceRun(wiki: String, run: LocalDate)

/** The reference wikis' graphs, of those that are kept, and their vote. */
object References:

  /** For each of `wikis` the kept graph of the run of `day`, else of the run nearest to it, with a
    * note that says so, a warning when that is more than [[Prepared.Near]] days away; a wiki
    * without a kept graph has a note that says how to make one.
    */
  def find(
      wikis: Vector[String],
      day: LocalDate,
      kept: Kept
  ): (Vector[ReferenceRun], Vector[Note]) =
    val found = wikis.map { wiki =>
      def note(message: String): Note = Note(s"reference $wiki", None, message)
      kept.graphs(wiki).minByOption(apart(_, day)) match
        case None =>
          val command = s"prepare --graph-only --wiki $wiki --run ${Kept.stamp(day)}"
          (None, Some(note(s"no graph is kept; make one with: $command")))
        case Some(run) =>
          val other = Option.when(run != day) {
            val used = s"the run ${Kept.stamp(run)} is used, as none of ${Kept.stamp(day)} is kept"
            val warning = Prepared.apart(day, run).fold("") { days =>
              s"; warning: it is ${days.toString} days from it, more than ${Prepared.Near.toString}"
            }
            note(used + warning)
          }
          (Some(ReferenceRun(wiki, run)), other)
    }
    (found.flatMap((run, _) => run), found.flatMap((_, note) => note))

  private def apart(run: LocalDate, day: LocalDate): Long = math.abs(DAYS.between(run, day))

  /** The graphs of `runs`, each read when it is asked for. A kept graph that cannot be read is
    * [[ua.org.wikimedia.mediawiki4s.bots.topics.PrepareError.NoGraph]].
    */
  def graphs(runs: Vector[ReferenceRun], kept: Kept): Iterator[CategoryGraph] =
    runs.iterator.map(reference => Prepared.graph(reference.wiki, Some(reference.run), kept))

  /** The vote of `wikis`, the references, on the articles of `main` for `topics` ([[Vote]]), with
    * the notes of [[find]] and of the topics that are not judged; no vote, and a note that says so,
    * when the graphs of fewer than two references are kept.
    *
    * The vote is kept beside the graphs, since it takes long to make, and is used again while the
    * references' runs, the topics' items, the cut and the articles of `main` are the same; then no
    * reference's graph is read.
    */
  def vote(
      main: CategoryGraph,
      topics: Vector[CategoryNode],
      wikis: Vector[String],
      kept: Kept
  ): (Option[Vote], Vector[Note]) =
    val (runs, notes) = find(wikis, main.date, kept)
    if runs.size < Vote.Needed then
      val why = s"there is no vote: graphs of ${runs.size.toString} reference wikis are kept, " +
        "and two are needed"
      (None, notes :+ Note("vote", None, why))
    else
      val file = kept.voteFile(main.wiki, main.date)
      val header = VoteFile.Header(
        runs,
        topics.map(main.item),
        Vote.Cut,
        main.articles,
        fingerprint(main)
      )
      val vote = VoteFile.load(file, header).getOrElse {
        val (made, _) = Vote.of(main, topics, graphs(runs, kept))
        VoteFile.save(made, header, file)
        made
      }
      (Some(vote), notes ++ Vote.notes(main, topics, vote.voices))

  /** An odd number, so that no article's part of the fingerprint is lost in the next one's. */
  private val Mix = 1000003L

  private def fingerprint(graph: CategoryGraph): Long =
    graph.allArticles.foldLeft(0L) { (held, article) =>
      val item = graph.articleItem(article).fold(0L)(_.value)
      (held * Mix + graph.articleId(article).value) * Mix + item
    }
