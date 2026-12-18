package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.oracle.OracleModule
import ua.org.wikimedia.mediawiki4s.oracle.OracleModules

/** The prop values a scanned version's `paraminfo` crawl lists beyond the ones 1.47's snapshot has.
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

  /** The module's prop values in the version's crawl, without its internal ones, that 1.47's lack,
    * in the file's order. 1.47's are, for a module of a selection, those the oracle asks
    * ([[OracleModules.propValues]]); for a fixed row, its 1.47 snapshot's
    * ([[OracleModules.snapshotPropValues]]). Empty without a file, and for a module whose 1.47
    * snapshot has no prop parameter.
    */
  def newer(directory: Path)(module: OracleModule): Vector[String] =
    val known =
      if module.propParameter.isDefined then Some(OracleModules.propValues(module))
      else OracleModules.snapshotPropValues(module.path)
    known.fold(Vector.empty[String])(values =>
      scanned(directory, module.path).filterNot(values.toSet.contains)
    )

  /** Every module's newer values ([[newer]]) by path, read once before the modules are observed;
    * None when the crawl's manifest is missing or a file cannot be read (a malformed file), so the
    * run asks no newer value and its `newer-values.json` says `paraminfo: false`.
    */
  def read(
      directory: Path,
      modules: Vector[OracleModule]
  ): Option[Map[String, Vector[String]]] =
    if !available(directory) then None
    else Try(modules.map(module => module.path -> newer(directory)(module)).toMap).toOption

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
