package ua.org.wikimedia.mediawiki4s.codegen

/** The language-neutral model of the API that every emitter works from: what a module and its
  * parameters are and how a client must treat them, decided once from a snapshot and the hand-kept
  * open-enum list. Nothing here knows a target language: no identifiers, no types of a language, no
  * quoting. An emitter reads this model only, never the snapshot.
  */
enum ApiGroup:
  case Main, Action, Prop, List, Meta

  /** A group the client has no special handling for (`format`, an extension's `submodule`). */
  case Other(name: String)

/** Whether an enumeration is open to values the snapshot does not list, and why. */
enum Openness:
  case Closed

  /** The parameter matches a line of `open-enums.tsv`. */
  case ByList

  /** The parameter selects submodules, which extensions add. */
  case BySubmodules

  /** No value is left once internal values are taken out. */
  case WithoutValues

  def isOpen: Boolean = this != Closed

/** One value of an enumeration, as sent. */
final case class ApiValue(wire: String, deprecated: Boolean)

/** What a parameter holds. */
enum ParamKind:
  /** A plain string: `string`, `text`, `user`, `title`, `password` or `raw`. */
  case Text(typeName: String)
  case Integer, Namespace, Limit, Bool, Timestamp, Expiry, Upload

  /** A list of values, in the server's order, without internal values. */
  case Enumeration(values: Vector[ApiValue], openness: Openness)

  /** A type name the generator does not know; clients treat it as a string. */
  case Unknown(typeName: String)

/** How a client supplies a parameter. */
enum ParamRole:
  /** Given when the request is built. */
  case RequiredArgument

  /** Set when wanted. */
  case OptionalSetter

  /** The token the session resolves into the parameter `token` (never in one of the
    * `ApiModel.SessionActions`); a client may still set it.
    */
  case FilledBySession

final case class ApiParam(
    index: Int,
    name: String,
    wireName: String,
    kind: ParamKind,
    role: ParamRole,
    required: Boolean,
    multi: Boolean,
    deprecated: Boolean,
    sensitive: Boolean,
    templated: Boolean,
    templateVars: Vector[String],
    default: Option[String],
    min: Option[Long],
    max: Option[Long],
    highMax: Option[Long],
    lowLimit: Option[Int],
    highLimit: Option[Int],
    maxBytes: Option[Int],
    maxChars: Option[Int],
    subtypes: Vector[String],
    allSpecifier: Option[String],
    selectsSubmodules: Boolean,
    tokenType: Option[String]
):

  /** The paraminfo type name; `enum` for a list of values. */
  def typeName: String = kind match
    case ParamKind.Text(name)        => name
    case ParamKind.Integer           => "integer"
    case ParamKind.Namespace         => "namespace"
    case ParamKind.Limit             => "limit"
    case ParamKind.Bool              => "boolean"
    case ParamKind.Timestamp         => "timestamp"
    case ParamKind.Expiry            => "expiry"
    case ParamKind.Upload            => "upload"
    case ParamKind.Enumeration(_, _) => "enum"
    case ParamKind.Unknown(name)     => name

final case class ApiModule(
    path: String,
    name: String,
    prefix: String,
    group: ApiGroup,
    source: Option[String],
    generator: Boolean,
    mustBePosted: Boolean,
    readRights: Boolean,
    writeRights: Boolean,
    deprecated: Boolean,
    dynamicParameters: Boolean,
    tokenType: Option[String],
    parameters: Vector[ApiParam],
    templated: Vector[ApiParam],
    warnings: Vector[String]
):

  /** Plain parameters, then templated ones, each by index. */
  def allParameters: Vector[ApiParam] = parameters ++ templated

  /** Whether a parameter takes a file, so that a request of the module has file parts. */
  def hasUpload: Boolean = allParameters.exists(_.kind == ParamKind.Upload)

object ApiModel:

  val TextTypes: Set[String] = Set("string", "text", "user", "title", "password", "raw")

  /** The actions that log in or out. A client sends them as they are built: the session fills no
    * token into them, and neither paces nor retries them as writes. Mirrors
    * `Pipeline.SessionActions` of `core`, which `codegen` does not depend on; a test in `core`
    * fails when the two differ.
    */
  val SessionActions: Set[String] = Set("login", "clientlogin", "logout")

  /** Internal modules and output formats are never generated (the pipeline fixes the format). */
  def isGenerated(module: SnapshotModule): Boolean =
    !module.internal && !module.group.contains("format")

  def module(snapshot: SnapshotModule, open: OpenEnums): ApiModule =
    val warnings = Vector.newBuilder[String]
    val sessionAction = isSessionAction(snapshot)
    def build(p: SnapshotParam, templated: Boolean): ApiParam =
      val wireName = snapshot.prefix + p.name
      val kind = kindOf(snapshot.path, p, open)
      kind match
        case ParamKind.Unknown(name) =>
          warnings += s"${snapshot.path}: parameter ${quote(p.name)} has the type ${quote(name)}, " +
            "which the generator does not know; it is generated as a string"
        case _ => ()
      ApiParam(
        index = p.index,
        name = p.name,
        wireName = wireName,
        kind = kind,
        role = roleOf(p, wireName, kind, templated, sessionAction),
        required = p.required,
        multi = p.multi,
        deprecated = p.deprecated,
        sensitive = p.sensitive,
        templated = templated,
        templateVars = if templated then p.templateVars else Vector.empty,
        default = p.default,
        min = p.min,
        max = p.max,
        highMax = p.highMax,
        lowLimit = p.lowLimit,
        highLimit = p.highLimit,
        maxBytes = p.maxBytes,
        maxChars = p.maxChars,
        subtypes = p.subtypes,
        allSpecifier = p.allSpecifier,
        selectsSubmodules = p.selectsSubmodules,
        tokenType = p.tokenType
      )
    val parameters = snapshot.parameters.map(build(_, templated = false))
    val templated = snapshot.templated.map(build(_, templated = true))
    ApiModule(
      path = snapshot.path,
      name = snapshot.name,
      prefix = snapshot.prefix,
      group = groupOf(snapshot.group),
      source = snapshot.source,
      generator = snapshot.generator,
      mustBePosted = snapshot.mustBePosted,
      readRights = snapshot.readRights,
      writeRights = snapshot.writeRights,
      deprecated = snapshot.deprecated,
      dynamicParameters = snapshot.dynamicParameters,
      tokenType = tokenTypeOf(parameters ++ templated),
      parameters = parameters,
      templated = templated,
      warnings = warnings.result()
    )

  private def groupOf(group: Option[String]): ApiGroup = group match
    case None           => ApiGroup.Main
    case Some("action") => ApiGroup.Action
    case Some("prop")   => ApiGroup.Prop
    case Some("list")   => ApiGroup.List
    case Some("meta")   => ApiGroup.Meta
    case Some(other)    => ApiGroup.Other(other)

  private def kindOf(path: String, p: SnapshotParam, open: OpenEnums): ParamKind =
    p.typeName match
      case "enum" =>
        val values = p.values
          .filterNot(p.internalValues)
          .map(v => ApiValue(v, p.deprecatedValues(v)))
        val openness =
          if open.matches(path, p.name) then Openness.ByList
          else if p.selectsSubmodules then Openness.BySubmodules
          else if values.isEmpty then Openness.WithoutValues
          else Openness.Closed
        ParamKind.Enumeration(values, openness)
      case name if TextTypes(name) => ParamKind.Text(name)
      case "integer"               => ParamKind.Integer
      case "namespace"             => ParamKind.Namespace
      case "limit"                 => ParamKind.Limit
      case "boolean"               => ParamKind.Bool
      case "timestamp"             => ParamKind.Timestamp
      case "expiry"                => ParamKind.Expiry
      case "upload"                => ParamKind.Upload
      case other                   => ParamKind.Unknown(other)

  /** Whether the module is one of the `SessionActions`. */
  def isSessionAction(module: SnapshotModule): Boolean =
    module.group.contains("action") && SessionActions(module.name)

  /** The session resolves a token only into the parameter whose wire name is `token`, only when
    * that parameter has a token type and never in a session action; every other parameter is the
    * caller's. A required parameter is an argument, except a templated one and one of a kind that
    * has no single value to give (`boolean`, `limit`, `upload`).
    */
  private def roleOf(
      p: SnapshotParam,
      wireName: String,
      kind: ParamKind,
      templated: Boolean,
      sessionAction: Boolean
  ): ParamRole =
    if wireName == "token" && p.tokenType.isDefined && !sessionAction then ParamRole.FilledBySession
    else if !p.required || templated then ParamRole.OptionalSetter
    else
      kind match
        case ParamKind.Bool | ParamKind.Limit | ParamKind.Upload => ParamRole.OptionalSetter
        case _                                                   => ParamRole.RequiredArgument

  /** The token type of the parameter `token`, else of the first parameter that has one (by index).
    * The fallback is metadata only: `createaccount`'s `createtoken` gives the module the token type
    * `createaccount`, but `ModuleMeta.request` never sends it as a token type (it does so only for
    * a parameter whose wire name is exactly `token`, and the session fills it), so the caller
    * fetches that token and passes it to `apply`.
    */
  private def tokenTypeOf(parameters: Vector[ApiParam]): Option[String] =
    parameters
      .find(p => p.wireName == "token" && p.tokenType.isDefined)
      .orElse(parameters.sortBy(_.index).find(_.tokenType.isDefined))
      .flatMap(_.tokenType)

  /** The text in double quotes for a message, with `"`, `\` and control characters escaped. */
  private[codegen] def quote(text: String): String =
    val out = new java.lang.StringBuilder("\"")
    text.foreach {
      case '\\'                           => out.append("\\\\")
      case '"'                            => out.append("\\\"")
      case c if Character.isISOControl(c) =>
        out.append("\\u%04x".formatLocal(java.util.Locale.ROOT, c.toInt))
      case c => out.append(c)
    }
    out.append('"').toString
