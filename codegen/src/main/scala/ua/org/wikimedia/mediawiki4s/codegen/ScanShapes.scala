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
    * that was refused, and the key paths it brought. "Newer" is any value the version lists that
    * the 1.47 snapshot lacks, whether newer than 1.47 or removed since.
    */
  final case class NewerValueIn(value: String, refused: Map[String, String], keys: Vector[String])

  /** What one version's output holds.
    *
    * @param mediawiki
    *   the release the wiki reported, from `response.json`
    * @param blocked
    *   the step at which the run stopped, when it was blocked
    * @param gaps
    *   the seeding's gaps, sorted: the `step` of each entry of `response.json`'s `gaps` (never its
    *   `detail`, which can hold page titles and exchanges) and each string of its `stateGaps`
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
      gaps: Vector[String],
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
    * output, the reference when it has none or its run was blocked, or the file that could not be
    * read.
    */
  def read(scanRoot: Path, snapshotRoot: Path): Either[String, Vector[VersionInput]] =
    attempt(scanRoot)(versionFolders(scanRoot)).flatMap(readFolders(_, scanRoot, snapshotRoot))

  private def readFolders(
      folders: Vector[Path],
      scanRoot: Path,
      snapshotRoot: Path
  ): Either[String, Vector[VersionInput]] =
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
    else
      traverse(folders)(readVersion(_, snapshotRoot)).flatMap { inputs =>
        inputs.find(_.version == Reference).flatMap(_.blocked) match
          case Some(step) =>
            Left(
              s"the run of $Reference, the reference, was blocked at ${Shown(step)}: run " +
                s"scripts/version-scan.sh response $Reference again"
            )
          case None => Right(inputs)
      }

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
  private final case class RunSummary(
      mediawiki: Option[String],
      blocked: Option[String],
      gaps: Vector[String],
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

  private def summaryOf(json: ujson.Value): RunSummary =
    RunSummary(
      mediawiki = json("mediawiki").strOpt,
      blocked = stepOf(json("blocked")),
      gaps = (json("gaps").arr.toVector.map(_("step").str) ++ strings(json("stateGaps"))).sorted,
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
      attempt(standIn)(Snapshot.readModules(snapshotRoot)).map(m => Some(valuesOf(m)))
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
                  else Cell.Absent(input.gaps.nonEmpty)
          VersionCell(input.version, cell)
        }
        Row(module, path, cells)
      }
    }

  /** The modules a version observed: none when its run was blocked. */
  private def observed(input: VersionInput): Map[String, Map[String, Facts]] =
    if input.blocked.isDefined then Map.empty else input.modules

  /** Whether the row's cells differ, `NotObserved` ones left out: two `Present` cells by their
    * facts but `presentWith`, and by their `presentWith` over the prop values both versions know
    * ([[gateDiffers]]); `Absent` ones whatever their gap.
    */
  def shown(inputs: Vector[VersionInput], row: Row): Boolean =
    val cells = row.cells.filter(_.cell != Cell.NotObserved)
    cells.tails.exists {
      case first +: rest => rest.exists(other => differ(inputs, row.module, first, other))
      case _             => false
    }

  private def differ(
      inputs: Vector[VersionInput],
      module: String,
      first: VersionCell,
      second: VersionCell
  ): Boolean =
    (first.cell, second.cell) match
      case (Cell.Present(a), Cell.Present(b)) =>
        withoutGate(a) != withoutGate(b) ||
        gateDiffers(
          a,
          knownBy(inputs, first.version, module),
          b,
          knownBy(inputs, second.version, module)
        )
      case (Cell.Absent(_), Cell.Absent(_)) => false
      case (a, b)                           => a != b

  private def withoutGate(facts: Facts): Facts = facts.copy(presentWith = Vector.empty)

  /** The values of the module's prop parameter that `version` knows; `None` without them. */
  private def knownBy(
      inputs: Vector[VersionInput],
      version: String,
      module: String
  ): Option[Set[String]] =
    inputs.find(_.version == version).flatMap(_.propValues).flatMap(_.get(module))

  /** Whether two versions' bringing props of a key differ over `K`, the prop values both versions
    * know; over the whole sets when either version's values are unknown. A value one version lacks
    * (a newer one, or an older one dropped) is no change of the gate.
    */
  private def gateDiffers(
      a: Facts,
      aKnown: Option[Set[String]],
      b: Facts,
      bKnown: Option[Set[String]]
  ): Boolean =
    val common =
      for
        x <- aKnown
        y <- bKnown
      yield x.intersect(y)
    common match
      case Some(k) => a.presentWith.toSet.intersect(k) != b.presentWith.toSet.intersect(k)
      case None    => a.presentWith.toSet != b.presentWith.toSet

  // counting

  /** One version's changes against the reference, counted over every row, shown or not.
    *
    * @param added
    *   keys the version sent and the reference did not
    * @param dropped
    *   keys the reference sent and the version did not, its cell `Absent` (never `UnknownProp`)
    * @param becameOptional
    *   keys some state's row lacked on the version and none on the reference
    * @param noLongerOptional
    *   keys some state's row lacked on the reference and none on the version
    * @param typeChanged
    *   keys of other JSON types
    * @param gateChanged
    *   keys whose bringing props differ over the prop values both versions know
    * @param newerAsked
    *   the newer prop values the version's run asked
    * @param newerRefused
    *   those of them at least one reader was refused
    */
  final case class Summary(
      version: String,
      added: Int,
      dropped: Int,
      becameOptional: Int,
      noLongerOptional: Int,
      typeChanged: Int,
      gateChanged: Int,
      newerAsked: Int,
      newerRefused: Int
  )

  /** A row's cell on a version beside the reference's, both observed. */
  private final case class Compared(module: String, reference: Cell, cell: Cell)

  /** One summary per version but the reference, in version order. A module that the version or the
    * reference did not observe counts nothing; a blocked version counts nothing at all.
    */
  def summaries(inputs: Vector[VersionInput], rows: Vector[Row]): Vector[Summary] =
    inputs.filter(_.version != Reference).map { input =>
      val compared =
        for
          row <- rows
          reference <- cellOf(row, Reference).toVector
          cell <- cellOf(row, input.version).toVector
          if reference != Cell.NotObserved && cell != Cell.NotObserved
        yield Compared(row.module, reference, cell)
      def both(test: (Facts, Facts) => Boolean): Int =
        compared.count {
          case Compared(_, Cell.Present(r), Cell.Present(v)) => test(r, v)
          case _                                             => false
        }
      val gates = compared.count {
        case Compared(module, Cell.Present(r), Cell.Present(v)) =>
          gateDiffers(
            v,
            knownBy(inputs, input.version, module),
            r,
            knownBy(inputs, Reference, module)
          )
        case _ => false
      }
      val newer = if input.blocked.isDefined then Vector.empty else input.newer.values.flatten
      Summary(
        version = input.version,
        added = compared.count(c => present(c.cell) && !present(c.reference)),
        dropped = compared.count {
          case Compared(_, Cell.Present(_), Cell.Absent(_)) => true
          case _                                            => false
        },
        becameOptional = both((r, v) => !r.optional && v.optional),
        noLongerOptional = both((r, v) => r.optional && !v.optional),
        typeChanged = both((r, v) => r.types != v.types),
        gateChanged = gates,
        newerAsked = newer.size,
        newerRefused = newer.count(_.refused.nonEmpty)
      )
    }

  private def cellOf(row: Row, version: String): Option[Cell] =
    row.cells.find(_.version == version).map(_.cell)

  private def present(cell: Cell): Boolean = cell match
    case Cell.Present(_) => true
    case _               => false

  // rendering

  private val Check = "✓"
  private val NotApplicable = "n/a"
  private val Dash = "—"
  private val GapDash = "—*"
  private val Unknown = "?"
  private val NoProps = "none"

  /** `shapes.md`: the header, the counts against the reference, the newer prop values, the
    * differing rows by module and the legend. Deterministic: no time, date or run id.
    */
  def markdown(inputs: Vector[VersionInput], rows: Vector[Row]): String =
    val lines =
      header(inputs) ++ against(inputs, summaries(inputs, rows)) ++ newerSection(inputs) ++
        byModule(inputs, rows) ++ legend
    lines.mkString("", "\n", "\n")

  private def header(inputs: Vector[VersionInput]): Vector[String] =
    Vector(
      "# Response shapes of the scanned versions",
      "",
      "Generated whole by `scripts/version-scan.sh shapes` (`sbt \"codegen/run scan-shapes\"`) " +
        "from `target/version-scan/`: the keys each version's response oracle saw " +
        "(`response-oracle/`), beside the prop values the version knows (`paraminfo/`). " +
        s"The reference is $Reference: every count and mark is against it. `${ScanPaths.ShapesJson}` " +
        "beside this file keeps every key path, shown here or not, with each version's facts.",
      "",
      "Versions compared:",
      ""
    ) ++ inputs.map(versionLine) ++ Vector("")

  private def versionLine(input: VersionInput): String =
    val gapNote = Option.when(input.gaps.nonEmpty) {
      val count =
        if input.gaps.sizeIs == 1 then "1 seeding gap" else s"${input.gaps.size} seeding gaps"
      s"$count (${input.gaps.map(ScanReport.cell).mkString("; ")}), so its absent cells read `—*`"
    }
    val notes = Vector(
      Option.when(input.version == Reference)("the reference"),
      input.blocked.map(step => s"blocked at ${ScanReport.code(step)}, so every cell reads `?`"),
      Option.when(input.propValues.isEmpty)("without `paraminfo`, so no cell reads `n/a`"),
      gapNote
    ).flatten
    val mediawiki = s"${input.version} (MediaWiki ${input.mediawiki.getOrElse("unknown")})"
    if notes.isEmpty then s"- $mediawiki" else s"- $mediawiki, ${notes.mkString("; ")}"

  private def against(inputs: Vector[VersionInput], counts: Vector[Summary]): Vector[String] =
    val blocked = inputs.filter(_.blocked.isDefined).map(_.version).toSet
    val intro = Vector(
      s"## Against $Reference",
      "",
      "Counted over every key path, shown below or not, of the modules both the version and " +
        s"$Reference observed. Dropped counts `—` and `—*` cells, never `n/a`; the gate is " +
        "compared over the prop values both versions know. Newer values are the version's prop " +
        s"values beyond $Reference's that its run asked; refused, those at least one reader was " +
        "refused.",
      ""
    )
    if counts.isEmpty then intro ++ Vector(s"No version but $Reference.", "")
    else
      intro ++ ScanReport.table(
        Vector(
          "Version",
          "Added",
          "Dropped",
          "Became optional",
          "No longer optional",
          "Type changed",
          "Gate changed",
          "Newer asked",
          "Newer refused"
        ),
        counts.map(s => countRow(blocked(s.version), s))
      ) ++ Vector("")

  /** A version's counts; a blocked version's read `?`, since it counted nothing. */
  private def countRow(blocked: Boolean, s: Summary): Vector[String] =
    val counts = Vector(
      s.added,
      s.dropped,
      s.becameOptional,
      s.noLongerOptional,
      s.typeChanged,
      s.gateChanged,
      s.newerAsked,
      s.newerRefused
    )
    s.version +: counts.map(n => if blocked then Unknown else n.toString)

  /** A newer prop value of one version, with the key paths it brought that the reference lacks. */
  private final case class Newer(module: String, version: String, value: NewerValueIn)

  private def newerValues(inputs: Vector[VersionInput]): Vector[Newer] =
    val listed =
      for
        input <- inputs
        if input.blocked.isEmpty
        (module, values) <- input.newer.toVector
        value <- values
      yield Newer(module, input.version, value)
    // inputs are in version order, and the sort is stable
    listed.sortBy(n => (n.module, n.value.value))

  private def newerSection(inputs: Vector[VersionInput]): Vector[String] =
    val reference = inputs.find(_.version == Reference).map(observed).getOrElse(Map.empty)
    val intro = Vector(
      "## Newer prop values",
      "",
      s"Each prop value a version knows beyond $Reference's, asked by every reader of its run: " +
        "the code of each reader refused, and the key paths it brought that " +
        s"$Reference's keys of the module lack (`${ScanPaths.ShapesJson}` has every path it " +
        "brought).",
      ""
    )
    val newer = newerValues(inputs)
    if newer.isEmpty then intro ++ Vector("No version asked a newer prop value.", "")
    else
      intro ++ ScanReport.table(
        Vector("Module", "Value", "Version", "Refused", "New keys"),
        newer.map { n =>
          val known = reference.getOrElse(n.module, Map.empty)
          val refused = n.value.refused.toVector.sorted
            .map((reader, code) => s"$reader: ${ScanReport.code(code)}")
          val keys = n.value.keys.filterNot(known.contains).map(ScanReport.code)
          Vector(
            ScanReport.code(n.module),
            ScanReport.code(n.value.value),
            n.version,
            if refused.isEmpty then Dash else refused.mkString(", "),
            if keys.isEmpty then Dash else keys.mkString(", ")
          )
        }
      ) ++ Vector("")

  private def byModule(inputs: Vector[VersionInput], rows: Vector[Row]): Vector[String] =
    val intro = Vector(
      "## By module",
      "",
      "The key paths whose cells differ between the versions, `?` cells left out, in path order; " +
        "a module without one is not listed.",
      ""
    )
    val shownRows = rows.filter(shown(inputs, _))
    if shownRows.isEmpty then intro ++ Vector("No key path differs between the versions.", "")
    else
      val modules = shownRows.map(_.module).distinct
      intro ++ modules.flatMap { module =>
        val moduleRows = shownRows.filter(_.module == module)
        Vector(s"### ${ScanReport.code(module)}", "") ++ ScanReport.table(
          "Key path" +: inputs.map(_.version),
          moduleRows.map(row =>
            ScanReport.code(row.path) +: row.cells.map(rendered(inputs, row, _))
          )
        ) ++ Vector("")
      }

  /** A cell as `shapes.md` shows it: `✓` with its marks, `n/a`, `—`, `—*` or `?`. */
  private def rendered(inputs: Vector[VersionInput], row: Row, cell: VersionCell): String =
    cell.cell match
      case Cell.UnknownProp    => NotApplicable
      case Cell.Absent(gap)    => if gap then GapDash else Dash
      case Cell.NotObserved    => Unknown
      case Cell.Present(facts) =>
        val reference = cellOf(row, Reference).collect { case Cell.Present(r) => r }
        val compared = cell.version != Reference
        val props = facts.presentWith.filter(_.nonEmpty)
        val typeMark = reference match
          case Some(r) if r.types == facts.types => None
          case _ => Option.when(compared)(s"t:${facts.types.mkString(",")}")
        val gateMark = reference match
          case Some(r) =>
            Option.when(
              compared && gateDiffers(
                facts,
                knownBy(inputs, cell.version, row.module),
                r,
                knownBy(inputs, Reference, row.module)
              )
            )(s"g:${if props.isEmpty then NoProps else props.mkString(",")}")
          case None => Option.when(compared && props.nonEmpty)(s"g:${props.mkString(",")}")
        (Vector(Check) ++ Option.when(facts.optional)("opt") ++
          Option.when(facts.zeroOrEmpty)("0") ++ Option.when(facts.examplesOnly)("ex") ++
          typeMark ++ gateMark).mkString(" ")

  private val legend: Vector[String] =
    Vector(
      "## Legend",
      "",
      s"- `$Check`: the version sent the key. Its marks: `opt`, some state's row lacked it; `0`, " +
        "it held 0 or an empty string; `ex`, it was seen only in MediaWiki's examples; " +
        s"`t:{types}`, its JSON types, when they differ from $Reference's or $Reference lacks " +
        "the key; `g:{props}`, the prop values that brought it, when they differ from " +
        s"$Reference's over the values both versions know (`g:$NoProps` for none), or when " +
        s"$Reference lacks the key and a prop value brought it.",
      s"- `$NotApplicable`: not sent, and the version knows none of the prop values that bring " +
        s"the key (its $Reference props, or for a key $Reference lacks those of the versions " +
        "that sent it).",
      s"- `$Dash`: not sent.",
      s"- `$GapDash`: not sent, on a version whose seeding had a gap, which can hide keys.",
      s"- `$Unknown`: the module was not observed on the version, or the version's run was " +
        "blocked."
    )

  // shapes.json

  /** `shapes.json`: the versions, the counts, the newer values with every path they brought, and
    * every row, shown or not, with each version's facts as read.
    */
  def json(inputs: Vector[VersionInput], rows: Vector[Row]): ujson.Obj =
    ujson.Obj(
      "reference" -> Reference,
      "versions" -> ujson.Arr.from(inputs.map { input =>
        ujson.Obj(
          "version" -> input.version,
          "mediawiki" -> optional(input.mediawiki),
          "blocked" -> optional(input.blocked),
          "gaps" -> texts(input.gaps),
          "paraminfo" -> input.propValues.isDefined
        )
      }),
      "summaries" -> ujson.Arr.from(summaries(inputs, rows).map { s =>
        ujson.Obj(
          "version" -> s.version,
          "added" -> s.added,
          "dropped" -> s.dropped,
          "becameOptional" -> s.becameOptional,
          "noLongerOptional" -> s.noLongerOptional,
          "typeChanged" -> s.typeChanged,
          "gateChanged" -> s.gateChanged,
          "newerAsked" -> s.newerAsked,
          "newerRefused" -> s.newerRefused
        )
      }),
      "newerValues" -> ujson.Arr.from(newerValues(inputs).map { n =>
        ujson.Obj(
          "module" -> n.module,
          "value" -> n.value.value,
          "version" -> n.version,
          "refused" -> ujson.Obj.from(
            n.value.refused.toVector.sorted.map((reader, code) => reader -> ujson.Str(code))
          ),
          "keys" -> texts(n.value.keys)
        )
      }),
      "rows" -> ujson.Arr.from(rows.map { row =>
        ujson.Obj(
          "module" -> row.module,
          "path" -> row.path,
          "shown" -> shown(inputs, row),
          "cells" -> ujson.Arr.from(row.cells.map(cellJson))
        )
      })
    )

  private def cellJson(cell: VersionCell): ujson.Obj =
    val facts: Vector[(String, ujson.Value)] = cell.cell match
      case Cell.Present(f) =>
        Vector(
          "state" -> "present",
          "types" -> texts(f.types),
          "presentWith" -> texts(f.presentWith),
          "optional" -> f.optional,
          "zeroOrEmpty" -> f.zeroOrEmpty,
          "examplesOnly" -> f.examplesOnly
        )
      case Cell.UnknownProp => Vector("state" -> "unknownProp")
      case Cell.Absent(gap) => Vector("state" -> "absent", "gap" -> gap)
      case Cell.NotObserved => Vector("state" -> "notObserved")
    ujson.Obj.from(("version" -> ujson.Str(cell.version)) +: facts)

  private def optional(value: Option[String]): ujson.Value = value.fold(ujson.Null)(ujson.Str(_))

  private def texts(values: Vector[String]): ujson.Arr = ujson.Arr.from(values.map(ujson.Str(_)))

  // the command

  /** Reads `scanRoot` (`target/version-scan/`), writes `shapes.md` and `shapes.json` there, and
    * gives the command's line: the counts of modules, rows shown and newer values (each module and
    * value once). A failure of the reading or the writing is a `Left`; the reading's leaves nothing
    * written.
    */
  def run(scanRoot: Path, snapshotRoot: Path): Either[String, String] =
    for
      inputs <- read(scanRoot, snapshotRoot)
      all = rows(inputs)
      markdownFile = scanRoot.resolve(ScanPaths.Shapes)
      jsonFile = scanRoot.resolve(ScanPaths.ShapesJson)
      _ <- attempt(markdownFile)(
        Files.writeString(markdownFile, markdown(inputs, all), StandardCharsets.UTF_8)
      )
      _ <- attempt(jsonFile)(
        Files.writeString(jsonFile, Snapshot.render(json(inputs, all)), StandardCharsets.UTF_8)
      )
    yield
      val modules = all.map(_.module).distinct.size
      val shownRows = all.count(shown(inputs, _))
      val newer = newerValues(inputs).map(n => (n.module, n.value.value)).distinct.size
      s"target/version-scan/${ScanPaths.Shapes}: $modules modules, $shownRows rows shown, " +
        s"$newer newer values"
