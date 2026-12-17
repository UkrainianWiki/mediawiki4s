package ua.org.wikimedia.mediawiki4s.apidocs

import java.nio.charset.StandardCharsets

import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue

/** What the recorded parameters say is wrong with one parameter of a request. Each carries the
  * parameter's `ParamDoc` (its description, its allowed values, its limits) where the docs know it.
  */
enum Finding:

  /** A name that none of the request's modules has; `suggestions` are the nearest wire names of
    * those modules (at most 3, each within an edit distance of 2), the nearest first.
    */
  case UnknownParameter(wireName: String, suggestions: Vector[String])

  /** Values outside a closed enumeration, in the request's order. */
  case NotAllowed(param: ParamDoc, values: Vector[String])

  /** A required parameter that is absent, or a required text that is empty. */
  case MissingRequired(param: ParamDoc)

  /** More values (`count`) than the parameter takes; `limit` is `lowLimit` (`highLimit` is for a
    * caller with `apihighlimits`).
    */
  case TooManyValues(param: ParamDoc, count: Int, limit: Int)

  /** A value of an integer, limit or namespace that is not a whole number, a number below `min` or
    * above `max` (`highMax` is for a caller with `apihighlimits`), or a text longer than `maxBytes`
    * or `maxChars`.
    */
  case OutOfRange(param: ParamDoc, value: String)

/** The check of a request against the recorded parameters, before it is sent or after the wiki
  * refused it.
  *
  * A request's modules are its action, the modules the action's parameters select (`list`, `prop`,
  * `meta`; the generator, whose parameters carry its `submoduleParamPrefix`) and the main module;
  * which module takes a name follows `Query`'s rules. The check finds:
  *   - a name none of them has (`UnknownParameter`), except in a module with `dynamicParameters`,
  *     and except when the request selects a module the docs do not know (an extension's, a
  *     `format`), whose parameters the docs cannot tell from a mistake;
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
  * The bounds are those of a caller without `apihighlimits`. A number out of range is refused by
  * the server only where the module enforces the range (else it is clamped, with a warning); it is
  * reported either way. Timestamps, expiries, users, titles and tags are not checked. A request
  * whose action the docs do not know is not checked at all.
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
          case Some(found) => valueFindings(found.doc, value)
          case None if owner.module.dynamicParameters || unknownSelected => Vector.empty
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

  /** The findings of the request when the error is one of parameter validation: its code, or the
    * code of one of its other messages, is in `ValidationCodes` or starts with `unknown_`; else
    * none. The error's text is never read.
    */
  def apply(error: ApiError, request: ApiRequest, docs: ApiDocs): Vector[Finding] =
    val codes = error.code +: error.others.map(_.code)
    if codes.exists(code => ValidationCodes(code) || code.startsWith(UnknownPrefix)) then
      check(request, docs)
    else Vector.empty

  /** Each name once, at its first place, with its last value (as `ApiRequest.param` sets it). */
  private def lastValues(params: Vector[(String, ParamValue)]): Vector[(String, ParamValue)] =
    val last = params.toMap
    params.map((name, _) => name).distinct.map(name => name -> last(name))

  private def wire(value: ParamValue): String = Wire.of(value).getOrElse("")

  /** Whether a parameter that selects submodules (of the action or the main module) names one the
    * docs do not know.
    */
  private def selectsUnknown(
      pairs: Vector[(String, ParamValue)],
      action: Owner,
      layout: Layout
  ): Boolean =
    val selecting = (action.module.parameters ++ layout.main.toVector.flatMap(_.module.parameters))
      .filter(_.submodules)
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
    WholeNumber.matches(value) && {
      val n = BigInt(value.stripPrefix("+"))
      doc.min.forall(n >= _) && doc.max.forall(n <= _)
    }

  /** A text within `maxBytes` (UTF-8) and `maxChars` (code points), where the docs give them. */
  private def fits(doc: ParamDoc, value: String): Boolean =
    doc.maxBytes.forall(value.getBytes(StandardCharsets.UTF_8).length <= _) &&
      doc.maxChars.forall(value.codePointCount(0, value.length) <= _)

  /** The wire names of the request's modules nearest to a name: within `MaxDistance`, the nearest
    * first (ties in the modules' order), at most `MaxSuggestions`.
    */
  private def suggestions(name: String, owners: Vector[Owner]): Vector[String] =
    owners
      .flatMap(o => o.module.parameters.filter(_.templateVars.isEmpty).map(o.prefix + _.wireName))
      .distinct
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
