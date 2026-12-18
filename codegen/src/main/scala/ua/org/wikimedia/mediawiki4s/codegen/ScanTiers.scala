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
    * them is the container's, not the API's. `suppress`, which setup.sh also gives rights, is not
    * among them: it is a stock group from MediaWiki 1.34 (`GroupPermissions`), and setup.sh makes
    * it on the older versions too, so no version's group list differs from 1.47's by it.
    */
  val ContainerGroups: Set[String] = Set("oracle")

  /** The setup findings that record how a step was made rather than something the version lacks;
    * they are listed but never quoted as a gap's evidence.
    */
  val SetupMethods: Set[String] = Set("botpassword-made-by-eval")

  /** The version scanned against, whose probe outcomes count as works on every version. */
  val Baseline: String = "1.47"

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
    Rule(Request, "probe `warned`", "neither a code nor an older-form warning", Undetermined),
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
      "`permissiondenied` or its older form `{prefix}permissiondenied`, or a code of TargetMissing " +
        s"(${TargetMissing.toVector.sorted.map(c => s"`$c`").mkString(", ")}): $Baseline refused " +
        "the unit with a code of the same family, or has no result for it",
      "works"
    ),
    Rule(Request, "probe `refused`", s"the same families: $Baseline answered the unit", Request),
    Rule(
      Request,
      "probe `refused`",
      s"the same families: $Baseline refused the unit otherwise, or could not read it",
      Undetermined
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
      "any failure quoted (a gap, a block, a module not observed, a decode failure)",
      "by its layer, step, class or code and request; its message cut before any seeded title, " +
        "never an answer's body or the sample that met it",
      "(evidence only)"
    ),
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
      s"a code of the permission or missing-target family: as the probe's, against $Baseline's " +
        "refusals of the same unit (module, reader, shape); one rating per code, whichever reader",
      "works / request / undetermined"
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
      val before = base.get(o.unit)
      if before.exists(_.same(o)) then
        Vector(
          Rating(
            Some(Tier.Works),
            s"$ProbeKind${o.outcome}",
            Some(o.unit.module),
            s"${describe(o)}, as on $Baseline"
          )
        )
      else probeRating(o, marked, before)
    }

  private def describe(o: Outcome): String =
    val codes = if o.codes.isEmpty then "" else s" (${o.codes.mkString(", ")})"
    s"${o.outcome}$codes"

  /** A refusal's family: [[Permission]]'s codes, [[TargetMissing]]'s, or none. */
  private def family(code: String): Option[String] =
    if Permission.matches(code) then Some(PermissionFamily)
    else Option.when(TargetMissing(code))(TargetFamily)

  private val PermissionFamily = "permission"
  private val TargetFamily = "missing target"

  /** How a refusal of a family rates against 1.47's result for the same unit (ruling T11b): works
    * when 1.47 refused it in the same family or has no result for it; a request change when 1.47
    * answered it; undetermined when 1.47 refused it otherwise or could not read it.
    */
  private def againstBaseline(
      fam: String,
      before: Option[Outcome]
  ): (Option[Tier], String) =
    before match
      case None => (Some(Tier.Works), s"$fam, and $Baseline has no result for the unit")
      case Some(b) if b.outcome == Refused =>
        if b.codes.exists(code => family(code).contains(fam)) then
          (Some(Tier.Works), s"$fam, as $Baseline refused the unit")
        else (None, s"$fam, where $Baseline refused the unit otherwise")
      case Some(b) if b.outcome == Accepted || b.outcome == Warned =>
        (Some(Tier.Request), s"$fam, where $Baseline answered the unit")
      case Some(b) => (None, s"$fam, where $Baseline's outcome was ${b.outcome}")

  private val Refused = "refused"
  private val Accepted = "accepted"
  private val Warned = "warned"

  private def probeRating(
      o: Outcome,
      marked: Set[String],
      before: Option[Outcome]
  ): Vector[Rating] =
    val module = Some(o.unit.module)
    def rated(tier: Option[Tier], why: String) =
      Rating(tier, s"$ProbeKind${o.outcome}", module, s"${describe(o)}: $why")
    o.outcome match
      case Accepted => Vector(rated(Some(Tier.Works), "accepted"))
      case Warned if o.codes.isEmpty && o.legacy.isEmpty =>
        Vector(rated(None, "warned, with neither a code nor an older-form warning"))
      case Warned =>
        Vector(
          Option.when(o.codes.nonEmpty)(rated(Some(Tier.Request), "warning codes")),
          Option.when(o.legacy.nonEmpty)(
            rated(
              Some(Tier.Pipeline),
              s"older-form warnings, which the pipeline does not read: ${o.legacy.distinct.sorted.mkString("; ")}"
            )
          )
        ).flatten
      case Refused =>
        val code = o.codes.headOption.getOrElse("")
        Vector(
          family(code).fold(
            if isValidation(code) then rated(Some(Tier.Request), "a validation code")
            else if module.exists(marked) then
              rated(Some(Tier.Request), "the diff marks a parameter or value of the module")
            else rated(None, "a code no rule explains")
          ) { fam =>
            val (tier, why) = againstBaseline(fam, before)
            rated(tier, why)
          }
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
    this.response(response, setup, None)

  /** The ratings of a version's response layer, an unexpected refusal of a family read against
    * `baseline`, [[Baseline]]'s `response.json`, when it is given (ruling T11b).
    */
  def response(
      response: ujson.Value,
      setup: Vector[(String, String)],
      baseline: Option[ujson.Value]
  ): Vector[Rating] =
    val version = text(response, "version").getOrElse("")
    val before = baseline.map(BaseRefusals(_))
    response.obj.get("blocked") match
      case Some(blocked: ujson.Obj) => Vector(blockedRating(blocked))
      case _                        =>
        val hasGap = seedGap(response)
        val seen = observed(response)
        items(response, "gaps").map(gapRating(_, setup)) ++
          items(response, "modules")
            .sortBy(text(_, "path"))
            .flatMap(moduleRatings(_, version, hasGap, before)) ++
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

  /** A failure's line (`{Class}: {message}`) as the report may quote it (ruling F22): cut before
    * the answer data a decode error carries (ujson's `InvalidData` ends its message with
    * ` (data: {value})`), a quoted text that names a seeded title written `"{title}"`, and the
    * message cut before the first seeded title or name it still holds (a list of them, whose items
    * vary from run to run), at the `: ` that introduces it; the class alone when no such `: ` is
    * left.
    */
  def failure(detail: String): String =
    val data = detail.indexOf(AnswerData)
    val withoutData = if data < 0 then detail else detail.substring(0, data)
    val unquoted =
      QuotedSeeded.replaceAllIn(withoutData, Regex.quoteReplacement(TitlePlaceholder))
    val at = unquoted.indexOf(Seeded)
    if at < 0 then unquoted
    else
      val cut = unquoted.lastIndexOf(Introduces, at)
      if cut < 0 then SeededOnly else unquoted.substring(0, cut)

  private val Seeded = "{run}"
  private val AnswerData = " (data: "
  private val QuotedSeeded: Regex = "\"[^\"]*\\{run\\}[^\"]*\"".r
  private val TitlePlaceholder = "\"{title}\""
  private val Introduces = ": "
  private val SeededOnly = "a failure that names only seeded titles"

  /** A DecodeFailed detail (`{module}: {label}: decode failed: sample {i} ({locator}): {error}`,
    * from a `response.json` written before the error was kept apart) cut to its error: the
    * locator's parentheses are balanced, so the error starts after the one that closes them.
    */
  private def withoutSample(detail: String): String =
    val failed = detail.indexOf(DecodeFailedAt)
    val rest = if failed < 0 then detail else detail.substring(failed + DecodeFailedAt.length)
    rest match
      case SampleAt(_, tail) if tail.startsWith(Open) =>
        val located = tail.drop(1)
        val close = closing(located)
        if close < 0 || !located.startsWith(Introduces, close + 1) then rest
        else located.substring(close + 1 + Introduces.length)
      case SampleAt(_, tail) if tail.startsWith(Introduces) => tail.stripPrefix(Introduces)
      case _                                                => rest

  /** The index of the parenthesis that closes the one `text` starts with; -1 when none does. */
  private def closing(text: String): Int =
    val depths = text.scanLeft(0) { (depth, c) =>
      if c == '(' then depth + 1 else if c == ')' then depth - 1 else depth
    }
    depths.indexWhere(_ == 0, 1) - 1

  private val DecodeFailedAt = "decode failed: "
  private val SampleAt: Regex = "(?s)sample (\\d+)( .*|:.*)".r
  private val Open = " ("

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
    val detail = failure(text(blocked, "detail").getOrElse(""))
    Rating(tier, BlockedKind, None, s"blocked at the $layer layer: $detail; ${evidence(blocked)}")

  private def gapRating(gap: ujson.Value, setup: Vector[(String, String)]): Rating =
    val layer = text(gap, "layer").getOrElse("")
    val code = text(gap, "code")
    val detail = s"$layer layer: ${failure(text(gap, "detail").getOrElse(""))}; ${evidence(gap)}"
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

  private def moduleRatings(
      module: ujson.Value,
      version: String,
      hasGap: Boolean,
      before: Option[BaseRefusals]
  ): Vector[Rating] =
    val path = text(module, "path")
    if !flag(module, "observed") then
      val layer = text(module, "layer").getOrElse("")
      val reason = failure(text(module, "reason").getOrElse(""))
      val sent = module.obj.get("exchange").collect { case e: ujson.Obj => e }
      val request = sent.map(e => s"; ${evidence(ujson.Obj("exchange" -> e))}").getOrElse("")
      Vector(
        Rating(None, NotObservedKind, path, s"not observed at the $layer layer: $reason$request")
      )
    else
      items(module, "findings").flatMap(findingRating(_, path, version, hasGap)) ++
        items(module, "refusals")
          .filterNot(flag(_, "expected"))
          .map(refusalRating(_, path, before))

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
            val error = text(finding, "error").getOrElse(withoutSample(detail))
            val label = text(finding, "label").getOrElse("")
            val cause = s"${module.getOrElse("")}: $label: decode failed: ${failure(error)}"
            def decoded(tier: Option[Tier], why: String) =
              Some(Rating(tier, kind, module, if why.isEmpty then cause else s"$cause ($why)"))
            if flag(finding, "legacyForm") then decoded(None, "an answer in the older format")
            else decoded(Some(Tier.Binding), "")
          case "NeverSent" | "OptionNeverAbsent" =>
            if hasGap then rated(None, "the version has a seed gap")
            else rated(Some(Tier.Binding))
          case "NoSample" =>
            rated(None, if hasGap then "the version has a seed gap" else "no sample")
          case "Unread" => rated(Some(Tier.Works), "a key the version adds that no field reads")
          // rated from the module's refusals, which carry the code
          case RefusedKind => None
          case _           => rated(None, "a finding the rules do not know")

  /** An unexpected refusal's rating, by its code and not its reader, so that one cause met by
    * several readers is one change: a code of a family by 1.47's refusals of the same unit
    * ([[againstBaseline]]'s rule), a validation code a request change.
    */
  private def refusalRating(
      refusal: ujson.Value,
      module: Option[String],
      before: Option[BaseRefusals]
  ): Rating =
    val code = text(refusal, "code").getOrElse("")
    def rated(tier: Option[Tier], why: String) =
      Rating(tier, RefusedKind, module, s"refused ($code): $why")
    family(code) match
      case Some(fam) =>
        val unit = ResponseUnit(
          module.getOrElse(""),
          text(refusal, "reader").getOrElse(""),
          text(refusal, "shape").getOrElse("")
        )
        val result = before.flatMap(_.of(unit)).map { codes =>
          val outcome = if codes.nonEmpty then Refused else Accepted
          Outcome(ProbeUnit(unit.module, "", ""), outcome, codes, Vector.empty, None)
        }
        val (tier, why) = againstBaseline(fam, result)
        rated(tier, why)
      case None =>
        if isValidation(code) then rated(Some(Tier.Request), "a validation code")
        else rated(None, "no entry expects it, and no rule explains the code")

  /** A unit of the response layer: its module, its reader and its shape. */
  private final case class ResponseUnit(module: String, reader: String, shape: String)

  /** [[Baseline]]'s refusals per unit of the modules it observed. */
  private final class BaseRefusals(response: ujson.Value):
    private val seen = observed(response)
    private val byUnit: Map[ResponseUnit, Vector[String]] =
      items(response, "modules")
        .flatMap { m =>
          val path = text(m, "path").getOrElse("")
          items(m, "refusals").map { r =>
            val unit = ResponseUnit(
              path,
              text(r, "reader").getOrElse(""),
              text(r, "shape").getOrElse("")
            )
            unit -> text(r, "code").getOrElse("")
          }
        }
        .groupMap((unit, _) => unit)((_, code) => code)

    /** The codes 1.47 refused the unit with, empty when it answered it; `None` when it has no
      * result for it (the module not observed, or the run blocked).
      */
    def of(unit: ResponseUnit): Option[Vector[String]] =
      Option.when(seen(unit.module))(byUnit.getOrElse(unit, Vector.empty).sorted)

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
