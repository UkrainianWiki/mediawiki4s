package ua.org.wikimedia.mediawiki4s.oracle.scan

import scala.util.Failure
import scala.util.Success
import scala.util.Try

import ua.org.wikimedia.mediawiki4s.api.Pipeline
import ua.org.wikimedia.mediawiki4s.oracle.ClaimUnit
import ua.org.wikimedia.mediawiki4s.oracle.OracleModules
import ua.org.wikimedia.mediawiki4s.oracle.Seeded

/** Writes `target/version-scan/binding-requests.json`: what every typed read binding sends, one
  * request per claim unit of the response oracle's modules over [[Placeholder]], each as the
  * pipeline encodes it (the fixed parameters included), and the typed writes the oracle does not
  * ask. Run with `sbt "core/Test/runMain
  * ua.org.wikimedia.mediawiki4s.oracle.scan.ExportBindingRequests"`; it sends nothing.
  */
object ExportBindingRequests:

  val FileName = "binding-requests.json"

  /** Every module's units over `seeded`, sorted by module, form and label; a module whose units
    * cannot be built fails naming it (the placeholder lacks a target it needs).
    */
  def units(seeded: Seeded): Vector[ClaimUnit] =
    OracleModules.all
      .flatMap { module =>
        Try(module.units(seeded)) match
          case Success(built) => built
          case Failure(cause) =>
            throw IllegalStateException(
              s"the placeholder cannot build the units of ${module.path}: ${cause.getMessage}",
              cause
            )
      }
      .sorted(using RequestProbe.UnitOrder)

  /** One object per unit: its module, label, form and pairs, in the order `Pipeline.encode` gives
    * them, a secret's value redacted.
    */
  def requests(seeded: Seeded): Vector[ujson.Obj] =
    val config = ScanTarget.config(ScanTarget.endpoint(None, Map.empty))
    units(seeded).map { unit =>
      ujson.Obj(
        "module" -> unit.module,
        "label" -> unit.label,
        "form" -> unit.form,
        "pairs" -> ujson.Arr.from(
          Evidence
            .params(Pipeline.encode(unit.request, config))
            .map((name, value) => ujson.Arr(name, value))
        )
      )
    }

  /** The file's content: the requests and the typed writes' paths, sorted. */
  def json(seeded: Seeded): ujson.Obj =
    ujson.Obj(
      "requests" -> ujson.Arr.from(requests(seeded)),
      "writes" -> ujson.Arr.from(OracleModules.Writes.toVector.sorted.map(ujson.Str(_)))
    )

  def main(args: Array[String]): Unit =
    if args.nonEmpty then throw IllegalArgumentException("ExportBindingRequests takes no argument")
    val content = json(Placeholder.seeded(Placeholder.Started))
    ScanJson.write(ScanTarget.root.resolve(FileName), content)
    val modules = content("requests").arr.map(_("module").str).distinct.size
    // The export's one line of output, at the command's edge.
    println( // scalafix:ok DisableSyntax.println
      s"target/version-scan/$FileName: ${content("requests").arr.size} requests of $modules modules"
    )
