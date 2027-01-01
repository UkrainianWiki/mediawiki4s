package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.time.LocalDate
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Note, Statement}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{Decisions, EntryCount, State}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{
  Progress,
  Scope,
  StatementOrigin,
  Statements,
  Wanted
}
import ua.org.wikimedia.mediawiki4s.bots.topics.list.{
  Beside,
  Explained,
  LikelyProject,
  Part,
  TopicList,
  TopicProject,
  Ways
}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{Behind as BehindArticles, BehindLink}
import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.{
  Checking,
  Kept,
  NoRatings,
  Prepared,
  Preparing
}
import ua.org.wikimedia.mediawiki4s.bots.topics.project.{ProjectName, TheirProject}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{Direction, KeptSelections}
import ua.org.wikimedia.mediawiki4s.bots.{SafeError, Shown}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleRatings, CategoryGraph, LinkId}
import ua.org.wikimedia.mediawiki4s.tables.{Align, Cell, Column, Columns, TextTable}
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, PageTitle}

/** The pieces the texts of the commands are made of. */
private[cli] object Words:

  private val LabelWidth = 12
  private val Percent = 100.0
  private val Megabyte = 1e6

  /** `1,062,849`. */
  def number(count: Long): String = String.format(Locale.ROOT, "%,d", count)

  /** `count` of `one`, or of `one` with an `s`. */
  def counted(count: Int, one: String): String =
    s"${number(count)} $one${if count == 1 then "" else "s"}"

  /** `part` of `whole` in percent: `98.1%`. */
  def percent(part: Int, whole: Int): String =
    share(if whole == 0 then 0.0 else part.toDouble / whole)

  /** `18 kept selections of rules, 2.4 MB`. */
  def selections(size: KeptSelections.Size): String =
    val megabytes = String.format(Locale.ROOT, "%.1f", size.bytes / Megabyte)
    s"${counted(size.files, "kept selection")} of rules, $megabytes MB"

  /** A part of 1 in percent. */
  def share(share: Double): String = String.format(Locale.ROOT, "%.1f%%", share * Percent)

  /** A line of a label and what it says, the says of all lines under each other. */
  def line(label: String, says: String): String = label.padTo(LabelWidth, ' ') + says

  /** The day of `statements` and where they are from. */
  def dayOf(statements: Statements): String =
    val from = statements.origin match
      case StatementOrigin.Service     => "Wikidata's query service"
      case StatementOrigin.Dump(whole) =>
        if whole then "a dump of Wikidata" else "a dump of Wikidata that was cut short"
    s"${Kept.stamp(statements.date)}, from $from"

  /** A category's name, fit for a terminal. */
  def name(name: CategoryName): String = Shown.line(name.value)

  /** A project of another wiki, fit for a terminal: `Chess of en.wikipedia`. */
  def project(name: ProjectName): String = Shown.line(name.text)

  /** An article's title, fit for a terminal. */
  def title(title: PageTitle): String = Shown.line(title.value)

  def notes(notes: Vector[Note]): Vector[String] =
    if notes.isEmpty then Vector.empty
    else Vector("", "notes:") ++ notes.map(note => s"  ${note.text}")

/** The names of a graph's links, and what decides them. */
private[cli] final class LinkText(graph: CategoryGraph, decisions: Decisions):

  /** `Physics > Optics`. */
  def name(link: LinkId): String =
    s"${Words.name(graph.name(graph.parent(link)))} > " +
      Words.name(graph.name(graph.child(link)))

  /** The link and what decides it: `Physics > Optics: followed by name-follow`. */
  def decided(link: LinkId): String =
    val what = decisions.by(link) match
      case None     => "undecided"
      case Some(by) =>
        val state = if decisions.state(link) == State.Followed then "followed" else "stopped"
        val contested = if by.contested then " (contested)" else ""
        s"$state by ${by.entry}$contested"
    s"${name(link)}: $what"

/** What a person is warned of. */
private[cli] object Warnings:

  def unchecked(run: LocalDate): String = Prepared.unchecked(run)

  def apart(run: LocalDate, statements: LocalDate): Option[String] =
    Prepared.apart(run, statements).map { days =>
      s"warning: the statements are ${days.toString} days from the run (${Kept.stamp(statements)}, " +
        s"${Kept.stamp(run)}): a rule may follow or stop a link by what Wikidata said at another time"
    }

  /** Of the links of a dump that is not whole. */
  val CutLinks: String =
    "warning: the links are of a dump that was cut short: statements after the cut are missing"

  /** Of a project of another wiki that was read at another time. */
  def apart(run: LocalDate, project: TheirProject): Option[String] =
    Prepared.apart(run, project.date).map { days =>
      s"warning: the project ${Words.project(project.name)} is ${days.toString} days from the run " +
        s"(${Kept.stamp(project.date)}, ${Kept.stamp(run)}): an article made or rated between them " +
        "stands wrongly"
    }

  /** Of a graph whose files were not checked, unless they were a mounted copy of the site: there
    * nobody can do anything about it, so only `prepare` and `status` tell it ([[ofStatus]]).
    */
  def of(prepared: Prepared): Vector[String] =
    warned(prepared, prepared.checking == Checking.Unchecked)

  def ofStatus(prepared: Prepared): Vector[String] =
    warned(prepared, prepared.checking != Checking.Checked)

  private def warned(prepared: Prepared, ofFiles: Boolean): Vector[String] =
    val run = prepared.graph.date
    Option.when(ofFiles)(unchecked(run)).toVector ++ apart(run, prepared.statements.date)

/** What `prepare` tells as it goes. */
private[cli] object PrepareText:

  /** The lines of `step`. */
  def apply(step: Preparing): Vector[String] = step match
    case Preparing.Reading(run, checking)       => line(step) +: unchecked(run, checking)
    case Preparing.GraphKept(run, _, checking)  => line(step) +: unchecked(run, checking)
    case Preparing.RatingsMade(_, _, _, almost) => line(step) +: RatingText.almost(almost)
    case _                                      => Vector(line(step))

  private def unchecked(run: LocalDate, checking: Checking): Vector[String] =
    Option.when(checking != Checking.Checked)(Warnings.unchecked(run)).toVector

  private def line(step: Preparing): String = step match
    case Preparing.Reading(run, _)         => s"reading the run ${Kept.stamp(run)}"
    case Preparing.GraphKept(run, file, _) =>
      s"graph of the run ${Kept.stamp(run)} kept already: ${file.toString}"
    case Preparing.GraphMade(file, categories, articles, links) =>
      s"graph of ${Words.number(categories)} categories, ${Words.number(articles)} articles and " +
        s"${Words.number(links)} links kept in ${file.toString}"
    case Preparing.RatingsKept(file) => s"ratings of the run kept already: ${file.toString}"
    case Preparing.RatingsMade(file, articles, projects, _) =>
      s"ratings of ${Words.counted(articles, "article")} by ${Words.counted(projects, "project")} " +
        s"kept in ${file.toString}"
    case Preparing.RatingsNotMade(run, why) =>
      s"no ratings of the run ${Kept.stamp(run)} are made: $why"
    case Preparing.ProjectKept(name, file) =>
      s"project ${Words.project(name)} of today kept already: ${file.toString}"
    case Preparing.ProjectReading(name, source) =>
      s"project ${Words.project(name)}: reading it from $source"
    case Preparing.ProjectMade(file, made) =>
      val articles = Words.counted(made.articles.size, "article")
      s"project ${Words.project(made.name)}, read from ${made.source}: $articles, " +
        s"${Words.number(made.withoutItem)} of them without an item, kept in ${file.toString}"
    case Preparing.ProjectElsewhere(name, source, why) =>
      s"project ${Words.project(name)} is not read from $source: $why"
    case Preparing.ProjectNotMade(name, why) => s"project ${Words.project(name)} is not read: $why"
    case Preparing.StatementsKept(file, origin, day) =>
      val of = origin match
        case StatementOrigin.Service => "today"
        case StatementOrigin.Dump(_) => s"the dump of ${Kept.stamp(day)}"
      s"statements of $of kept already: ${file.toString}"
    case Preparing.StatementsLack(_, lacking) =>
      s"the kept statements lack ${lacking.map(set).mkString("; ")}: fetching all of them again"
    case Preparing.StatementsCut(_) =>
      "the kept statements are of a dump that was cut short: taking all of them again"
    case Preparing.Fetching(Progress(wanted, attempt, rows)) =>
      val asked = set(wanted)
      rows match
        case Some(count)          => s"$asked: ${Words.counted(count, "statement")}"
        case None if attempt == 1 => s"$asked: fetching"
        case None                 => s"$asked: fetching again (attempt ${attempt.toString})"
    case Preparing.StatementsMade(file)  => s"statements kept in ${file.toString}"
    case Preparing.StatementsAside(file) =>
      s"the statements of the same day that were kept until now are in ${file.toString}"
    case Preparing.StatementsNewer(file, newest) =>
      s"the other commands take the newer statements of ${Kept.stamp(newest)}; to have them take " +
        s"these, give each: --statements ${Shell.quoted(file.toString)}"
    case Preparing.SelectionsRemoved(size) =>
      s"removed ${Words.selections(size)}: the graph or the statements they are of are not kept " +
        "any more"
    case Preparing.SelectionsLeft(count, why) =>
      s"${Words.counted(count, "file")} of selected links that nothing reads any more could not be " +
        s"removed (${SafeError.describe(why)}); they can be deleted by hand"

  private def set(wanted: Wanted): String = s"${wanted.property.text}, ${scope(wanted.scope)}"

  private def scope(scope: Scope): String = scope match
    case Scope.Whole       => "every item"
    case Scope.PagesOf(_)  => "the wiki's pages"
    case Scope.TopicsOf(_) => "the topics of the wiki's categories"

/** What is told of the ratings of articles. */
private[cli] object RatingText:

  /** The most names that almost fit that are told. */
  private val Most = 10

  /** The categories whose names almost fit. */
  def almost(names: Vector[CategoryName]): Vector[String] =
    val more = names.size - Most
    val head =
      if names.size == 1 then "1 category is almost named as those of ratings.tsv, and is not read:"
      else
        s"${Words.number(names.size)} categories are almost named as those of ratings.tsv, and " +
          "are not read:"
    if names.isEmpty then Vector.empty
    else
      head +: names.take(Most).map(name => s"  ${Words.name(name)}") :++
        Option.when(more > 0)(s"  and ${Words.number(more)} more")

  /** Why there are none, `None` where a wiki has none. */
  def why(run: LocalDate, none: NoRatings): Option[String] = none match
    case NoRatings.NotKept    => Some(s"no ratings of the run ${Kept.stamp(run)} are kept")
    case NoRatings.OtherNames =>
      Some(s"ratings.tsv has changed since those of the run ${Kept.stamp(run)} were read")
    case NoRatings.NotForWiki => None

  def warning(why: String, command: String): String =
    s"warning: quality and importance are left empty: $why; " +
      s"while the dumps have that run, this reads them: $command"

  /** Of a topic for which no project is known, beside ratings that are there. */
  def noProject(project: TopicProject): Option[String] = project match
    case TopicProject.Unknown(likely) =>
      Some(NoProject + likely.fold("")(found => s"; ${like(found)}"))
    case _ => None

  private val NoProject =
    "importance is left empty: the wiki has no project of the topic's name, and no file of topics/ " +
      "names another"

  private def like(found: LikelyProject): String =
    val common = s"${Words.number(found.common)} of these ${Words.number(found.articles)}"
    s"${found.project} may be it, which has rated $common articles, and " +
      s"${Words.number(found.rated)} in all"

  /** Whose ratings a list takes for the topic's own. */
  def project(project: TopicProject): Option[String] =
    val says = project match
      case TopicProject.Named(name)     => Some(s"$name, as the topic's file says")
      case TopicProject.OfItsName(name) => Some(s"$name, by the topic's name")
      case _                            => None
    says.map(Words.line("project", _))

  /** The line of `status`. */
  def counts(run: LocalDate, ratings: Either[NoRatings, ArticleRatings]): Option[String] =
    val says = ratings match
      case Left(none) => why(run, none)
      case Right(all) =>
        val articles = Words.counted(all.rated, "article")
        Some(s"$articles, by ${Words.counted(all.projects.size, "project")}")
    says.map(Words.line("ratings", _))

  /** That a topic's `project` has rated nothing. */
  def ofProject(project: String, ratings: Either[NoRatings, ArticleRatings]): Option[String] =
    ratings match
      case Left(NoRatings.NotForWiki) =>
        Some(s"the project $project is not looked at: the rulebook has no ratings.tsv")
      case Right(all) if !all.projects(project) =>
        Some(s"no article is rated by the project $project")
      case _ => None

/** What `status` prints. */
private[cli] object StatusText:

  private final case class Share(state: String, count: Int)

  private val Percent = 100.0

  def apply(
      prepared: Prepared,
      ratings: Option[String],
      version: String,
      selections: KeptSelections.Size,
      decisions: Decisions,
      entries: Vector[EntryCount],
      notes: Vector[Note]
  ): String =
    val graph = prepared.graph
    val run = s"${Kept.stamp(graph.date)}: ${Words.number(graph.categories)} categories, " +
      s"${Words.number(graph.articles)} articles, ${Words.number(graph.links)} links"
    val head = Vector(
      Words.line("wiki", graph.wiki),
      Words.line("run", run)
    ) ++ ratings ++ Vector(
      Words.line("statements", Words.dayOf(prepared.statements)),
      Words.line("rulebook", version),
      Words.line("cache", Words.selections(selections))
    )
    val followed = decisions.followed.size
    val stopped = decisions.stopped.size
    val shares = Vector(
      Share("followed", followed),
      Share("stopped", stopped),
      Share("  of them contested", decisions.contested.size),
      Share("  of them to discuss", decisions.discussed.size),
      Share("undecided", graph.links - followed - stopped)
    )
    val table = TextTable(None)
    val states = table.text(
      Columns[Share](
        Column.text("links")(_.state),
        right("count")(share => Words.number(share.count)),
        right("share")(share => percent(share.count, graph.links))
      ),
      shares
    )
    val rows = table.text(
      Columns[EntryCount](
        Column.text("entry")(_.name),
        Column.text("says")(entry => says(entry.direction)),
        right("selects")(entry => Words.number(entry.selects)),
        right("decides")(entry => Words.number(entry.decides))
      ),
      entries
    )
    lines(head) + "\n" + states + "\n" + rows + lines(Words.notes(notes))

  private def lines(all: Vector[String]): String = all.map(_ + "\n").mkString

  private def right[R](header: String)(text: R => String): Column[R] =
    Column.cell(header, Align.Right)(row => Cell.Text(text(row)))

  private def says(direction: Option[Direction]): String = direction match
    case Some(Direction.Follow) => "follow"
    case Some(Direction.Stop)   => "stop"
    case None                   => "discuss"

  private def percent(part: Int, whole: Int): String =
    val share = if whole == 0 then 0.0 else Percent * part / whole
    String.format(Locale.ROOT, "%.2f%%", share)

/** What a list does with the links to discuss. */
private[cli] enum ToDiscuss:

  /** They stop, and keep these articles out. */
  case Behind(of: BehindArticles)

  /** They are followed, as was asked for; there are `links` of them. */
  case Followed(links: Int)

/** What `list` tells of a list, on the standard error and in the file beside it. */
private[cli] object ListText:

  /** The project of another wiki, and how many of its articles stand where in the topic. */
  private def beside(compared: Compared): Vector[String] =
    val project = compared.project
    val articles = Words.counted(project.articles.size, "article")
    val counts = compared.comparison.counts
    val parts = Beside.values.map(part => s"${Words.number(counts(part))} ${part.word}")
    Vector(
      Words.line(
        "beside",
        s"${Words.project(project.name)}, ${Kept.stamp(project.date)}: $articles, " +
          s"${Words.number(project.withoutItem)} of them without an item"
      ),
      s"  ${parts.mkString(", ")}"
    ) ++ Option.unless(compared.comparison.hasImportance)("  their project gives no importance")

  def apply(
      prepared: Prepared,
      version: String,
      topic: String,
      list: TopicList,
      toDiscuss: ToDiscuss,
      compared: Option[Compared],
      name: LinkId => String,
      notes: Vector[Note],
      ofRatings: Option[String]
  ): Vector[String] =
    val summary = list.summary
    def number(count: Int) = Words.number(count)
    val widest = summary.settle.map(settling => number(settling.articles).length).maxOption
    val settle = summary.settle.map { settling =>
      val articles = number(settling.articles)
      s"  ${" " * (widest.getOrElse(0) - articles.length)}$articles  ${name(settling.link)}"
    }
    Vector(
      Words.line("topic", topic),
      Words.line("run", s"${Kept.stamp(prepared.graph.date)} of ${prepared.graph.wiki}"),
      Words.line("statements", Words.dayOf(prepared.statements)),
      Words.line("rulebook", version)
    ) ++ RatingText.project(list.project) ++ Vector(
      Words.line(
        "articles",
        s"${number(summary.certain)} certain, ${number(summary.undecided)} undecided " +
          s"(${number(summary.contradictory)} of them contradictory), " +
          s"${number(summary.outside)} left out by outside"
      )
    ) ++ labelled(discussed(toDiscuss)) ++ Vector(
      Words.line(
        "categories",
        s"${number(summary.categoriesFollowed)} over followed links, " +
          s"${number(summary.categoriesReached)} over all that are not stopped"
      ),
      Words.line(
        "links",
        s"${number(summary.linksFollowed)} followed, ${number(summary.linksStopped)} stopped, " +
          s"${number(summary.linksUndecided)} undecided, of those from these categories"
      )
    ) ++
      compared.fold(Vector.empty)(beside) ++
      (if settle.isEmpty then settle
       else Vector("", "undecided links that would settle the most articles:") ++ settle) ++
      behind(toDiscuss, name) ++
      Words.notes(notes) ++
      warnings(
        prepared,
        ofRatings ++ compared.flatMap(one => Warnings.apart(prepared.graph.date, one.project))
      )

  private def labelled(lines: Vector[String]): Vector[String] =
    lines.zipWithIndex.map((line, at) => Words.line(if at == 0 then "to discuss" else "", line))

  /** The lines about the articles that wait for a decision. */
  private def discussed(toDiscuss: ToDiscuss): Vector[String] = toDiscuss match
    case ToDiscuss.Followed(0) =>
      Vector("the rulebook has no link to discuss for this topic: --past-discussed changes nothing")
    case ToDiscuss.Followed(_) => Vector("the links to discuss are followed in this list")
    case ToDiscuss.Behind(of)  =>
      if of.all.size == 0 then Vector.empty
      else
        Vector(
          s"${Words.counted(of.all.size, "article")} behind links to discuss; " +
            split(of.all.size, of.undecidedNow.size),
          s"followed, ${Words.number(of.certain.size)} would be certain and " +
            s"${Words.number(of.undecided.size)} undecided"
        )

  /** Of `all` articles, those that nothing else brings and the others. */
  private def split(all: Int, undecidedNow: Int): String =
    s"only behind: ${Words.number(all - undecidedNow)}; also undecided another way: " +
      Words.number(undecidedNow)

  private def behind(toDiscuss: ToDiscuss, name: LinkId => String): Vector[String] =
    toDiscuss match
      case ToDiscuss.Followed(_) => Vector.empty
      case ToDiscuss.Behind(of)  =>
        val links = of.links.filter(_.articles > 0)
        val width = links.map(link => Words.number(link.articles).length).maxOption.getOrElse(0)
        val lines = links.map { link =>
          val articles = Words.number(link.articles)
          val parts = split(link.articles, link.certain.shared(of.undecidedNow))
          s"  ${" " * (width - articles.length)}$articles  ${name(link.link)} ($parts): " +
            link.mark.reason
        }
        if lines.isEmpty then lines
        else
          Vector(
            "",
            "behind links to discuss, which stop until the wiki has decided; an article may be " +
              "behind several of these links:"
          ) ++ lines

  private def warnings(prepared: Prepared, others: Iterable[String]): Vector[String] =
    val warnings = Warnings.of(prepared) ++ others
    if warnings.isEmpty then warnings else "" +: warnings

/** What `explain` prints. */
private[cli] object ExplainText:

  /** The lines about `article` and `topic`; `decided` names a link and what decides it. */
  def apply(
      article: String,
      topic: String,
      explained: Explained,
      decided: LinkId => String
  ): Vector[String] =
    val placed = explained.placed
    val ways = explained.ways
    placed.part match
      case Some(Part.Certain) =>
        val by = placed.inside.fold("")(line => s": taken in by inside ${statement(line)}")
        s"$article is certain in $topic$by" +: blocks(ways, decided)
      case Some(Part.Undecided) =>
        s"$article is undecided in $topic: every way to it has an undecided link" +:
          blocks(ways, decided)
      case Some(Part.Contradictory) =>
        val lines = placed.inside.map(line => s"  inside ${statement(line)}") ++
          placed.outside.map(line => s"  outside ${statement(line)}")
        (s"$article is contradictory in $topic: the topic's file says both" +: lines.toVector) ++
          blocks(ways, decided)
      case None =>
        placed.outside
          .map { line =>
            s"$article is not in the list of $topic: left out by outside ${statement(line)}" +:
              blocks(ways, decided)
          }
          .getOrElse(unreached(article, topic, ways, decided))

  /** The lines about an article that only the links of `asking` keep out of the list of `topic`;
    * `ways` are those that would be open without them.
    */
  def toDiscuss(
      article: String,
      topic: String,
      asking: Vector[BehindLink],
      ways: Ways,
      links: LinkText
  ): Vector[String] =
    s"$article is behind ${toDiscuss(asking)}, and so in no part of the list of $topic until that is decided:" +:
      (questions(asking, links.name) ++ blocks(ways, links.decided))

  /** The lines about the links of `asking`, which would make an undecided article certain. */
  def wouldBeCertain(asking: Vector[BehindLink], name: LinkId => String): Vector[String] =
    if asking.isEmpty then Vector.empty
    else
      val links = if asking.size == 1 then "a link" else "links"
      Vector("", s"it would be certain if $links to discuss were followed:") ++
        questions(asking, name)

  private def toDiscuss(asking: Vector[BehindLink]): String =
    if asking.size == 1 then "a link to discuss" else s"${asking.size.toString} links to discuss"

  private def questions(asking: Vector[BehindLink], name: LinkId => String): Vector[String] =
    asking.map(of => s"  ${name(of.link)}: ${of.mark.reason}")

  private def unreached(
      article: String,
      topic: String,
      ways: Ways,
      decided: LinkId => String
  ): Vector[String] =
    ways.closed match
      case Some(closed) =>
        val length = Words.counted(closed.way.size, "link")
        val head = s"$article is not in the list of $topic: every way to it is stopped; the " +
          s"shortest, $length:"
        head +: closed.way.map(link => s"  ${decided(link)}")
      case None if ways.ways.nonEmpty =>
        s"$article is not in the list of $topic, though there are ways:" +: blocks(ways, decided)
      case None if ways.more =>
        Vector(
          s"$article: not looked far enough: there may be a way from $topic, but the search " +
            "ended before one"
        )
      case None => Vector(s"$article is not below $topic: no links lead to it from there")

  private def blocks(ways: Ways, decided: LinkId => String): Vector[String] =
    ways.ways.zipWithIndex.flatMap { (way, at) =>
      val name = s"way ${(at + 1).toString}"
      if way.isEmpty then Vector("", s"$name: it is in the topic's own category")
      else
        "" +: s"$name, ${Words.counted(way.size, "link")}:" +:
          way.map(link => s"  ${decided(link)}")
    } ++ (if ways.more && ways.ways.nonEmpty then
            Vector("", "there are more ways, or may be: --most N gives more")
          else Vector.empty)

  private def statement(line: Statement): String =
    val subclasses = if line.subclasses then " with subclasses" else ""
    s"${line.property.text} ${line.item.text}$subclasses (${line.reason})"
