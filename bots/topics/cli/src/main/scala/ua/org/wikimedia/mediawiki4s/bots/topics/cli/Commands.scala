package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.nio.file.{Files, Path}
import java.time.LocalDate

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Rulebook
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.RulePairs
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{EntryCount, Lacking}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{DumpStatements, Property, StatementAnswers}
import ua.org.wikimedia.mediawiki4s.bots.topics.list.{Comparison, Explain, Part, TopicList}
import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.{Kept, Preparation, Runs}
import ua.org.wikimedia.mediawiki4s.bots.topics.project.{ProjectName, TheirProject}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.KeptSelections
import ua.org.wikimedia.mediawiki4s.bots.{BotConfig, Shown}
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.dumps.categories.ArticleNode
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.ItemLinks
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource}
import ua.org.wikimedia.mediawiki4s.replicas.Access
import ua.org.wikimedia.mediawiki4s.tables.Tsv

/** The project of another wiki beside a list, and the `file` to write it to. */
private[cli] final case class Compared(file: Path, project: TheirProject, comparison: Comparison)

/** The commands, on `wiring`. What stops one is thrown. */
private[cli] final class Commands(wiring: Main.Wiring):

  private val kept = Kept(Kept.folder(wiring.env))
  private val opening = Opening(wiring, kept)
  private val trying = Trying(wiring.today, wiring.stdout, wiring.tell)
  private val diff = Diff(opening, wiring.stdout, wiring.tell)
  private val finders = Finders(wiring.stdout, wiring.tell)

  import opening.{command, existing, inFolder, opened, rulebook, rulesOf}

  def run(invocation: Invocation): Unit = invocation match
    case asked: Invocation.Prepare                          => prepare(asked)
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

  /** What `prepare` asks of the network: the dumps of `dumps`, and the replicas by `access`. */
  private final case class Asked(dumps: DumpSource, access: Option[Access])

  private def prepare(asked: Invocation.Prepare): Unit =
    val common = asked.common
    // A graph alone takes nothing from the replicas.
    def access = if asked.replicas && !asked.graphOnly then reached() else None
    // First of all, so that a wrong one is told whatever else is wrong.
    val online = common.folder.toLeft(Asked(chosen(), access))
    // None is read for a graph alone.
    val book = Option.when(!asked.graphOnly)(rulebook(common))
    Files.createDirectories(kept.folder): Unit
    Outputs.writable(kept.folder)
    val links = asked.wikidata.map(folder => DumpStatements(ItemLinks.open(existing(folder))))
    if links.exists(!_.isWhole) then wiring.tell(Warnings.CutLinks)
    val preparation = Preparation(kept, step => PrepareText(step).foreach(wiring.tell))
    online match
      case Left(folder) => prepareIn(common, book, existing(folder), links, preparation)
      case Right(from)  => prepareFrom(common, book, from, links, preparation)
    preparation.selections(common.wiki)

  /** Where the dumps are read from by the environment. */
  private def chosen(): DumpSource =
    try wiring.source(wiring.env)
    catch case e: IllegalArgumentException => throw UsageError(e.getMessage)

  /** How the environment reaches the replicas, if it does. */
  private def reached(): Option[Access] =
    wiring
      .replicas(wiring.env)
      .fold(
        why => throw UsageError(s"$why, or run with --no-replicas to ask the wikis' API instead"),
        identity
      )

  /** Makes the graph of the run in `--folder`, and takes what `book` needs beside it, the
    * statements from `links` when there are some.
    */
  private def prepareIn(
      common: Common,
      book: Option[Rulebook],
      folder: Path,
      links: Option[DumpStatements],
      preparation: Preparation
  ): Unit =
    val run =
      inFolder(common, book.isEmpty)(preparation.graph(common.wiki, common.run, Runs.in(folder)))
    book.foreach { wanted =>
      wanted.ratings.foreach(preparation.ratings(common.wiki, run, Runs.in(folder), _))
      links match
        case Some(from) => take(common, wanted, run, from, preparation)
        case None       => leave(common, run)
      if besides(wanted).nonEmpty then wiring.tell("projects of other wikis left as they are too")
    }

  /** Tells that the kept statements stay as they are. */
  private def leave(common: Common, run: LocalDate): Unit =
    val held = kept.statements(common.wiki).headOption
    val those = held.fold(s"none are kept, so run: ${command(common, None, false)}") { day =>
      s"those of ${Kept.stamp(day)}"
    }
    wiring.tell(s"statements left as they are, since --folder asks nothing of the network: $those")
    held.flatMap(Warnings.apart(run, _)).foreach(wiring.tell)

  /** Keeps the statements that the rulebook needs from `source`, and warns when they are far from
    * the `run`.
    */
  private def take(
      common: Common,
      book: Rulebook,
      run: LocalDate,
      source: StatementAnswers,
      preparation: Preparation
  ): Unit =
    val today = wiring.today()
    preparation.statements(common.wiki, named(book), source, today)
    Warnings.apart(run, source.day(today)).foreach(wiring.tell)

  /** Makes the graph of the run in the dumps of `from` and takes what `book` needs beside it, the
    * statements from `links` when there are some, else from the service.
    */
  private def prepareFrom(
      common: Common,
      book: Option[Rulebook],
      from: Asked,
      links: Option[DumpStatements],
      preparation: Preparation
  ): Unit =
    val userAgent = BotConfig.userAgent("topics", wiring.env)
    // As the other bots do for a Wikimedia host.
    if !userAgent.hasContact then
      throw UsageError("set MEDIAWIKI4S_USER_AGENT with an operator contact")
    Using.resource(wiring.network(userAgent, from.dumps, from.access)) { network =>
      wiring.tell(s"looking for the run; source: ${from.dumps.line}${downloads(from.dumps)}")
      val run = preparation.graph(common.wiki, common.run, network.runs)
      book.foreach { wanted =>
        wanted.ratings.foreach(preparation.ratings(common.wiki, run, network.runs, _))
        preparation.projects(besides(wanted), network.projects, wiring.today())
        take(common, wanted, run, links.getOrElse(network.statements), preparation)
      }
    }

  private def downloads(source: DumpSource): String = source match
    case _: DumpSource.Site   => "; a table that is not kept yet is downloaded"
    case _: DumpSource.Folder => ""

  /** The projects of other wikis that the topics' files name. */
  private def besides(book: Rulebook): Vector[ProjectName] = book.topics.flatMap(_.beside)

  /** The properties that the topics' files and the rules name. */
  private def named(book: Rulebook): Set[Property] =
    book.topics.flatMap(file => file.inside ++ file.outside).map(_.property).toSet ++
      book.rules.flatMap(_.properties).flatMap(Property.parse)

  // status

  private def status(work: Opening#Work): Unit =
    work.warn(Warnings.ofStatus)
    val decisions = work.decider.wiki
    val entries = EntryCount.all(work.graph, work.decider)
    wiring.stdout(
      StatusText(
        work.prepared,
        RatingText.counts(work.graph.date, work.ratings),
        work.book.version,
        // Those that this command has kept are among them.
        KeptSelections.size(kept.folder, work.graph.wiki),
        decisions,
        entries,
        work.decider.notes ++ Lacking.notes(work.statements, work.book)
      )
    )

  // rules

  private def rules(work: Opening#Work): Unit =
    work.warn()
    val unfetched =
      work.book.rules.filter(rule => Lacking.rules(work.statements, Vector(rule)).nonEmpty)
    RulesText(RulePairs.of(work.decider), unfetched.map(_.name).toSet)
      .foreach(line => wiring.stdout(s"$line\n"))
    Lacking.rules(work.statements, work.book.rules).foreach(note => wiring.tell(note.text))

  // list

  private def list(asked: Invocation.ListOf): Unit =
    // The rulebook first, so that a wrong folder is told as such.
    val book = rulebook(asked.common)
    val aboutFile = Outputs.about(asked.out)
    Outputs.check(
      Vector(asked.out, aboutFile) ++ asked.undecided ++ asked.beside,
      Inputs.of(
        rulesOf(asked.common),
        kept.folder,
        asked.common.folder.map(_.resolve(DatabaseDumps.database(asked.common.wiki))),
        asked.statements
      )
    )
    val work = opening.Work(asked.common, book, asked.statements)
    val topic = work.topic(asked.topic)
    val decided = work.decider.topic(topic)
    val decisions = if asked.pastDiscussed then decided.pastDiscussed else decided
    val file = work.file(topic)
    // Before the ratings, which take time, so that a project that is not there is told at once.
    val theirs = asked.beside.map(at => at -> work.theirs(topic))
    val ratings = work.ratings
    val list =
      TopicList.of(work.graph, work.statements, decisions, topic, file, ratings.toOption)
    def followed = decided.discussed.keys.count(link => list.reaches(work.graph.parent(link)))
    val behind =
      if asked.pastDiscussed then ToDiscuss.Followed(followed)
      else ToDiscuss.Behind(work.behind(topic))
    val beside = theirs.map { (at, project) =>
      Compared(at, project, Comparison.of(work.graph, list, ratings.toOption, project))
    }
    val about = ListText(
      work.prepared,
      work.book.version,
      work.name(topic),
      list,
      behind,
      beside,
      LinkText(work.graph, decisions).name,
      work.notes(list) ++ file.flatMap(work.noteOfProject(_, ratings)),
      work.noticeOf(ratings, list)
    )
    def rows(wanted: Part => Boolean) = list.rows.filter(row => wanted(row.part))
    def table(file: Path, wanted: Part => Boolean) =
      Output(file, out => Tsv.write(TopicList.columns, rows(wanted), out): Unit)
    Outputs.write(
      Output(aboutFile, _.write(Shown.lines(about.mkString("", "\n", "\n")))),
      table(asked.out, _ == Part.Certain),
      asked.undecided.toVector.map(table(_, _ != Part.Certain)) ++
        beside.map(found =>
          Output(
            found.file,
            out => Tsv.write(Comparison.columns, found.comparison.rows, out): Unit
          )
        )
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
      TopicList.of(work.graph, work.statements, decisions, topic, work.file(topic), None)
    work.warn(Warnings.of)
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
        val open = TopicList.of(work.graph, work.statements, past, topic, work.file(topic), None)
        val ways = Explain.article(work.graph, past, open, topic, article, asked.most).ways
        ExplainText.toDiscuss(name, work.name(topic), asking, ways, links)
    wiring.stdout(lines.mkString("", "\n", "\n"))

  private def found(work: Opening#Work, text: String): ArticleNode =
    val title = work.book.wiki.article(text)
    title
      .flatMap(name => work.graph.allArticles.find(work.graph.articleTitle(_) == name))
      .getOrElse {
        val typed = title.fold(text)(_.value)
        throw UsageError(
          s"no article $typed in the run (a redirect and a page of another namespace are none)"
        )
      }
