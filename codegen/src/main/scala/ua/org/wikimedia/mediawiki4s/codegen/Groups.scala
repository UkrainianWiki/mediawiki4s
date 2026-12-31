package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

/** How a module checks a group of its parameters, as `ApiBase`'s helpers do: exactly one
  * (`requireOnlyOneParameter`), at most one (`requireMaxOneParameter`), at least one
  * (`requireAtLeastOneParameter`), none of them with a trigger (`requireNoConflictingParameters`,
  * since 1.44, and the modules' own checks that answer the same error).
  */
enum GroupCheck(val wire: String):
  case Only extends GroupCheck("only")
  case Max extends GroupCheck("max")
  case Least extends GroupCheck("least")
  case Conflict extends GroupCheck("conflict")

object GroupCheck:
  def fromWire(wire: String): GroupCheck =
    values.find(_.wire == wire).getOrElse(throw IllegalArgumentException(s"no check $wire"))

/** A group the wiki's answers showed: its check and its members, unprefixed; a `conflict` group's
  * trigger is the parameter none of the members may be sent with.
  */
final case class RecordedGroup(check: GroupCheck, members: Vector[String], trigger: Option[String])

/** What the probe of a module could not get past: the step (`required` or `optional`) and the
  * error's code and key, or the code `budget` with no key when its requests were spent.
  */
final case class Unreached(step: String, code: String, key: String)

/** One module's groups and what its probe did not reach. */
final case class ModuleGroups(
    path: String,
    groups: Vector[RecordedGroup],
    unreached: Vector[Unreached]
)

/** `snapshots/{set}/groups.json`: the groups of every module probed, from a wiki of `mediawiki`. */
final case class GroupsFile(mediawiki: String, modules: Vector[ModuleGroups])

/** The file of the recorded groups. It holds no value that was sent, and its order is fixed, so the
  * same wiki gives the same bytes.
  */
object Groups:
  val FileName: String = "groups.json"

  /** Members sorted, groups by check then members then trigger, without repeats; what was unreached
    * sorted; modules by path.
    */
  def sorted(file: GroupsFile): GroupsFile =
    def module(m: ModuleGroups) = m.copy(
      groups = m.groups
        .map(g => g.copy(members = g.members.sorted.distinct))
        .distinct
        .sortBy(g => (g.check.ordinal, g.members.mkString("|"), g.trigger.getOrElse(""))),
      unreached = m.unreached.distinct.sortBy(u => (u.step, u.code, u.key))
    )
    file.copy(modules = file.modules.map(module).sortBy(_.path))

  def render(file: GroupsFile): String =
    def group(g: RecordedGroup) = ujson.Obj.from(
      Vector[(String, ujson.Value)](
        "check" -> g.check.wire,
        "members" -> ujson.Arr.from(g.members.map(ujson.Str(_)))
      ) ++ g.trigger.map(t => "trigger" -> ujson.Str(t))
    )
    def unreached(u: Unreached) = ujson.Obj("step" -> u.step, "code" -> u.code, "key" -> u.key)
    def module(m: ModuleGroups) = ujson.Obj.from(
      Option.when(m.groups.nonEmpty)("groups" -> ujson.Arr.from(m.groups.map(group))) ++
        Option.when(m.unreached.nonEmpty)("unreached" -> ujson.Arr.from(m.unreached.map(unreached)))
    )
    val s = sorted(file)
    Snapshot.render(
      ujson.Obj(
        "mediawiki" -> s.mediawiki,
        "modules" -> ujson.Obj.from(s.modules.map(m => m.path -> module(m)))
      )
    )

  /** The set's file, sorted; `None` when the set has none. */
  def read(directory: Path): Option[GroupsFile] =
    val path = directory.resolve(FileName)
    Option.when(Files.isRegularFile(path)) {
      val json = ujson.read(Files.readString(path, StandardCharsets.UTF_8))
      def strings(value: ujson.Value) = value.arr.map(_.str).toVector
      def module(path: String, value: ujson.Value) =
        val obj = value.obj
        ModuleGroups(
          path,
          obj.get("groups").toVector.flatMap(_.arr).map { g =>
            RecordedGroup(
              GroupCheck.fromWire(g("check").str),
              strings(g("members")),
              g.obj.get("trigger").map(_.str)
            )
          },
          obj.get("unreached").toVector.flatMap(_.arr).map { u =>
            Unreached(u("step").str, u("code").str, u("key").str)
          }
        )
      sorted(
        GroupsFile(
          json("mediawiki").str,
          json("modules").obj.iterator.map((path, value) => module(path, value)).toVector
        )
      )
    }
