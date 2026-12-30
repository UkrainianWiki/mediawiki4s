package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.nio.file.Path

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.api.Pipeline
import ua.org.wikimedia.mediawiki4s.oracle.{
  Accepted,
  Answer,
  ClaimUnit,
  ExpectedRefusal,
  ModuleRun,
  Observation,
  Observed,
  OracleModule,
  OracleRun,
  Reader,
  Refusal,
  Seeded,
  Shape
}

/** One prop value a scanned version lists and 1.47 lacks, as the reporting mode asked it alone
  * ([[Shape.NewerPropValue]]): by reader, the code its request was refused with, or
  * [[NewerValues.Unrecognized]] when its answer carried that warning (empty when every reader got
  * an answer without it), and the key paths ([[ua.org.wikimedia.mediawiki4s.oracle.KeyPath.show]])
  * whose `presentWith` holds it, sorted. "Newer" is any value the version lists that the 1.47
  * snapshot lacks, whether newer than 1.47 or removed since.
  */
final case class NewerValue(value: String, refused: Map[Reader, String], keys: Vector[String])

/** The newer prop values of a scan, kept out of the ratings: [[split]] gives the observation the
  * verdict is judged on, as it would be without them, and [[write]] records what they brought in
  * `response-oracle/newer-values.json`.
  */
object NewerValues:

  val FileName = "newer-values.json"

  /** The code of the warning a server answers a prop value it does not know with. */
  val Unrecognized = "unrecognizedvalues"

  private def isNewer(shape: Shape): Boolean = shape match
    case Shape.NewerPropValue(_) => true
    case _                       => false

  /** The observation without the answers and refusals of the newer values (`rated`), and those
    * answers (`newerAnswers`) and refusals (`newerRefusals`).
    */
  def split(
      observation: Observation
  ): (rated: Observation, newerAnswers: Vector[Answer], newerRefusals: Vector[Refusal]) =
    val (newerAnswers, keptAnswers) = observation.answers.partition(answer => isNewer(answer.shape))
    val (newerRefusals, kept) = observation.refusals.partition(refusal => isNewer(refusal.shape))
    (
      rated = Observation(keptAnswers, kept),
      newerAnswers = newerAnswers.toVector,
      newerRefusals = newerRefusals.toVector
    )

  /** The module judged as in the strict run ([[OracleRun.judge]]) on the observation without the
    * newer values ([[split]]), so its verdict, its refusals and its `observation` are what they
    * would be without them; its `observed` is then taken from every answer, so the module files and
    * schemas carry the keys the newer values brought. Beside it, each of `newer` ([[of]]). Building
    * these two is [[reported]]: should it throw, the module keeps its rated run and records no
    * newer value.
    */
  def rate(
      module: OracleModule,
      units: Vector[ClaimUnit],
      observation: Observation,
      newer: Vector[String],
      seeded: Seeded,
      table: Seq[Accepted],
      expected: Seq[ExpectedRefusal]
  ): (run: ModuleRun, newer: Vector[NewerValue]) =
    val parts = split(observation)
    val judged = OracleRun.judge(module, units, parts.rated, seeded, table, expected)
    reported(judged) {
      val observed = Observed(module.path, module.rows, observation.answers, seeded, module.maps)
      (
        run = judged.copy(observed = observed),
        newer = of(newer, parts.newerAnswers, parts.newerRefusals, observed)
      )
    }

  /** `build`, the run with every answer's keys and the newer values; the rated `judged` with no
    * newer value when building them throws, so that they never change a module's outcome.
    */
  def reported(judged: ModuleRun)(
      build: => (run: ModuleRun, newer: Vector[NewerValue])
  ): (run: ModuleRun, newer: Vector[NewerValue]) =
    try build
    catch case NonFatal(_) => (run = judged, newer = Vector.empty)

  /** Whether the answer carries an [[Unrecognized]] warning, read by its code alone, as
    * [[ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable]] reads it; never its text.
    */
  private def unrecognized(answer: Answer): Boolean =
    Pipeline
      .messages(answer.serverBody.objOpt.flatMap(_.get("warnings")))
      .exists(_.code == Unrecognized)

  /** Each of `newer` that was asked (it has an answer or a refusal; a value never sent is left out,
    * never read as answered by every reader), in its order, with its codes by reader (a refusal's,
    * or [[Unrecognized]] for an answer that carried that warning) and the keys it brought.
    */
  def of(
      newer: Vector[String],
      newerAnswers: Seq[Answer],
      newerRefusals: Seq[Refusal],
      observed: Observed
  ): Vector[NewerValue] =
    val asked = (newerAnswers.map(_.shape) ++ newerRefusals.map(_.shape)).toSet
    newer.filter(value => asked(Shape.NewerPropValue(value))).map { value =>
      val shape = Shape.NewerPropValue(value)
      val warned = newerAnswers
        .filter(answer => answer.shape == shape && unrecognized(answer))
        .map(answer => answer.reader -> Unrecognized)
      val refused = newerRefusals
        .filter(_.shape == shape)
        .map(refusal => refusal.reader -> refusal.code)
      NewerValue(
        value,
        (warned ++ refused).toMap,
        observed.keys.values
          .filter(_.presentWith.contains(value))
          .map(_.path.show)
          .toVector
          .sorted
      )
    }

  /** Writes the modules' newer values (`{"paraminfo": …, "modules": {path: [{"value", "refused":
    * {reader: code}, "keys"}]}}`), the values of each module sorted, through [[ScanJson.write]];
    * `paraminfo` says whether the version's crawl was there to list them.
    */
  def write(file: Path, paraminfo: Boolean, modules: Map[String, Vector[NewerValue]]): Unit =
    ScanJson.write(
      file,
      ujson.Obj(
        "paraminfo" -> ujson.Bool(paraminfo),
        "modules" -> ujson.Obj.from(modules.toVector.map { (path, values) =>
          path -> ujson.Arr.from(values.sortBy(_.value).map(json))
        })
      )
    )

  private def json(value: NewerValue): ujson.Value =
    ujson.Obj(
      "value" -> value.value,
      "refused" -> ujson.Obj.from(value.refused.toVector.map { (reader, code) =>
        reader.toString -> ujson.Str(code)
      }),
      "keys" -> ujson.Arr.from(value.keys.map(ujson.Str(_)))
    )
