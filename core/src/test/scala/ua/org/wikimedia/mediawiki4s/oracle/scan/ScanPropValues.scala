package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.oracle.OracleModule
import ua.org.wikimedia.mediawiki4s.oracle.OracleModules

/** The prop values a scanned version's `paraminfo` crawl lists beyond the ones 1.43's snapshot has.
  */
object ScanPropValues:

  private val Paraminfo = "paraminfo"
  private val Manifest = "scan.json"
  private val Modules = "modules"
  private val Parameters = "parameters"
  private val Name = "name"
  private val Type = "type"
  private val Internal = "internalvalues"

  /** Whether the crawl's manifest exists in the version's directory. */
  def available(directory: Path): Boolean =
    Files.isRegularFile(directory.resolve(Paraminfo).resolve(Manifest))

  /** The module's prop values in the version's crawl, without its internal ones, that 1.43's lack,
    * in the file's order; empty without a file, a prop parameter or a binding.
    */
  def newer(directory: Path)(module: OracleModule): Vector[String] =
    val known = OracleModules.propValues(module).toSet
    scanned(directory, module.path).filterNot(known.contains)

  private def scanned(directory: Path, path: String): Vector[String] =
    val file = directory.resolve(Paraminfo).resolve(Modules).resolve(s"$path.json")
    if !Files.isRegularFile(file) then Vector.empty
    else
      val json = ujson.read(new String(Files.readAllBytes(file), StandardCharsets.UTF_8))
      json.obj
        .get(Parameters)
        .flatMap(_.arrOpt)
        .flatMap(_.find(_.obj.get(Name).exists(_.strOpt.contains(OracleModules.PropName))))
        .fold(Vector.empty[String])(prop =>
          val internal = strings(prop.obj.get(Internal)).toSet
          strings(prop.obj.get(Type)).filterNot(internal.contains)
        )

  private def strings(value: Option[ujson.Value]): Vector[String] =
    value.flatMap(_.arrOpt).fold(Vector.empty[String])(_.flatMap(_.strOpt).toVector)
