package ua.org.wikimedia.mediawiki4s.apidocs

import java.nio.charset.StandardCharsets

import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}

/** What MediaWiki 1.43 to 1.47 does with a request that has a finding. */
enum Severity:

  /** The server fails the request with a validation error. */
  case Refused

  /** The server answers with a warning: it ignores the parameter, drops the value or clamps the
    * number.
    */
  case Warned

/** The bounds a caller has: MediaWiki gives a caller with the right `apihighlimits` (bots,
  * administrators) the higher ones.
  */
enum Limits:

  /** A caller without `apihighlimits`: a parameter's `lowLimit` values and its `max`. */
  case Low

  /** A caller with `apihighlimits`: a parameter's `highLimit` values and its `highMax`, where the
    * docs give them (else the lower bound).
    */
  case High

/** Why a value is out of its range (`Finding.OutOfRange`). */
enum RangeReason:

  /** A value of an integer, a limit or a namespace that is not a whole number. */
  case NotWhole

  /** A whole number below `min` or above the caller's maximum. */
  case Outside

  /** A text longer than `maxBytes` (UTF-8) or `maxChars` (code points). */
  case TooLong

/** How a multi-value reaches a single-valued parameter (`Finding.NotMulti`). */
enum MultiForm:

  /** Sent starting with U+001F (a value holding `|`, or one written so): MediaWiki 1.43 to 1.47
    * refuses it (`badvalue`, its message `notmulti`) before any other check of the value.
    */
  case Separated

  /** Several values joined by `|`: the server reads them as one value, so the request does not send
    * what it says, but it is not refused for that; the joined value is checked as one value (a
    * number or a closed enumeration then fails on its own finding).
    */
  case Joined

/** What the recorded parameters say is wrong with one parameter of a request. Each names the
  * parameter as the request sends it (`wireName`: `gsrsearch` for a generator's `srsearch`) and the
  * module whose parameter it is (`path`: `query+search`, `main`, the action's), carries the
  * parameter's `ParamDoc` (its description, its allowed values, its limits) where the docs know it,
  * and has a `severity`. A value of a secret parameter (one `ApiRequest` redacts by its name, or
  * that the docs mark sensitive) is given as `Finding.Redacted`.
  */
enum Finding:

  /** The name of the parameter as the request sends it, with any generator prefix. */
  def wireName: String

  /** The path of the module that has the parameter, or that the request's name is taken to belong
    * to.
    */
  def path: String

  /** A name that none of the request's modules has; `path` is the module the name is taken to
    * belong to (the selected module whose prefix it carries, else the action); `suggestions` are
    * the nearest wire names of those modules (at most 3, each within an edit distance of 2), the
    * nearest first. Warned: the server ignores it (`unrecognizedparams`).
    */
  case UnknownParameter(wireName: String, path: String, suggestions: Vector[String])

  /** A value the server did not recognise for a parameter that selects modules (`main`'s `action`),
    * as an error confirms it; `suggestions` are the nearest of the parameter's values (at most 3,
    * each within an edit distance of 2). Refused.
    */
  case UnknownValue(
      wireName: String,
      path: String,
      param: ParamDoc,
      value: String,
      suggestions: Vector[String]
  )

  /** Values outside a closed enumeration, in the request's order. Refused for a single-valued
    * parameter (`badvalue`); warned for a multi-valued one, from which the server drops them
    * (`unrecognizedvalues`, ApiParamValidator's `PARAM_IGNORE_UNRECOGNIZED_VALUES`).
    */
  case NotAllowed(wireName: String, path: String, param: ParamDoc, values: Vector[String])

  /** Several values, or a value in the multi-value form, for a parameter that takes one (`values`:
    * those of the request's multi-value, or its one value as sent); `form` says how it is sent.
    * Refused for `MultiForm.Separated` (U+001F first: `badvalue`), warned for `MultiForm.Joined`
    * (`a|b`, which the server reads as one value; almost surely a mistake).
    */
  case NotMulti(
      wireName: String,
      path: String,
      param: ParamDoc,
      values: Vector[String],
      form: MultiForm
  )

  /** A required parameter that is absent, or a required text that is empty. Refused: the server's
    * code is `missingparam`, or for an empty `user` or `title` parameter `baduser` or `badtitle`.
    */
  case MissingRequired(wireName: String, path: String, param: ParamDoc)

  /** More values (`count`) than the parameter takes from the caller (`limit`: `lowLimit`, or
    * `highLimit` for `Limits.High`). Refused (`toomanyvalues`).
    */
  case TooManyValues(wireName: String, path: String, param: ParamDoc, count: Int, limit: Int)

  /** A value of an integer, limit or namespace that is not a whole number or is outside `min` and
    * the caller's maximum (`max`, or `highMax` for `Limits.High`), or a text longer than `maxBytes`
    * or `maxChars`; `reason` says which.
    *
    * A whole number out of range is warned: the server clamps it (`outofrange` as a warning), since
    * the snapshots keep no `enforcerange` and are read as never enforcing it. A value that is not a
    * whole number is refused (`badinteger`); a text too long is refused (`maxbytes`, `maxchars`). A
    * namespace is one of a list: refused when single, dropped (warned) from a multi-value.
    */
  case OutOfRange(
      wireName: String,
      path: String,
      param: ParamDoc,
      value: String,
      reason: RangeReason
  )

  /** Parameters of one recorded group sent together where the group takes at most one
    * (`GroupCheck.Only`, `GroupCheck.Max`), or a `GroupCheck.Conflict`'s trigger sent with one of
    * its members; `sent` are those the request sends, in the group's order and the trigger first,
    * and `wireName` the first of them. `group` names its parameters as the request sends them (with
    * a generator's prefix). Refused (`invalidparammix`).
    */
  case Mixed(wireName: String, path: String, group: GroupDoc, sent: Vector[String])

  /** No parameter of a recorded group that needs one (`GroupCheck.Only`, `GroupCheck.Least`) and
    * none of whose parameters is itself required; `wireName` is its first member. `group` names its
    * parameters as the request sends them. Refused (`missingparam`).
    */
  case MissingGroup(wireName: String, path: String, group: GroupDoc)

  /** What the server does with the request because of this finding. */
  def severity: Severity = this match
    case UnknownParameter(_, _, _)          => Severity.Warned
    case NotAllowed(_, _, param, _)         => Explain.unrecognized(param)
    case OutOfRange(_, _, param, _, reason) => Explain.outOfRange(param, reason)
    case UnknownValue(_, _, _, _, _)        => Severity.Refused
    case MissingRequired(_, _, _)           => Severity.Refused
    case NotMulti(_, _, _, _, form)         => Explain.notMulti(form)
    case TooManyValues(_, _, _, _, _)       => Severity.Refused
    case Mixed(_, _, _, _)                  => Severity.Refused
    case MissingGroup(_, _, _)              => Severity.Refused

  /** One line for a person: the severity, the wire name, the module's path and what is wrong, with
    * the values quoted as Scala literals (control characters escaped) and each cut to a few dozen
    * characters (`Severity wireName (path): …`). Its wording is not promised.
    */
  def summary: String = s"$severity $wireName ($path): ${Finding.problem(this)}"

object Finding:

  /** The value a finding gives for a value of a secret parameter, as `ApiRequest` shows it. */
  val Redacted: String = "<redacted>"

  /** The most code points of a value a summary shows. */
  private val ShownLength = 40
  private val Cut = "…"

  private def problem(finding: Finding): String = finding match
    case UnknownParameter(_, _, suggestions)       => s"unknown parameter${nearest(suggestions)}"
    case UnknownValue(_, _, _, value, suggestions) =>
      s"unknown value ${shown(value)}${nearest(suggestions)}"
    case NotAllowed(_, _, _, values) =>
      s"not among the allowed values: ${values.map(shown).mkString(", ")}"
    case MissingRequired(_, _, _)     => "required, absent or empty"
    case NotMulti(_, _, _, values, _) =>
      s"takes one value, given a multi-value: ${values.map(shown).mkString(", ")}"
    case TooManyValues(_, _, _, count, limit) => s"$count values, at most $limit"
    case OutOfRange(_, _, _, value, reason)   =>
      val what = reason match
        case RangeReason.NotWhole => "not a whole number"
        case RangeReason.Outside  => "out of range"
        case RangeReason.TooLong  => "too long"
      s"$what: ${shown(value)}"
    case Mixed(_, _, group, sent) =>
      val members = group.members.mkString(", ")
      val conflict = group.check == GroupCheck.Conflict
      val rule =
        if conflict then s"may not go with $members" else s"at most one of $members may be sent"
      s"$rule; sent ${sent.mkString(", ")}"
    case MissingGroup(_, _, group) =>
      val some = if group.check == GroupCheck.Least then "at least one" else "one"
      s"$some of ${group.members.mkString(", ")} is required"

  private def nearest(suggestions: Vector[String]): String =
    if suggestions.isEmpty then "" else s"; nearest: ${suggestions.mkString(", ")}"

  /** A value as a Scala literal, cut to `ShownLength` code points. */
  private def shown(value: String): String =
    val points = value.codePointCount(0, value.length)
    if points <= ShownLength then Snippet.literal(value)
    else Snippet.literal(value.substring(0, value.offsetByCodePoints(0, ShownLength)) + Cut)

/** What explains an error: the findings the server refuses (`causes`) and, apart, those it only
  * warns about (`warnings`), which do not fail a request.
  */
final case class Explanation(causes: Vector[Finding], warnings: Vector[Finding]):

  def isEmpty: Boolean = causes.isEmpty && warnings.isEmpty

object Explanation:

  val Empty: Explanation = Explanation(Vector.empty, Vector.empty)

  /** The findings split by their severity, each part in their order. */
  def of(findings: Vector[Finding]): Explanation =
    val (causes, warnings) = findings.partition(_.severity == Severity.Refused)
    Explanation(causes, warnings)

/** The check of a request against the recorded parameters, before it is sent or after the wiki
  * refused it.
  *
  * A request's modules are its action, the modules the action's parameters select (`list`, `prop`,
  * `meta`; the generator, whose parameters carry its `submoduleParamPrefix`) and the main module;
  * which module takes a name follows `Query`'s rules. The check finds:
  *   - a name none of them has (`UnknownParameter`), except in a module with `dynamicParameters`;
  *     except when the action selects a module the docs do not know (an extension's), whose
  *     parameters the docs cannot tell from a mistake; and except a parameter of the format modules
  *     (`FormatParameters`), which no snapshot records;
  *   - a value outside a closed enumeration (`NotAllowed`); an internal value is one the server
  *     accepts, and an open enumeration takes any value;
  *   - several values, or a value in the multi-value form, for a single-valued parameter
  *     (`NotMulti`: refused when sent starting with U+001F, warned when joined by `|`, then checked
  *     as the one value the server reads); a multi-valued parameter's `""` or lone U+001F is read
  *     as no values;
  *   - parameters of one recorded group (`ModuleDoc.groups`, `GroupDoc.recorded`) sent together
  *     where it takes at most one, or a conflict's trigger sent with one of its members (`Mixed`),
  *     and none of a group that needs one (`MissingGroup`) unless one of them is itself required; a
  *     group that only a sum's case keeps together (not recorded) is not checked;
  *   - a required parameter absent, or a required text empty (`MissingRequired`); a templated
  *     parameter is never required here (its names are not known), nor is the token the session
  *     fills when the request names a token type (`ApiRequest.token`);
  *   - more values than the caller's limit (`TooManyValues`), unless the one value is the all
  *     specifier;
  *   - a value of an integer, a limit (`max` is accepted) or a namespace that is not a whole number
  *     or is outside `min` and the caller's maximum, and a text longer than `maxBytes` or
  *     `maxChars` where the docs give them (`OutOfRange`).
  *
  * Each finding has a `Severity`: what `ApiParamValidator` of MediaWiki 1.43 to 1.47 does with it.
  * The server refuses a request only for a `Refused` finding; the others it answers with a warning
  * (an unknown name ignored, a bad value of a multi-valued parameter dropped, a number out of range
  * clamped). `refusals` is the check before sending: the findings that would fail the request.
  *
  * The bounds are the caller's `Limits`: the forms without them are those of a caller without
  * `apihighlimits` (`Limits.Low`). Timestamps, expiries, users, titles and tags are not checked. A
  * request whose action the docs do not know is not checked at all. A finding never carries the
  * value of a secret parameter (`Finding.Redacted`).
  */
object Explain:

  /** Error codes of parameter validation in MediaWiki 1.43 to 1.47 (ParamValidator and
    * ApiParamValidator).
    *
    * Read from REL1_43 and REL1_47, which raise the same codes: the fatal failures of
    * `includes/libs/ParamValidator/ParamValidator.php` and its `TypeDef.php` and the files of
    * `TypeDef/` (`BooleanDef`, `EnumDef`, `ExpiryDef`, `FloatDef`, `IntegerDef`, `NumericDef`,
    * `StringDef`, `TimestampDef`, `UploadDef`, and 1.47's `BinaryBooleanDef`, whose one code is
    * `BooleanDef`'s `badbool`); those of MediaWiki's own type definitions
    * (`includes/ParamValidator/TypeDef/`: `ArrayDef`, `TagsDef`, `TitleDef`, `UserDef`) that
    * `ApiParamValidator.php` registers (`includes/api/Validator/` in 1.43,
    * `includes/Api/Validator/` in 1.47), which passes each failure's code on as the API's error
    * code. `ExpiryDef`'s duration failure has no code of its own, so its code is the message key.
    * The non-fatal failures (warnings: `unrecognizedvalues`, `deprecated-value`,
    * `param-deprecated`, `param-sensitive`, `unclearnowtimestamp`) never fail a request and are
    * left out. `paramempty` (the code of MediaWiki before ParamValidator) and `notmulti` (the
    * message of a U+001F value of a single-valued parameter, sent as `badvalue` in 1.43 to 1.47)
    * are kept for older wikis and callers.
    */
  val ValidationCodes: Set[String] = Set(
    // ParamValidator.php
    "missingparam",
    "badvalue",
    "toomanyvalues",
    "multivalue-must-be-array",
    // TypeDef.php and the files of TypeDef/
    "needstring",
    "badbool",
    "badbool-type",
    "badexpiry",
    "badexpiry-past",
    "paramvalidator-badexpiry-duration",
    "badfloat",
    "badfloat-type",
    "badfloat-notfinite",
    "badinteger",
    "badinteger-type",
    "badinteger-fraction",
    "outofrange",
    "maxbytes",
    "maxchars",
    "badtimestamp",
    "badupload",
    // MediaWiki's type definitions, registered by ApiParamValidator.php
    "notarray",
    "schema-validation-failed",
    "badtags",
    "badtitle",
    "missingtitle",
    "baduser",
    // older names
    "paramempty",
    "notmulti",
    // ApiBase.php's requireOnlyOneParameter, requireMaxOneParameter and requireNoConflict (a
    // group's members mixed; those that ask for one when none is sent give `missingparam`)
    "invalidparammix"
  )

  /** The prefix of ApiMain's codes for an unknown action or format (`unknown_action`). */
  private val UnknownPrefix = "unknown_"

  private val MaxSuggestions = 3
  private val MaxDistance = 2

  /** The value of a limit that asks for the most the caller may have. */
  private val LimitMax = "max"

  /** IntegerDef's whole number (`/^[+-]?\d+$/D`, ASCII digits). */
  private val WholeNumber = "[+-]?[0-9]+".r

  /** The parameters of MediaWiki 1.47's format modules, which no snapshot records (a format module
    * is never generated): `ApiFormatJson`'s `callback`, `utf8`, `ascii` and `formatversion`,
    * `ApiFormatXml`'s `includexmlnamespace`, and `ApiFormatBase`'s `wrappedhtml` of the HTML
    * formats. A name of these that no module of the request has is not checked, whatever `format`
    * is (the pipeline sends `json`). `ApiFormatXml`'s `xslt`, which 1.35 to 1.45 take, is not among
    * them: 1.46 and 1.47 ignore it with a warning, so it is an unknown name here. `ApiFormatPhp`
    * (up to 1.46) took only `formatversion`, which `ApiFormatJson` still takes.
    */
  val FormatParameters: Set[String] =
    Set("callback", "utf8", "ascii", "formatversion", "includexmlnamespace", "wrappedhtml")

  /** The code ApiMain's validation of `action` gives for an action it does not know. */
  private val BadValue = "badvalue"

  /** What the recorded parameters say is wrong with the request; empty for a request they accept.
    * See `Explain`.
    */
  def check(request: ApiRequest, docs: ApiDocs): Vector[Finding] =
    check(request, docs, Limits.Low)

  /** What the recorded parameters say is wrong with the request for a caller with these limits;
    * empty for a request they accept. See `Explain`.
    */
  def check(request: ApiRequest, docs: ApiDocs, limits: Limits): Vector[Finding] =
    val pairs =
      RequestParams.lastValues(request.params.filterNot((name, _) => name == Layout.ActionName))
    val layout = Layout(Some(request.action), pairs.map((n, v) => n -> wire(v)), docs)
    layout.action.fold(Vector.empty[Finding]) { actionOwner =>
      val owners = (actionOwner +: layout.selected) ++ layout.main.toVector
      val unknownSelected = selectsUnknown(pairs, actionOwner, layout)
      val byName = for
        (name, value) <- pairs
        owner <- layout.ownerOf(name).toVector
        finding <- owner.lookup(name) match
          case Some(found) => valueFindings(Named(name, owner, found.doc), value, limits)
          case None if unchecked(owner, name) || unknownSelected => Vector.empty
          case None                                              =>
            Vector(
              Finding.UnknownParameter(name, owner.module.path, suggestions(name, owners))
            )
      yield finding
      val present = pairs.map((name, _) => name).toSet
      val missing = for
        owner <- owners
        doc <- owner.module.parameters
        wireName = owner.prefix + doc.wireName
        if doc.required && doc.templateVars.isEmpty && !present(wireName)
        if !(doc.role == ParamRole.Session && request.token.isDefined)
      yield Finding.MissingRequired(wireName, owner.module.path, doc)
      byName ++ missing ++ owners.flatMap(groupFindings(_, present))
    }

  /** The findings of the recorded groups of a module of the request; `present` are the names the
    * request sends.
    */
  private def groupFindings(owner: Owner, present: Set[String]): Vector[Finding] =
    val path = owner.module.path
    def named(name: String) = owner.prefix + name
    owner.module.groups.filter(_.recorded).flatMap { recorded =>
      val group = recorded.copy(
        members = recorded.members.map(named),
        trigger = recorded.trigger.map(named)
      )
      val sent = group.members.filter(present)
      val required = recorded.members.exists(m => owner.module.parameter(m).exists(_.required))
      group.check match
        case GroupCheck.Only | GroupCheck.Max if sent.size > 1 =>
          Vector(Finding.Mixed(sent.head, path, group, sent))
        case GroupCheck.Only | GroupCheck.Least if sent.isEmpty && !required =>
          group.members.headOption.toVector.map(Finding.MissingGroup(_, path, group))
        case GroupCheck.Conflict =>
          group.trigger.filter(present).filter(_ => sent.nonEmpty).toVector.map { trigger =>
            Finding.Mixed(trigger, path, group, trigger +: sent)
          }
        case _ => Vector.empty
    }

  /** The check before sending: the findings for which the server would refuse the request. */
  def refusals(request: ApiRequest, docs: ApiDocs): Vector[Finding] =
    refusals(request, docs, Limits.Low)

  /** The check before sending for a caller with these limits. */
  def refusals(request: ApiRequest, docs: ApiDocs, limits: Limits): Vector[Finding] =
    check(request, docs, limits).filter(_.severity == Severity.Refused)

  /** The findings of the request when the error is one of parameter validation: its code, or the
    * code of one of its other messages, is in `ValidationCodes` or starts with `unknown_`; else
    * none. The refused findings are the likely causes, the warned ones are listed apart.
    *
    * An action the docs do not know, for an `unknown_` code or a `badvalue` of the module `main`,
    * is explained as an `UnknownValue` of `main`'s `action`, with the nearest actions. The error's
    * text is never read.
    */
  def apply(error: ApiError, request: ApiRequest, docs: ApiDocs): Explanation =
    apply(error, request, docs, Limits.Low)

  /** The findings of the request for a caller with these limits when the error is one of parameter
    * validation; see the form without limits.
    */
  def apply(error: ApiError, request: ApiRequest, docs: ApiDocs, limits: Limits): Explanation =
    val messages = (error.code -> error.module) +: error.others.map(m => m.code -> m.module)
    val codes = messages.map((code, _) => code)
    if !codes.exists(code => ValidationCodes(code) || code.startsWith(UnknownPrefix)) then
      Explanation.Empty
    else
      val aboutAction = messages.exists { (code, module) =>
        code.startsWith(UnknownPrefix) || (code == BadValue && module.contains(Layout.MainPath))
      }
      val unknownAction = Option
        .when(aboutAction && Layout(Some(request.action), Vector.empty, docs).action.isEmpty)(())
        .flatMap(_ => unknownValue(Layout.MainPath, Layout.ActionName, request.action, docs))
      unknownAction.fold(Explanation.of(check(request, docs, limits))) { finding =>
        Explanation(Vector(finding), Vector.empty)
      }

  /** A value of a module's parameter that the server did not know, with the nearest of the
    * parameter's values (internal ones included).
    */
  private def unknownValue(
      path: String,
      wireName: String,
      value: String,
      docs: ApiDocs
  ): Option[Finding] =
    for
      module <- docs.module(path)
      param <- module.parameter(wireName)
    yield
      val known = param.enumeration.toVector.flatMap(e => e.values.map(_.wire) ++ e.internalValues)
      Finding.UnknownValue(wireName, path, param, value, nearest(value, known))

  /** Severity of a value outside a closed enumeration: dropped from a multi-value, else refused. */
  private[apidocs] def unrecognized(param: ParamDoc): Severity =
    if param.multi then Severity.Warned else Severity.Refused

  /** Severity of a `NotMulti`: refused in the U+001F form, warned when joined by `|`. */
  private[apidocs] def notMulti(form: MultiForm): Severity = form match
    case MultiForm.Separated => Severity.Refused
    case MultiForm.Joined    => Severity.Warned

  /** Severity of an `OutOfRange`; see `Finding.OutOfRange`. */
  private[apidocs] def outOfRange(param: ParamDoc, reason: RangeReason): Severity =
    (param.kind, reason) match
      case (ParamKind.Namespace, _)                                   => unrecognized(param)
      case (ParamKind.Integer | ParamKind.Limit, RangeReason.Outside) => Severity.Warned
      case _                                                          => Severity.Refused

  /** A name no module of the request has that is still not reported: a dynamic module's or a format
    * module's.
    */
  private def unchecked(owner: Owner, name: String): Boolean =
    owner.module.dynamicParameters || FormatParameters(name)

  private def wire(value: ParamValue): String = Wire.of(value).getOrElse("")

  /** Whether a parameter of the action that selects submodules names one the docs do not know.
    * (`main`'s `format` selects a format module, whose parameters `FormatParameters` names.)
    */
  private def selectsUnknown(
      pairs: Vector[(String, ParamValue)],
      action: Owner,
      layout: Layout
  ): Boolean =
    val selecting = action.module.parameters.filter(_.submodules)
    pairs.exists { (name, value) =>
      selecting.filter(_.wireName == name).exists { doc =>
        valuesOf(doc, value).exists { selected =>
          !layout.selected
            .exists(o => o.selectedBy.contains(doc.wireName) && o.module.name == selected)
        }
      }
    }

  /** The values as MediaWiki reads them: a multi-valued parameter's wire form split (none for `""`
    * or a lone U+001F), else the one value. A multi-value the pipeline refuses to encode (one with
    * U+001F) keeps its values.
    */
  private def valuesOf(doc: ParamDoc, value: ParamValue): Vector[String] =
    if !doc.multi then Vector(wire(value))
    else
      Wire.of(value).map(Wire.split).getOrElse {
        value match
          case ParamValue.Multi(values) => values.toVector
          case _                        => Vector.empty
      }

  /** A value given in the multi-value form, with how it is sent: `Separated` when its wire form
    * starts with U+001F (a multi-value's own values, else the value as sent), `Joined` for a
    * multi-value of more than one value sent joined by `|`; `None` for one value.
    */
  private def multiForm(value: ParamValue): Option[(Vector[String], MultiForm)] =
    val marked = wire(value).headOption.contains(Wire.Separator)
    value match
      case ParamValue.Multi(values) if marked => Some(values.toVector -> MultiForm.Separated)
      case other if marked                    => Some(Vector(wire(other)) -> MultiForm.Separated)
      case ParamValue.Multi(values) if values.size > 1 => Some(values.toVector -> MultiForm.Joined)
      case _                                           => None

  /** A parameter of a request: its name as sent, the module that has it and its doc. */
  private final case class Named(wireName: String, owner: Owner, doc: ParamDoc):

    def path: String = owner.module.path

    /** A value as a finding gives it: `Finding.Redacted` for a secret parameter. */
    def shown(value: String): String =
      if RequestParams.secret(wireName, Some(doc)) then Finding.Redacted else value

  private def valueFindings(named: Named, value: ParamValue, limits: Limits): Vector[Finding] =
    val doc = named.doc
    val values = valuesOf(doc, value)
    val all = doc.allSpecifier.exists(all => values == Vector(all))
    val notMulti = multiForm(value).filterNot(_ => doc.multi).toVector.map { (sent, form) =>
      Finding.NotMulti(named.wireName, named.path, doc, sent.map(named.shown), form)
    }
    if all then Vector.empty
    // MediaWiki refuses the U+001F form before any other check of the value.
    else if notMulti.exists(_.severity == Severity.Refused) then notMulti
    else
      val limit = limits match
        case Limits.Low  => doc.lowLimit
        case Limits.High => doc.highLimit.orElse(doc.lowLimit)
      val count = limit.filter(limit => doc.multi && values.size > limit).toVector.map { limit =>
        Finding.TooManyValues(named.wireName, named.path, doc, values.size, limit)
      }
      notMulti ++ count ++ kindFindings(named, values, limits)

  private def kindFindings(named: Named, values: Vector[String], limits: Limits): Vector[Finding] =
    val doc = named.doc
    def outOfRange(value: String, reason: RangeReason) =
      Finding.OutOfRange(named.wireName, named.path, doc, named.shown(value), reason)
    def numbers(accepted: String => Boolean) = values.flatMap { value =>
      if accepted(value) then None
      else if !whole(value) then Some(outOfRange(value, RangeReason.NotWhole))
      else Option.when(!inRange(doc, value, limits))(outOfRange(value, RangeReason.Outside))
    }
    doc.kind match
      case ParamKind.Enumeration =>
        val notAllowed = doc.enumeration.filterNot(_.open).toVector.flatMap { e =>
          val allowed = e.values.map(_.wire).toSet ++ e.internalValues
          Option(values.filterNot(allowed)).filter(_.nonEmpty)
        }
        notAllowed.map(bad =>
          Finding.NotAllowed(named.wireName, named.path, doc, bad.map(named.shown))
        )
      case ParamKind.Integer | ParamKind.Namespace => numbers(_ => false)
      case ParamKind.Limit                         => numbers(_ == LimitMax)
      case ParamKind.Text(_) if doc.required && !doc.multi && values.forall(_.isEmpty) =>
        Vector(Finding.MissingRequired(named.wireName, named.path, doc))
      case ParamKind.Text(_) =>
        values.filterNot(fits(doc, _)).map(outOfRange(_, RangeReason.TooLong))
      case _ => Vector.empty

  /** A whole number within `min` and the caller's maximum, where the docs give them. */
  private def inRange(doc: ParamDoc, value: String, limits: Limits): Boolean =
    val max = limits match
      case Limits.Low  => doc.max
      case Limits.High => doc.highMax.orElse(doc.max)
    whole(value) && {
      val n = BigInt(value.stripPrefix("+"))
      doc.min.forall(n >= _) && max.forall(n <= _)
    }

  /** IntegerDef's whole number. */
  private def whole(value: String): Boolean = WholeNumber.matches(value)

  /** A text within `maxBytes` (UTF-8) and `maxChars` (code points), where the docs give them. */
  private def fits(doc: ParamDoc, value: String): Boolean =
    doc.maxBytes.forall(value.getBytes(StandardCharsets.UTF_8).length <= _) &&
      doc.maxChars.forall(value.codePointCount(0, value.length) <= _)

  /** The wire names of the request's modules nearest to a name: within `MaxDistance`, the nearest
    * first (ties in the modules' order), at most `MaxSuggestions`.
    */
  private def suggestions(name: String, owners: Vector[Owner]): Vector[String] =
    nearest(
      name,
      owners.flatMap(o =>
        o.module.parameters.filter(_.templateVars.isEmpty).map(o.prefix + _.wireName)
      )
    )

  /** The candidates nearest to a name: within `MaxDistance`, the nearest first (ties in the
    * candidates' order), at most `MaxSuggestions`.
    */
  private def nearest(name: String, candidates: Vector[String]): Vector[String] =
    candidates.distinct
      .map(candidate => candidate -> distance(name, candidate))
      .filter((_, d) => d <= MaxDistance)
      .sortBy((_, d) => d)
      .take(MaxSuggestions)
      .map((candidate, _) => candidate)

  /** The Levenshtein distance between two names. */
  private def distance(a: String, b: String): Int =
    val first = Vector.range(0, b.length + 1)
    a.indices
      .foldLeft(first) { (previous, i) =>
        b.indices.foldLeft(Vector(i + 1)) { (row, j) =>
          val substitution = previous(j) + (if a.charAt(i) == b.charAt(j) then 0 else 1)
          row :+ Vector(previous(j + 1) + 1, row(j) + 1, substitution).min
        }
      }
      .last
