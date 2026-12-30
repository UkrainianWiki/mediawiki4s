package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.util.Locale

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.oracle.{
  Accepted,
  Finding,
  ModuleRun,
  OracleRefusals,
  Refusal,
  Report
}

/** What stopped a version's response layer before any module was read: a login of the readers or of
  * the seeding, or a failure that escaped the tolerant seeding. Its [[Layer]] is [[Layer.of]]'s,
  * its code [[SeedAttempts.code]]'s and its detail [[SeedAttempts.detail]]'s, with the request and
  * answer that met it when the step sent one.
  */
final case class Blocked(
    layer: Layer,
    step: String,
    code: Option[String],
    detail: String,
    exchange: Option[Exchange]
)

/** One module of a scan's response layer: judged against the oracle's tables, or not observed (its
  * units, its observation or its judgement failed) at a [[Layer]], with the failure as a line and
  * the last exchange the module sent.
  */
enum ModuleOutcome:
  case Observed(run: ModuleRun)
  case NotObserved(path: String, layer: Layer, reason: String, exchange: Option[Exchange])

  /** The module's path. */
  def modulePath: String = this match
    case Observed(run)                => run.module.path
    case NotObserved(module, _, _, _) => module

/** `response.json` of a version: what the response oracle found there, as data.
  *
  * Every text that may hold a title, a name or a file name of the run goes through [[placeholder]]
  * (the run's id as `{run}`), a time in a request's parameters is written `{time}` and a private
  * IPv4 address in any text, an answer's body, a request's parameters or a failure's message,
  * `{ip}`, so that two runs that find the same differ only in the answers' own times. An exchange's
  * parameters and body go through [[Evidence]] again, so no secret is written whatever the exchange
  * holds. Arrays are sorted: the gaps by step, the modules by path, a module's findings by kind,
  * label and path, its refusals by reader, shape and code, the stale entries by module, kind and
  * entry.
  */
object ResponseJson:

  /** What the run's id is written as. */
  val RunPlaceholder = "{run}"

  /** What a time in a request's parameters is written as. */
  val TimePlaceholder = "{time}"

  /** What a private IPv4 address is written as, wherever it occurs. */
  val AddressPlaceholder = "{ip}"

  /** An ISO 8601 time in UTC, as the library sends one (`ModuleMeta.instant`) and MediaWiki
    * answers.
    */
  private val Time: Regex = """\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?Z""".r

  /** An IPv4 address of a private or loopback range (RFC 1918, 127/8): the container's network,
    * which names the anonymous editor.
    */
  private val PrivateAddress: Regex =
    """(?<![\d.])(?:10\.\d{1,3}|172\.(?:1[6-9]|2\d|3[01])|192\.168|127\.\d{1,3})\.\d{1,3}\.\d{1,3}(?![\d.])""".r

  private val Legacy = "*"
  private val Warnings = "warnings"
  private val Error = "error"

  /** The text with the run's id written as [[RunPlaceholder]] wherever it occurs: the prefix
    * `Oracle {run}/`, a file's `Oracle {run}-` and the names `Oracle {run} nobody`.
    */
  def placeholder(text: String, run: Option[String]): String =
    run.filter(_.nonEmpty).fold(text)(id => text.replace(id, RunPlaceholder))

  /** Whether an answer is in MediaWiki's older form (before `formatversion=2` and `errorformat`): a
    * key `*` at any depth, top-level `warnings` as an object keyed by module, or a top-level
    * `error` object.
    */
  def legacyForm(body: ujson.Value): Boolean =
    val topLevel = body match
      case ujson.Obj(fields) =>
        fields.get(Warnings).exists(isObject) || fields.get(Error).exists(isObject)
      case _ => false
    topLevel || starred(body)

  private def isObject(value: ujson.Value): Boolean = value match
    case _: ujson.Obj => true
    case _            => false

  private def starred(value: ujson.Value): Boolean = value match
    case ujson.Obj(fields) => fields.contains(Legacy) || fields.valuesIterator.exists(starred)
    case ujson.Arr(items)  => items.exists(starred)
    case _                 => false

  private val SampleLocated: Regex = """(?s)(sample \d+) (\(.*)""".r
  private val SampleBare: Regex = """(?s)(sample \d+): (.*)""".r
  private val Introduces = ": "

  /** A decode failure's message (`sample {i} ({reader}, {shape}, {request}): {error}`, as
    * `OracleRun.located` writes it, or `sample {i}: {error}`) as its sample and its error apart, so
    * that the report can rate the error alone: the locator's parentheses are balanced (the
    * request's `toString`), and the error starts after the one that closes them. A message of
    * another form is all error.
    */
  def located(message: String): (Option[String], String) = message match
    case SampleBare(index, error)      => (Some(index), error)
    case SampleLocated(index, locator) =>
      val depths = locator.scanLeft(0) { (depth, c) =>
        if c == '(' then depth + 1 else if c == ')' then depth - 1 else depth
      }
      val end = depths.indexWhere(_ == 0, 1)
      if end > 0 && locator.startsWith(Introduces, end) then
        (Some(s"$index ${locator.take(end)}"), locator.drop(end + Introduces.length))
      else (None, message)
    case _ => (None, message)

  def apply(
      version: String,
      mediawiki: String,
      blocked: Option[Blocked],
      gaps: Vector[SeedGap],
      modules: Vector[ModuleOutcome],
      stale: Vector[Finding],
      stateGaps: Vector[String],
      run: Option[String]
  ): ujson.Obj =
    val write = Writer(run)
    ujson.Obj(
      "version" -> version,
      "mediawiki" -> mediawiki,
      "blocked" -> blocked.fold(ujson.Null)(write.blocked),
      "gaps" -> ujson.Arr.from(sortedBy(gaps.map(write.gap))("step", "states", "detail")),
      "modules" -> ujson.Arr.from(modules.sortBy(_.modulePath).map(write.module)),
      "stale" -> ujson.Arr.from(sortedBy(stale.map(write.stale))("module", "kind", "entry")),
      "stateGaps" -> ujson.Arr.from(stateGaps.map(write.text).sorted.map(ujson.Str(_)))
    )

  /** The objects sorted by the values of `keys`, in order (a string as itself, any other value as
    * its JSON), then by the whole object.
    */
  private def sortedBy(objects: Vector[ujson.Obj])(keys: String*): Vector[ujson.Obj] =
    def key(obj: ujson.Obj, name: String): String = obj.value.get(name) match
      case Some(ujson.Str(text)) => text
      case Some(other)           => ujson.write(other)
      case None                  => ""
    objects.sortBy(obj => (keys.map(key(obj, _)).mkString(KeySeparator), ScanJson.render(obj)))

  /** What separates the keys of one sort: below every character of a value. */
  private val KeySeparator = "\u0000"

  private def optional(text: Option[String]): ujson.Value = text.fold(ujson.Null)(ujson.Str(_))

  private def layer(value: Layer): String = value.toString.toLowerCase(Locale.ROOT)

  /** The writing of one run's values, its id masked. */
  private final class Writer(run: Option[String]):

    def text(value: String): String =
      PrivateAddress.replaceAllIn(
        Time.replaceAllIn(placeholder(value, run), TimePlaceholder),
        AddressPlaceholder
      )

    private def body(value: String): String =
      PrivateAddress.replaceAllIn(placeholder(Evidence.body(value), run), AddressPlaceholder)

    def exchange(value: Exchange): ujson.Obj =
      ujson.Obj(
        "method" -> value.method,
        "params" -> ujson.Arr.from(
          Evidence.params(value.params).map((name, v) => ujson.Arr(name, text(v)))
        ),
        "status" -> value.status.fold(ujson.Null)(code => ujson.Num(code.toDouble)),
        "body" -> value.body.fold(ujson.Null)(b => ujson.Str(body(b)))
      )

    private def exchangeOf(value: Option[Exchange]): ujson.Value = value.fold(ujson.Null)(exchange)

    def blocked(value: Blocked): ujson.Obj =
      ujson.Obj(
        "layer" -> layer(value.layer),
        "step" -> value.step,
        "code" -> optional(value.code),
        "detail" -> text(value.detail),
        "exchange" -> exchangeOf(value.exchange)
      )

    def gap(value: SeedGap): ujson.Obj =
      ujson.Obj(
        "states" -> ujson.Arr.from(value.states.map(state => ujson.Str(state.name))),
        "step" -> value.step,
        "layer" -> layer(value.layer),
        "code" -> optional(value.code),
        "detail" -> text(value.detail),
        "exchange" -> exchangeOf(value.exchange)
      )

    def module(value: ModuleOutcome): ujson.Obj = value match
      case ModuleOutcome.Observed(run) =>
        val legacy = run.observation.answers.exists(answer => legacyForm(answer.serverBody))
        val judged = run.verdict.failing.map(_ -> Option.empty[Accepted]) ++
          run.verdict.accepted.map(acceptance => acceptance.finding -> Some(acceptance.entry))
        ujson.Obj(
          "path" -> run.module.path,
          "observed" -> true,
          "findings" -> ujson.Arr.from(
            sortedBy(judged.map((found, entry) => finding(found, entry, legacy)))(
              "kind",
              "label",
              "path",
              "state",
              "reader",
              "detail"
            )
          ),
          "refusals" -> ujson.Arr.from(
            sortedBy(run.observation.refusals.map(refusal))("reader", "shape", "code")
          )
        )
      case ModuleOutcome.NotObserved(path, failed, reason, sent) =>
        ujson.Obj(
          "path" -> path,
          "observed" -> false,
          "layer" -> layer(failed),
          "reason" -> text(reason),
          "exchange" -> exchangeOf(sent),
          "findings" -> ujson.Arr(),
          "refusals" -> ujson.Arr()
        )

    private def finding(value: Finding, entry: Option[Accepted], legacy: Boolean): ujson.Obj =
      val (label, path, state, reader) = value match
        case f: Finding.PlainOmitted =>
          (Some(f.label), Some(f.path.show), Some(f.state.name), Some(f.reader.toString))
        case f: Finding.OptionNeverAbsent => (Some(f.label), Some(f.path.show), None, None)
        case f: Finding.NeverSent         => (Some(f.label), Some(f.path.show), None, None)
        case f: Finding.GateMismatch      => (Some(f.label), Some(f.path.show), None, None)
        case f: Finding.DecodeFailed      => (Some(f.label), None, None, None)
        case f: Finding.Unread            => (None, Some(f.path.show), None, None)
        case f: Finding.NoSample          => (Some(f.label), None, None, None)
        case f: Finding.Refused           => (None, None, None, Some(f.reader.toString))
        case _: Finding.Stale             => (None, None, None, None)
        case f: Finding.StaleRefusal      => (None, None, None, Some(f.entry.reader.toString))
      val (decodeFailed, sample, error) = value match
        case f: Finding.DecodeFailed =>
          val (sample, error) = located(f.message)
          (true, sample, Some(error))
        case _ => (false, None, None)
      ujson.Obj(
        "kind" -> value.productPrefix,
        "label" -> optional(label),
        "path" -> optional(path),
        "state" -> optional(state),
        "reader" -> optional(reader),
        "detail" -> text(Report.describe(value)),
        "legacyForm" -> (decodeFailed && legacy),
        "error" -> optional(error.map(text)),
        "sample" -> optional(sample.map(text)),
        "accepted" -> optional(entry.map(accepted => text(accepted.toString)))
      )

    private def refusal(value: Refusal): ujson.Obj =
      ujson.Obj(
        "reader" -> value.reader.toString,
        "shape" -> text(value.shape.toString),
        "code" -> value.code,
        "expected" -> OracleRefusals.entries.exists(_.matches(value))
      )

    def stale(value: Finding): ujson.Obj =
      val (module, entry, state) = value match
        case Finding.Stale(accepted) =>
          val state = accepted match
            case a: Accepted.OmissionNotSeeded => Some(a.state)
            case a: Accepted.PresenceNotSeeded => Some(a.state)
            case _                             => None
          (accepted.module, accepted.toString, state)
        case Finding.StaleRefusal(expected) => (expected.module, expected.toString, None)
        case other                          => (other.inModule, Report.describe(other), None)
      ujson.Obj(
        "kind" -> value.productPrefix,
        "module" -> module,
        "entry" -> text(entry),
        "state" -> optional(state)
      )
