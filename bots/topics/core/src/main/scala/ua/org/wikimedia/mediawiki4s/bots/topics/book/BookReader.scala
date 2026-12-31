package ua.org.wikimedia.mediawiki4s.bots.topics.book

import java.nio.file.Path

import cats.data.NonEmptyList
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{Rule, RuleParser}
import ua.org.wikimedia.mediawiki4s.dumps.categories.RatingNames
import ua.org.wikimedia.mediawiki4s.tables.ReadError
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** Reads the files of a rulebook's folder, gathering every error. */
private[book] object BookReader:

  private val WikiName = "wiki.tsv"
  private val MarksName = "marks.tsv"
  private val SubjectsName = "subjects.tsv"
  private val ForeignName = "foreign.tsv"
  private val RatingsName = "ratings.tsv"
  val RulesFolder: String = "rules"
  val TopicsFolder: String = "topics"
  private val RuleEnding = ".rq"
  private val TableEnding = ".tsv"

  private val WikiWords = Vector("wiki", "prefix", "root", "references")
  private val Kinds = Set("general", "local")
  private val LocalKind = "local"

  /** Stands for a root that was not read, which is an error too. */
  private val NoCategory = CategoryName("")

  /** The lines of a table, the entries read of them, and its errors and files. */
  private final case class Table[A](
      lines: Vector[Line],
      value: Vector[(Line, A)],
      errors: Vector[ReadError],
      files: Vector[BookFile]
  )

  /** What was read of a part of a rulebook, its errors and the files it was read from. */
  private final case class Part[A](value: A, errors: Vector[ReadError], files: Vector[BookFile])

  /** A line of `subjects.tsv`. */
  private final case class Subject(line: Line, local: Boolean, category: CategoryName)

  def read(folder: Path): Either[NonEmptyList[ReadError], Rulebook] =
    val wiki = wikiFile(folder)
    val settings = wiki.value.wiki
    val rules = ruleFiles(folder)
    val marks = table(folder, MarksName)(MarkLines.mark(settings, _))
    val marked = marks.value.map((_, mark) => mark)
    val avoided = marked.collect { case Mark.Avoid(property, why) => property -> why }.toMap
    // The names that other lines speak of are those of the cells, also of a line that is wrong
    // otherwise: one mistake, one error.
    val locks = named(settings, marks.lines.filter(_.word == Word.Lock))
    val topics = topicFiles(folder, settings, rules.names, locks, avoided)
    val subjects = table(folder, SubjectsName)(subject(settings, _))
    val names = subjects.value.map((_, subject) => subject.category)
    val foreign =
      table(folder, ForeignName)(pair(settings, named(settings, subjects.lines), _))
    val ratings = ratingsFile(folder)

    val errors = wiki.errors ++ rules.part.errors ++ marks.errors ++
      MarkLines.clashes(marks.value) ++ avoidedRules(rules.part.value, avoided) ++ topics.errors ++
      twoFiles(topics.value) ++ subjects.errors ++ secondSubjects(
        subjects.value
      ) ++ foreign.errors ++
      ratings.errors
    NonEmptyList.fromList(errors.sortBy(e => (e.file, e.line.getOrElse(0L))).toList) match
      case Some(all) => Left(all)
      case None      =>
        val files =
          wiki.files ++ rules.part.files ++ marks.files ++ topics.files ++ subjects.files ++
            foreign.files ++ ratings.files
        val places =
          wiki.value.root.map(line => Entered.OfRoot -> line.place).toVector ++
            marks.value.map((line, mark) => Entered.OfMark(mark) -> line.place) ++
            topics.value.flatMap(_.places) ++
            subjects.value.map((line, s) => Entered.OfSubject(s.category) -> line.place) ++
            foreign.value.map((line, pair) => Entered.OfForeign(pair) -> line.place)
        Right(
          Rulebook(
            settings,
            rules.part.value,
            marked,
            topics.value.flatMap(_.file),
            names,
            foreign.value.map((_, pair) => pair),
            subjects.value.collect { case (_, s) if s.local => s.category }.toSet,
            ratings.value,
            BookFiles.version(files),
            places.toMap
          )
        )

  /** `wiki.tsv`, what is missing of it left empty, and the line of its root. */
  private final case class WikiRead(wiki: WikiFile, root: Option[Line])

  private def wikiFile(folder: Path): Part[WikiRead] =
    val (lines, errors, files) = linesOf(folder, WikiName)
    def linesFor(word: String) = lines.filter(_.word == word)
    def one(word: String): Option[Line] = linesFor(word).headOption
    def single(line: Line): Either[ReadError, String] =
      line.cells match
        case Vector(_, value) if value.nonEmpty => Right(value)
        case _                                  =>
          Left(line.wrongCells(s"${line.word}, its value"))
    val wikiId = one("wiki").map(single)
    // Whether a title's first letter is raised depends on the wiki.
    val named = wikiId.flatMap(_.toOption).getOrElse("")
    val prefix = one("prefix").map(single)
    val prefixed =
      WikiFile(named, prefix.flatMap(_.toOption).getOrElse(""), NoCategory, Vector.empty)
    val root = one("root").map(line => single(line).flatMap(line.category(prefixed, _)))
    val references = one("references").map { line =>
      val wikis = line.cells.drop(1)
      Either.cond(
        wikis.nonEmpty && wikis.forall(_.nonEmpty),
        wikis,
        line.wrongCells("references, wiki, …")
      )
    }
    val missing = WikiWords
      .filter(word => files.nonEmpty && errors.isEmpty && linesFor(word).isEmpty)
      .map(word => BookFiles.error(WikiName, None, s"no $word line"))
    val absent = Option.when(files.isEmpty && errors.isEmpty)(
      BookFiles.error(WikiName, None, "no such file")
    )
    val repeated = WikiWords.flatMap { word =>
      linesFor(word).drop(1).map(_.error(s"a second $word line"))
    }
    val unknown = lines
      .filterNot(line => WikiWords.contains(line.word))
      .map(line => line.error(s"unknown word ${line.word}"))
    val bad = Vector(wikiId, prefix, root, references).flatten.collect { case Left(error) => error }
    val wiki = WikiFile(
      named,
      prefixed.prefix,
      root.flatMap(_.toOption).getOrElse(NoCategory),
      references.flatMap(_.toOption).getOrElse(Vector.empty)
    )
    Part(
      WikiRead(wiki, one("root")),
      errors ++ absent ++ missing ++ repeated ++ unknown ++ bad,
      files
    )

  /** `ratings.tsv`, `None` when the folder has none. */
  private def ratingsFile(folder: Path): Part[Option[RatingNames]] =
    val (lines, errors, files) = linesOf(folder, RatingsName)
    if files.isEmpty || errors.nonEmpty then Part(None, errors, files)
    else
      RatingLines(RatingsName, lines) match
        case Left(wrong)  => Part(None, wrong, files)
        case Right(names) => Part(Some(names), Vector.empty, files)

  /** The lines of the file `name`, none when there is no such file. */
  private def linesOf(
      folder: Path,
      name: String
  ): (Vector[Line], Vector[ReadError], Vector[BookFile]) =
    BookFiles.file(folder, name) match
      case Left(error)       => (Vector.empty, Vector(error), Vector.empty)
      case Right(None)       => (Vector.empty, Vector.empty, Vector.empty)
      case Right(Some(file)) =>
        file.lines match
          case Left(error)  => (Vector.empty, Vector(error), Vector(file))
          case Right(lines) => (lines, Vector.empty, Vector(file))

  /** The file `name`, each of its lines read by `entry`. */
  private def table[A](folder: Path, name: String)(
      entry: Line => Either[ReadError, A]
  ): Table[A] =
    val (lines, errors, files) = linesOf(folder, name)
    val read = lines.map(line => entry(line).map(line -> _))
    Table(
      lines,
      read.collect { case Right(found) => found },
      errors ++ read.collect { case Left(error) => error },
      files
    )

  /** The categories that the second cells of `lines` name. */
  private def named(wiki: WikiFile, lines: Vector[Line]): Set[CategoryName] =
    lines.flatMap(_.cells.drop(1).headOption).flatMap(wiki.category).toSet

  /** The rules, and the names of the rules' files, those that were not read too. */
  private final case class Rules(part: Part[Vector[Rule]], names: Set[String])

  private def ruleName(path: String): String =
    path.substring(path.lastIndexOf('/') + 1).stripSuffix(RuleEnding)

  private def ruleFiles(folder: Path): Rules =
    val found = BookFiles.all(folder, RulesFolder, RuleEnding)
    val files = found.collect { case Right(file) => file }
    val read = files.map { file =>
      file.text.flatMap { text =>
        RuleParser
          .parse(ruleName(file.path), text)
          .left
          .map(e => BookFiles.error(file.path, e.line.map(_.toLong), e.message))
      }
    }
    val part = Part(
      read.collect { case Right(rule) => rule },
      found.collect { case Left(error) => error } ++ read.collect { case Left(error) => error },
      files
    )
    Rules(part, found.map(_.fold(_.file, _.path)).map(ruleName).toSet)

  private def avoidedRules(
      rules: Vector[Rule],
      avoided: Map[String, String]
  ): Vector[ReadError] =
    for
      rule <- rules
      property <- rule.properties.toVector.sorted
      why <- avoided.get(property)
    yield
      val path = s"$RulesFolder/${rule.name}$RuleEnding"
      val line = rule.line(property).map(_.toLong)
      BookFiles.error(path, line, s"$property is avoided: $why")

  private def topicFiles(
      folder: Path,
      wiki: WikiFile,
      rules: Set[String],
      locks: Set[CategoryName],
      avoided: Map[String, String]
  ): Part[Vector[TopicRead]] =
    val found = BookFiles.all(folder, TopicsFolder, TableEnding)
    val files = found.collect { case Right(file) => file }
    val read = files.map { file =>
      file.lines.map(TopicLines(wiki, file.path, _, rules, locks, avoided))
    }
    val topics = read.collect { case Right(topic) => topic }
    Part(
      topics,
      found.collect { case Left(error) => error } ++ read.collect { case Left(error) => error } ++
        topics.flatMap(_.errors),
      files
    )

  private def twoFiles(topics: Vector[TopicRead]): Vector[ReadError] =
    val named = topics.flatMap(read => read.topicLine.zip(read.file.map(_.topic)))
    val first = named.reverse.map((line, topic) => topic -> line.file).toMap
    named.collect {
      case (line, topic) if first(topic) != line.file =>
        val name = topic.value
        line.error(s"a second file of the topic $name, the first is ${first(topic)}")
    }

  private def subject(wiki: WikiFile, line: Line): Either[ReadError, Subject] =
    line.cells match
      case Vector(kind, name) =>
        for
          _ <- Either.cond(Kinds(kind), (), line.error(s"$kind is not general or local"))
          category <- line.category(wiki, name)
        yield Subject(line, kind == LocalKind, category)
      case _ => Left(line.wrongCells("general or local, category"))

  private def secondSubjects(subjects: Vector[(Line, Subject)]): Vector[ReadError] =
    val entries = subjects.map { (line, subject) =>
      line -> Same(Vector(subject.category.value), s"subject ${subject.category.value}")
    }
    Repeated(entries) { (line, what, first) =>
      line.error(s"a second $what, the first at line ${first.toString}")
    }

  private def pair(
      wiki: WikiFile,
      subjects: Set[CategoryName],
      line: Line
  ): Either[ReadError, ForeignPair] =
    line.cells match
      case Vector(of, foreign) =>
        for
          subject <- line.category(wiki, of)
          category <- line.category(wiki, foreign)
          _ <- Either.cond(
            subjects.contains(subject),
            (),
            line.error(s"${subject.value} is not a subject")
          )
        yield ForeignPair(subject, category)
      case _ => Left(line.wrongCells("subject, category"))
