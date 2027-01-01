package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.ReadSource
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.Options
import ua.org.wikimedia.mediawiki4s.cache.KeptFile
import ua.org.wikimedia.mediawiki4s.dumps.Http
import upickle.default.{ReadWriter, read as parse, write}

/** How many seconds a pass over the edit history files took that has so many `bytes` to read. */
final case class PassTime(seconds: Double, bytes: Long) derives ReadWriter

/** How many seconds each stage of a count took, by its id; in the counting each activity, by the id
  * of the [[Phase]] and its own; and each pass over the edit history files, by its wikis
  * ([[RunTimes.keyOf]]). `sizes` tells how much the lists of each activity had, where that was
  * known.
  */
final case class RunTimes(
    stages: Map[String, Double],
    activities: Map[String, Map[String, Double]],
    passes: Map[String, PassTime],
    sizes: Map[String, Int]
) derives ReadWriter:

  private def areWhole: Boolean =
    (stages.values ++ activities.values.flatMap(_.values)).forall(_ >= 0) &&
      passes.values.forall(pass => pass.seconds >= 0 && pass.bytes >= 0) &&
      sizes.values.forall(_ >= 0)

/** The times of the last whole count of a project's year ([[RunProgress.timesToKeep]] has the rule:
  * nothing failed, and at least half of it was asked of the wikis), kept in the cache folder under
  * a name that shows nothing of the project. They only help to tell how long a count will take:
  * none of a report comes from them, and nothing fails without them. Those of counts that read the
  * wikis' replicas are kept apart from the others', since the wikis' API takes much longer for the
  * same work.
  */
object RunTimes:

  /** Changes with the form of the file, and with the rule for which times are kept. */
  private val Format = 5

  private val OfReplicas = "replicas"

  /** By what the time of the pass over the files of `wikis` is kept. */
  private[ui] def keyOf(wikis: Vector[String]): String = wikis.sorted.mkString(" ")

  /** The times for the project and the year of `options`, of the counts that read `source`; `None`
    * when there are none, or the file does not read.
    */
  def read(options: Options, source: ReadSource): Option[RunTimes] =
    KeptFile
      .read(fileOf(options, source))(file => parse[RunTimes](file.readAllBytes()))
      .filter(_.areWhole)

  /** Keeps `times` for the next count that reads `source`, where the folder lets it. */
  def keep(options: Options, source: ReadSource, times: RunTimes): Unit =
    try KeptFile.write(fileOf(options, source))(_.write(write(times).getBytes(UTF_8)))
    catch case NonFatal(error) if !Http.interrupted(error) => ()

  private[ui] def fileOf(options: Options, source: ReadSource): Path =
    val register = options.register.toAbsolutePath.toString
    val key = source match
      case ReadSource.Api      => write((Format, register, options.year))
      case ReadSource.Replicas => write((Format, OfReplicas, register, options.year))
    options.cache.resolve(s"run-times-${KeptFile.digest(key)}.json.gz")
