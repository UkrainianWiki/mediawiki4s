package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.nio.file.{Files, Path}
import java.time.LocalDate

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.topics.*
import ua.org.wikimedia.mediawiki4s.bots.topics.book.Rulebook
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.RulePairs
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.dumps.categories.ArticleNode
import ua.org.wikimedia.mediawiki4s.tables.Tsv

/** The commands, on `wiring`. What stops one is thrown. */
private[cli] final class Commands(wiring: Main.Wiring):

  private val kept = Kept(Kept.folder(wiring.env))
  private val opening = Opening(wiring, kept)
  private val trying = Trying(wiring.today, wiring.stdout, wiring.tell)
  private val diff = Diff(opening, wiring.stdout, wiring.tell)
  private val finders = Finders(wiring.stdout, wiring.tell)

  import opening.{command, existing, inFolder, opened, rulebook, rulesOf}

  def run(invocation: Invocation): Unit = invocation match
    case Invocation.Prepare(common, graphOnly)              => prepare(common, graphOnly)
    case Invocation.Status(common, statements)              => status(opened(common, statements))
    case Invocation.Rules(common, statements)               => rules(opened(common, statements))
    case asked: Invocation.ListOf                           => list(asked)
    case asked: Invocation.Explain                          => explain(asked)
    case Invocation.Wrongs(common, statements, topic, most) =>
      finders.wrongs(opened(common, statements), topic, most)
    case Invocation.Leaks(common, statements, most) =>
      finders.leaks(opened(common, statements), most)
    case Invocation.Gaps(common, statements, most) =>
      finders.gaps(opened(common, statements), most)
    case Invocation.Overlaps(common, statements, most) =>
      finders.overlaps(opened(common, statements), most)
    case Invocation.Test(common, statements, Entries.Typed(Vector(entry))) =>
      trying.test(opened(common, statements), rulesOf(common), entry)
    case Invocation.Test(common, statements, Entries.Typed(entries)) =>
      trying.testEach(opened(common, statements), rulesOf(common), entries)
    case Invocation.Test(common, statements, Entries.OfRulebook) =>
      trying.testAll(opened(common, statements), rulesOf(common))
    case Invocation.Accept(common, statements, entry, reason) =>
      trying.accept(opened(common, statements), rulesOf(common), entry, reason)
    case Invocation.Reject(common, statements, entry, reason) =>
      trying.reject(opened(common, statements), rulesOf(common), entry, reason)
    case asked: Invocation.Diff => diff(opened(asked.common, asked.statements), asked)
    case Invocation.Cuts(common, statements, most) =>
      finders.cuts(opened(common, statements), most)
    case Invocation.Discuss(common, statements, most, wikitext) =>
      finders.discuss(opened(common, statements), most, wikitext)

  // prepare

  private def prepare(common: Common, graphOnly: Boolean): Unit =
    // The properties that the topics' files name; none are asked for beside a graph alone.
    val properties = Option.when(!graphOnly)(named(rulebook(common)))
    Files.createDirectories(kept.folder): Unit
    Outputs.writable(kept.folder)
    val preparation = Preparation(kept, step => PrepareText(step).foreach(wiring.tell))
    common.folder match
      case Some(folder) =>
        val runs = Runs.in(existing(folder))
        val run =
          inFolder(common, graphOnly)(preparation.graph(common.wiki, common.run, runs))
        if !graphOnly then statementsLeft(common, run)
      case None =>
        val userAgent = UserAgent.from(wiring.env)
        // As the other bots do for a Wikimedia host.
        if !userAgent.hasContact then
          throw UsageError("set MEDIAWIKI4S_USER_AGENT with an operator contact")
        val today = wiring.today()
        Using.resource(wiring.network(userAgent)) { network =>
          wiring.tell("looking for the run; a table that is not kept yet is downloaded")
          val run = preparation.graph(common.wiki, common.run, network.runs)
          properties.foreach { named =>
            preparation.statements(common.wiki, named, network.statements, today)
            Warnings.apart(run, today).foreach(wiring.tell)
          }
        }
    preparation.selections(common.wiki)

  /** Tells which statements stay beside the graph of `run`, which was made of a folder. */
  private def statementsLeft(common: Common, run: LocalDate): Unit =
    val held = kept.statements(common.wiki).headOption
    val those = held.fold(s"none are kept, so run: ${command(common, None, false)}") { day =>
      s"those of ${Kept.stamp(day)}"
    }
    wiring.tell(
      s"statements left as they are, since --folder asks nothing of the network: $those"
    )
    held.flatMap(Warnings.apart(run, _)).foreach(wiring.tell)

  /** The properties that the topics' files name. */
  private def named(book: Rulebook): Set[Property] =
    book.topics.flatMap(file => file.inside ++ file.outside).map(_.property).toSet

  // status

  private def status(work: Opening#Work): Unit =
    work.warn()
    val decisions = work.decider.wiki
    val entries = EntryCount.all(work.graph, work.decider)
    wiring.stdout(
      StatusText(
        work.prepared,
        work.book.version,
        // Those that this command has kept are among them.
        KeptSelections.size(kept, work.graph.wiki),
        decisions,
        entries,
        work.decider.notes ++ Lacking.notes(work.statements, work.book)
      )
    )

  // rules

  private def rules(work: Opening#Work): Unit =
    work.warn()
    RulesText(RulePairs.of(work.decider)).foreach(line => wiring.stdout(s"$line\n"))
    Lacking.rules(work.statements, work.book.rules).foreach(note => wiring.tell(note.text))

  // list

  private def list(asked: Invocation.ListOf): Unit =
    // The rulebook first, so that a wrong folder is told as such.
    val book = rulebook(asked.common)
    val aboutFile = Outputs.about(asked.out)
    Outputs.check(
      Vector(asked.out, aboutFile) ++ asked.undecided,
      Inputs.of(
        rulesOf(asked.common),
        kept.folder,
        asked.common.folder,
        asked.statements
      )
    )
    val work = opening.Work(asked.common, book, asked.statements)
    val topic = work.topic(asked.topic)
    val decided = work.decider.topic(topic)
    val decisions = if asked.pastDiscussed then decided.pastDiscussed else decided
    val list =
      TopicList.of(work.graph, work.statements, decisions, topic, work.file(topic))
    val behind =
      if asked.pastDiscussed then ToDiscuss.Followed(decided.discussed.size)
      else ToDiscuss.Behind(work.behind(topic))
    val about = ListText(
      work.prepared,
      work.book.version,
      work.name(topic),
      list,
      behind,
      LinkText(work.graph, decisions).name,
      work.notes(list)
    )
    def rows(wanted: Part => Boolean) = list.rows.filter(row => wanted(row.part))
    def table(file: Path, wanted: Part => Boolean) =
      Output(file, out => Tsv.write(TopicList.columns, rows(wanted), out): Unit)
    Outputs.write(
      Output(aboutFile, _.write(Shown.lines(about.mkString("", "\n", "\n")))),
      table(asked.out, _ == Part.Certain),
      asked.undecided.toVector.map(table(_, _ != Part.Certain))
    )
    about.foreach(wiring.tell)
    if asked.undecided.isEmpty && list.summary.undecided > 0 then
      wiring.tell(
        "the undecided articles are not written: --undecided FILE writes them, with their ways"
      )

  // explain

  private def explain(asked: Invocation.Explain): Unit =
    val work = opened(asked.common, asked.statements)
    val topic = work.topic(asked.topic)
    val article = found(work, asked.article)
    val decisions = work.decider.topic(topic)
    val list =
      TopicList.of(work.graph, work.statements, decisions, topic, work.file(topic))
    work.warn()
    Words.notes(work.notes(list)).filter(_.nonEmpty).foreach(wiring.tell)
    val explained =
      Explain.article(work.graph, decisions, list, topic, article, asked.most)
    val name = Words.title(work.graph.articleTitle(article))
    val links = LinkText(work.graph, decisions)
    val asking = work.asking(topic, article)
    val lines =
      if asking.isEmpty || explained.placed.part.isDefined then
        ExplainText(name, work.name(topic), explained, links.decided) ++
          ExplainText.wouldBeCertain(asking, links.name)
      else
        // The ways that would be open; each link is still told as it is decided now.
        val past = decisions.pastDiscussed
        val open = TopicList.of(work.graph, work.statements, past, topic, work.file(topic))
        val ways = Explain.article(work.graph, past, open, topic, article, asked.most).ways
        ExplainText.toDiscuss(name, work.name(topic), asking, ways, links)
    wiring.stdout(lines.mkString("", "\n", "\n"))

  private def found(work: Opening#Work, text: String): ArticleNode =
    val title = work.book.wiki.article(text)
    title
      .flatMap(name => work.graph.allArticles.find(work.graph.articleTitle(_) == name))
      .getOrElse {
        val typed = title.fold(text)(Titles.spaced)
        throw UsageError(
          s"no article $typed in the run (a redirect and a page of another namespace are none)"
        )
      }
