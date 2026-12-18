package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.oracle.{Observation, Observed, Reader, Refusal, Shape}

/** One prop value a scanned version lists and 1.43 lacks, as the reporting mode asked it alone
  * ([[Shape.NewerPropValue]]): the code each reader's request was refused with (empty when every
  * reader got an answer) and the key paths ([[ua.org.wikimedia.mediawiki4s.oracle.KeyPath.show]])
  * whose `presentWith` holds it, sorted.
  */
final case class NewerValue(value: String, refused: Map[Reader, String], keys: Vector[String])

/** The newer prop values of a scan, kept out of the ratings: [[split]] gives the observation the
  * verdict is judged on, as it would be without them, and [[write]] records what they brought in
  * `response-oracle/newer-values.json`.
  */
object NewerValues:

  val FileName = "newer-values.json"

  private def isNewer(shape: Shape): Boolean = shape match
    case Shape.NewerPropValue(_) => true
    case _                       => false

  /** The observation without the answers and refusals of the newer values (`rated`), and those
    * refusals (`newerRefusals`).
    */
  def split(observation: Observation): (rated: Observation, newerRefusals: Vector[Refusal]) =
    val (newerRefusals, kept) = observation.refusals.partition(refusal => isNewer(refusal.shape))
    (
      rated = Observation(observation.answers.filterNot(answer => isNewer(answer.shape)), kept),
      newerRefusals = newerRefusals
    )

  /** Each of `newer`, in its order, with its refusal codes by reader and the keys it brought. */
  def of(
      newer: Vector[String],
      newerRefusals: Seq[Refusal],
      observed: Observed
  ): Vector[NewerValue] =
    newer.map { value =>
      NewerValue(
        value,
        newerRefusals
          .filter(_.shape == Shape.NewerPropValue(value))
          .map(refusal => refusal.reader -> refusal.code)
          .toMap,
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
