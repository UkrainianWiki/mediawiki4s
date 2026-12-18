package ua.org.wikimedia.mediawiki4s.codegen

/** The layers' JSON of a version scan, built by hand in the shapes `request-diff.json`,
  * `request-probe.json` and `response.json` have, for the specs of `ScanTiers` and `ScanReport`.
  */
object ScanFixtures:

  private def optional(value: Option[String]): ujson.Value = value.fold(ujson.Null)(ujson.Str(_))

  private def strings(values: Vector[String]): ujson.Arr = ujson.Arr.from(values.map(ujson.Str(_)))

  // request-diff.json

  def mark(
      kind: String,
      module: String,
      parameter: Option[String] = None,
      value: Option[String] = None,
      labels: Vector[String] = Vector.empty,
      detail: String = "a detail"
  ): ujson.Obj =
    ujson.Obj(
      "kind" -> kind,
      "module" -> module,
      "parameter" -> optional(parameter),
      "value" -> optional(value),
      "labels" -> strings(labels),
      "detail" -> detail
    )

  def change(
      kind: String,
      parameter: Option[String] = None,
      base: Option[String] = None,
      scanned: Option[String] = None
  ): ujson.Obj =
    ujson.Obj(
      "kind" -> kind,
      "parameter" -> optional(parameter),
      "base" -> optional(base),
      "scanned" -> optional(scanned)
    )

  def diffJson(
      version: String,
      library: Vector[ujson.Obj] = Vector.empty,
      failures: Vector[(String, String)] = Vector.empty,
      added: Vector[String] = Vector.empty,
      removed: Vector[String] = Vector.empty,
      changed: Vector[(String, Vector[ujson.Obj])] = Vector.empty
  ): ujson.Obj =
    ujson.Obj(
      "version" -> version,
      "mediawiki" -> s"$version.1",
      "failures" -> ujson.Arr.from(
        failures.map((what, message) => ujson.Obj("what" -> what, "message" -> message))
      ),
      "unreadable" -> ujson.Arr(),
      "added" -> strings(added),
      "removed" -> strings(removed),
      "changed" -> ujson.Arr.from(
        changed.map((path, changes) =>
          ujson.Obj("path" -> path, "changes" -> ujson.Arr.from(changes))
        )
      ),
      "library" -> ujson.Arr.from(library)
    )

  // request-probe.json

  def result(
      module: String,
      label: String,
      outcome: String,
      codes: Vector[String] = Vector.empty,
      legacy: Vector[(String, String)] = Vector.empty,
      detail: Option[String] = None,
      form: String = "main"
  ): ujson.Obj =
    ujson.Obj(
      "module" -> module,
      "label" -> label,
      "form" -> form,
      "outcome" -> outcome,
      "codes" -> strings(codes),
      "legacyWarnings" -> ujson.Arr.from(
        legacy.map((m, text) => ujson.Obj("module" -> m, "text" -> text))
      ),
      "detail" -> optional(detail)
    )

  def probeJson(version: String, results: ujson.Obj*): ujson.Obj =
    ujson.Obj(
      "version" -> version,
      "mediawiki" -> s"$version.1",
      "results" -> ujson.Arr.from(results)
    )

  // response.json

  def exchange(params: (String, String)*): ujson.Obj =
    ujson.Obj(
      "method" -> "POST",
      "params" -> ujson.Arr.from(params.map((name, value) => ujson.Arr(name, value))),
      "status" -> 200,
      "body" -> "{\"secret-body\":true}"
    )

  def blockedJson(layer: String, step: String, code: Option[String]): ujson.Obj =
    ujson.Obj(
      "layer" -> layer,
      "step" -> step,
      "code" -> optional(code),
      "detail" -> s"ApiError: ${code.getOrElse("none")}",
      "exchange" -> exchange("action" -> "login", "lgname" -> "ExampleOracle")
    )

  def gap(
      state: String,
      layer: String,
      code: Option[String] = None,
      action: String = "edit"
  ): ujson.Obj =
    ujson.Obj(
      "states" -> strings(Vector(state)),
      "step" -> state,
      "layer" -> layer,
      "code" -> optional(code),
      "detail" -> s"a failure of $state",
      "exchange" -> exchange("action" -> action, "title" -> "Oracle {run}/Ordinary")
    )

  def finding(
      kind: String,
      label: String,
      accepted: Option[String] = None,
      legacyForm: Boolean = false
  ): ujson.Obj =
    ujson.Obj(
      "kind" -> kind,
      "label" -> label,
      "path" -> s"query.pages[].$label",
      "state" -> ujson.Null,
      "reader" -> ujson.Null,
      "detail" -> s"$kind of $label",
      "legacyForm" -> legacyForm,
      "accepted" -> optional(accepted)
    )

  def refusal(reader: String, code: String, expected: Boolean = false): ujson.Obj =
    ujson.Obj("reader" -> reader, "shape" -> "AllValues", "code" -> code, "expected" -> expected)

  /** An observed module: its findings, and its refusals through `copy`. */
  final case class Observed(
      path: String,
      findings: Vector[ujson.Obj],
      refusals: Vector[ujson.Obj]
  ):
    def json: ujson.Obj =
      ujson.Obj(
        "path" -> path,
        "observed" -> true,
        "findings" -> ujson.Arr.from(findings),
        "refusals" -> ujson.Arr.from(refusals)
      )

  def observed(path: String, findings: ujson.Obj*): Observed =
    Observed(path, findings.toVector, Vector.empty)

  def notObserved(path: String): ujson.Obj =
    ujson.Obj(
      "path" -> path,
      "observed" -> false,
      "layer" -> "seeding",
      "reason" -> "IllegalStateException: no target in state ordinary page",
      "exchange" -> ujson.Null,
      "findings" -> ujson.Arr(),
      "refusals" -> ujson.Arr()
    )

  def staleJson(kind: String, module: String): ujson.Obj =
    ujson.Obj(
      "kind" -> kind,
      "module" -> module,
      "entry" -> s"OmissionNotSeeded($module,touched)",
      "state" -> "deleted page"
    )

  def responseJson(
      version: String,
      blocked: Option[ujson.Obj] = None,
      gaps: Vector[ujson.Obj] = Vector.empty,
      modules: Vector[Observed | ujson.Obj] = Vector.empty,
      stale: Vector[ujson.Obj] = Vector.empty,
      stateGaps: Vector[String] = Vector.empty
  ): ujson.Obj =
    ujson.Obj(
      "version" -> version,
      "mediawiki" -> s"$version.1",
      "blocked" -> blocked.getOrElse(ujson.Null),
      "gaps" -> ujson.Arr.from(gaps),
      "modules" -> ujson.Arr.from(modules.map {
        case o: Observed  => o.json
        case j: ujson.Obj => j
      }),
      "stale" -> ujson.Arr.from(stale),
      "stateGaps" -> strings(stateGaps)
    )

  /** A rating of `tier` whose kind and detail tell it apart from others. */
  def rating(tier: Option[Tier], detail: String = "a detail"): Rating =
    Rating(tier, "kind", Some("query+info"), detail)
