package ua.org.wikimedia.mediawiki4s.cli.mwx

import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.apidocs.Explain
import ua.org.wikimedia.mediawiki4s.apidocs.Finding
import ua.org.wikimedia.mediawiki4s.apidocs.Limits
import ua.org.wikimedia.mediawiki4s.apidocs.Severity
import ua.org.wikimedia.mediawiki4s.session.UserInfo

/** What the tool says of a request against the recorded parameters: before sending (`--explain`,
  * `--check`) and after the wiki refused it. Each line is a finding's summary (its severity, wire
  * name, module and problem; a secret's value as `<redacted>`) or a hint of [[Hints]].
  */
private[mediawiki4s] object Diagnose:

  /** The limits a request is checked with: the high ones with `--high-limits`, or for a logged-in
    * `user` whose multi-value limit is the high one (`apihighlimits`).
    */
  def limits(highLimits: Boolean, user: Option[UserInfo]): Limits =
    if highLimits || user.exists(_.multiValueLimit == UserInfo.HighMultiValueLimit) then Limits.High
    else Limits.Low

  /** Every finding of the request, one summary per line; none for a request the recorded parameters
    * accept.
    */
  def before(request: ApiRequest, facts: Facts, limits: Limits): Vector[String] =
    findings(request, facts, limits).map(_.summary)

  /** The findings of the request against the recorded parameters, as [[before]] shows them. */
  def findings(request: ApiRequest, facts: Facts, limits: Limits): Vector[Finding] =
    Explain.check(request, facts.docs, limits)

  /** Whether the wiki would refuse the request: a finding of it is `Refused`. */
  def refused(request: ApiRequest, facts: Facts, limits: Limits): Boolean =
    refused(findings(request, facts, limits))

  /** Whether one of the findings is `Refused`. */
  def refused(findings: Vector[Finding]): Boolean = findings.exists(_.severity == Severity.Refused)

  /** Why the wiki refused the request with `error`: the refused findings when it is a validation
    * error they explain; else the findings it only warns of (a module that enforces a range the
    * docs read as clamped refuses what they call a warning), then the hint of its first code that
    * has one (the main code, then the others').
    */
  def after(error: ApiError, request: ApiRequest, facts: Facts, limits: Limits): Vector[String] =
    val explanation = Explain(error, request, facts.docs, limits)
    if explanation.causes.nonEmpty then explanation.causes.map(_.summary)
    else explanation.warnings.map(_.summary) ++ hint(error)

  /** The hint of the first code of `error` that has one, the main code first; for an error of a
    * request the tool did not build (a login, the token's fetch), which no finding can explain.
    */
  def hint(error: ApiError): Vector[String] =
    (error.code +: error.others.map(_.code)).iterator.flatMap(Hints.forCode).nextOption().toVector
