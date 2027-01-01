package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.nio.file.Path
import java.time.LocalDate

import cats.data.{Validated, ValidatedNel}
import cats.syntax.all.*
import com.monovore.decline.{Command, Opts}
import ua.org.wikimedia.mediawiki4s.bots.Shown
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.StatementSource
import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.Kept

/** What every command is told.
  *
  * @param wiki
  *   `{language}.{project}`
  * @param run
  *   the day of the dumps' run, else the newest
  * @param folder
  *   where the run's files are, when they are not to be asked of the network
  * @param rules
  *   the rulebook's folder, else the wiki's own in the repository
  */
final case class Common(
    wiki: String,
    run: Option[LocalDate],
    folder: Option[Path],
    rules: Option[Path]
)

/** The entries that `test` tries. */
enum Entries:

  /** Those typed, one at least, each a rule's file or a line of `marks.tsv`. */
  case Typed(texts: Vector[String])

  /** All that the rulebook has. */
  case OfRulebook

/** What a command line asks for. */
enum Invocation:

  /** Make the graph and fetch the statements; read the projects of other wikis from the `replicas`,
    * when they can be reached, and the statements from the folder `wikidata`, when one is named.
    * With `graphOnly` make the graph alone.
    */
  case Prepare(common: Common, graphOnly: Boolean, replicas: Boolean, wikidata: Option[Path])

  /** Count the links by state and by entry. */
  case Status(common: Common, statements: Option[Path])

  /** Tell what each two rules say of the same links, and which rules nothing needs. */
  case Rules(common: Common, statements: Option[Path])

  /** Write a topic's articles to `out`; when they are given, the undecided ones to `undecided` and
    * the project of another wiki that the topic's file names to `beside`. With `pastDiscussed` as
    * if the links to discuss were followed.
    */
  case ListOf(
      common: Common,
      statements: Option[Path],
      topic: String,
      out: Path,
      undecided: Option[Path],
      beside: Option[Path],
      pastDiscussed: Boolean
  )

  /** Give at most `most` ways from the topic to the article. */
  case Explain(
      common: Common,
      statements: Option[Path],
      topic: String,
      article: String,
      most: Int
  )

  /** Give at most `most` links by which clearly wrong articles come into the topic. */
  case Wrongs(common: Common, statements: Option[Path], topic: String, most: Int)

  /** Give at most `most` places by which subjects reach what is foreign to them. */
  case Leaks(common: Common, statements: Option[Path], most: Int)

  /** Give at most `most` groups of undecided links that would settle the most articles. */
  case Gaps(common: Common, statements: Option[Path], most: Int)

  /** Give at most `most` pairs of subjects that share more than they may. */
  case Overlaps(common: Common, statements: Option[Path], most: Int)

  /** Give at most `most` entries that cut a topic's own articles off. */
  case Cuts(common: Common, statements: Option[Path], most: Int)

  /** Give the links to discuss, at most `most` topics of each, with `wikitext` as a wiki table. */
  case Discuss(common: Common, statements: Option[Path], most: Int, wikitext: Boolean)

  /** Try entries, each alone, and write nothing. */
  case Test(common: Common, statements: Option[Path], entries: Entries)

  /** Write an entry into the rulebook and its log. */
  case Accept(common: Common, statements: Option[Path], entry: String, reason: Option[String])

  /** Take an entry out of the rulebook, when it is there, and write that into its log. */
  case Reject(common: Common, statements: Option[Path], entry: String, reason: String)

  /** Compare two rules or two rulebooks, with `blame` also what each link behind it moves. */
  case Diff(
      common: Common,
      statements: Option[Path],
      a: String,
      b: String,
      blame: Boolean,
      most: Int
  )

/** The command line: the arguments read into an [[Invocation]]. */
object CommandLine:

  private val HelpFlags = Set("--help", "-h")

  /** How many ways `explain`, and how many findings the finders give without `--most`. */
  private val DefaultMost = 10
  private val MostOfDiff = 20

  /** Why there is no invocation: the help was asked for, or the command line is wrong. */
  final case class Stop(text: String, helpWanted: Boolean)

  /** What `args` ask for, or what to show instead. */
  def parse(args: Vector[String]): Either[Stop, Invocation] =
    Command("topics", "Which articles of a wiki belong to a topic, by a written rulebook.")(
      commands
    )
      .parse(args, Map.empty)
      .left
      .map(help => Stop(help.toString, help.errors.isEmpty || args.exists(HelpFlags.contains)))

  private val wiki: Opts[String] =
    Opts
      .option[String]("wiki", "the wiki: {language}.{project}", metavar = "name")
      .validate("--wiki is {language}.{project}, such as uk.wikipedia")(StatementSource.isWiki)

  private val run: Opts[Option[LocalDate]] =
    Opts
      .option[String]("run", "the day of the dumps' run (the newest)", metavar = "yyyymmdd")
      .mapValidated(text =>
        Validated
          .fromOption(Kept.day(text), "--run is a day, such as 20261201")
          .toValidatedNel
      )
      .orNone

  private val folder: Opts[Option[Path]] =
    Opts
      .option[Path]("folder", "read the run's files from this folder, without the network")
      .orNone

  private val rules: Opts[Option[Path]] =
    Opts
      .option[Path]("rules", "the rulebook's folder (bots/topics/rules/{wiki})")
      .orNone

  private val common: Opts[Common] = (wiki, run, folder, rules).mapN(Common(_, _, _, _))

  private val statements: Opts[Option[Path]] =
    Opts.option[Path]("statements", "the statements' file (the newest that is kept)").orNone

  private val topic: Opts[String] =
    Opts.option[String]("topic", "the topic: any category of the wiki", metavar = "category")

  private val graphOnly: Opts[Boolean] =
    Opts
      .flag("graph-only", "make the graph alone: no statements, and no rulebook is needed")
      .orFalse

  private val replicas: Opts[Boolean] =
    Opts
      .flag("no-replicas", "ask the API of other wikis alone, not their replicas on Toolforge")
      .orFalse
      .map(!_)

  private val wikidata: Opts[Option[Path]] =
    Opts
      .option[Path](
        "wikidata",
        "take the statements from this folder of the links of a dump of Wikidata, not from its " +
          "query service"
      )
      .orNone

  private val prepare: Opts[Invocation] =
    Opts.subcommand(
      "prepare",
      "read the category graph of a run of the dumps and fetch Wikidata's statements, once; the " +
        "other commands use what it keeps"
    )(
      (common, graphOnly, replicas, wikidata)
        .mapN(new Invocation.Prepare(_, _, _, _))
        .mapValidated { asked =>
          if asked.graphOnly && asked.wikidata.isDefined then
            "--graph-only takes no statements, so --wikidata has nothing to give".invalidNel
          else if asked.graphOnly && asked.common.rules.isDefined then
            "--graph-only reads no rulebook, so --rules has nothing to give".invalidNel
          else asked.validNel
        }
    )

  private val status: Opts[Invocation] =
    Opts.subcommand("status", "how many links are followed, stopped and undecided, and by what")(
      (common, statements).mapN(Invocation.Status(_, _))
    )

  private val pairs: Opts[Invocation] =
    Opts.subcommand(
      "rules",
      "how many links each two rules both select, whether they agree, and which rules decide nothing"
    )((common, statements).mapN(Invocation.Rules(_, _)))

  private val pastDiscussed: Opts[Boolean] =
    Opts
      .flag("past-discussed", "follow the links to discuss, as if the wiki had decided so")
      .orFalse

  private val list: Opts[Invocation] =
    Opts.subcommand("list", "write the articles of a topic")(
      (
        common,
        statements,
        topic,
        written("out", "write the certain articles to this file, and about them beside"),
        written("undecided", "write the undecided articles, which may be many, here").orNone,
        written(
          "beside",
          "write where the articles of the project of another wiki, which the topic's file names, " +
            "stand in the topic"
        ).orNone,
        pastDiscussed
      ).mapN(new Invocation.ListOf(_, _, _, _, _, _, _)).mapValidated(ofTheirOwn)
    )

  /** The option `name` of a file to write; a root such as `/` has no name that a file could have.
    */
  private def written(name: String, help: String): Opts[Path] =
    Opts
      .option[Path](name, help)
      .validate(s"--$name is a file")(path => Option(path.getFileName).isDefined)

  /** Refuses one file for two of the outputs. */
  private def ofTheirOwn(asked: Invocation.ListOf): ValidatedNel[String, Invocation] =
    def same(file: Path, others: Iterable[Path]): Boolean =
      others.map(_.toAbsolutePath.normalize).toVector.contains(file.toAbsolutePath.normalize)
    val first = Vector(asked.out, Outputs.about(asked.out))
    if asked.undecided.exists(same(_, first)) then "--undecided is a file of its own".invalidNel
    else if asked.beside.exists(same(_, first ++ asked.undecided)) then
      "--beside is a file of its own".invalidNel
    else asked.validNel

  /** The option `--most`, of so many `what`. */
  private def most(what: String): Opts[Int] = most(what, DefaultMost)

  private def most(what: String, default: Int): Opts[Int] =
    Opts
      .option[Int]("most", s"at most so many $what (${default.toString})", metavar = "n")
      .validate("--most is at least 1")(_ >= 1)
      .withDefault(default)

  private val explain: Opts[Invocation] =
    val article = Opts.option[String]("article", "the article's title", metavar = "title")
    Opts.subcommand("explain", "the ways from a topic to an article, or what closes them")(
      (common, statements, topic, article, most("ways")).mapN(Invocation.Explain(_, _, _, _, _))
    )

  private val wrongs: Opts[Invocation] =
    val subject = Opts.argument[String]("topic")
    Opts.subcommand(
      "wrongs",
      "the links by which clearly wrong articles come into a subject of subjects.tsv"
    )((common, statements, subject, most("links")).mapN(Invocation.Wrongs(_, _, _, _)))

  /** A command that looks through all the subjects. */
  private def finder(name: String, help: String, what: String)(
      made: (Common, Option[Path], Int) => Invocation
  ): Opts[Invocation] =
    Opts.subcommand(name, help)((common, statements, most(what)).mapN(made))

  private val finders: Vector[Opts[Invocation]] = Vector(
    wrongs,
    finder("leaks", "the places by which subjects reach what is foreign to them", "places")(
      Invocation.Leaks(_, _, _)
    ),
    finder("gaps", "the undecided links that would settle the most articles", "groups of links")(
      Invocation.Gaps(_, _, _)
    ),
    finder("overlaps", "the subjects that share more articles than they may, and why", "pairs")(
      Invocation.Overlaps(_, _, _)
    ),
    finder("cuts", "the entries that cut a topic's own articles off", "entries")(
      Invocation.Cuts(_, _, _)
    )
  )

  private val discuss: Opts[Invocation] =
    val wikitext = Opts.flag("wikitext", "as a wiki table to paste").orFalse
    Opts.subcommand(
      "discuss",
      "the links that stop until the wiki has decided whether they belong, and what is behind them"
    )((common, statements, most("topics of a link"), wikitext).mapN(Invocation.Discuss(_, _, _, _)))

  private val entry: Opts[String] = Opts.argument[String]("entry")

  private val entries: Opts[Entries] =
    Opts
      .arguments[String]("entry")
      .map[Entries](texts => Entries.Typed(texts.toList.toVector))
      .orElse(
        Opts
          .flag("all", "every entry of the rulebook, each alone, one line for each")
          .as(Entries.OfRulebook)
      )

  private val reason: Opts[String] =
    Opts
      .option[String]("reason", "why, in one line, for the rulebook's log", metavar = "text")
      .map(_.trim)
      .validate("--reason is one line without tabs, and says something") { text =>
        text.nonEmpty && Shown.line(text) == text
      }

  private val trying: Vector[Opts[Invocation]] = Vector(
    Opts.subcommand(
      "test",
      "what an entry, a rule's .rq file or a line of marks.tsv in quotes, would change; several, " +
        "or --all of the rulebook, as a table"
    )((common, statements, entries).mapN(Invocation.Test(_, _, _))),
    Opts.subcommand("accept", "write an entry into the rulebook, and into its log")(
      (common, statements, entry, reason.orNone).mapN(Invocation.Accept(_, _, _, _))
    ),
    Opts.subcommand("reject", "take an entry out of the rulebook, and write why into its log")(
      (common, statements, entry, reason).mapN(Invocation.Reject(_, _, _, _))
    )
  )

  private val diff: Opts[Invocation] =
    val blame =
      Opts
        .flag("blame", "also the links behind what the subjects gain and lose from A to B")
        .orFalse
    Opts.subcommand(
      "diff",
      "the links only in A and only in B: each a rule's .rq file, a rulebook's folder or " +
        s"${Diff.Now}, the rulebook as it is"
    )(
      (
        common,
        statements,
        Opts.argument[String]("A"),
        Opts.argument[String]("B"),
        blame,
        most("links in each part", MostOfDiff)
      ).mapN(Invocation.Diff(_, _, _, _, _, _))
    )

  private val commands: Opts[Invocation] =
    (Vector(status, pairs, list, explain, diff, discuss) ++ finders ++ trying)
      .foldLeft(prepare)(_ orElse _)
