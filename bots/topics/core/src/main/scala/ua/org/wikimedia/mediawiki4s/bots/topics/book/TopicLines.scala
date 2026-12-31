package ua.org.wikimedia.mediawiki4s.bots.topics.book

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.StatementSource
import ua.org.wikimedia.mediawiki4s.bots.topics.project.ProjectName
import ua.org.wikimedia.mediawiki4s.tables.ReadError
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** A file of `topics/`, its errors, and where its entries stand. */
private[book] final case class TopicRead(
    file: Option[TopicFile],
    errors: Vector[ReadError],
    places: Vector[(Entered, Place)],
    topicLine: Option[Line]
)

private[book] object TopicLines:

  private val Subclasses = "with subclasses"
  private val TopicWord = "topic"
  private val ProjectWord = "project"
  private val NoProjectWord = "-"

  private val OwnLine = "the line of the wiki's own project is: project, its name or -"

  /** The cells of a `project` line of the wiki's own project. */
  private val OwnCells = 2
  private val TopicUsage = "topic, category"

  /** One entry of a topic's file. */
  private enum Own:
    case Excepting(except: Except)
    case Linking(link: Mark.Link)
    case Inside(statement: Statement)
    case Outside(statement: Statement)
    case OfProject(project: OwnProject)
    case Beside(project: ProjectName)

  /** The topic file `path`, whose lines are `lines`.
    *
    * @param rules
    *   the names of the rules
    * @param locks
    *   the categories of the locks
    * @param avoided
    *   why each avoided property is, by the property
    */
  def apply(
      wiki: WikiFile,
      path: String,
      lines: Vector[Line],
      rules: Set[String],
      locks: Set[CategoryName],
      avoided: Map[String, String]
  ): TopicRead =
    val first = lines.headOption.filter(_.word == TopicWord)
    val topic: Either[ReadError, (Line, CategoryName)] = first match
      case Some(line) =>
        line.cells match
          case Vector(_, category) => line.category(wiki, category).map(line -> _)
          case _                   => Left(line.wrongCells(TopicUsage))
      case None =>
        val at = lines.headOption.map(_.number)
        Left(BookFiles.error(path, at, s"the first line is: $TopicUsage"))
    // Without a first line that names the topic, a later one is that same mistake.
    val rest =
      if first.isDefined then lines.drop(1) else lines.filterNot(_.word == TopicWord)
    val read = rest.map { line =>
      entry(wiki, line, rules, locks, avoided).map(own => line -> own)
    }
    val entries = read.collect { case Right(found) => found }
    val links = entries.collect { case (line, Own.Linking(link)) =>
      val what = s"link from ${link.parent.value} to ${link.child.value}"
      line -> Same(Vector(link.parent.value, link.child.value), what)
    }
    val repeated = Repeated(links) { (line, what, at) =>
      line.error(s"a second $what, the first at line ${at.toString}")
    }
    val (others, own) = rest.filter(_.word == ProjectWord).partition(isOfOther)
    val errors = read.collect { case Left(error) => error } ++ repeated ++
      own.drop(1).map(_.error(s"a second $ProjectWord line")) ++
      others.drop(1).map(_.error("a second project of another wiki"))
    topic match
      case Left(error)         => TopicRead(None, error +: errors, Vector.empty, None)
      case Right((line, name)) =>
        val file = TopicFile(
          name,
          entries.collect { case (_, Own.Excepting(except)) => except },
          entries.collect { case (_, Own.Inside(statement)) => statement },
          entries.collect { case (_, Own.Outside(statement)) => statement },
          entries.collect { case (_, Own.Linking(link)) => link },
          entries.collectFirst { case (_, Own.OfProject(project)) => project },
          entries.collectFirst { case (_, Own.Beside(project)) => project }
        )
        val places = entries.collect {
          case (at, Own.Excepting(except)) => Entered.OfExcept(name, except) -> at.place
          case (at, Own.OfProject(_))      => Entered.OfProject(name) -> at.place
          case (at, Own.Linking(link))     => Entered.OfTopicMark(name, link) -> at.place
        }
        TopicRead(Some(file), errors, (Entered.OfTopic(name) -> line.place) +: places, Some(line))

  private def entry(
      wiki: WikiFile,
      line: Line,
      rules: Set[String],
      locks: Set[CategoryName],
      avoided: Map[String, String]
  ): Either[ReadError, Own] =
    line.word match
      case "except"  => except(wiki, line, rules, locks).map(Own.Excepting(_))
      case Word.Link => MarkLines.link(wiki, line).map(Own.Linking(_))
      case "inside"  =>
        statement(line).flatMap { found =>
          avoided
            .get(found.property.text)
            .map(why => line.error(s"${found.property.text} is avoided: $why"))
            .toLeft(Own.Inside(found))
        }
      case "outside"                      => statement(line).map(Own.Outside(_))
      case ProjectWord if isOfOther(line) => beside(wiki, line).map(Own.Beside(_))
      case ProjectWord                    => project(line).map(Own.OfProject(_))
      case TopicWord                      => Left(line.error("a second topic line"))
      case other                          => Left(line.error(s"unknown word $other"))

  private def project(line: Line): Either[ReadError, OwnProject] =
    line.cells match
      case Vector(_, NoProjectWord)         => Right(OwnProject.NoProject)
      case Vector(_, name) if name.nonEmpty => Right(OwnProject.Named(name))
      case _ => Left(line.wrongCells("project, its name on the wiki or -"))

  /** Whether a `project` line names a wiki too: `project`, wiki, project. */
  private def isOfOther(line: Line): Boolean = line.cells.size > OwnCells

  private def beside(wiki: WikiFile, line: Line): Either[ReadError, ProjectName] =
    line.cells match
      case Vector(_, other, _) if other == wiki.wiki =>
        Left(line.error(s"$other is the wiki of the rulebook: leave it out"))
      case Vector(_, other, name) if name.nonEmpty =>
        if StatementSource.isWiki(other) then Right(ProjectName(other, name))
        else Left(line.error(s"$other is not a wiki's name, such as en.wikipedia; $OwnLine"))
      case _ => Left(line.wrongCells(s"project, another wiki, its project's name there; $OwnLine"))

  private def except(
      wiki: WikiFile,
      line: Line,
      rules: Set[String],
      locks: Set[CategoryName]
  ): Either[ReadError, Except] =
    line.cells match
      case Vector(_, name, why) =>
        val rule = Option.when(rules.contains(name))(Excepted.OfRule(name))
        def lock = wiki.category(name).filter(locks.contains).map(Excepted.OfLock(_))
        for
          what <- rule.orElse(lock).toRight(line.error(s"$name names no rule and no lock"))
          reason <- line.reason(why)
        yield Except(what, reason)
      case _ => Left(line.wrongCells("except, rule or locked category, reason"))

  private def statement(line: Line): Either[ReadError, Statement] =
    def read(property: String, item: String, subclasses: Boolean, why: String) =
      for
        parsed <- line.property(property)
        value <- line.item(item)
        reason <- line.reason(why)
      yield Statement(parsed, value, subclasses, reason)
    line.cells match
      case Vector(_, _, _, Subclasses)                => Left(line.error("no reason"))
      case Vector(_, property, item, why)             => read(property, item, false, why)
      case Vector(_, property, item, Subclasses, why) => read(property, item, true, why)
      case _ => Left(line.wrongCells(s"${line.word}, property, item, [$Subclasses,] reason"))
