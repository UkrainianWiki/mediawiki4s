package ua.org.wikimedia.mediawiki4s.modules

import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.{Instant, ZoneOffset}

import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, FilePart, ParamValue, Pipeline}

/** A generated enum value: what goes on the wire. */
trait WireValue:
  def wire: String

/** Where a module sits in the API; `Other` names the kind of an extension's modules (`submodule`,
  * `command`, ...).
  */
enum ModuleGroup:
  case Main, Action, Prop, List, Meta
  case Other(name: String)

/** One parameter of a module, as paraminfo describes it.
  *
  * @param name
  *   unprefixed; a templated one keeps its `{var}`
  * @param wireName
  *   prefix and name
  * @param typeName
  *   the paraminfo type name, or `enum`
  * @param values
  *   for an enumeration, its wire values in the server's order, without internal values; empty for
  *   a parameter that is not an enumeration, and for an open enumeration with no value left
  * @param open
  *   an enumeration that accepts other values too (an extension's, a wiki's own): `values` are then
  *   suggestions, not the whole list
  */
final case class ParamMeta(
    name: String,
    wireName: String,
    typeName: String,
    required: Boolean = false,
    multi: Boolean = false,
    deprecated: Boolean = false,
    sensitive: Boolean = false,
    templated: Boolean = false,
    values: Vector[String] = Vector.empty,
    open: Boolean = false
)

final case class ModuleMeta(
    path: String,
    name: String,
    prefix: String,
    group: ModuleGroup,
    source: String,
    generator: Boolean,
    mustBePosted: Boolean,
    readRights: Boolean,
    writeRights: Boolean,
    deprecated: Boolean,
    dynamicParameters: Boolean,
    tokenType: Option[String],
    parameters: Vector[ParamMeta]
):

  /** Wire names of the sensitive parameters. */
  def sensitiveNames: Set[String] = parameters.filter(_.sensitive).map(_.wireName).toSet

  /** The request of an action module; `IllegalArgumentException` for any other group.
    *
    * `post` is set for a module that must be posted or a request carrying a sensitive parameter
    * (the pipeline also forces POST by parameter name). `write` follows `writeRights`, except for
    * the session actions (`login`, `clientlogin`, `logout`): paraminfo marks them as needing write
    * rights, but the pipeline treats them as unpaced, never-retried, dry-run-exempt requests.
    * `token` is the token type, never a value, and only when the module is not a session action and
    * has a parameter whose wire name is exactly `token`: the session resolves a token only into a
    * parameter of that name, so a module whose token parameter is named otherwise (`createtoken`,
    * `lgtoken`, `logintoken`) gets `None` and the caller supplies its own.
    */
  def request(
      params: Vector[(String, ParamValue)],
      files: Vector[FilePart] = Vector.empty
  ): ApiRequest =
    if group != ModuleGroup.Action then
      throw new IllegalArgumentException(s"$path is not an action module (group $group)")
    val sensitive = sensitiveNames
    // By name: safe because only the Action group reaches here, where `name` is the action.
    val session = Pipeline.SessionActions(name)
    ApiRequest(
      name,
      params,
      files,
      post = mustBePosted || params.exists((name, _) => sensitive(name)),
      write = writeRights && !session,
      token = if session || !parameters.exists(_.wireName == "token") then None else tokenType
    )

/** A set of modules, such as a generated registry. */
trait ModuleSet:
  def modules: Vector[ModuleMeta]

  private lazy val byPath: Map[String, ModuleMeta] =
    modules.reverseIterator.map(m => m.path -> m).toMap

  /** The module with this path; when several have it, the first of `modules`. The lookup is built
    * on the first call, not when the set is constructed, so `modules` may be defined in the body of
    * the implementing object after everything else.
    */
  def get(path: String): Option[ModuleMeta] = byPath.get(path)

/** Helpers for generated parameter classes. */
private[mediawiki4s] object ParamsSupport:

  /** Replaces a parameter of the same name in place, else appends it. */
  def put(
      params: Vector[(String, ParamValue)],
      name: String,
      value: ParamValue
  ): Vector[(String, ParamValue)] =
    val at = params.indexWhere((wire, _) => wire == name)
    if at >= 0 then params.updated(at, name -> value) else params :+ (name -> value)

  def drop(params: Vector[(String, ParamValue)], name: String): Vector[(String, ParamValue)] =
    params.filterNot((wire, _) => wire == name)

  /** Without every parameter of `names`: what a sum's setter removes before it sends its case. */
  def dropAll(
      params: Vector[(String, ParamValue)],
      names: Vector[String]
  ): Vector[(String, ParamValue)] =
    params.filterNot((wire, _) => names.contains(wire))

  /** Whole seconds, UTC. */
  def instant(value: Instant): String =
    DateTimeFormatter.ISO_INSTANT.format(value.truncatedTo(ChronoUnit.SECONDS))

  /** A deleted revision's or an old file version's name as MediaWiki writes it (`yyyyMMddHHmmss`,
    * UTC). An instant with a fraction of a second is refused with an `IllegalArgumentException`: it
    * would otherwise name the whole second.
    */
  def archiveTimestamp(at: Instant): String =
    if at.getNano != 0 then
      throw new IllegalArgumentException(
        s"$at is not a whole second; MediaWiki names a deleted revision or an old file version " +
          "by its second (yyyyMMddHHmmss)"
      )
    ArchiveTimestamp.format(at)

  private val ArchiveTimestamp =
    DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withZone(ZoneOffset.UTC)

  def wire(value: String | WireValue): String = value match
    case s: String    => s
    case w: WireValue => w.wire
