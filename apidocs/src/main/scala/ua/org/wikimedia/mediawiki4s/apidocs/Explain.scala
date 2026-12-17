package ua.org.wikimedia.mediawiki4s.apidocs

import java.nio.charset.StandardCharsets

import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue

/** What MediaWiki 1.43 does with a request that has a finding. */
enum Severity:

  /** The server fails the request with a validation error. */
  case Refused

  /** The server answers with a warning: it ignores the parameter, drops the value or clamps the
    * number.
    */
  case Warned

/** What the recorded parameters say is wrong with one parameter of a request. Each carries the
  * parameter's `ParamDoc` (its description, its allowed values, its limits) where the docs know it,
  * and has a `severity`.
  */
enum Finding:

  /** A name that none of the request's modules has; `suggestions` are the nearest wire names of
    * those modules (at most 3, each within an edit distance of 2), the nearest first. Warned: the
    * server ignores it (`unrecognizedparams`).
    */
  case UnknownParameter(wireName: String, suggestions: Vector[String])

  /** A value the server did not recognise for a parameter that selects modules (`main`'s `action`),
    * as an error confirms it; `suggestions` are the nearest of the parameter's values (at most 3,
    * each within an edit distance of 2). Refused.
    */
  case UnknownValue(param: ParamDoc, value: String, suggestions: Vector[String])

  /** Values outside a closed enumeration, in the request's order. Refused for a single-valued
    * parameter (`badvalue`); warned for a multi-valued one, from which the server drops them
    * (`unrecognizedvalues`, ApiParamValidator's `PARAM_IGNORE_UNRECOGNIZED_VALUES`).
    */
  case NotAllowed(param: ParamDoc, values: Vector[String])

  /** A required parameter that is absent, or a required text that is empty. Refused: the server's
    * code is `missingparam`, or for an empty `user` or `title` parameter `baduser` or `badtitle`.
    */
  case MissingRequired(param: ParamDoc)

  /** More values (`count`) than the parameter takes; `limit` is `lowLimit` (`highLimit` is for a
    * caller with `apihighlimits`). Refused (`toomanyvalues`).
    */
  case TooManyValues(param: ParamDoc, count: Int, limit: Int)

  /** A value of an integer, limit or namespace that is not a whole number, a number below `min` or
    * above `max` (`highMax` is for a caller with `apihighlimits`), or a text longer than `maxBytes`
    * or `maxChars`.
    *
    * A whole number out of range is warned: the server clamps it (`outofrange` as a warning), since
    * the snapshots keep no `enforcerange` and are read as never enforcing it. A value that is not a
    * whole number is refused (`badinteger`), except in a multi-valued namespace, from which the
    * server drops it; a text too long is refused (`maxbytes`, `maxchars`).
    */
  case OutOfRange(param: ParamDoc, value: String)

  /** What the server does with the request because of this finding. */
  def severity: Severity = this match
    case UnknownParameter(_, _)   => Severity.Warned
    case NotAllowed(param, _)     => Explain.unrecognized(param)
    case OutOfRange(param, value) => Explain.outOfRange(param, value)
    case UnknownValue(_, _, _)    => Severity.Refused
    case MissingRequired(_)       => Severity.Refused
    case TooManyValues(_, _, _)   => Severity.Refused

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
  *   - a required parameter absent, or a required text empty (`MissingRequired`); a templated
  *     parameter is never required here (its names are not known), nor is the token the session
  *     fills when the request names a token type (`ApiRequest.token`);
  *   - more values than `lowLimit` (`TooManyValues`), unless the one value is the all specifier;
  *   - a value of an integer, a limit (`max` is accepted) or a namespace that is not a whole number
  *     or is outside `min` and `max`, and a text longer than `maxBytes` or `maxChars` where the
  *     docs give them (`OutOfRange`).
  *
  * Each finding has a `Severity`: what MediaWiki 1.43's `ApiParamValidator` does with it. The
  * server refuses a request only for a `Refused` finding; the others it answers with a warning (an
  * unknown name ignored, a bad value of a multi-valued parameter dropped, a number out of range
  * clamped). `refusals` is the check before sending: the findings that would fail the request.
  *
  * The bounds are those of a caller without `apihighlimits`. Timestamps, expiries, users, titles
  * and tags are not checked. A request whose action the docs do not know is not checked at all.
  */
object Explain:

  /** Error codes of parameter validation in MediaWiki 1.43 (ParamValidator and ApiParamValidator).
    *
    * Read from REL1_43: the fatal failures of `includes/libs/ParamValidator/ParamValidator.php` and
    * its `TypeDef.php` and the files of `TypeDef/` (`BooleanDef`, `EnumDef`, `ExpiryDef`,
    * `FloatDef`, `IntegerDef`, `NumericDef`, `StringDef`, `TimestampDef`, `UploadDef`); those of
    * MediaWiki's own type definitions that `includes/api/Validator/ApiParamValidator.php` registers
    * (`includes/ParamValidator/TypeDef/`: `ArrayDef`, `TagsDef`, `TitleDef`, `UserDef`), which
    * passes each failure's code on as the API's error code. `ExpiryDef`'s duration failure has no
    * code of its own, so its code is the message key. The non-fatal failures (warnings:
    * `unrecognizedvalues`, `deprecated-value`, `param-deprecated`, `param-sensitive`,
    * `unclearnowtimestamp`) never fail a request and are left out. `paramempty` (the code of
    * MediaWiki before ParamValidator) and `notmulti` (the message of a U+001F value of a
    * single-valued parameter, sent as `badvalue` in 1.43) are kept for older wikis and callers.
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
    "notmulti"
  )

  /** The prefix of ApiMain's codes for an unknown action or format (`unknown_action`). */
  private val UnknownPrefix = "unknown_"

  private val MaxSuggestions = 3
  private val MaxDistance = 2

  /** The value of a limit that asks for the most the caller may have. */
  private val LimitMax = "max"

  /** IntegerDef's whole number (`/^[+-]?\d+$/D`, ASCII digits). */
  private val WholeNumber = "[+-]?[0-9]+".r

  /** The role of the token parameter the session fills. */
  private val SessionRole = "session"

  /** The parameters of MediaWiki 1.43's format modules, which no snapshot records (a format module
    * is never generated): `ApiFormatJson`'s `callback`, `utf8`, `ascii` and `formatversion`
    * (`ApiFormatPhp` has `formatversion` too), `ApiFormatXml`'s `xslt` and `includexmlnamespace`,
    * and `ApiFormatBase`'s `wrappedhtml` of the HTML formats. A name of these that no module of the
    * request has is not checked, whatever `format` is (the pipeline sends `json`).
    */
  val FormatParameters: Set[String] =
    Set("callback", "utf8", "ascii", "formatversion", "xslt", "includexmlnamespace", "wrappedhtml")

  /** The code ApiMain's validation of `action` gives for an action it does not know. */
  private val BadValue = "badvalue"

  /** What the recorded parameters say is wrong with the request; empty for a request they accept.
    * See `Explain`.
    */
  def check(request: ApiRequest, docs: ApiDocs): Vector[Finding] =
    val pairs = lastValues(request.params.filterNot((name, _) => name == Layout.ActionName))
    val layout = Layout(Some(request.action), pairs.map((n, v) => n -> wire(v)), docs)
    layout.action.fold(Vector.empty[Finding]) { actionOwner =>
      val owners = (actionOwner +: layout.selected) ++ layout.main.toVector
      val unknownSelected = selectsUnknown(pairs, actionOwner, layout)
      val byName = for
        (name, value) <- pairs
        owner <- layout.ownerOf(name).toVector
        finding <- owner.lookup(name) match
          case Some(found)                                       => valueFindings(found.doc, value)
          case None if unchecked(owner, name) || unknownSelected => Vector.empty
          case None => Vector(Finding.UnknownParameter(name, suggestions(name, owners)))
      yield finding
      val present = pairs.map((name, _) => name).toSet
      val missing = for
        owner <- owners
        doc <- owner.module.parameters
        if doc.required && doc.templateVars.isEmpty && !present(owner.prefix + doc.wireName)
        if !(doc.role == SessionRole && request.token.isDefined)
      yield Finding.MissingRequired(doc)
      byName ++ missing
    }

  /** The check before sending: the findings for which the server would refuse the request. */
  def refusals(request: ApiRequest, docs: ApiDocs): Vector[Finding] =
    check(request, docs).filter(_.severity == Severity.Refused)

  /** The findings of the request when the error is one of parameter validation: its code, or the
    * code of one of its other messages, is in `ValidationCodes` or starts with `unknown_`; else
    * none. The refused findings are the likely causes, the warned ones are listed apart.
    *
    * An action the docs do not know, for an `unknown_` code or a `badvalue` of the module `main`,
    * is explained as an `UnknownValue` of `main`'s `action`, with the nearest actions. The error's
    * text is never read.
    */
  def apply(error: ApiError, request: ApiRequest, docs: ApiDocs): Explanation =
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
      unknownAction.fold(Explanation.of(check(request, docs))) { finding =>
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
      Finding.UnknownValue(param, value, nearest(value, known))

  /** Severity of a value outside a closed enumeration: dropped from a multi-value, else refused. */
  private[apidocs] def unrecognized(param: ParamDoc): Severity =
    if param.multi then Severity.Warned else Severity.Refused

  /** Severity of an `OutOfRange`; see `Finding.OutOfRange`. */
  private[apidocs] def outOfRange(param: ParamDoc, value: String): Severity = param.kind match
    case ParamKind.Namespace                                 => unrecognized(param)
    case ParamKind.Integer | ParamKind.Limit if whole(value) => Severity.Warned
    case _                                                   => Severity.Refused

  /** A name no module of the request has that is still not reported: a dynamic module's or a format
    * module's.
    */
  private def unchecked(owner: Owner, name: String): Boolean =
    owner.module.dynamicParameters || FormatParameters(name)

  /** Each name once, at its first place, with its last value (as `ApiRequest.param` sets it). */
  private def lastValues(params: Vector[(String, ParamValue)]): Vector[(String, ParamValue)] =
    val last = params.toMap
    params.map((name, _) => name).distinct.map(name => name -> last(name))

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

  /** The values as MediaWiki reads them: a multi-valued parameter's split, else the one value. */
  private def valuesOf(doc: ParamDoc, value: ParamValue): Vector[String] = value match
    case ParamValue.Multi(values) if doc.multi => values.toVector
    case other if doc.multi                    => Wire.split(wire(other))
    case other                                 => Vector(wire(other))

  private def valueFindings(doc: ParamDoc, value: ParamValue): Vector[Finding] =
    val values = valuesOf(doc, value)
    val all = doc.allSpecifier.exists(all => values == Vector(all))
    if all then Vector.empty
    else
      val count = doc.lowLimit.filter(limit => doc.multi && values.size > limit).toVector.map {
        limit => Finding.TooManyValues(doc, values.size, limit)
      }
      count ++ kindFindings(doc, values)

  private def kindFindings(doc: ParamDoc, values: Vector[String]): Vector[Finding] =
    doc.kind match
      case ParamKind.Enumeration =>
        val notAllowed = doc.enumeration.filterNot(_.open).toVector.flatMap { e =>
          val allowed = e.values.map(_.wire).toSet ++ e.internalValues
          Option(values.filterNot(allowed)).filter(_.nonEmpty)
        }
        notAllowed.map(Finding.NotAllowed(doc, _))
      case ParamKind.Integer | ParamKind.Namespace =>
        values.filterNot(inRange(doc, _)).map(Finding.OutOfRange(doc, _))
      case ParamKind.Limit =>
        values.filterNot(v => v == LimitMax || inRange(doc, v)).map(Finding.OutOfRange(doc, _))
      case ParamKind.Text(_) if doc.required && !doc.multi && values.forall(_.isEmpty) =>
        Vector(Finding.MissingRequired(doc))
      case ParamKind.Text(_) =>
        values.filterNot(fits(doc, _)).map(Finding.OutOfRange(doc, _))
      case _ => Vector.empty

  /** A whole number within `min` and `max`, where the docs give them. */
  private def inRange(doc: ParamDoc, value: String): Boolean =
    whole(value) && {
      val n = BigInt(value.stripPrefix("+"))
      doc.min.forall(n >= _) && doc.max.forall(n <= _)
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
