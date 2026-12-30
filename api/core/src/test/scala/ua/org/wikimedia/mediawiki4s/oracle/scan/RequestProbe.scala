package ua.org.wikimedia.mediawiki4s.oracle.scan

import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.DecodeError
import ua.org.wikimedia.mediawiki4s.HttpError
import ua.org.wikimedia.mediawiki4s.RetriesExhausted
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.WikiError
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.RetryPolicy
import ua.org.wikimedia.mediawiki4s.oracle.ClaimUnit

/** What a wiki did with one binding's request. */
enum ProbeOutcome:
  /** Answered without a warning. */
  case Accepted

  /** Answered with warnings: the codes of a `warnings` array, or the texts of an older answer's
    * `warnings` object (before MediaWiki 1.29, which has no `errorformat`), which carry no code.
    */
  case Warned(codes: Vector[String], legacy: Vector[LegacyWarning])

  /** Refused: the error's code, then those of its `others`. */
  case Refused(codes: Vector[String])

  /** An answer the pipeline could not read: the HTTP status, or the `DecodeError`'s detail; never
    * the body.
    */
  case Unreadable(detail: String)

/** One module's text in an older answer's `warnings` object. */
final case class LegacyWarning(module: String, text: String)

/** Sends the bindings' read requests to a scanned version and records what came back. */
object RequestProbe:

  private val WarningsKey = "warnings"

  /** Where an older warning's text sits under its module: `warnings` with `formatversion=2`, `*`
    * with the first format.
    */
  private val LegacyTextKeys = Vector("warnings", "*")

  /** The probe's configuration: [[ScanTarget.config]] with one attempt, so that each request is
    * sent once and a refusal the pipeline would retry is recorded as it came.
    */
  def config(endpoint: Uri): WikiConfig =
    ScanTarget.config(endpoint).copy(retry = RetryPolicy(maxAttempts = 1))

  /** The warnings of an answer whose `warnings` is an object keyed by module (MediaWiki before
    * 1.29): per module its `warnings` or `*` text, or the module's value as JSON (redacted) when it
    * has neither. None for an answer whose `warnings` is an array or absent.
    */
  def legacyWarnings(body: ujson.Value): Vector[LegacyWarning] =
    body.objOpt.flatMap(_.get(WarningsKey)) match
      case Some(ujson.Obj(modules)) =>
        modules.toVector.map((module, value) => LegacyWarning(module, textOf(value)))
      case _ => Vector.empty

  private def textOf(value: ujson.Value): String =
    val text = value match
      case ujson.Obj(fields) =>
        (for
          key <- LegacyTextKeys.iterator
          value <- fields.get(key)
          text <- value.strOpt
        yield text).nextOption()
      case ujson.Str(s) => Some(s)
      case _            => None
    text.getOrElse(ujson.write(Evidence.redact(value)))

  /** The outcome of one request: an answer is accepted or warned (a `warnings` array by its codes,
    * a `warnings` object by its texts); an `ApiError` is refused with its code and its `others`'; a
    * `HttpError` or a `DecodeError` is unreadable, by its status or its detail. A refusal the
    * pipeline gave up on is its last failure's outcome.
    */
  def outcome(attempt: Either[Throwable, ApiResponse]): ProbeOutcome = attempt match
    case Right(response) =>
      val codes = response.warnings.map(_.code).toVector
      val legacy = legacyWarnings(response.body)
      if codes.isEmpty && legacy.isEmpty then ProbeOutcome.Accepted
      else ProbeOutcome.Warned(codes, legacy)
    case Left(error: ApiError) =>
      ProbeOutcome.Refused((error.code :: error.others.map(_.code)).toVector)
    case Left(error: HttpError)          => ProbeOutcome.Unreadable(s"HTTP ${error.status}")
    case Left(error: DecodeError)        => ProbeOutcome.Unreadable(error.detail)
    case Left(RetriesExhausted(_, last)) => outcome(Left(last))
    case Left(other)                     => ProbeOutcome.Unreadable(other.getClass.getSimpleName)

  /** Whether the failure is the wiki's answer, rather than a transport failure (no answer). */
  private def answered(failure: Throwable): Boolean = failure match
    case RetriesExhausted(_, last) => answered(last)
    case _: WikiError              => true
    case _                         => false

  /** Sends each unit's request once, as it is (no login, no continuation), and gives its outcome. A
    * failure without an answer (the container is not there) ends the probe, so that nothing is
    * recorded of a wiki that never answered.
    */
  def probe(wiki: Wiki[Identity], requests: Vector[ClaimUnit]): Vector[(ClaimUnit, ProbeOutcome)] =
    requests.map { unit =>
      val attempt =
        try Right(wiki.request(unit.request))
        catch case failure: WikiError if answered(failure) => Left(failure)
      unit -> outcome(attempt)
    }

  /** The order of the results and of the export's requests: module, then form, then label. */
  val UnitOrder: Ordering[ClaimUnit] = Ordering.by(unit => (unit.module, unit.form, unit.label))

  /** The name of an outcome in `request-probe.json`. */
  def kind(outcome: ProbeOutcome): String = outcome match
    case ProbeOutcome.Accepted      => "accepted"
    case _: ProbeOutcome.Warned     => "warned"
    case _: ProbeOutcome.Refused    => "refused"
    case _: ProbeOutcome.Unreadable => "unreadable"

  /** `request-probe.json`: the version, the wiki's reported version and one result per unit, sorted
    * by module, form and label.
    */
  def json(
      version: String,
      mediawiki: String,
      results: Vector[(ClaimUnit, ProbeOutcome)]
  ): ujson.Obj =
    ujson.Obj(
      "version" -> version,
      "mediawiki" -> mediawiki,
      "results" -> ujson.Arr.from(
        results
          .sortBy((unit, _) => unit)(using UnitOrder)
          .map((unit, result) => entry(unit, result))
      )
    )

  /** An outcome's codes, legacy warnings and detail, as one result writes them. */
  private final case class Parts(
      codes: Vector[String],
      legacy: Vector[LegacyWarning],
      detail: Option[String]
  )

  private def parts(result: ProbeOutcome): Parts = result match
    case ProbeOutcome.Accepted              => Parts(Vector.empty, Vector.empty, None)
    case ProbeOutcome.Warned(codes, legacy) => Parts(codes, legacy, None)
    case ProbeOutcome.Refused(codes)        => Parts(codes, Vector.empty, None)
    case ProbeOutcome.Unreadable(detail)    => Parts(Vector.empty, Vector.empty, Some(detail))

  private def entry(unit: ClaimUnit, result: ProbeOutcome): ujson.Obj =
    val written = parts(result)
    ujson.Obj(
      "module" -> unit.module,
      "label" -> unit.label,
      "form" -> unit.form,
      "outcome" -> kind(result),
      "codes" -> ujson.Arr.from(written.codes.map(ujson.Str(_))),
      "legacyWarnings" -> ujson.Arr.from(
        written.legacy.map(w => ujson.Obj("module" -> w.module, "text" -> w.text))
      ),
      "detail" -> written.detail.fold[ujson.Value](ujson.Null)(ujson.Str(_))
    )
