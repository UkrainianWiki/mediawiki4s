package ua.org.wikimedia.mediawiki4s.codegen

import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using
import scala.util.control.NonFatal

/** The response shapes of the scanned versions, compared key path by key path: what each version's
  * response oracle wrote under `target/version-scan/{version}/response-oracle/`, beside the prop
  * values the version knows from its `paraminfo/`. Read with ujson only, never with `core`'s types.
  */
object ScanShapes:

  /** The version every other is compared with: the control of the scan. */
  val Reference: String = ScanTiers.Baseline

  /** What a version's oracle saw of one key path.
    *
    * @param types
    *   the JSON types the key held, sorted
    * @param presentWith
    *   the prop values whose answers held the key, sorted; `""` for a module without a prop
    *   parameter
    * @param optional
    *   some state's row lacked the key (a non-empty `absentIn`)
    * @param zeroOrEmpty
    *   the key held 0 or an empty string (`zeroOrEmptySeen`)
    * @param examplesOnly
    *   the key was seen only in MediaWiki's examples (`fromExamplesOnly`)
    */
  final case class Facts(
      types: Vector[String],
      presentWith: Vector[String],
      optional: Boolean,
      zeroOrEmpty: Boolean,
      examplesOnly: Boolean
  )

  /** A key path's state on one version. */
  enum Cell:
    /** The version sent the key. */
    case Present(facts: Facts)

    /** The version did not send the key, and knows none of the prop values that bring it. */
    case UnknownProp

    /** The version did not send the key; `gap` when its seeding had a gap, which can hide keys. */
    case Absent(gap: Boolean)

    /** The module was not observed on the version, or the version's run was blocked. */
    case NotObserved

  /** A prop value newer than the reference's that a version's run asked: the error code per reader
    * that was refused, and the key paths it brought.
    */
  final case class NewerValueIn(value: String, refused: Map[String, String], keys: Vector[String])

  /** What one version's output holds.
    *
    * @param mediawiki
    *   the release the wiki reported, from `response.json`
    * @param blocked
    *   the step at which the run stopped, when it was blocked
    * @param gaps
    *   the seeding's gaps: the entries of `response.json`'s `gaps` and `stateGaps`
    * @param propValues
    *   by module, the values of its `prop` parameter the version knows (internal ones left out),
    *   for the modules whose `paraminfo` file could be read and has a prop parameter with values;
    *   `None` without a `paraminfo` crawl (for the reference, without `snapshots/core/` either)
    * @param modules
    *   by module, the facts of each key path, for the modules observed that have a module file
    * @param newer
    *   by module, the newer prop values asked; empty without `newer-values.json`
    */
  final case class VersionInput(
      version: String,
      mediawiki: Option[String],
      blocked: Option[String],
      gaps: Int,
      propValues: Option[Map[String, Set[String]]],
      modules: Map[String, Map[String, Facts]],
      newer: Map[String, Vector[NewerValueIn]]
  )

  /** One key path of a module, a cell per version in version order. */
  final case class Row(module: String, path: String, cells: Vector[VersionCell])

  final case class VersionCell(version: String, cell: Cell)

  private val PropParameter = "prop"
  private val Modules = "modules"
  private val JsonSuffix = ".json"

  // reading

  /** The versions of `scanRoot` (`target/version-scan/`) with a `response.json`, in version order.
    * `snapshotRoot` (`snapshots/core/`) stands in for the reference's prop values when the
    * reference has no `paraminfo` crawl. A `Left` names the folder when no version has a response
    * output, the reference when it has none, or the file that could not be read.
    */
  def read(scanRoot: Path, snapshotRoot: Path): Either[String, Vector[VersionInput]] =
    val folders = versionFolders(scanRoot)
    if folders.isEmpty then
      Left(
        s"no response output under ${Shown(scanRoot.toString)}: run " +
          "scripts/version-scan.sh response first"
      )
    else if !folders.exists(_.getFileName.toString == Reference) then
      Left(
        s"no response output of $Reference, the reference, under ${Shown(scanRoot.toString)}: " +
          s"run scripts/version-scan.sh response $Reference"
      )
    else traverse(folders)(readVersion(_, snapshotRoot))

  /** The version folders with a `response.json`, sorted by their minor version. */
  private def versionFolders(scanRoot: Path): Vector[Path] =
    val entries =
      if !Files.isDirectory(scanRoot) then Vector.empty
      else Using.resource(Files.list(scanRoot))(_.iterator().asScala.toVector)
    entries
      .filter(p =>
        ScanPaths.Version.matches(p.getFileName.toString) &&
          Files.isRegularFile(p.resolve(ScanPaths.Response))
      )
      .sortBy(p => minor(p.getFileName.toString))

  private def minor(version: String): Int = version match
    case ScanPaths.Version(number) => number.toInt
    case _                         => 0

  /** What `response.json` says of the run. */
  private final case class Summary(
      mediawiki: Option[String],
      blocked: Option[String],
      gaps: Int,
      observed: Vector[String]
  )

  private def readVersion(folder: Path, snapshotRoot: Path): Either[String, VersionInput] =
    val version = folder.getFileName.toString
    val oracle = folder.resolve(ScanPaths.ResponseOracle)
    for
      summary <- parsed(folder.resolve(ScanPaths.Response))(summaryOf)
      modules <- traverse(summary.observed)(moduleFile(oracle, _))
      newer <- newerValues(oracle.resolve(ScanPaths.NewerValues))
      values <- propValues(folder, version, snapshotRoot)
    yield VersionInput(
      version = version,
      mediawiki = summary.mediawiki,
      blocked = summary.blocked,
      gaps = summary.gaps,
      propValues = values,
      modules = modules.flatten.toMap,
      newer = newer
    )

  private def summaryOf(json: ujson.Value): Summary =
    Summary(
      mediawiki = json("mediawiki").strOpt,
      blocked = stepOf(json("blocked")),
      gaps = json("gaps").arr.size + json("stateGaps").arr.size,
      observed = json("modules").arr.toVector.filter(_("observed").bool).map(_("path").str)
    )

  /** The step a blocked run stopped at; `None` for `null`, a run that was not blocked. */
  private def stepOf(blocked: ujson.Value): Option[String] = blocked match
    case ujson.Null => None
    case value      => Some(value("step").str)

  /** The facts of an observed module's file, `None` when the oracle wrote none. */
  private def moduleFile(
      oracle: Path,
      module: String
  ): Either[String, Option[(String, Map[String, Facts])]] =
    val file = oracle.resolve(s"$module$JsonSuffix")
    if file.normalize.getParent != oracle.normalize then
      Left(s"not a module of the response oracle: ${Shown(module)}")
    else if !Files.isRegularFile(file) then Right(None)
    else parsed(file)(json => Some(module -> keysOf(json)))

  private def keysOf(json: ujson.Value): Map[String, Facts] =
    json("keys").arr.toVector.map { key =>
      key("path").str -> Facts(
        types = strings(key("types")).sorted,
        presentWith = strings(key("presentWith")).sorted,
        optional = key("absentIn").arr.nonEmpty,
        zeroOrEmpty = key("zeroOrEmptySeen").bool,
        examplesOnly = key("fromExamplesOnly").bool
      )
    }.toMap

  /** `newer-values.json` by module; empty when the run wrote none. */
  private def newerValues(file: Path): Either[String, Map[String, Vector[NewerValueIn]]] =
    if !Files.isRegularFile(file) then Right(Map.empty)
    else
      parsed(file) { json =>
        json(Modules).obj.toMap.map { (module, values) =>
          module -> values.arr.toVector.map { value =>
            NewerValueIn(
              value = value("value").str,
              refused = value("refused").obj.toMap.map((reader, code) => reader -> code.str),
              keys = strings(value("keys"))
            )
          }
        }
      }

  /** The prop values the version knows: from its `paraminfo/` crawl, read as the request layer
    * reads it, or for the reference without one from `snapshots/core/`, which is the reference.
    */
  private def propValues(
      folder: Path,
      version: String,
      snapshotRoot: Path
  ): Either[String, Option[Map[String, Set[String]]]] =
    val paraminfo = folder.resolve(ScanPaths.ParamInfo)
    val standIn = snapshotRoot.resolve(Modules)
    if Files.isRegularFile(paraminfo.resolve(ScanPaths.Manifest)) then
      attempt(paraminfo)(ScanSnapshot.read(paraminfo).modules).map(m => Some(valuesOf(m)))
    else if version == Reference && Files.isDirectory(standIn) then
      for
        files <- attempt(standIn)(
          Using
            .resource(Files.list(standIn))(_.iterator().asScala.toVector)
            .filter(_.getFileName.toString.endsWith(JsonSuffix))
        )
        modules <- traverse(files)(file => attempt(file)(Snapshot.readModuleFile(file)))
      yield Some(valuesOf(modules))
    else Right(None)

  private def valuesOf(modules: Vector[SnapshotModule]): Map[String, Set[String]] =
    modules.flatMap { module =>
      module.parameters
        .find(p => p.name == PropParameter && p.values.nonEmpty)
        .map(p => module.path -> (p.values.toSet -- p.internalValues))
    }.toMap

  private def strings(value: ujson.Value): Vector[String] = value.arr.toVector.map(_.str)

  /** A file's JSON read by `read`; any failure is a `Left` naming the file. */
  private def parsed[A](file: Path)(read: ujson.Value => A): Either[String, A] =
    attempt(file)(read(ujson.read(Files.readString(file, StandardCharsets.UTF_8))))

  private def attempt[A](file: Path)(body: => A): Either[String, A] =
    try Right(body)
    catch
      case e: IOException =>
        Left(s"${Shown(file.toString)}: cannot be read (${e.getClass.getSimpleName})")
      case NonFatal(e) =>
        Left(
          s"${Shown(file.toString)}: ${Shown(Option(e.getMessage).getOrElse(e.getClass.getSimpleName))}"
        )

  private def traverse[A, B](
      values: Vector[A]
  )(f: A => Either[String, B]): Either[String, Vector[B]] =
    values.foldLeft[Either[String, Vector[B]]](Right(Vector.empty)) { (done, value) =>
      for
        before <- done
        next <- f(value)
      yield before :+ next
    }

  // comparing

  /** Every key path of every module, sorted by module then path, with a cell per version. A blocked
    * version, or one without the module's file, gives `NotObserved`. A key the version did not send
    * is `UnknownProp` when its bringing props are all real values of the module's prop parameter
    * and the version's own values hold none of them; else `Absent`, marked when the version's
    * seeding had a gap.
    */
  def rows(inputs: Vector[VersionInput]): Vector[Row] =
    val reference = inputs.find(_.version == Reference)
    val moduleNames = inputs.flatMap(observed(_).keys).distinct.sorted
    moduleNames.flatMap { module =>
      def factsOf(input: VersionInput, path: String): Option[Facts] =
        observed(input).get(module).flatMap(_.get(path))
      val paths = inputs.flatMap(observed(_).get(module).toVector.flatMap(_.keys)).distinct.sorted
      val real = inputs.flatMap(_.propValues.flatMap(_.get(module)).toVector.flatten).toSet
      paths.map { path =>
        val bringing = reference.flatMap(factsOf(_, path)) match
          case Some(facts) => facts.presentWith.toSet
          case None        => inputs.flatMap(factsOf(_, path).toVector.flatMap(_.presentWith)).toSet
        val byProp = bringing.nonEmpty && bringing.subsetOf(real)
        val cells = inputs.map { input =>
          val cell = observed(input).get(module) match
            case None       => Cell.NotObserved
            case Some(keys) =>
              keys.get(path) match
                case Some(facts) => Cell.Present(facts)
                case None        =>
                  val known = input.propValues.flatMap(_.get(module))
                  if byProp && known.exists(values => !bringing.exists(values)) then
                    Cell.UnknownProp
                  else Cell.Absent(input.gaps > 0)
          VersionCell(input.version, cell)
        }
        Row(module, path, cells)
      }
    }

  /** The modules a version observed: none when its run was blocked. */
  private def observed(input: VersionInput): Map[String, Map[String, Facts]] =
    if input.blocked.isDefined then Map.empty else input.modules

  /** Whether the row's cells differ, `NotObserved` ones left out: `Present` cells by their facts,
    * `Absent` ones whatever their gap.
    */
  def shown(row: Row): Boolean =
    row.cells.flatMap(c => compared(c.cell)).distinct.sizeIs > 1

  private def compared(cell: Cell): Option[Cell] = cell match
    case Cell.NotObserved => None
    case Cell.Absent(_)   => Some(Cell.Absent(false))
    case other            => Some(other)
