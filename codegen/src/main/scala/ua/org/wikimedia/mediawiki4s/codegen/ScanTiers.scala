package ua.org.wikimedia.mediawiki4s.codegen

import java.util.Locale

import scala.util.matching.Regex

/** The effort tier a finding of the version scan gives a typed binding, cheapest first: works as
  * is, a binding-level change, a request change, a pipeline or a session change.
  */
enum Tier:
  case Works, Binding, Request, Pipeline, Session

  /** The tier as the report writes it: `works`, `binding`, `request`, `pipeline` or `session`. */
  def shown: String = toString.toLowerCase(Locale.ROOT)

  /** The tier's rank: pipeline and session are one rank, above request. */
  def rank: Int = this match
    case Works              => Tier.WorksRank
    case Binding            => Tier.BindingRank
    case Request            => Tier.RequestRank
    case Pipeline | Session => Tier.LayerRank

object Tier:
  private val WorksRank = 0
  private val BindingRank = 1
  private val RequestRank = 2
  private val LayerRank = 3

/** One finding of a version, rated by [[ScanTiers.Rules]].
  *
  * @param tier
  *   the tier; `None` is "undetermined", whose evidence is the detail
  * @param kind
  *   the finding's kind (a mark's, a probe outcome's, an oracle finding's)
  * @param module
  *   what it concerns: a binding's module; `main` or `query`, every binding under it (`main` every
  *   binding, `query` every `query+…`); `None`, the version as a whole (a fixed or a session
  *   parameter, a seeding gap, a blocked run)
  * @param detail
  *   what was found, in one line, the same text on every version where the same is found (no unit,
  *   no count), so that ratings of several versions deduplicate
  */
final case class Rating(tier: Option[Tier], kind: String, module: Option[String], detail: String)

/** One row of the rule table, as the report prints it. */
final case class Rule(layer: String, kind: String, condition: String, tier: String)

/** The fixed table that rates the version scan's findings (`request-diff.json`,
  * `request-probe.json`, `response.json`) and a binding's tier over its ratings.
  *
  * A finding whose cause the evidence does not settle (a key missing where a state could not be
  * seeded, a decode failure of an answer in the older format, a refusal with a code no rule names)
  * is rated undetermined (`Rating.tier` `None`), never guessed. Changes of `paraminfo` the library
  * does not send, stale table entries on a version without a seeding gap and the setup's findings
  * give no rating: the report lists them.
  */
object ScanTiers:

  /** The codes of a refusal for a target that does not exist: the anonymous, unseeded probe asks
    * for placeholders.
    */
  val TargetMissing: Set[String] = Set("nosuchrevid", "missingtitle", "nosuchpageid", "nosuchuser")

  /** The codes of MediaWiki's parameter validation. */
  val ValidationCodes: Set[String] = Set(
    "badvalue",
    "paramempty",
    "missingparam",
    "invalidparammix",
    "toomanyvalues",
    "unknown_action",
    "nosuchmodule",
    "badinteger",
    "badtimestamp",
    "unrecognizedparams"
  )

  /** The prefixes of a validation code: before 1.35 an unknown value is `unknown_{param}`. */
  val ValidationPrefixes: Vector[String] = Vector("unknown_")

  /** The older (before 1.35) form of a validation code, the module's prefix before it and the
    * parameter after it: `usbaduser_ususers`.
    */
  val LegacyValidation: Regex = "[a-z]*(?:baduser|badinteger|badtimestamp|unknown)_[a-z0-9_-]+".r

  /** `permissiondenied`, or its older form with the module's prefix (`rcpermissiondenied`). */
  val Permission: Regex = "[a-z]*permissiondenied".r

  /** The groups the scan's container adds (setup.sh): a value of a group enumeration that is one of
    * them is the container's, not the API's.
    */
  val ContainerGroups: Set[String] = Set("oracle", "suppress")

  /** The setup findings that record how a step was made rather than something the version lacks;
    * they are listed but never quoted as a gap's evidence.
    */
  val SetupMethods: Set[String] = Set("botpassword-made-by-eval")

  /** The version scanned against, whose probe outcomes count as works on every version. */
  val Baseline: String = "1.43"

  /** The kind of a rating of a blocked response layer. */
  val BlockedKind: String = "blocked"

  /** The kind of a rating of a seeding gap. */
  val GapKind: String = "seed-gap"

  /** The kind of a rating of a crawl failure or an unreadable module file. */
  val CrawlKind: String = "crawl-failure"

  /** The prefix of the kind of a probe result's rating: `probe-{outcome}`. */
  val ProbeKind: String = "probe-"

  /** The kind of a rating of an unexpected refusal. */
  val RefusedKind: String = "Refused"

  /** The kinds of a stale entry. */
  val StaleKinds: Set[String] = Set("Stale", "StaleRefusal")

  /** The kind of a rating of a module the response layer did not observe. */
  val NotObservedKind: String = "NotObserved"

  /** The marks that rate a request change. */
  val RequestMarks: Vector[String] =
    Vector(
      "module-missing",
      "parameter-missing",
      "value-missing",
      "parameter-changed",
      "flag-changed"
    )

  private val WriteMark = "write-parameter-missing"
  private val TokenMark = "token-changed"
  private val FixedMark = "fixed-missing"
  private val SessionMark = "session-param-missing"

  private val Main = "main"
  private val Action = "action"
  private val Anonymous = "Anonymous"
  private val ParamInfoOf = "paraminfo of "
  private val ModuleFile = "modules/"
  private val JsonSuffix = ".json"

  private val Request = "request"
  private val Response = "response"
  private val Setup = "setup"
  private val Undetermined = "undetermined"
  private val None_ = "—"

  /** The table, as the report prints it: the design's rows with the rulings that amend them. */
  val Rules: Vector[Rule] = Vector(
    Rule(
      Request,
      RequestMarks.map(k => s"`$k`").mkString(", "),
      None_,
      Request
    ),
    Rule(Request, s"`$WriteMark`", "judged from the diff alone: the scan sends no write", Request),
    Rule(Request, s"`$TokenMark`", None_, "session"),
    Rule(Request, s"`$FixedMark` (`format`, `formatversion`, `errorformat`)", None_, "pipeline"),
    Rule(Request, s"`$SessionMark` (`assert`, `assertuser`)", None_, "session"),
    Rule(Request, "any other mark", "a kind this table does not know", Undetermined),
    Rule(
      Request,
      "probe result",
      s"the same outcome, codes and warnings as $Baseline's for the unit",
      "works"
    ),
    Rule(Request, "probe `accepted`", None_, "works"),
    Rule(Request, "probe `warned`", "warning codes", Request),
    Rule(
      Request,
      "probe `warned`",
      "older-form warnings (`Unrecognized parameter: 'errorformat'` and the rest: the pipeline " +
        "does not read them)",
      "pipeline"
    ),
    Rule(
      Request,
      "probe `refused`",
      "`permissiondenied` or its older form `{prefix}permissiondenied` (a right the anonymous " +
        "probe lacks)",
      "works"
    ),
    Rule(
      Request,
      "probe `refused`",
      s"a code of TargetMissing (${TargetMissing.toVector.sorted.map(c => s"`$c`").mkString(", ")})",
      "works"
    ),
    Rule(
      Request,
      "probe `refused`",
      "a validation code (ValidationCodes, `unknown_…`, or an older form " +
        "`{prefix}baduser_{param}`, `{prefix}badinteger_…`, `{prefix}badtimestamp_…`), or the " +
        "diff marks a parameter or value of that module",
      Request
    ),
    Rule(Request, "probe `refused`", "any other code", Undetermined),
    Rule(Request, "probe `unreadable`", None_, "pipeline"),
    Rule(
      Request,
      "crawl failure, unreadable module file",
      "for a module a binding selects (`main` and `query` for every binding under them)",
      Undetermined
    ),
    Rule(
      Request,
      "change of a module or parameter the library does not send",
      None_,
      "none (listed only)"
    ),
    Rule(
      Request,
      "`parameter-renamed`",
      "inferred: the one removed and the one added parameter of a module with the same type, " +
        "multi and values",
      "none (listed only, as inferred)"
    ),
    Rule(
      Request,
      "`values-added`, `values-removed`",
      s"only the container's own groups (${ContainerGroups.toVector.sorted.map(g => s"`$g`").mkString(", ")})",
      "none (a setup artefact, listed apart)"
    ),
    Rule(
      Response,
      s"`$BlockedKind`",
      "layer session / pipeline",
      "every binding of the version: \"blocked at the session layer\" / \"at the pipeline " +
        "layer\"; the version's session / pipeline tier"
    ),
    Rule(
      Response,
      s"`$BlockedKind`",
      "layer write / seeding",
      "every binding of the version undetermined, with the evidence"
    ),
    Rule(Response, "seed gap, layer write", "a validation code", "request, for the write binding"),
    Rule(
      Response,
      "seed gap",
      "any other layer or code (a setup finding quoted as evidence when one exists)",
      Undetermined
    ),
    Rule(Response, s"module `$NotObservedKind`", None_, Undetermined),
    Rule(
      Response,
      "any finding an entry of the tables accepts",
      s"the $Baseline table's reason holds on the version",
      "works (listed with its entry)"
    ),
    Rule(Response, "`PlainOmitted`, `GateMismatch`", None_, "binding"),
    Rule(Response, "`DecodeFailed`", "`legacyForm` (an answer in the older format)", Undetermined),
    Rule(Response, "`DecodeFailed`", "otherwise", "binding"),
    Rule(
      Response,
      "`NeverSent`, `OptionNeverAbsent`",
      "the version has no seed gap",
      "binding"
    ),
    Rule(
      Response,
      "`NeverSent`, `OptionNeverAbsent`, `NoSample`",
      "the version has a seed gap (a failed seeding step, or a state that labels no kept row)",
      Undetermined
    ),
    Rule(Response, "`NoSample`", "no seed gap", Undetermined),
    Rule(
      Response,
      "`Unread`",
      None_,
      "works (a key the version adds that no field reads; listed)"
    ),
    Rule(
      Response,
      "`Refused` (unexpected)",
      "`{prefix}permissiondenied` to the anonymous reader (the older form of the expected code)",
      "works"
    ),
    Rule(
      Response,
      "`Refused` (unexpected)",
      "a validation code (as the request layer reads one)",
      Request
    ),
    Rule(Response, "`Refused` (unexpected)", "any other code", Undetermined),
    Rule(
      Response,
      "`Stale`, `StaleRefusal`",
      "no seed gap, and the module observed",
      "listed as \"does not hold on {version}\" (no binding tier)"
    ),
    Rule(
      Response,
      "`Stale`, `StaleRefusal`",
      "the version has a seed gap, or the module was not observed",
      Undetermined
    ),
    Rule(
      Setup,
      "`setup-findings.tsv` lines",
      None_,
      "listed; quoted as evidence of a gap they explain"
    ),
    Rule(
      Setup,
      "`up-failed.txt`",
      "for each layer whose files are absent (the file is shared by the two layers)",
      "every binding of that layer undetermined, \"not installed\""
    )
  )

  // reading the JSON

  private def text(value: ujson.Value, key: String): Option[String] =
    value.obj.get(key).collect { case ujson.Str(s) => s }

  private def items(value: ujson.Value, key: String): Vector[ujson.Value] =
    value.obj.get(key).collect { case ujson.Arr(values) => values.toVector }.getOrElse(Vector.empty)

  private def strings(value: ujson.Value, key: String): Vector[String] =
    items(value, key).collect { case ujson.Str(s) => s }

  private def flag(value: ujson.Value, key: String): Boolean =
    value.obj.get(key).exists {
      case ujson.Bool(b) => b
      case _             => false
    }

  /** Whether a code is a validation code: one of [[ValidationCodes]], one with a prefix of
    * [[ValidationPrefixes]], or an older form ([[LegacyValidation]]).
    */
  def isValidation(code: String): Boolean =
    ValidationCodes(code) || ValidationPrefixes.exists(code.startsWith) ||
      LegacyValidation.matches(code)

  // the request layer

  /** The ratings of a version's request layer: its marks (`request-diff.json`'s `library`), its
    * crawl failures, and each probe result (`request-probe.json`) against `baseline`, the probe of
    * [[Baseline]], when it is given.
    */
  def request(
      diff: Option[ujson.Value],
      probe: Option[ujson.Value],
      baseline: Option[ujson.Value]
  ): Vector[Rating] =
    val marks = diff.toVector.flatMap(items(_, "library"))
    val marked = marks
      .filter(m => text(m, "kind").exists(RequestMarks.contains))
      .flatMap(text(_, "module"))
      .toSet
    diff.toVector.flatMap(crawlRatings) ++ marks.map(markRating) ++
      probe.toVector.flatMap(p => probeRatings(p, marked, baseline))

  private def crawlRatings(diff: ujson.Value): Vector[Rating] =
    val failed = items(diff, "failures").map(f => (text(f, "what"), text(f, "message")))
    val unreadable = items(diff, "unreadable").map(f => (text(f, "what"), text(f, "message")))
    (failed ++ unreadable).map { (what, message) =>
      val name = what.getOrElse("")
      val module =
        if name.startsWith(ParamInfoOf) then name.stripPrefix(ParamInfoOf)
        else if name.startsWith(ModuleFile) && name.endsWith(JsonSuffix) then
          name.stripPrefix(ModuleFile).stripSuffix(JsonSuffix)
        else Main
      Rating(None, CrawlKind, Some(module), s"$name: ${message.getOrElse("")}")
    }

  private def markRating(mark: ujson.Value): Rating =
    val kind = text(mark, "kind").getOrElse("")
    val module = text(mark, "module")
    val parameter = text(mark, "parameter")
    val value = text(mark, "value")
    val detail = text(mark, "detail").getOrElse("")
    val units = strings(mark, "labels").size
    val sent = if units == 0 then "" else s" (sent by $units units)"
    val named = (parameter.toVector ++ value.toVector).mkString("=")
    val shown = if named.isEmpty then detail else s"$named: $detail"
    kind match
      case k if RequestMarks.contains(k) => Rating(Some(Tier.Request), k, module, shown)
      case WriteMark                     => Rating(Some(Tier.Request), kind, module, shown)
      case TokenMark                     => Rating(Some(Tier.Session), kind, module, shown)
      case FixedMark                     => Rating(Some(Tier.Pipeline), kind, None, s"$shown$sent")
      case SessionMark                   => Rating(Some(Tier.Session), kind, None, shown)
      case _ => Rating(None, kind, module, s"a mark of a kind the rules do not know: $shown")

  /** A probe result's unit: its module, form and label. */
  private final case class ProbeUnit(module: String, form: String, label: String)

  /** A probe result's unit and what it gave. */
  private final case class Outcome(
      unit: ProbeUnit,
      outcome: String,
      codes: Vector[String],
      legacy: Vector[String],
      detail: Option[String]
  ):
    def same(other: Outcome): Boolean =
      outcome == other.outcome && codes == other.codes && legacy == other.legacy

  private def outcome(result: ujson.Value): Outcome =
    Outcome(
      ProbeUnit(
        text(result, "module").getOrElse(""),
        text(result, "form").getOrElse(""),
        text(result, "label").getOrElse("")
      ),
      text(result, "outcome").getOrElse(""),
      strings(result, "codes"),
      items(result, "legacyWarnings").map(w =>
        s"${text(w, "module").getOrElse("")}: ${text(w, "text").getOrElse("")}"
      ),
      text(result, "detail")
    )

  private def probeRatings(
      probe: ujson.Value,
      marked: Set[String],
      baseline: Option[ujson.Value]
  ): Vector[Rating] =
    val base = baseline.toVector
      .flatMap(items(_, "results"))
      .map(outcome)
      .map(o => o.unit -> o)
      .toMap
    items(probe, "results").map(outcome).flatMap { o =>
      if base.get(o.unit).exists(_.same(o)) then
        Vector(
          Rating(
            Some(Tier.Works),
            s"$ProbeKind${o.outcome}",
            Some(o.unit.module),
            s"${describe(o)}, as on $Baseline"
          )
        )
      else probeRating(o, marked)
    }

  private def describe(o: Outcome): String =
    val codes = if o.codes.isEmpty then "" else s" (${o.codes.mkString(", ")})"
    s"${o.outcome}$codes"

  private def probeRating(o: Outcome, marked: Set[String]): Vector[Rating] =
    val module = Some(o.unit.module)
    def rated(tier: Option[Tier], why: String) =
      Rating(tier, s"$ProbeKind${o.outcome}", module, s"${describe(o)}: $why")
    o.outcome match
      case "accepted" => Vector(rated(Some(Tier.Works), "accepted"))
      case "warned"   =>
        Vector(
          Option.when(o.codes.nonEmpty)(rated(Some(Tier.Request), "warning codes")),
          Option.when(o.legacy.nonEmpty)(
            rated(
              Some(Tier.Pipeline),
              s"older-form warnings, which the pipeline does not read: ${o.legacy.distinct.sorted.mkString("; ")}"
            )
          )
        ).flatten
      case "refused" =>
        val code = o.codes.headOption.getOrElse("")
        Vector(
          if Permission.matches(code) then
            rated(Some(Tier.Works), "a right the anonymous probe lacks")
          else if TargetMissing(code) then rated(Some(Tier.Works), "a target the probe lacks")
          else if isValidation(code) then rated(Some(Tier.Request), "a validation code")
          else if module.exists(marked) then
            rated(Some(Tier.Request), "the diff marks a parameter or value of the module")
          else rated(None, "a code no rule explains")
        )
      case "unreadable" =>
        Vector(
          rated(Some(Tier.Pipeline), o.detail.getOrElse("the pipeline cannot read the answer"))
        )
      case other => Vector(rated(None, s"an outcome the rules do not know: $other"))

  // the response layer

  /** The ratings of a version's response layer (`response.json`), with the version's setup findings
    * (`setup-findings.tsv`) as the evidence of its gaps.
    */
  def response(response: ujson.Value, setup: Vector[(String, String)]): Vector[Rating] =
    val version = text(response, "version").getOrElse("")
    response.obj.get("blocked") match
      case Some(blocked: ujson.Obj) => Vector(blockedRating(blocked))
      case _                        =>
        val hasGap = seedGap(response)
        val seen = observed(response)
        items(response, "gaps").map(gapRating(_, setup)) ++
          items(response, "modules")
            .sortBy(text(_, "path"))
            .flatMap(moduleRatings(_, version, hasGap)) ++
          items(response, "stale").flatMap(staleRating(_, hasGap, seen)).distinct

  /** Whether a version's response layer has a seed gap: a seeding step that failed, or a state of
    * the catalogue that labels no kept row.
    */
  def seedGap(response: ujson.Value): Boolean =
    items(response, "gaps").nonEmpty || items(response, "stateGaps").nonEmpty

  /** The modules a version's response layer observed. */
  def observed(response: ujson.Value): Set[String] =
    items(response, "modules").filter(flag(_, "observed")).flatMap(text(_, "path")).toSet

  /** Why a stale entry of `module` is undetermined on the version; `None` when it does not hold
    * there.
    */
  def staleUndetermined(response: ujson.Value, module: String): Option[String] =
    if !observed(response)(module) then Some(UnobservedEntries)
    else Option.when(seedGap(response))(GapEntries)

  private val UnobservedEntries = "the module was not observed"
  private val GapEntries = "the version has a seed gap"

  /** The step, the code and the request's parameters of a failure; never the answer's body. */
  def evidence(failure: ujson.Value): String =
    val step = text(failure, "step").map(s => s"step $s").toVector
    val code = text(failure, "code").map(c => s"code $c").toVector
    val params = failure.obj.get("exchange").collect { case e: ujson.Obj => e }.toVector.map { e =>
      val pairs =
        items(e, "params").map(p => p.arr.toVector.collect { case ujson.Str(s) => s }.mkString("="))
      s"request ${pairs.mkString("&")}"
    }
    (step ++ code ++ params).mkString("; ")

  private def blockedRating(blocked: ujson.Value): Rating =
    val layer = text(blocked, "layer").getOrElse("")
    val tier = layer match
      case "session"  => Some(Tier.Session)
      case "pipeline" => Some(Tier.Pipeline)
      case _          => None
    val detail = text(blocked, "detail").getOrElse("")
    Rating(tier, BlockedKind, None, s"blocked at the $layer layer: $detail; ${evidence(blocked)}")

  private def gapRating(gap: ujson.Value, setup: Vector[(String, String)]): Rating =
    val layer = text(gap, "layer").getOrElse("")
    val code = text(gap, "code")
    val detail = s"$layer layer: ${text(gap, "detail").getOrElse("")}; ${evidence(gap)}"
    val action = gap.obj.get("exchange").collect { case e: ujson.Obj => e }.flatMap { e =>
      items(e, "params").map(_.arr.toVector).collectFirst {
        case Vector(ujson.Str(Action), ujson.Str(value)) => value
      }
    }
    if layer == "write" && code.exists(isValidation) then
      Rating(Some(Tier.Request), GapKind, action, detail)
    else
      val quoted = setup.filterNot((kind, _) => SetupMethods(kind)).map((k, d) => s"$k $d").sorted
      val explained =
        if quoted.isEmpty then "" else s"; setup findings: ${quoted.mkString(", ")}"
      Rating(None, GapKind, None, s"$detail$explained")

  private def moduleRatings(module: ujson.Value, version: String, hasGap: Boolean): Vector[Rating] =
    val path = text(module, "path")
    if !flag(module, "observed") then
      val layer = text(module, "layer").getOrElse("")
      val reason = text(module, "reason").getOrElse("")
      val sent = module.obj.get("exchange").collect { case e: ujson.Obj => e }
      val request = sent.map(e => s"; ${evidence(ujson.Obj("exchange" -> e))}").getOrElse("")
      Vector(
        Rating(None, NotObservedKind, path, s"not observed at the $layer layer: $reason$request")
      )
    else
      items(module, "findings").flatMap(findingRating(_, path, version, hasGap)) ++
        items(module, "refusals")
          .filterNot(flag(_, "expected"))
          .map(refusalRating(_, path))

  private def findingRating(
      finding: ujson.Value,
      module: Option[String],
      version: String,
      hasGap: Boolean
  ): Option[Rating] =
    val kind = text(finding, "kind").getOrElse("")
    val detail = text(finding, "detail").getOrElse("")
    def rated(tier: Option[Tier], why: String = "") =
      Some(Rating(tier, kind, module, if why.isEmpty then detail else s"$detail ($why)"))
    text(finding, "accepted") match
      case Some(entry) =>
        rated(Some(Tier.Works), s"the table's reason holds on $version: $entry")
      case None =>
        kind match
          case "PlainOmitted" | "GateMismatch" => rated(Some(Tier.Binding))
          case "DecodeFailed"                  =>
            if flag(finding, "legacyForm") then rated(None, "an answer in the older format")
            else rated(Some(Tier.Binding))
          case "NeverSent" | "OptionNeverAbsent" =>
            if hasGap then rated(None, "the version has a seed gap")
            else rated(Some(Tier.Binding))
          case "NoSample" =>
            rated(None, if hasGap then "the version has a seed gap" else "no sample")
          case "Unread" => rated(Some(Tier.Works), "a key the version adds that no field reads")
          // rated from the module's refusals, which carry the code
          case RefusedKind => None
          case _           => rated(None, "a finding the rules do not know")

  private def refusalRating(refusal: ujson.Value, module: Option[String]): Rating =
    val code = text(refusal, "code").getOrElse("")
    val reader = text(refusal, "reader").getOrElse("")
    def rated(tier: Option[Tier], why: String) =
      Rating(tier, RefusedKind, module, s"$reader: refused ($code): $why")
    if reader == Anonymous && Permission.matches(code) && code != "permissiondenied" then
      rated(Some(Tier.Works), "the older form of permissiondenied, to the anonymous reader")
    else if isValidation(code) then rated(Some(Tier.Request), "a validation code")
    else rated(None, "no entry expects it, and no rule explains the code")

  /** A stale entry's rating: one per kind for the entries of a module not observed, whose one cause
    * that is (the report lists the entries).
    */
  private def staleRating(
      stale: ujson.Value,
      hasGap: Boolean,
      seen: Set[String]
  ): Option[Rating] =
    val module = text(stale, "module")
    val kind = text(stale, "kind").getOrElse("")
    val entry = text(stale, "entry").getOrElse("")
    if !module.exists(seen) then
      Some(Rating(None, kind, module, s"its table entries are not seen: $UnobservedEntries"))
    else Option.when(hasGap)(Rating(None, kind, module, s"$entry ($GapEntries)"))

  // a binding's tier

  /** The highest determined tier of `ratings`, `None` when none is above works. */
  def highest(ratings: Vector[Rating]): Vector[Tier] =
    val determined = ratings.flatMap(_.tier).filter(_ != Tier.Works)
    determined
      .map(_.rank)
      .maxOption
      .toVector
      .flatMap(top => determined.filter(_.rank == top).distinct.sortBy(_.ordinal))

  /** How many distinct undetermined ratings `ratings` hold (by kind, module and detail). */
  def undetermined(ratings: Vector[Rating]): Int =
    ratings.filter(_.tier.isEmpty).distinct.size

  /** A binding's tier over its ratings: `works` when none is above works and none is undetermined;
    * else the highest determined tier (`pipeline and session` when both are), followed by
    * ` (+{n} undetermined)`, or `undetermined ({n})` when nothing above works is determined.
    */
  def binding(ratings: Vector[Rating]): String =
    val top = highest(ratings)
    val unknown = undetermined(ratings)
    if top.isEmpty then if unknown == 0 then Tier.Works.shown else s"$Undetermined ($unknown)"
    else
      val name = top.map(_.shown).mkString(" and ")
      if unknown == 0 then name else s"$name (+$unknown $Undetermined)"
