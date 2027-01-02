package ua.org.wikimedia.mediawiki4s.apidocs

/** The kind of a parameter, from its paraminfo type name. */
enum ParamKind:

  /** A text-like type: `string`, `text`, `user`, `title`, `password` or `raw`. */
  case Text(typeName: String)
  case Integer
  case Namespace
  case Limit
  case Bool
  case Timestamp
  case Expiry
  case Upload

  /** A list of values (`enum`): the parameter's `enumeration` holds them. */
  case Enumeration

  /** A type name this reader does not know, as the resource gives it. */
  case Unknown(typeName: String)

object ParamKind:

  private val TextTypes = Set("string", "text", "user", "title", "password", "raw")

  /** The kind of a paraminfo type name, as the docs resource writes it. */
  private[apidocs] def of(typeName: String): ParamKind = typeName match
    case "enum"                  => Enumeration
    case name if TextTypes(name) => Text(name)
    case "integer"               => Integer
    case "namespace"             => Namespace
    case "limit"                 => Limit
    case "boolean"               => Bool
    case "timestamp"             => Timestamp
    case "expiry"                => Expiry
    case "upload"                => Upload
    case other                   => Unknown(other)

/** How the generated class sets a parameter. */
enum ParamRole:

  /** A required argument of the class's `apply`, at `ParamDoc.argumentPosition`. */
  case Argument

  /** A setter of the class (`ParamDoc.setter`). */
  case Setter

  /** The token the session fills, which the class also has a setter for. */
  case Session

  /** A member of a sum (`ModuleDoc.sums`): it has no setter and no argument of its own, the sum's
    * setter or argument sends it.
    */
  case Member

object ParamRole:

  /** The role of a name as the docs resource writes it (`argument`, `setter`, `session`, `member`);
    * throws `IllegalArgumentException` for another.
    */
  private[apidocs] def of(name: String): ParamRole = name match
    case "argument" => Argument
    case "setter"   => Setter
    case "session"  => Session
    case "member"   => Member
    case other      =>
      throw IllegalArgumentException(s"a role of unknown name: ${Snippet.literal(other)}")

/** What a key of an answer holds, as `id-keys.tsv` names it: an id, a namespace, or a title of one
  * form (`PageTitle` a `title.PageTitle`, `FileTitle` and `CategoryTitle` a title of that
  * namespace, `FileName` and `CategoryName` one without the namespace's prefix, `TitleText` a
  * title's text without its namespace).
  */
enum AnswerKind:
  case Id(idType: IdType)
  case Namespace
  case PageTitle, FileTitle, CategoryTitle, FileName, CategoryName, TitleText

  /** An account's name. */
  case UserName

  /** Whoever did something: an account, or none (an IP address, an author of imported edits). */
  case Actor

object AnswerKind:

  /** The kinds that are no id, by the name the docs resource writes. */
  private val Named: Map[String, AnswerKind] =
    Vector(
      Namespace,
      PageTitle,
      FileTitle,
      CategoryTitle,
      FileName,
      CategoryName,
      TitleText,
      UserName,
      Actor
    )
      .map(kind => kind.toString -> kind)
      .toMap

  /** The kind of a name as the docs resource writes it (`RevisionId`, `Namespace`, `PageTitle`, …);
    * throws `IllegalArgumentException` for another.
    */
  private[apidocs] def of(name: String): AnswerKind =
    Named
      .get(name)
      .orElse(IdType.values.find(_.toString == name).map(Id(_)))
      .getOrElse(
        throw IllegalArgumentException(s"an answer key of unknown kind: ${Snippet.literal(name)}")
      )

/** A key of an answer (`title`, `merged[].id`: `[]` steps into each element of an array) and what
  * it holds.
  */
final case class AnswerKey(path: String, kind: AnswerKind)

/** The id an `integer` parameter holds, as `id-params.tsv` names it: the type of the shared model
  * (package `id`) its setter takes.
  */
enum IdType:
  case PageId, RevisionId, UserId, GlobalUserId, LogId, RecentChangeId, BlockId, AbuseLogId,
    AbuseFilterId, FileArchiveId

object IdType:

  /** The id type of a name as the docs resource writes it (`PageId`, …); throws
    * `IllegalArgumentException` for another.
    */
  private[apidocs] def of(name: String): IdType =
    values
      .find(_.toString == name)
      .getOrElse(
        throw IllegalArgumentException(s"an id type of unknown name: ${Snippet.literal(name)}")
      )

/** A form a `user` parameter takes, as its `subtypes` in `paraminfo` name it (`wire`): the case of
  * `user.UserTarget` its setter takes for it (`Cidr` is `UserTarget.Range`).
  */
enum UserType(val wire: String):
  case Name extends UserType("name")
  case Ip extends UserType("ip")
  case Temp extends UserType("temp")
  case Interwiki extends UserType("interwiki")
  case Cidr extends UserType("cidr")
  case Id extends UserType("id")

object UserType:

  /** The user type of a name as the docs resource writes it (`name`, `ip`, …); throws
    * `IllegalArgumentException` for another.
    */
  private[apidocs] def of(wire: String): UserType =
    values
      .find(_.wire == wire)
      .getOrElse(
        throw IllegalArgumentException(s"a user type of unknown name: ${Snippet.literal(wire)}")
      )

/** The form a `string` or `title` parameter takes a title in, as `title-params.tsv` names it
  * (`wire`): `Page` any page (a `title.PageTitle`, `FileName` or `CategoryName`, sent as its
  * title), `FileTitle` and `CategoryTitle` a file or a category in either form sent as its prefixed
  * title, `FileName` and `CategoryName` the same sent as its name without the prefix, `Text` a
  * `title.TitleText`.
  */
enum TitleForm(val wire: String):
  case Page extends TitleForm("page")
  case FileTitle extends TitleForm("file-title")
  case CategoryTitle extends TitleForm("category-title")
  case FileName extends TitleForm("file-name")
  case CategoryName extends TitleForm("category-name")
  case Text extends TitleForm("text")

object TitleForm:

  /** The title form of a name as the docs resource writes it (`page`, …); throws
    * `IllegalArgumentException` for another.
    */
  private[apidocs] def of(wire: String): TitleForm =
    values
      .find(_.wire == wire)
      .getOrElse(
        throw IllegalArgumentException(s"a title form of unknown name: ${Snippet.literal(wire)}")
      )

/** What MediaWiki checks of the members of a group, as the probe recorded it: `Only` exactly one,
  * `Max` at most one, `Least` at least one, `Conflict` none with the trigger.
  */
enum GroupCheck(val wire: String):
  case Only extends GroupCheck("only")
  case Max extends GroupCheck("max")
  case Least extends GroupCheck("least")
  case Conflict extends GroupCheck("conflict")

object GroupCheck:

  /** The check of a name as the docs resource writes it (`only`, …); throws
    * `IllegalArgumentException` for another.
    */
  private[apidocs] def of(wire: String): GroupCheck =
    values
      .find(_.wire == wire)
      .getOrElse(
        throw IllegalArgumentException(s"a group check of unknown name: ${Snippet.literal(wire)}")
      )

/** A group of parameters of a module.
  *
  * @param members
  *   the wire names of its parameters
  * @param trigger
  *   for a `Conflict`, the wire name of the parameter its members may not go with
  * @param recorded
  *   whether MediaWiki checks it (recorded by the probe, or read from its source); `false` for a
  *   group whose members a sum's case sends together
  * @param sum
  *   the index in `ModuleDoc.sums` of the sum that covers it
  */
final case class GroupDoc(
    check: GroupCheck,
    members: Vector[String],
    trigger: Option[String],
    recorded: Boolean,
    sum: Option[Int]
)

/** A group's sum: one setter (or argument of `apply`) whose cases each send their parameters.
  *
  * @param setter
  *   the name of its setter, or of its argument of `apply`
  * @param argumentPosition
  *   its place among the arguments of `apply`, from 0; `None` for a setter
  * @param typeName
  *   the type its setter takes: an own enum as `{Class}.{Enum}`, a shared one as the code writes it
  *   (`PageRef`, `DiffTo`, `Compare.Side`)
  */
final case class SumDoc(
    setter: String,
    argumentPosition: Option[Int],
    typeName: String,
    cases: Vector[CaseDoc]
)

/** A case of a sum and what it sends. */
final case class CaseDoc(name: String, sends: Vector[SendDoc])

/** What a case sends for its members. */
enum SendDoc:

  /** A field of the case: `kind` the type it holds when not the parameter's own (`RevisionId`,
    * `Instant`, …), `encoding` how that is written (`yyyyMMddHHmmss`).
    */
  case Field(
      wire: String,
      field: String,
      optional: Boolean,
      kind: Option[String],
      encoding: Option[String]
  )

  /** A value the case always sends. */
  case Fixed(wire: String, value: String)

  /** A boolean the case always sends, as a flag. */
  case Flag(wire: String)

  /** A shared sum held by the case (`PageRef`), over these members. */
  case Nested(typeName: String, members: Vector[String])

/** One value of an enumeration: its wire form, the name of its case in the generated enum, and its
  * help text, `None` when the help gives none.
  */
final case class ValueDoc(
    wire: String,
    caseName: String,
    deprecated: Boolean,
    description: Option[DocText]
)

/** The enumeration of a parameter: the generated enum's type name, whether it is open (has
  * `Other(value)`), its values with a case, and the internal values of the type list, which no
  * client sends and which have no case.
  */
final case class EnumDoc(
    typeName: String,
    open: Boolean,
    values: Vector[ValueDoc],
    internalValues: Vector[String]
)

/** A named note on a parameter (`singlepageonly`, `modes`, ...) and its text. */
final case class InfoDoc(name: String, text: DocText)

/** One parameter of a module: its names, the names of the generated code that sets it, its facts
  * and its help.
  *
  * The names of code (`setter`, `maxSetter`, `allSetter`) are bare: a caller that writes code from
  * them puts a Scala hard keyword (`type`, `export`, ...) in backticks, and the soft keyword
  * `using` too where the name is an argument of `apply`.
  *
  * @param name
  *   the unprefixed name
  * @param wireName
  *   the name sent, with the module's prefix
  * @param role
  *   how the generated class sets it: a required argument of its `apply`, a setter, or the token
  *   the session fills
  * @param argumentPosition
  *   the place among the arguments of `apply`, from 0; `None` for another role
  * @param setter
  *   the name of the main setter, or of the argument of `apply`; `None` for a member of a sum
  * @param groups
  *   the indices of the module's groups (`ModuleDoc.groups`) it is a member of
  * @param maxSetter
  *   the setter that sends `max` (a limit)
  * @param allSetter
  *   the setter that sends the all specifier
  * @param submodules
  *   whether the parameter selects submodules
  * @param submoduleParamPrefix
  *   the prefix the parameters of the selected submodule take
  * @param description
  *   the help text, `None` when the help gives none
  * @param idType
  *   for an `integer` parameter that holds an id, the type its setter takes; `None` for any other
  * @param userTypes
  *   for a `user` parameter, the forms it takes, in the order of its `subtypes`; empty for any
  *   other
  * @param titleForm
  *   for a parameter that takes a title of the shared model, the form it takes it in; `None` for
  *   any other
  */
final case class ParamDoc(
    name: String,
    wireName: String,
    kind: ParamKind,
    role: ParamRole,
    argumentPosition: Option[Int],
    setter: Option[String],
    groups: Vector[Int],
    maxSetter: Option[String],
    allSetter: Option[String],
    required: Boolean,
    multi: Boolean,
    deprecated: Boolean,
    sensitive: Boolean,
    templateVars: Vector[String],
    allSpecifier: Option[String],
    default: Option[String],
    lowLimit: Option[Int],
    highLimit: Option[Int],
    min: Option[Long],
    max: Option[Long],
    highMax: Option[Long],
    maxBytes: Option[Int],
    maxChars: Option[Int],
    submodules: Boolean,
    submoduleParamPrefix: Option[String],
    enumeration: Option[EnumDoc],
    description: Option[DocText],
    info: Vector[InfoDoc],
    idType: Option[IdType],
    userTypes: Vector[UserType],
    titleForm: Option[TitleForm]
)

/** An example of the help: its query string and its text, `None` when the help gives none. */
final case class ExampleDoc(query: String, description: Option[DocText])

/** One generated module of a set: where its class is, its facts, its help and its parameters in the
  * class's order.
  *
  * @param set
  *   the snapshot set (`core`, `wikibase`, `wikimedia`)
  * @param group
  *   `main`, `action`, `prop`, `list`, `meta` or the snapshot's own group
  * @param dynamicParameters
  *   whether the module takes parameters its metadata does not list
  * @param packageName
  *   the package of the generated class
  * @param description
  *   the module's help text, `None` for a set recorded without help or a module without text
  * @param groups
  *   the groups of its parameters: those MediaWiki checks, then those whose members a sum sends
  *   together
  * @param sums
  *   the sums of its groups, each one setter or one argument of `apply`
  * @param answerKeys
  *   the keys of its answer that hold an id, a namespace or a title, as `id-keys.tsv` names them;
  *   those of every answer are `ApiDocs.sharedAnswerKeys`
  */
final case class ModuleDoc(
    set: String,
    path: String,
    name: String,
    prefix: String,
    group: String,
    generator: Boolean,
    dynamicParameters: Boolean,
    packageName: String,
    className: String,
    licenseTag: Option[String],
    licenseLink: Option[String],
    helpUrls: Vector[String],
    description: Option[DocText],
    examples: Vector[ExampleDoc],
    parameters: Vector[ParamDoc],
    groups: Vector[GroupDoc],
    sums: Vector[SumDoc],
    answerKeys: Vector[AnswerKey]
):

  /** The parameter of this wire name (`cmlimit`), if the module has it. */
  def parameter(wireName: String): Option[ParamDoc] = parameters.find(_.wireName == wireName)
