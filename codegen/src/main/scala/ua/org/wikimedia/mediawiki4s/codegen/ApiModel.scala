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

/** The id of the shared model an `integer` parameter holds, as `id-params.tsv` names it: the type's
  * name in the package `id` of `mediawiki4s-model`.
  */
enum IdKind(val modelName: String):
  case Page extends IdKind("PageId")
  case Revision extends IdKind("RevisionId")
  case User extends IdKind("UserId")
  case GlobalUser extends IdKind("GlobalUserId")
  case Log extends IdKind("LogId")
  case RecentChange extends IdKind("RecentChangeId")
  case Block extends IdKind("BlockId")
  case AbuseLog extends IdKind("AbuseLogId")
  case AbuseFilter extends IdKind("AbuseFilterId")
  case FileArchive extends IdKind("FileArchiveId")

object IdKind:

  /** The kind whose model type is named `name`. */
  def byModelName(name: String): Option[IdKind] = values.find(_.modelName == name)

/** A form a `user` parameter takes, as its `subtypes` in `paraminfo` name it (`wire`), with the
  * case of `UserTarget` in the package `user` of `mediawiki4s-model` that holds it (`targetCase`).
  * The first four are the forms of `UserTarget.Actor`.
  */
enum UserForm(val wire: String, val targetCase: String):
  case Name extends UserForm("name", "Name")
  case Ip extends UserForm("ip", "Ip")
  case Temp extends UserForm("temp", "Temp")
  case Interwiki extends UserForm("interwiki", "Interwiki")
  case Cidr extends UserForm("cidr", "Range")
  case Id extends UserForm("id", "Id")

object UserForm:

  /** The forms of `UserTarget.Actor`. */
  val Actor: Set[UserForm] = Set(Name, Ip, Temp, Interwiki)

  /** The form whose `subtypes` name is `wire`. */
  def byWire(wire: String): Option[UserForm] = values.find(_.wire == wire)

/** The form a parameter that `title-params.tsv` names takes a title in, by its name in the file
  * (`wire`): `formType` is the type class of `title.TitleForms` its setter asks for, `None` for
  * `text`, which takes a `TitleText` itself.
  */
enum TitleForm(val wire: String, val formType: Option[String]):
  /** Any page, given as a `PageTitle`, a `FileName` or a `CategoryName`; sent as its title. */
  case Page extends TitleForm("page", Some("PageForm"))

  /** A file in either form; sent as its prefixed title. */
  case FileTitle extends TitleForm("file-title", Some("FileForm"))

  /** A category in either form; sent as its prefixed title. */
  case CategoryTitle extends TitleForm("category-title", Some("CategoryForm"))

  /** A file in either form; sent as its name without the prefix. */
  case FileName extends TitleForm("file-name", Some("FileForm"))

  /** A category in either form; sent as its name without the prefix. */
  case CategoryName extends TitleForm("category-name", Some("CategoryForm"))

  /** A title's text without its namespace, a `TitleText`; sent as it is. */
  case Text extends TitleForm("text", None)

object TitleForm:

  /** The form the file names `wire`, `None` for a name it does not know. */
  def byWire(wire: String): Option[TitleForm] = values.find(_.wire == wire)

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

/** A note the help adds below a parameter's description: the item's name (`singlepageonly`, ...)
  * and its text.
  */
final case class ApiInfo(name: String, text: DocText)

/** An example of a module: its query string and its text, `None` when it has none. */
final case class ApiExample(query: String, description: Option[DocText])

/** One parameter.
  *
  * @param description
  *   the parameter's text from the recorded help, `None` without help or text
  * @param info
  *   the notes the help adds below the description, in the wiki's order
  * @param valueText
  *   the text of each value that has one, by wire value
  * @param internalValues
  *   the values of an enumeration's type list that are internal, in the server's order: no client
  *   sends them, and the enumeration's values leave them out
  * @param submoduleParamPrefix
  *   for a parameter that selects submodules, the prefix the parameters of the selected submodule
  *   take in its stead (`g` for `query`'s `generator`), `None` when it has none
  * @param idKind
  *   for an `integer` parameter that `id-params.tsv` names, the id it holds; `None` for any other
  * @param userForms
  *   for a `user` parameter, the forms its `subtypes` name, in their order; empty for any other
  * @param titleForm
  *   for a `string` or `title` parameter that `title-params.tsv` names, the form it takes a title
  *   in; `None` for any other
  */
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
    submoduleParamPrefix: Option[String],
    tokenType: Option[String],
    internalValues: Vector[String],
    description: Option[DocText],
    info: Vector[ApiInfo],
    valueText: Map[String, DocText],
    idKind: Option[IdKind],
    userForms: Vector[UserForm],
    titleForm: Option[TitleForm]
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

/** One module.
  *
  * @param description
  *   the module's text from the recorded help, `None` without help or text
  * @param licenseTag
  *   the licence of the module's help text (`licensetag`), `None` without help or licence
  * @param licenseLink
  *   the address of that licence (`licenselink`)
  * @param helpUrls
  *   the addresses of its documentation, as the help gives them (none checked)
  * @param examples
  *   its examples: the query string and its text
  * @param groups
  *   its groups of parameters that exclude each other, as the set's `groups.json` recorded them;
  *   `None` when the set has no such file or the file has no entry for the module
  */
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
    warnings: Vector[String],
    description: Option[DocText],
    licenseTag: Option[String],
    licenseLink: Option[String],
    helpUrls: Vector[String],
    examples: Vector[ApiExample],
    groups: Option[ModuleGroups] = None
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

  /** The model of a module without its help. */
  def module(snapshot: SnapshotModule, open: OpenEnums): ApiModule = module(snapshot, open, None)

  /** The model of a module, with the texts of its recorded help when there is one. A help that
    * disagrees with the module (`Snapshot.helpDisagreement`: a parameter named twice or left out,
    * one or a value the module lacks) is a `GenerationError` naming its file.
    */
  def module(snapshot: SnapshotModule, open: OpenEnums, help: Option[ModuleHelp]): ApiModule =
    module(snapshot, open, IdParams.Empty, help)

  /** The model of a module whose `integer` parameters `ids` names hold those ids. */
  def module(
      snapshot: SnapshotModule,
      open: OpenEnums,
      ids: IdParams,
      help: Option[ModuleHelp]
  ): ApiModule =
    module(snapshot, open, ids, TitleParams.Empty, help)

  /** The model of a module whose `integer` parameters `ids` names hold those ids and whose `string`
    * or `title` parameters `titles` names take those forms of a title. A line of `titles` that
    * matches a parameter of another type is a `GenerationError` naming the module, the parameter
    * and its type.
    */
  def module(
      snapshot: SnapshotModule,
      open: OpenEnums,
      ids: IdParams,
      titles: TitleParams,
      help: Option[ModuleHelp]
  ): ApiModule =
    val warnings = Vector.newBuilder[String]
    val sessionAction = isSessionAction(snapshot)
    help.flatMap(Snapshot.helpDisagreement(_, snapshot)).foreach { problem =>
      throw GenerationError(s"help/${Shown(snapshot.path)}.json: $problem")
    }
    val paramHelp = help.map(_.parameters.toMap).getOrElse(Map.empty)
    def build(p: SnapshotParam, templated: Boolean): ApiParam =
      val text = paramHelp.get(p.name)
      val wireName = snapshot.prefix + p.name
      val kind = kindOf(snapshot.path, p, open)
      kind match
        case ParamKind.Unknown(name) =>
          warnings += s"${Shown(snapshot.path)}: parameter ${quote(p.name)} has the type ${quote(name)}, " +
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
        submoduleParamPrefix = p.submoduleParamPrefix,
        tokenType = p.tokenType,
        internalValues = p.values.filter(p.internalValues),
        description = text.flatMap(_.description).flatMap(docOf),
        info = text.toVector.flatMap(
          _.info.flatMap((name, entry) => docOf(entry).map(ApiInfo(name, _)))
        ),
        valueText = text.toVector
          .flatMap(_.values.flatMap((value, entry) => docOf(entry).map(value -> _)))
          .toMap,
        idKind = if kind == ParamKind.Integer then ids.kindOf(snapshot.path, p.name) else None,
        userForms =
          if kind == ParamKind.Text(UserType) then userFormsOf(snapshot.path, p) else Vector.empty,
        titleForm = titleFormOf(snapshot.path, p, titles)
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
      warnings = warnings.result(),
      description = help.flatMap(_.description).flatMap(docOf),
      licenseTag = help.flatMap(_.licenseTag),
      licenseLink = help.flatMap(_.licenseLink),
      helpUrls = help.toVector.flatMap(_.helpUrls),
      examples = help.toVector.flatMap(
        _.examples.map(e => ApiExample(e.query, docOf(e.description)))
      )
    )

  /** The form `titles` gives a parameter; a form given to a parameter that is neither a `string`
    * nor a `title` fails the generation, naming the module, the parameter and its type.
    */
  private def titleFormOf(path: String, p: SnapshotParam, titles: TitleParams): Option[TitleForm] =
    titles.formOf(path, p.name).map { form =>
      if !TitleParams.TitleTypes(p.typeName) then
        throw GenerationError(
          s"${Shown(path)}: parameter ${quote(p.name)} of type ${quote(p.typeName)} is given the " +
            s"title form ${form.wire}; only a string or a title takes one"
        )
      form
    }

  /** The `paraminfo` type of a parameter that names a user. */
  val UserType: String = "user"

  /** The forms the `subtypes` of a `user` parameter name; a name the generator does not know fails
    * the generation, naming the module and the parameter.
    */
  private def userFormsOf(path: String, p: SnapshotParam): Vector[UserForm] =
    p.subtypes.map { wire =>
      UserForm
        .byWire(wire)
        .getOrElse(
          throw GenerationError(
            s"${Shown(path)}: parameter ${quote(p.name)} has the subtype ${quote(wire)}, which the " +
              "generator does not know"
          )
        )
    }

  /** The text of a help entry, `None` when it reads as nothing. */
  private def docOf(entry: HelpEntry): Option[DocText] =
    Some(HelpText.parse(entry.text)).filter(_.blocks.nonEmpty)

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

  /** The text in double quotes for a message, escaped by `Shown`'s rule (and `"` as `\"`). */
  private[codegen] def quote(text: String): String = Shown.quoted(text)
