package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.time.LocalDate
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.topics.*
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Note, Statement}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{Behind as BehindArticles, BehindLink}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, LinkId}
import ua.org.wikimedia.mediawiki4s.tables.{Align, Cell, Column, Columns, TextTable}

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

  /** A title of the graph as a person writes it, fit for a terminal. */
  def title(title: String): String = Shown.line(Titles.spaced(title))

  def notes(notes: Vector[Note]): Vector[String] =
    if notes.isEmpty then Vector.empty
    else Vector("", "notes:") ++ notes.map(note => s"  ${note.text}")

/** The names of a graph's links, and what decides them. */
private[cli] final class LinkText(graph: CategoryGraph, decisions: Decisions):

  /** `Physics > Optics`. */
  def name(link: LinkId): String =
    s"${Words.title(graph.title(graph.parent(link)))} > " +
      Words.title(graph.title(graph.child(link)))

  /** The link and what decides it: `Physics > Optics: followed by name-follow`. */
  def decided(link: LinkId): String =
    val what = decisions.by(link) match
      case None     => "undecided"
      case Some(by) =>
        val state = if decisions.state(link) == State.Followed then "followed" else "stopped"
        val contested = if by.contested then " (contested)" else ""
        s"$state by ${by.entry}$contested"
    s"${name(link)}: $what"

/** What a person is warned of, in every command. */
private[cli] object Warnings:

  def unchecked(run: LocalDate): String = Prepared.unchecked(run)

  def apart(run: LocalDate, statements: LocalDate): Option[String] =
    Prepared.apart(run, statements).map { days =>
      s"warning: the statements are ${days.toString} days from the run (${Kept.stamp(statements)}, " +
        s"${Kept.stamp(run)}): a rule may follow or stop a link by what Wikidata said at another time"
    }

  def of(prepared: Prepared): Vector[String] =
    val run = prepared.graph.date
    Option.when(!prepared.checked)(unchecked(run)).toVector ++
      apart(run, prepared.statements.date)

/** What `prepare` tells as it goes. */
private[cli] object PrepareText:

  /** The lines of `step`. */
  def apply(step: Preparing): Vector[String] = step match
    case Preparing.Reading(run, false)      => Vector(line(step), Warnings.unchecked(run))
    case Preparing.GraphKept(run, _, false) => Vector(line(step), Warnings.unchecked(run))
    case _                                  => Vector(line(step))

  private def line(step: Preparing): String = step match
    case Preparing.Reading(run, _)         => s"reading the run ${Kept.stamp(run)}"
    case Preparing.GraphKept(run, file, _) =>
      s"graph of the run ${Kept.stamp(run)} kept already: ${file.toString}"
    case Preparing.GraphMade(file, categories, articles, links) =>
      s"graph of ${Words.number(categories)} categories, ${Words.number(articles)} articles and " +
        s"${Words.number(links)} links kept in ${file.toString}"
    case Preparing.StatementsKept(file) =>
      s"statements of today kept already: ${file.toString}"
    case Preparing.StatementsLack(_, lacking) =>
      s"the statements of today lack ${lacking.map(set).mkString("; ")}: fetching all of them again"
    case Preparing.Fetching(Progress(wanted, attempt, rows)) =>
      val asked = set(wanted)
      rows match
        case Some(count)          => s"$asked: ${Words.counted(count, "statement")}"
        case None if attempt == 1 => s"$asked: fetching"
        case None                 => s"$asked: fetching again (attempt ${attempt.toString})"
    case Preparing.StatementsMade(file)    => s"statements kept in ${file.toString}"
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

/** What `status` prints. */
private[cli] object StatusText:

  private final case class Share(state: String, count: Int)

  private val Percent = 100.0

  def apply(
      prepared: Prepared,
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
      Words.line("run", run),
      Words.line("statements", Kept.stamp(prepared.statements.date)),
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

  def apply(
      prepared: Prepared,
      version: String,
      topic: String,
      list: TopicList,
      toDiscuss: ToDiscuss,
      name: LinkId => String,
      notes: Vector[Note]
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
      Words.line("statements", Kept.stamp(prepared.statements.date)),
      Words.line("rulebook", version),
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
      (if settle.isEmpty then settle
       else Vector("", "undecided links that would settle the most articles:") ++ settle) ++
      behind(toDiscuss, name) ++
      Words.notes(notes) ++
      warnings(prepared)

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

  private def warnings(prepared: Prepared): Vector[String] =
    val warnings = Warnings.of(prepared)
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
