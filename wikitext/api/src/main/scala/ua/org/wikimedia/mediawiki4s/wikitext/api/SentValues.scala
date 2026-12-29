package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.text.Normalizer

import ua.org.wikimedia.mediawiki4s.apidocs.{ModuleDoc, ParamDoc, ParamKind}

/** The values that a request gives to the parameters of `module`, read as MediaWiki's
  * `ApiParamValidator` does. `texts` has them as text, one that has several apart; one that is only
  * a flag has an empty text.
  */
final private[api] case class SentValues(
    module: ModuleDoc,
    texts: Map[String, Vector[String]],
    warnings: Vector[ApiWarning],
    failure: Option[ApiFailure]
):

  def flag(name: String): Boolean = texts.contains(name)

  def text(name: String): Option[String] = texts.get(name).flatMap(_.headOption)

  def number(name: String): Option[Long] = text(name).map(_.toLong)

  def all(name: String): Option[Vector[String]] = texts.get(name)

private[api] object SentValues:

  /** The most values that a parameter may have, for who has no more rights than anybody. */
  private val MostValues = 50
  private val MostForBots = 500

  private val Apart = '\u001f'

  /** Reads what `sent` has for `module`, in the order in which the module has its parameters, up to
    * the first that cannot be read.
    */
  def of(module: ModuleDoc, sent: Map[String, String]): SentValues =
    module.parameters.foldLeft(SentValues(module, Map.empty, Vector.empty, None)): (so, param) =>
      if so.failure.isDefined then so else so.withValue(param, sent.get(param.wireName))

  extension (so: SentValues)

    private def withValue(param: ParamDoc, sent: Option[String]): SentValues =
      if sent.isEmpty && param.multi && param.default.isDefined then
        so.kept(param, param.default.fold(Vector.empty)(apart))
      else
        sent.orElse(param.default).fold(missing(param)) { text =>
          param.kind match
            case ParamKind.Bool => if sent.isEmpty then so else kept(param, Vector("")).told(param)
            case ParamKind.Integer                    => number(param, text)
            case ParamKind.Enumeration if param.multi => several(param, text)
            case ParamKind.Enumeration                => one(param, text)
            case _                                    => anyText(param, text)
        }

    private def missing(param: ParamDoc): SentValues =
      if param.required then
        so.failed("missingparam", s"The <var>${param.wireName}</var> parameter must be set.")
      else so

    private def kept(param: ParamDoc, values: Vector[String]): SentValues =
      so.copy(texts = so.texts.updated(param.wireName, values))

    private def failed(code: String, template: String, values: String*): SentValues =
      so.copy(failure = Some(ApiFailure(so.module.path, code, ApiText(template, values.toVector))))

    /** With a word about `param` when it is an old one. */
    private def told(param: ParamDoc): SentValues =
      if param.deprecated then so.withOld(OldWays.parameter(so.module.path, param.wireName))
      else so

    private def withOld(warning: ApiWarning): SentValues =
      so.copy(warnings =
        so.warnings ++ Vector(warning, OldWays.Help).filterNot(so.warnings.contains)
      )

    private def number(param: ParamDoc, text: String): SentValues =
      if Whole.matches(text) && text.toLongOption.isDefined then
        so.kept(param, Vector(text)).told(param)
      else
        so.failed(
          "badinteger",
          "Invalid value \"$2\" for integer parameter <var>$1</var>.",
          param.wireName,
          text
        )

    private def one(param: ParamDoc, text: String): SentValues =
      if text.headOption.contains(Apart) then so.notSeveral(param)
      else if known(param)(text) then so.kept(param, Vector(text)).told(param)
      else so.failed("badvalue", NoValue, param.wireName, text)

    private def several(param: ParamDoc, text: String): SentValues =
      val values = apart(text)
      val (allowed, unknown) = values.partition(known(param))
      if values.size > MostValues then so.tooMany(param)
      else
        val old = allowed.filter(value =>
          param.enumeration.exists(_.values.exists(one => one.wire == value && one.deprecated))
        )
        val withOld = old.foldLeft(so.kept(param, allowed)): (now, value) =>
          now.withOld(OldWays.value(so.module.path, param.wireName, value))
        if unknown.isEmpty then withOld
        else withOld.copy(warnings = withOld.warnings :+ unrecognized(param, unknown))

    private def unrecognized(param: ParamDoc, values: Vector[String]): ApiWarning =
      val word = if values.sizeIs > 1 then "values" else "value"
      ApiWarning(
        so.module.path,
        "unrecognizedvalues",
        ApiText(
          s"Unrecognized $word for parameter \"$$1\": $$2",
          param.wireName,
          values.mkString(", ")
        ),
        Some(ujson.Obj("values" -> values))
      )

    private def tooMany(param: ParamDoc): SentValues =
      val data = ujson.Obj(
        "parameter" -> param.wireName,
        "limit" -> MostValues,
        "lowlimit" -> MostValues,
        "highlimit" -> MostForBots
      )
      val said = ApiText(
        "Too many values supplied for parameter <var>$1</var>. The limit is $2.",
        param.wireName,
        MostValues.toString
      )
      so.copy(failure = Some(ApiFailure(so.module.path, "toomanyvalues", said, Some(data))))

    private def anyText(param: ParamDoc, text: String): SentValues =
      val clean = normal(text)
      if text.headOption.contains(Apart) then so.notSeveral(param)
      else if clean.isEmpty && param.required then so.missing(param)
      else
        val now = so.kept(param, Vector(clean)).told(param)
        if clean == text then now else now.copy(warnings = now.warnings :+ notNormal(param))

    private def notSeveral(param: ParamDoc): SentValues =
      so.failed(
        "badvalue",
        "Parameter <var>$1</var> accepts only a single value. U+001F multi-value separation may " +
          "only be used for multi-valued parameters.",
        param.wireName
      )

    private def notNormal(param: ParamDoc): ApiWarning =
      ApiWarning(
        so.module.path,
        "badutf8",
        ApiText(
          "The value passed for <var>$1</var> contains invalid or non-normalized data. Textual " +
            "data should be valid, NFC-normalized Unicode without C0 control characters other " +
            "than HT (\\t), LF (\\n), and CR (\\r).",
          param.wireName
        )
      )

  val NoValue: String = "Unrecognized value for parameter <var>$1</var>: $2."

  private val Whole = "[+-]?[0-9]+".r

  /** Characters that no text may have (`UtfNormal\Validator::cleanUp`). */
  private val Forbidden = "[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f\\ufffe\\uffff\\p{Cs}]".r

  private def normal(text: String): String =
    Normalizer.normalize(Forbidden.replaceAllIn(text, "\ufffd"), Normalizer.Form.NFC)

  private def known(param: ParamDoc)(value: String): Boolean =
    param.enumeration.exists(one =>
      one.values.exists(_.wire == value) || one.internalValues.contains(value)
    )

  private def apart(text: String): Vector[String] =
    if text.isEmpty then Vector.empty
    else if text.head == Apart then text.drop(1).split(Apart.toString, -1).toVector
    else text.split("\\|", -1).toVector

/** What MediaWiki says of parameters and values that it means to take away. */
private[api] object OldWays:

  private val List =
    "https://lists.wikimedia.org/postorius/lists/mediawiki-api-announce.lists.wikimedia.org/"

  /** Said once in an answer that has any of the others. */
  val Help: ApiWarning = ApiWarning(
    Main,
    "deprecation-help",
    ApiText(
      "Subscribe to the mediawiki-api-announce mailing list at $1 for notice of API " +
        "deprecations and breaking changes.",
      s"<$List>"
    )
  )

  def parameter(module: String, name: String): ApiWarning =
    warning(module, name, ApiText("The parameter <var>$1</var> has been deprecated.", name))

  def value(module: String, name: String, value: String): ApiWarning =
    val asked = s"$name=$value"
    warning(
      module,
      asked,
      OfValues.getOrElse(asked, ApiText("<kbd>$1</kbd> has been deprecated.", asked))
    )

  /** For `action=expandtemplates` without `prop`. */
  val NoProp: ApiWarning = warning(
    "expandtemplates",
    "!prop",
    ApiText(
      "Because <var>prop</var> was not specified, a legacy format has been used for the output. " +
        "This format is deprecated, and in the future the new format will always be used."
    )
  )

  private lazy val OfValues = Map(
    "prop=sections" -> ApiText(
      "<kbd>prop=sections</kbd> has been deprecated. Please use <kbd>prop=tocdata</kbd> instead."
    ),
    "prop=headitems" -> ApiText(
      "<kbd>prop=headitems</kbd> is deprecated since MediaWiki 1.28. Use <kbd>prop=headhtml</kbd> " +
        "when creating new HTML documents, or <kbd>prop=modules|jsconfigvars</kbd> when updating " +
        "a document client-side."
    )
  )

  private def warning(module: String, asked: String, said: ApiText): ApiWarning =
    ApiWarning(
      module,
      "deprecation",
      said,
      Some(ujson.Obj("feature" -> s"action=$module&$asked"))
    )
