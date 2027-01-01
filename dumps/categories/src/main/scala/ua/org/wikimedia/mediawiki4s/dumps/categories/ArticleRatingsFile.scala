package ua.org.wikimedia.mediawiki4s.dumps.categories

import java.io.{BufferedReader, BufferedWriter, IOException, InputStreamReader, OutputStreamWriter}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.categories.RatingNames.{Kind, Level, Weight}
import ua.org.wikimedia.mediawiki4s.record.{Importance, Quality, Rating}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** The file that [[ArticleRatings]] are kept in, gzip TSV:
  *
  * {{{
  * mediawiki4s-ratings	1	{wiki}	{date}
  * project	{word}
  * kind	{start}	{quality}	{rank}
  * level	{ending}	{quality}	{rank}
  * importance	{ending}	{importance}	{rank}
  * almost	{category}
  * ratings	{count of the lines after this one}
  * {page id}	{project}	{quality}	{importance}
  * }}}
  *
  * with as many lines of `kind`, `level`, `importance` and `almost` as there are, and an empty cell
  * for what is unknown. A line for each rating follows, by the page's id and the project's name.
  */
private[categories] object ArticleRatingsFile:

  private val Magic = "mediawiki4s-ratings"

  /** Raised when the layout changes, or what the ratings hold. */
  private val Version = "1"

  private val Project = "project"
  private val OfKind = "kind"
  private val OfLevel = "level"
  private val OfImportance = "importance"
  private val Almost = "almost"
  private val Ratings = "ratings"
  private val Tab = "\t"

  private val PartialPrefix = ".mediawiki4s-"
  private val PartialSuffix = ".part"

  def save(ratings: ArticleRatings, file: Path): Unit =
    val folder = file.toAbsolutePath.getParent
    Files.createDirectories(folder): Unit
    val partial = Files.createTempFile(folder, PartialPrefix, PartialSuffix)
    try
      val stream = Files.newOutputStream(partial)
      Using.resource(BufferedWriter(OutputStreamWriter(GZIPOutputStream(stream), UTF_8))): out =>
        lines(ratings).foreach: cells =>
          out.write(cells.mkString(Tab))
          out.write('\n')
      Files.move(partial, file, ATOMIC_MOVE, REPLACE_EXISTING): Unit
    finally Files.deleteIfExists(partial): Unit

  private def lines(ratings: ArticleRatings): Iterator[Vector[String]] =
    val names = ratings.names
    def quality(one: Option[Quality]) = grade(one.map(_.word), one.map(_.rank))
    def importance(one: Option[Importance]) = grade(one.map(_.word), one.map(_.rank))
    val kinds = names.kinds.map(one => Vector(OfKind, one.start) ++ quality(one.quality))
    val levels = names.levels.map(one => Vector(OfLevel, one.ending) ++ quality(one.quality))
    val weights = names.importances.map: one =>
      Vector(OfImportance, one.ending) ++ importance(one.importance)
    val almost = ratings.almost.map(one => Vector(Almost, one.value))
    val head = Vector(
      Vector(Magic, Version, ratings.wiki, ratings.date.toString),
      Vector(Project, names.project)
    ) ++ kinds ++ levels ++ weights ++ almost
    val rows =
      for
        id <- ratings.byArticle.keysIterator.toVector.sorted.iterator
        one <- ratings.byArticle(id)
      yield Vector(
        id.toString,
        one.project,
        one.quality.fold("")(_.word),
        one.importance.fold("")(_.word)
      )
    val count = ratings.byArticle.valuesIterator.map(_.size).sum
    head.iterator ++ Iterator(Vector(Ratings, count.toString)) ++ rows

  private def grade(word: Option[String], rank: Option[Int]): Vector[String] =
    Vector(word.getOrElse(""), rank.fold("")(_.toString))

  def load(file: Path): Option[ArticleRatings] =
    Using.resource(Files.newInputStream(file)): stored =>
      // The gzip stream reads its header when it is made, so a file that is no gzip fails here.
      try
        Using.resource(BufferedReader(InputStreamReader(GZIPInputStream(stored), UTF_8))): in =>
          val all = Iterator.continually(Option(in.readLine())).takeWhile(_.isDefined).flatten
          Some(Reading(all.map(_.split(Tab, -1).toVector)).ratings())
      catch case _: (IOException | Damaged | DateTimeParseException) => None

  private final class Damaged extends RuntimeException("not kept ratings")

  /** One reading of the `lines` of a file. */
  private final class Reading(lines: Iterator[Vector[String]]):

    private val kinds = Vector.newBuilder[Kind]
    private val levels = Vector.newBuilder[Level]
    private val weights = Vector.newBuilder[Weight]
    private val almost = Vector.newBuilder[CategoryName]

    def ratings(): ArticleRatings =
      val (wiki, date) = next() match
        case Vector(Magic, Version, wiki, date) => (wiki, LocalDate.parse(date))
        case _                                  => throw Damaged()
      val project = next() match
        case Vector(Project, word) => word
        case _                     => throw Damaged()
      val count = head()
      val names = RatingNames(project, kinds.result(), levels.result(), weights.result())
      ArticleRatings(wiki, date, names, almost.result(), rows(names, count))

    private def next(): Vector[String] = lines.nextOption().getOrElse(throw Damaged())

    /** Reads the lines before the ratings, whose count it gives. */
    @tailrec
    private def head(): Int =
      next() match
        case Vector(Ratings, count) => number(count)
        case line                   =>
          line match
            case Vector(OfKind, start, word, rank)   => kinds += Kind(quality(word, rank), start)
            case Vector(OfLevel, ending, word, rank) =>
              levels += Level(quality(word, rank), ending)
            case Vector(OfImportance, ending, word, rank) =>
              weights += Weight(grade(word, rank)(Importance(_, _)), ending)
            case Vector(Almost, name) => almost += CategoryName(name)
            case _                    => throw Damaged()
          head()

    private def quality(word: String, rank: String): Option[Quality] =
      grade(word, rank)(Quality(_, _))

    private def grade[A](word: String, rank: String)(made: (String, Int) => A): Option[A] =
      Option.when(word.nonEmpty)(made(word, number(rank)))

    private def number(text: String): Int = text.toIntOption.getOrElse(throw Damaged())

    private def rows(names: RatingNames, count: Int): collection.Map[Long, Vector[Rating]] =
      val qualities =
        (names.kinds.flatMap(_.quality) ++ names.levels.flatMap(_.quality))
          .map(one => one.word -> one)
          .toMap
      val importances = names.importances.flatMap(_.importance).map(one => one.word -> one).toMap
      // A million lines hold a few thousand ratings.
      val held = mutable.HashMap.empty[Rating, Rating]
      val found = mutable.LongMap.empty[Vector[Rating]]
      def known[A](word: String, all: Map[String, A]): Option[A] =
        Option.when(word.nonEmpty)(all.getOrElse(word, throw Damaged()))
      for _ <- 0 until count do
        next() match
          case Vector(page, project, quality, importance) =>
            val id = page.toLongOption.getOrElse(throw Damaged())
            val one = Rating(project, known(quality, qualities), known(importance, importances))
            val rating = held.getOrElseUpdate(one, one)
            found.update(id, found.getOrElse(id, Vector.empty) :+ rating)
          case _ => throw Damaged()
      // Reading on also has the gzip stream check the file's checksum.
      if lines.hasNext then throw Damaged()
      found
