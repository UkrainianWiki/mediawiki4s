package ua.org.wikimedia.mediawiki4s.codegen

import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.LocalDate

import scala.jdk.CollectionConverters.*
import scala.util.Using
import scala.util.control.NonFatal

/** What the version scan left for one version under `target/version-scan/{version}/`.
  *
  * @param image
  *   `image.txt`: the image's name and id, for 1.48 the pinned commits (`key=value` lines)
  * @param setup
  *   `setup-findings.tsv`: the container's findings, `(kind, detail)`
  * @param upFailed
  *   whether `up-failed.txt` is there: the last `up` failed. The file is shared by the two layers
  *   and cleared by either when it runs again, so it is read for each layer whose files are absent
  * @param diff
  *   `request-diff.json`
  * @param probe
  *   `request-probe.json`
  * @param response
  *   `response.json`
  */
final case class VersionEvidence(
    version: String,
    image: Option[String],
    setup: Vector[(String, String)],
    upFailed: Boolean,
    diff: Option[ujson.Value],
    probe: Option[ujson.Value],
    response: Option[ujson.Value]
)

/** The version scan's dated report (`docs/version-scan/{date}-report.md`), generated whole from the
  * layers' files by the rules of [[ScanTiers]], with the census (`docs/version-scan/census.md`,
  * kept by hand) copied in verbatim and an empty "Conclusions" for a person. The same evidence
  * gives the same text whatever order it was read in: every list is sorted, and no timing or run id
  * is written (the layers' JSON already holds `{run}` and `{time}` for them). Quoted evidence is a
  * step, a code and a request's parameters, never an answer's body, which stays in the JSON.
  */
object ScanReport:

  /** Where the reports and the census live, under the repository. */
  val Folder: Path = Path.of("docs", "version-scan")

  /** The census, kept by hand and copied into each report. */
  val CensusFile: String = "census.md"

  /** The files of a version copied beside the report; never `paraminfo/` or `response-oracle/`. */
  val Copied: Vector[String] =
    Vector(
      ScanPaths.SetupFindings,
      ScanPaths.RequestDiff,
      ScanPaths.RequestProbe,
      ScanPaths.Response
    )

  private val FirstMinor = 27
  private val LastMinor = 48

  /** The versions of the request layer: every minor version from 1.27 to 1.48. */
  val RequestVersions: Vector[String] = (FirstMinor to LastMinor).map(n => s"1.$n").toVector

  /** The versions of the response layer: the long-term-support releases and Wikimedia's branch. */
  val ResponseVersions: Vector[String] =
    Vector("1.27", "1.31", "1.35", "1.39", "1.43", "1.47", "1.48")

  /** The first version of each range the summary gives; each range runs to 1.48. */
  val Ranges: Vector[String] = Vector("1.39", "1.35", "1.31", "1.27")

  private val Main = "main"
  private val Submodule = "+"
  private val Dash = "—"
  private val NotRun = "-"
  private val Ok = "ok"
  private val NotInstalledKind = "not-installed"
  private val AcceptedProbe = s"${ScanTiers.ProbeKind}accepted"
  private val NotInstalled = "not installed: the last up failed (up-failed.txt)"

  /** A `key=value` line, or a `kind\tdetail` one, split at its first separator only. */
  private val KeyAndValue = 2

  /** How many hex digits of an image's id the report shows. */
  private val ShortId = 12
  private val IdPrefix = "sha256:"

  /** The image facts the report names, from `image.txt`. */
  private val ImageKey = "image"
  private val IdKey = "id"
  private val CoreCommit = "MEDIAWIKI_COMMIT"
  private val VendorCommit = "VENDOR_COMMIT"
  private val Pinned = "PINNED"

  private def minor(version: String): Int = version.stripPrefix("1.").toIntOption.getOrElse(0)

  // reading JSON

  private def text(value: ujson.Value, key: String): Option[String] =
    value.obj.get(key).collect { case ujson.Str(s) => s }

  private def items(value: ujson.Value, key: String): Vector[ujson.Value] =
    value.obj.get(key).collect { case ujson.Arr(values) => values.toVector }.getOrElse(Vector.empty)

  private def strings(value: ujson.Value, key: String): Vector[String] =
    items(value, key).collect { case ujson.Str(s) => s }

  // Markdown

  /** A table cell: one line, its pipes escaped. */
  private def cell(value: String): String =
    value.replaceAll("\\s*\\R\\s*", " ").replace("|", "\\|")

  private def code(value: String): String = s"`${value.replace("`", "'")}`"

  private def table(header: Vector[String], rows: Vector[Vector[String]]): Vector[String] =
    Vector(
      header.mkString("| ", " | ", " |"),
      header.map(_ => "---").mkString("|", "|", "|")
    ) ++ rows.map(_.map(cell).mkString("| ", " | ", " |"))

  // what a version's layers rate

  /** One version's ratings per layer; `None` for a layer that did not run there. */
  private final case class Rated(
      evidence: VersionEvidence,
      request: Option[Vector[Rating]],
      response: Option[Vector[Rating]]
  )

  private def notInstalled: Vector[Rating] =
    Vector(Rating(None, NotInstalledKind, Some(Main), NotInstalled))

  private def rate(
      e: VersionEvidence,
      baseline: Option[ujson.Value],
      baseResponse: Option[ujson.Value]
  ): Rated =
    val requestRan = e.diff.isDefined || e.probe.isDefined
    val request =
      if requestRan then Some(ScanTiers.request(e.diff, e.probe, baseline))
      else Option.when(e.upFailed)(notInstalled)
    val inResponse = ResponseVersions.contains(e.version)
    val response = e.response match
      case Some(json)                       => Some(ScanTiers.response(json, e.setup, baseResponse))
      case None if inResponse && e.upFailed => Some(notInstalled)
      case None                             => None
    Rated(e, request, response)

  /** Whether a rating concerns a binding: its own module, a module above it (`main` above every
    * binding, `query` above `query+…`), or a blocked run.
    */
  private def concerns(rating: Rating, binding: String): Boolean =
    rating.kind == ScanTiers.BlockedKind || rating.module.exists(m =>
      m == binding || m == Main || binding.startsWith(m + Submodule)
    )

  private def of(ratings: Vector[Rating], binding: String): Vector[Rating] =
    ratings.filter(concerns(_, binding))

  /** The version-level ratings: those of no module. */
  private def versionLevel(ratings: Vector[Rating]): Vector[Rating] =
    ratings.filter(r => r.module.isEmpty && r.kind != ScanTiers.BlockedKind)

  private def letter(tier: Tier): String = tier match
    case Tier.Works                   => Ok
    case Tier.Binding                 => "B"
    case Tier.Request                 => "R"
    case Tier.Pipeline | Tier.Session => "PS"

  /** A matrix cell: `ok`, `B`, `R` or `PS` for the highest tier, `?{n}` for the undetermined. */
  private def matrixCell(ratings: Vector[Rating]): String =
    val top = ScanTiers.highest(ratings).headOption.map(letter)
    val unknown = ScanTiers.undetermined(ratings)
    (top, unknown) match
      case (None, 0)    => Ok
      case (None, n)    => s"?$n"
      case (Some(t), 0) => t
      case (Some(t), n) => s"$t ?$n"

  private def blockedCell(ratings: Vector[Rating]): Option[String] =
    ratings.find(_.kind == ScanTiers.BlockedKind).flatMap(_.tier).collect {
      case Tier.Session  => "blocked-S"
      case Tier.Pipeline => "blocked-P"
    }

  // the report

  /** The report's text: the versions, the census, the summary by range, the two matrices, the
    * details per version, the rules and an empty "Conclusions". `bindings` gives the matrices' rows
    * (every typed read binding's module and every typed write).
    */
  def render(
      date: LocalDate,
      evidence: Vector[VersionEvidence],
      census: String,
      bindings: BindingRequests
  ): String =
    val sorted = evidence.sortBy(e => minor(e.version))
    val control = sorted.find(_.version == ScanTiers.Baseline)
    val rated = sorted.map(rate(_, control.flatMap(_.probe), control.flatMap(_.response)))
    val byVersion = rated.map(r => r.evidence.version -> r).toMap
    val reads = bindings.requests.map(_.module).distinct.sorted
    val writes = bindings.writes.distinct.sorted
    val rows = reads.map(m => (m, code(m))) ++ writes.map(m => (m, s"${code(m)} (write)"))
    val lines =
      header(date) ++ versions(byVersion) ++ censusSection(census) ++
        summary(byVersion, rows.map((m, _) => m)) ++ requestMatrix(byVersion, rows) ++
        responseMatrix(byVersion, rows) ++ details(rated) ++ rules ++
        Vector("## Conclusions")
    lines.mkString("", "\n", "\n")

  private def header(date: LocalDate): Vector[String] =
    Vector(
      s"# Version scan of MediaWiki 1.27 to 1.48, $date",
      "",
      "Generated whole by `scripts/version-scan.sh report` " +
        s"(`sbt \"codegen/run scan-report $date\"`) from `target/version-scan/`, by the rules at " +
        s"the end; the layers' JSON and the setup findings it read are in [`$date/`]($date/). " +
        "The census is kept by hand (`docs/version-scan/census.md`) and the Conclusions are a " +
        "person's.",
      "",
      "The request layer runs on every minor version from 1.27 to 1.48: the `paraminfo` diff " +
        "against `snapshots/core/` (MediaWiki 1.43) and an anonymous, unseeded probe of every " +
        "typed read binding's requests (writes are judged from the diff alone). The response " +
        s"layer, the response oracle in its reporting mode, runs on ${ResponseVersions.mkString(", ")}. " +
        s"${ScanTiers.Baseline} is the control: each of its cells must be `ok`.",
      ""
    )

  private def imageFacts(e: VersionEvidence): Map[String, String] =
    e.image.toVector
      .flatMap(_.linesIterator)
      .flatMap(line =>
        line.split("=", KeyAndValue).toVector match
          case Vector(key, value) => Some(key.trim -> value.trim)
          case _                  => None
      )
      .toMap

  private def requestState(r: Option[Rated]): String =
    r.fold("not run")(rated =>
      rated.request match
        case None                                                        => "not run"
        case Some(ratings) if ratings.exists(_.kind == NotInstalledKind) => "not installed"
        case Some(_)                                                     => "run"
    )

  private def responseState(version: String, r: Option[Rated]): String =
    if !ResponseVersions.contains(version) then Dash
    else
      r.flatMap(_.response) match
        case None                                                        => "not run"
        case Some(ratings) if ratings.exists(_.kind == NotInstalledKind) => "not installed"
        case Some(ratings)                                               =>
          ratings.find(_.kind == ScanTiers.BlockedKind).fold("run")(_ => "blocked")

  private def versions(byVersion: Map[String, Rated]): Vector[String] =
    val rows = RequestVersions.map { v =>
      val r = byVersion.get(v)
      val e = r.map(_.evidence)
      val mediawiki = e.toVector
        .flatMap(x => x.probe.toVector ++ x.diff.toVector ++ x.response.toVector)
        .flatMap(text(_, "mediawiki"))
        .headOption
        .getOrElse(Dash)
      val facts = e.map(imageFacts).getOrElse(Map.empty)
      val image = facts.get(ImageKey).fold(Dash) { name =>
        val id = facts.get(IdKey).map(i => s", ${code(i.stripPrefix(IdPrefix).take(ShortId))}")
        s"${code(name)}${id.getOrElse("")}"
      }
      Vector(v, mediawiki, image, requestState(r), responseState(v, r))
    }
    val commits = byVersion.values.toVector.sortBy(r => minor(r.evidence.version)).flatMap { r =>
      val facts = imageFacts(r.evidence)
      for
        core <- facts.get(CoreCommit)
        vendor <- facts.get(VendorCommit)
      yield s"${r.evidence.version} is built locally from MediaWiki core ${code(core)} and " +
        s"`mediawiki/vendor` ${code(vendor)}${facts.get(Pinned).fold("")(p => s", pinned on $p")}."
    }
    Vector("## The versions scanned", "") ++
      table(Vector("Version", "MediaWiki", "Image", "Request layer", "Response layer"), rows) ++
      (if commits.isEmpty then Vector.empty else "" +: commits) ++ Vector("")

  private def censusSection(census: String): Vector[String] =
    Vector("## Context: the census", "", census.stripTrailing, "")

  // the summary by range

  private def summary(byVersion: Map[String, Rated], bindings: Vector[String]): Vector[String] =
    Vector(
      "## Summary by range",
      "",
      "A binding's tier over a range is the highest tier of its ratings on the range's versions, " +
        "in the order works < binding < request < pipeline or session, with the count of " +
        "distinct undetermined ratings. The changes are deduplicated by tier, kind, module and " +
        "detail (which names the parameter and the value); `(version)` marks a change every " +
        "binding of the version shares (a fixed or a session parameter, a seeding gap).",
      ""
    ) ++ Ranges.flatMap(first => range(first, byVersion, bindings))

  private def range(
      first: String,
      byVersion: Map[String, Rated],
      bindings: Vector[String]
  ): Vector[String] =
    val inRange = RequestVersions.filter(v => minor(v) >= minor(first))
    val responseInRange = ResponseVersions.filter(v => minor(v) >= minor(first))
    val requestRun = inRange.filter(v => byVersion.get(v).exists(_.request.isDefined))
    val responseRun = responseInRange.filter(v => byVersion.get(v).exists(_.response.isDefined))
    def listed(vs: Vector[String]) = if vs.isEmpty then "none" else vs.mkString(", ")
    val evidence =
      s"Evidence: the request layer on ${listed(requestRun)} (${requestRun.size} of the " +
        s"${inRange.size} minor versions); the response layer on ${listed(responseRun)} " +
        s"(${responseRun.size} of ${responseInRange.size})."
    val ratings = inRange.flatMap(v => byVersion.get(v).toVector).flatMap { r =>
      (r.request.toVector.flatten ++ r.response.toVector.flatten).map(r.evidence.version -> _)
    }
    val all = ratings.map((_, rating) => rating)
    // the version's own pipeline and session changes reach every binding; its undetermined gaps
    // are the version's, counted once under "undetermined"
    val shared =
      versionLevel(all).filter(_.tier.exists(t => t == Tier.Pipeline || t == Tier.Session))
    val perBinding = bindings.map(b => b -> (of(all, b) ++ shared))
    def bindingsAt(pick: Vector[Rating] => Boolean): String =
      val named = perBinding.collect {
        case (b, rs) if pick(rs) =>
          val n = ScanTiers.undetermined(rs)
          if n == 0 then code(b) else s"${code(b)} (+$n undetermined)"
      }
      if named.isEmpty then Dash else named.mkString(", ")
    def topRank(rs: Vector[Rating]): Option[Int] = ScanTiers.highest(rs).headOption.map(_.rank)
    val changes = ratings
      .filter((_, r) => !r.tier.contains(Tier.Works))
      .groupBy((_, r) => r)
      .toVector
      .map((r, seen) => r -> seen.map((v, _) => v).distinct.sortBy(minor))
    def tierName(t: Option[Tier]) = t.fold("undetermined")(_.shown)
    def changesAt(names: Set[String]) =
      changes.filter((r, _) => names(tierName(r.tier)))
    val groups = Vector(
      ("binding", Set("binding"), Some(Tier.Binding.rank)),
      ("request", Set("request"), Some(Tier.Request.rank)),
      ("pipeline or session", Set("pipeline", "session"), Some(Tier.Session.rank)),
      ("undetermined", Set("undetermined"), None)
    )
    val rows =
      Vector(
        Vector(
          "works",
          Dash,
          bindingsAt(rs => topRank(rs).isEmpty && ScanTiers.undetermined(rs) == 0)
        )
      ) ++
        groups.map { (name, names, rank) =>
          val pick: Vector[Rating] => Boolean = rank match
            case Some(r) => rs => topRank(rs).contains(r)
            case None    => rs => topRank(rs).isEmpty && ScanTiers.undetermined(rs) > 0
          Vector(name, changesAt(names).size.toString, bindingsAt(pick))
        }
    val bullets = groups.flatMap { (name, names, _) =>
      val listedChanges = changesAt(names).map { (r, vs) =>
        val module = r.module.fold("(version)")(code)
        s"  - $module ${r.kind}: ${r.detail} (${vs.mkString(", ")})"
      }.sorted
      if listedChanges.isEmpty then Vector.empty
      else s"- **$name** (${listedChanges.size}):" +: listedChanges
    }
    Vector(s"### $first to 1.48", "", evidence, "") ++
      table(
        Vector(
          "Tier",
          "Distinct changes",
          "Bindings whose highest tier this is (the version's pipeline and session changes " +
            "included)"
        ),
        rows
      ) ++ Vector("", "A binding appears only under its highest tier.") ++
      (if bullets.isEmpty then Vector.empty else "" +: bullets) ++ Vector("")

  // the matrices

  private def requestMatrix(
      byVersion: Map[String, Rated],
      rows: Vector[(String, String)]
  ): Vector[String] =
    def ratingsOf(v: String) = byVersion.get(v).flatMap(_.request)
    val bindingRows = rows.map { (module, name) =>
      name +: RequestVersions.map(v => ratingsOf(v).fold(NotRun)(rs => matrixCell(of(rs, module))))
    }
    def layerRow(name: String, tiers: Set[Tier]) =
      name +: RequestVersions.map(v =>
        ratingsOf(v).fold(NotRun) { rs =>
          matrixCell(versionLevel(rs).filter(_.tier.exists(tiers)))
        }
      )
    Vector(
      "## Request layer",
      "",
      "Cells: `ok` works as is; `B` a binding change; `R` a request change; `PS` a pipeline or " +
        "session change; `?{n}` the number of distinct undetermined ratings (beside a tier when " +
        "there is one); `-` not run. The two last rows are the changes of the version as a " +
        "whole, which every binding shares.",
      ""
    ) ++ table(
      "Binding" +: RequestVersions,
      bindingRows ++ Vector(
        layerRow("pipeline (version)", Set(Tier.Pipeline)),
        layerRow("session (version)", Set(Tier.Session))
      )
    ) ++ Vector("")

  private def responseMatrix(
      byVersion: Map[String, Rated],
      rows: Vector[(String, String)]
  ): Vector[String] =
    def ratingsOf(v: String) = byVersion.get(v).flatMap(_.response)
    val bindingRows = rows.map { (module, name) =>
      name +: ResponseVersions.map(v =>
        ratingsOf(v).fold(NotRun)(rs => blockedCell(rs).getOrElse(matrixCell(of(rs, module))))
      )
    }
    val gapRow = "seeding gaps (version)" +: ResponseVersions.map(v =>
      ratingsOf(v).fold(NotRun)(rs => blockedCell(rs).getOrElse(matrixCell(versionLevel(rs))))
    )
    Vector(
      "## Response layer",
      "",
      "Cells as in the request layer; `blocked-S` and `blocked-P`: the run stopped at the " +
        "session or the pipeline layer before any module was read. A write's cell rates its " +
        "seeding gaps; the last row counts the gaps of the version as a whole.",
      ""
    ) ++ table("Binding" +: ResponseVersions, bindingRows :+ gapRow) ++ Vector("")

  // the details

  private def details(rated: Vector[Rated]): Vector[String] =
    Vector("## Details per version", "") ++ rated.flatMap(versionDetails)

  private def versionDetails(r: Rated): Vector[String] =
    val e = r.evidence
    Vector(s"### ${e.version}", "") ++ setupDetails(r) ++ requestDetails(r) ++ responseDetails(r)

  private def setupDetails(r: Rated): Vector[String] =
    val e = r.evidence
    val lines = e.setup.map((kind, detail) => s"- ${code(kind)} $detail").sorted
    val absent = Vector(
      Option.when(r.request.exists(_.exists(_.kind == NotInstalledKind)))("request"),
      Option.when(r.response.exists(_.exists(_.kind == NotInstalledKind)))("response")
    ).flatten
    val up =
      if !e.upFailed then Vector.empty
      else if absent.isEmpty then
        Vector(
          "- `up-failed.txt` is present but read for neither layer: both have their files " +
            "(its text is not quoted)"
        )
      else
        Vector(
          s"- `up-failed.txt`: read for the ${absent.mkString(" and ")} layer, whose files are " +
            "absent: every binding there is undetermined, not installed (its text is not quoted)"
        )
    val body = lines ++ up
    Vector("#### Setup", "") ++ (if body.isEmpty then Vector("No setup findings.") else body) ++
      Vector("")

  private def requestDetails(r: Rated): Vector[String] =
    val e = r.evidence
    val head = Vector("#### Request layer", "")
    r.request match
      case None                                              => head ++ Vector("Not run.", "")
      case Some(rs) if rs.exists(_.kind == NotInstalledKind) => head ++ Vector("Not installed.", "")
      case Some(rs)                                          =>
        head ++ crawlDetails(rs) ++ e.diff.toVector.flatMap(markDetails) ++
          probeDetails(rs) ++ e.diff.toVector.flatMap(changeDetails)

  private def crawlDetails(rs: Vector[Rating]): Vector[String] =
    val failures = rs.filter(_.kind == ScanTiers.CrawlKind)
    if failures.isEmpty then Vector.empty
    else
      Vector("Crawl failures (undetermined for a module a binding selects):", "") ++
        failures.map(f => s"- ${f.detail}").sorted ++ Vector("")

  private def markDetails(diff: ujson.Value): Vector[String] =
    val marks = items(diff, "library")
    if marks.isEmpty then Vector("No library marks.", "")
    else
      def field(m: ujson.Value, key: String) = text(m, key).getOrElse("")
      val ordered = marks.sortBy(m =>
        (
          field(m, "module"),
          field(m, "kind"),
          field(m, "parameter"),
          field(m, "value"),
          field(m, "detail")
        )
      )
      val rows = ordered.map { m =>
        val rating = ScanTiers.request(Some(ujson.Obj("library" -> ujson.Arr(m))), None, None)
        Vector(
          rating.headOption.flatMap(_.tier).fold("undetermined")(_.shown),
          text(m, "kind").getOrElse(""),
          text(m, "module").getOrElse(""),
          text(m, "parameter").getOrElse(Dash),
          text(m, "value").getOrElse(Dash),
          strings(m, "labels").size.toString,
          text(m, "detail").getOrElse("")
        )
      }
      Vector(
        "Library marks (what the library sends, or a typed write needs, that the version " +
          "lacks or has otherwise; units: how many probed units send it):",
        ""
      ) ++
        table(
          Vector("Tier", "Kind", "Module", "Parameter", "Value", "Units", "Detail"),
          rows
        ) ++ Vector("")

  private def probeDetails(rs: Vector[Rating]): Vector[String] =
    val probed =
      rs.filter(r => r.kind.startsWith(ScanTiers.ProbeKind) && r.kind != AcceptedProbe)
    if probed.isEmpty then Vector("Every probe result is accepted.", "")
    else
      val rows = probed
        .groupBy(identity)
        .toVector
        .map((r, same) =>
          Vector(
            r.module.getOrElse(Dash),
            r.tier.fold("undetermined")(_.shown),
            same.size.toString,
            r.detail
          )
        )
        .sortBy(_.mkString("\u0000"))
      Vector(
        "Probe results other than accepted (units: how many results the line stands for):",
        ""
      ) ++
        table(Vector("Module", "Tier", "Units", "Outcome and rule"), rows) ++ Vector("")

  /** A change of the diff, in words. */
  private def describe(change: ujson.Value): String =
    val kind = text(change, "kind").getOrElse("")
    val parameter = text(change, "parameter").map(code)
    val base = text(change, "base").getOrElse("none")
    val scanned = text(change, "scanned").getOrElse("none")
    kind match
      case "parameter-added" | "parameter-removed" => s"$kind ${parameter.getOrElse("")}"
      case "parameter-renamed"                     =>
        s"parameter-renamed ${code(base)} → ${code(scanned)} (inferred: the one removed and the " +
          "one added parameter alike)"
      case "values-added"   => s"values-added ${parameter.getOrElse("")}: $scanned"
      case "values-removed" => s"values-removed ${parameter.getOrElse("")}: $base"
      case _                => s"$kind${parameter.fold("")(p => s" $p")}: $base → $scanned"

  /** A change split into its part that is the API's and its part that is the container's: the
    * values of the container's own groups in a value change.
    */
  private def split(change: ujson.Value): (Option[ujson.Value], Option[ujson.Value]) =
    val key = text(change, "kind") match
      case Some("values-added")   => Some("scanned")
      case Some("values-removed") => Some("base")
      case _                      => None
    key.flatMap(k => text(change, k).map(k -> _)) match
      case None              => (Some(change), None)
      case Some((k, joined)) =>
        val (container, api) = joined.split('|').toVector.partition(ScanTiers.ContainerGroups)
        def withValues(values: Vector[String]): Option[ujson.Value] =
          Option.when(values.nonEmpty)(
            ujson.Obj.from(change.obj.toVector :+ (k -> ujson.Str(values.mkString("|"))))
          )
        (withValues(api), withValues(container))

  private def changeDetails(diff: ujson.Value): Vector[String] =
    val added = strings(diff, "added").sorted
    val removed = strings(diff, "removed").sorted
    val changed = items(diff, "changed").map(m =>
      text(m, "path").getOrElse("") -> items(m, "changes").map(split)
    )
    val real = changed
      .map((path, cs) => path -> cs.flatMap((api, _) => api).map(describe).sorted)
      .filter((_, cs) => cs.nonEmpty)
      .sortBy((path, _) => path)
    val artefacts = changed
      .flatMap((path, cs) =>
        cs.flatMap((_, container) => container).map(c => s"${code(path)} ${describe(c)}")
      )
      .sorted
    def names(vs: Vector[String]) = if vs.isEmpty then "none" else vs.map(code).mkString(", ")
    Vector(
      "Other `paraminfo` changes (listed only: a change the library sends is a mark above):",
      "",
      s"- modules added: ${names(added)}",
      s"- modules removed: ${names(removed)}"
    ) ++ real.map((path, cs) => s"- ${code(path)}: ${cs.mkString("; ")}") ++
      (if artefacts.isEmpty then Vector.empty
       else
         Vector(
           "",
           "Setup artefacts (values of the container's own groups, not API changes):",
           ""
         ) ++
           artefacts.map(a => s"- $a")) ++ Vector("")

  private def responseDetails(r: Rated): Vector[String] =
    val e = r.evidence
    val head = Vector("#### Response layer", "")
    if !ResponseVersions.contains(e.version) then Vector.empty
    else
      (r.response, e.response) match
        case (None, _) => head ++ Vector("Not run.", "")
        case (Some(rs), _) if rs.exists(_.kind == NotInstalledKind) =>
          head ++ Vector("Not installed.", "")
        case (Some(rs), Some(json)) => head ++ responseBody(e.version, json, rs, e.setup)
        case (Some(_), None)        => head ++ Vector("Not run.", "")

  private def tierOf(r: Rating): String = r.tier.fold("undetermined")(_.shown)

  private def responseBody(
      version: String,
      json: ujson.Value,
      rs: Vector[Rating],
      setup: Vector[(String, String)]
  ): Vector[String] =
    val blocked = rs.filter(_.kind == ScanTiers.BlockedKind).map { b =>
      s"Blocked (${tierOf(b)}): ${b.detail}. Every binding of the version is rated so."
    }
    val gaps = rs.filter(_.kind == ScanTiers.GapKind)
    val gapLines =
      if gaps.isEmpty then Vector("No seeding gaps.", "")
      else
        val rows = items(json, "gaps").map { g =>
          val rating = ScanTiers
            .response(ujson.Obj("version" -> version, "gaps" -> ujson.Arr(g)), setup)
            .headOption
          Vector(
            text(g, "step").getOrElse(""),
            strings(g, "states").sorted.mkString(", "),
            rating.fold("undetermined")(tierOf),
            rating.fold("")(_.detail)
          )
        }
        Vector("Seeding gaps:", "") ++
          table(Vector("Step", "States", "Tier", "Evidence"), rows.sortBy(_.mkString("\u0000"))) ++
          Vector("")
    val stateGaps = strings(json, "stateGaps").sorted
    val stateLines =
      if stateGaps.isEmpty then Vector.empty
      else
        Vector("States that label no kept row (a seed gap):", "") ++
          stateGaps.map(s => s"- $s") ++ Vector("")
    val notObserved = rs.filter(_.kind == ScanTiers.NotObservedKind)
    val notObservedLines =
      if notObserved.isEmpty then Vector.empty
      else
        Vector("Modules not observed (undetermined):", "") ++
          notObserved.map(n => s"- ${n.module.fold(Dash)(code)}: ${n.detail}").sorted ++ Vector("")
    val findings = rs.filter(r =>
      !Set(
        ScanTiers.BlockedKind,
        ScanTiers.GapKind,
        ScanTiers.NotObservedKind,
        ScanTiers.RefusedKind
      )(r.kind) && !ScanTiers.StaleKinds(r.kind)
    )
    val findingLines =
      if findings.isEmpty then Vector("No findings.", "")
      else
        Vector(
          "Findings (an accepted one with the entry whose reason holds; samples: how many " +
            "findings of the oracle give the same change):",
          ""
        ) ++
          table(
            Vector("Module", "Kind", "Tier", "Samples", "Detail"),
            findings
              .groupBy(identity)
              .toVector
              .map((f, same) =>
                Vector(f.module.getOrElse(Dash), f.kind, tierOf(f), same.size.toString, f.detail)
              )
              .sortBy(_.mkString("\u0000"))
          ) ++ Vector("")
    val refusals = rs.filter(_.kind == ScanTiers.RefusedKind)
    val refusalLines =
      if refusals.isEmpty then Vector.empty
      else
        Vector("Refusals no entry expects (units: how many):", "") ++
          table(
            Vector("Module", "Tier", "Units", "Detail"),
            refusals
              .groupBy(identity)
              .toVector
              .map((f, same) =>
                Vector(f.module.getOrElse(Dash), tierOf(f), same.size.toString, f.detail)
              )
              .sortBy(_.mkString("\u0000"))
          ) ++ Vector("")
    val stale = items(json, "stale").map { st =>
      val module = text(st, "module").getOrElse("")
      val kind = text(st, "kind").getOrElse("")
      val line = s"- ${code(module)} $kind: ${text(st, "entry").getOrElse("")}"
      ScanTiers.staleUndetermined(json, module).fold(Left(line))(why => Right(s"$line ($why)"))
    }
    val holdsNot = stale.collect { case Left(line) => line }.distinct.sorted
    val notSeen = stale.collect { case Right(line) => line }.distinct.sorted
    val staleLines =
      (if holdsNot.isEmpty then Vector.empty
       else Vector(s"Table entries that do not hold on $version:", "") ++ holdsNot ++ Vector("")) ++
        (if notSeen.isEmpty then Vector.empty
         else Vector("Table entries not seen there, undetermined:", "") ++ notSeen ++ Vector(""))
    (if blocked.isEmpty then Vector.empty else blocked.sorted ++ Vector("")) ++ gapLines ++
      stateLines ++ notObservedLines ++ findingLines ++ refusalLines ++ staleLines

  private def rules: Vector[String] =
    Vector("## Rules", "", "The fixed table that rates each finding (`ScanTiers.Rules`):", "") ++
      table(
        Vector("Layer", "Finding kind", "Condition", "Tier"),
        ScanTiers.Rules.map(r => Vector(r.layer, r.kind, r.condition, r.tier))
      ) ++ Vector("")

  // writing

  /** Reads `target/version-scan/` of `root`, renders the report and writes
    * `docs/version-scan/{date}-report.md`, and copies each version's [[Copied]] files present to
    * `docs/version-scan/{date}/{version}/` (replacing those of an earlier render of the date). It
    * needs the export of what the bindings send, the census and the control's (1.43's) request
    * layer; without one it fails with a `CrawlError` that names it and writes nothing.
    */
  def write(root: Path, date: LocalDate): Path =
    val scans = ScanPaths.root(root)
    val exported = scans.resolve(ScanPaths.BindingRequests)
    if !Files.isRegularFile(exported) then
      throw CrawlError("no binding-requests.json: run scripts/version-scan.sh request first")
    val bindings = BindingRequests.read(exported)
    val folder = root.resolve(Folder)
    val censusFile = folder.resolve(CensusFile)
    if !Files.isRegularFile(censusFile) then
      throw CrawlError(s"no ${Folder.resolve(CensusFile)}: the census is kept by hand")
    val census = Files.readString(censusFile, StandardCharsets.UTF_8)
    val evidence = versionFolders(scans).map(read)
    if !evidence.exists(e => e.version == ScanTiers.Baseline && e.probe.isDefined) then
      throw CrawlError(
        s"the control ${ScanTiers.Baseline} has no request layer: run " +
          s"scripts/version-scan.sh request ${ScanTiers.Baseline}"
      )
    val text = render(date, evidence, census, bindings)
    val report = folder.resolve(s"$date-report.md")
    val copies = folder.resolve(date.toString)
    clearCopies(copies)
    evidence.foreach { e =>
      val from = scans.resolve(e.version)
      val present = Copied.filter(name => Files.isRegularFile(from.resolve(name)))
      if present.nonEmpty then
        val to = Files.createDirectories(copies.resolve(e.version))
        present.foreach(name =>
          Files.copy(
            from.resolve(name),
            to.resolve(name),
            StandardCopyOption.REPLACE_EXISTING
          ): Unit
        )
    }
    Files.writeString(report, text, StandardCharsets.UTF_8)

  private def list(directory: Path): Vector[Path] =
    if !Files.isDirectory(directory) then Vector.empty
    else Using.resource(Files.list(directory))(_.iterator().asScala.toVector)

  /** The version folders of `target/version-scan/`, by their names. */
  private def versionFolders(scans: Path): Vector[Path] =
    list(scans)
      .filter(p => Files.isDirectory(p) && ScanPaths.Version.matches(p.getFileName.toString))
      .sortBy(p => minor(p.getFileName.toString))

  /** Removes the copies of an earlier render of the date: only [[Copied]] files in version folders,
    * then those folders when they are empty.
    */
  private def clearCopies(copies: Path): Unit =
    versionFolders(copies).foreach { folder =>
      Copied.foreach(name => Files.deleteIfExists(folder.resolve(name)): Unit)
      if list(folder).isEmpty then Files.delete(folder)
    }

  private def readText(file: Path): Option[String] =
    if !Files.isRegularFile(file) then None
    else
      try Some(Files.readString(file, StandardCharsets.UTF_8))
      catch
        case e: IOException =>
          throw CrawlError(s"$file cannot be read (${e.getClass.getSimpleName})")

  private def readJson(file: Path): Option[ujson.Value] =
    readText(file).map { content =>
      try ujson.read(content)
      catch case NonFatal(_) => throw CrawlError(s"${file.getFileName}: not valid JSON")
    }

  private def read(folder: Path): VersionEvidence =
    val version = folder.getFileName.toString
    val setup = readText(folder.resolve(ScanPaths.SetupFindings)).toVector
      .flatMap(_.linesIterator)
      .filter(_.nonEmpty)
      .map(line =>
        line.split("\t", KeyAndValue).toVector match
          case Vector(kind, detail) => kind -> detail
          case other                => other.mkString -> ""
      )
    VersionEvidence(
      version = version,
      image = readText(folder.resolve(ScanPaths.Image)),
      setup = setup,
      upFailed = Files.isRegularFile(folder.resolve(ScanPaths.UpFailed)),
      diff = readJson(folder.resolve(ScanPaths.RequestDiff)),
      probe = readJson(folder.resolve(ScanPaths.RequestProbe)),
      response = readJson(folder.resolve(ScanPaths.Response))
    )
