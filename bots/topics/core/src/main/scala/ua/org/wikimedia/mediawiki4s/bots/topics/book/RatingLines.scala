package ua.org.wikimedia.mediawiki4s.bots.topics.book

import ua.org.wikimedia.mediawiki4s.dumps.categories.RatingNames
import ua.org.wikimedia.mediawiki4s.dumps.categories.RatingNames.{Kind, Level, Weight}
import ua.org.wikimedia.mediawiki4s.record.{Importance, Quality}
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** The lines of `ratings.tsv`: how the wiki names the categories of its rated articles. A grade's
  * rank is the place of its line among those of its kind, `kind` and `level` together.
  */
private[book] object RatingLines:

  private val ProjectWord = "project"
  private val KindWord = "kind"
  private val LevelWord = "level"
  private val ImportanceWord = "importance"
  private val Words = Set(ProjectWord, KindWord, LevelWord, ImportanceWord)

  /** Stands for no word: an unknown grade, or a kind of articles whose level tells it. */
  private val NoWord = "-"

  /** A line of a kind, a level or an importance: its word, and the `part` of a name. */
  private final case class Named(line: Line, grade: Option[String], part: String)

  /** The names that `lines` of the file `path` give, or every mistake in them. */
  def apply(path: String, lines: Vector[Line]): Either[Vector[ReadError], RatingNames] =
    val projects = lines.filter(_.word == ProjectWord)
    val project = projects.headOption.map: line =>
      line.cells match
        case Vector(_, word) if word.nonEmpty => Right(word)
        case _ => Left(line.wrongCells(s"$ProjectWord, the word before a project's name"))
    val read = lines.filter(line => Words(line.word) && line.word != ProjectWord).map(named)
    val entries = read.collect { case Right(entry) => entry }
    val missing = Vector(ProjectWord, KindWord)
      .filterNot(word => lines.exists(_.word == word))
      .map(word => BookFiles.error(path, None, s"no $word line"))
    val unknown =
      lines
        .filterNot(line => Words(line.word))
        .map(line => line.error(s"unknown word ${line.word}"))
    val errors = missing ++ projects.drop(1).map(_.error(s"a second $ProjectWord line")) ++
      unknown ++ project.flatMap(_.left.toOption) ++ read.flatMap(_.left.toOption) ++
      repeated(entries)
    Either.cond(errors.isEmpty, names(project.flatMap(_.toOption).getOrElse(""), entries), errors)

  private def named(line: Line): Either[ReadError, Named] =
    line.cells match
      case Vector(_, word, part) if word.nonEmpty && part.nonEmpty =>
        Right(Named(line, Option.when(word != NoWord)(word), part))
      case _ =>
        val place = if line.word == KindWord then "begins" else "ends"
        Left(line.wrongCells(s"${line.word}, its word or $NoWord, how a name $place"))

  /** Two lines with one part of a name, or with one word for a grade: kept ratings find a grade by
    * its word.
    */
  private def repeated(entries: Vector[Named]): Vector[ReadError] =
    val same = entries.flatMap: entry =>
      val word = entry.line.word
      val scale = if word == ImportanceWord then ImportanceWord else "quality"
      val part = Same(Vector(word, "part", entry.part), s"$word ${entry.part}")
      val grade = entry.grade.map(own => Same(Vector(scale, "word", own), s"$scale $own"))
      (part +: grade.toVector).map(entry.line -> _)
    Repeated(same) { (line, what, first) =>
      line.error(s"a second $what, the first at line ${first.toString}")
    }

  private def names(project: String, entries: Vector[Named]): RatingNames =
    val (importances, qualities) = entries.partition(_.line.word == ImportanceWord)
    val ofQuality = ranked(qualities)(Quality(_, _))
    RatingNames(
      project,
      ofQuality.collect { case (one, grade) if one.line.word == KindWord => Kind(grade, one.part) },
      ofQuality.collect {
        case (one, grade) if one.line.word == LevelWord =>
          Level(grade, one.part)
      },
      ranked(importances)(Importance(_, _)).map((one, grade) => Weight(grade, one.part))
    )

  private def ranked[A](entries: Vector[Named])(
      made: (String, Int) => A
  ): Vector[(Named, Option[A])] =
    val grades = entries.flatMap(_.grade)
    entries.map(entry => entry -> entry.grade.map(word => made(word, grades.indexOf(word))))
