package ua.org.wikimedia.mediawiki4s.codegen

import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.regex.Pattern

import scala.util.control.NonFatal
import scala.util.matching.Regex

/** One request a typed binding sends, as `binding-requests.json` holds it.
  *
  * @param module
  *   the path of the module the binding reads (`query+revisions`)
  * @param label
  *   the claim unit's label (a selection's field, or `row`)
  * @param form
  *   the unit's form (the state or the convenience it reads)
  * @param pairs
  *   the wire parameters in the order the pipeline encodes them, the fixed parameters included
  */
final case class BindingRequest(
    module: String,
    label: String,
    form: String,
    pairs: Vector[(String, String)]
)

/** What the typed bindings send (`target/version-scan/binding-requests.json`, written by core's
  * `ExportBindingRequests`): the requests of the read bindings and the paths of the typed writes,
  * which the scan never sends.
  */
final case class BindingRequests(requests: Vector[BindingRequest], writes: Vector[String])

object BindingRequests:

  /** The export's file; one that cannot be read or has another shape fails with an
    * `IllegalArgumentException` naming the file.
    */
  def read(file: Path): BindingRequests =
    val where = Shown(Option(file.getFileName).fold(file.toString)(_.toString))
    val text =
      try Files.readString(file, StandardCharsets.UTF_8)
      catch
        case e: IOException =>
          throw IllegalArgumentException(s"$where: cannot be read (${e.getClass.getSimpleName})")
    val json =
      try ujson.read(text)
      catch case NonFatal(e) => throw IllegalArgumentException(s"$where: not valid JSON", e)
    try parse(json)
    catch
      case NonFatal(e) =>
        val why = Option(e.getMessage).getOrElse(e.getClass.getSimpleName)
        throw IllegalArgumentException(s"$where: ${Shown(why, MessageLength)}", e)

  /** How much of a failure's message the error quotes. */
  private val MessageLength = 120

  private def parse(json: ujson.Value): BindingRequests =
    BindingRequests(
      requests = json("requests").arr.toVector.map { r =>
        BindingRequest(
          module = r("module").str,
          label = r("label").str,
          form = r("form").str,
          pairs = r("pairs").arr.toVector.map(pair)
        )
      },
      writes = json("writes").arr.toVector.map(_.str)
    )

  private def pair(value: ujson.Value): (String, String) =
    value.arr.toVector match
      case Vector(ujson.Str(name), ujson.Str(text)) => name -> text
      case _ => throw IllegalArgumentException("a pair is not [name, value]")

/** One difference of a module between the baseline and a scanned version.
  *
  * @param kind
  *   `flag:mustbeposted`, `flag:writerights`, `flag:readrights`, `flag:generator` and `prefix` for
  *   the module; `tokentype`, `parameter-added`, `parameter-removed`, `parameter-renamed`, `type`,
  *   `multi`, `required`, `limit`, `values-added` and `values-removed` for a parameter
  * @param parameter
  *   the parameter's name as `paraminfo` gives it (without the module's prefix); `None` for the
  *   module and for a rename
  * @param base
  *   the baseline's value: `true` or `false` for a flag, the old name of a rename, `{key}=` and the
  *   bound for a limit, the removed values joined by `|`
  * @param scanned
  *   the version's value, as `base` (the new name of a rename, the added values)
  */
final case class Change(
    kind: String,
    parameter: Option[String],
    base: Option[String],
    scanned: Option[String]
)

/** The changes of one module present in both, sorted by kind, then parameter. */
final case class ModuleDiff(path: String, changes: Vector[Change])

/** Something the library sends, or a typed write needs, that the version lacks or has otherwise.
  *
  * @param kind
  *   `module-missing`, `parameter-missing`, `value-missing`, `parameter-changed`, `flag-changed`,
  *   `token-changed`, `fixed-missing`, `session-param-missing` or `write-parameter-missing`
  * @param module
  *   the module's path
  * @param parameter
  *   the wire name as the library sends it (`gcmtitle`, `rvcontentformat-main`)
  * @param value
  *   the value the version lacks (`value-missing`, and `fixed-missing` of a value)
  * @param labels
  *   the unit labels whose requests send it, sorted; empty for what no request of the export sends
  *   (the session's parameters, the typed writes)
  * @param detail
  *   what differs, in one line
  */
final case class LibraryMark(
    kind: String,
    module: String,
    parameter: Option[String],
    value: Option[String],
    labels: Vector[String],
    detail: String
)

/** `target/version-scan/{version}/request-diff.json`: a version's `paraminfo` against the baseline,
  * and what of it touches the typed bindings.
  *
  * @param failures
  *   the crawl's failed steps; a module named there, or under one named there, is neither removed
  *   nor marked
  * @param unreadable
  *   the module files that could not be read; treated as `failures`
  * @param added
  *   the modules the version has and the baseline lacks, sorted
  * @param removed
  *   the modules the baseline has and the version lacks, sorted (a failed module is not removed)
  * @param changed
  *   the modules present in both with a change, sorted by path
  * @param library
  *   the marks, sorted by module, kind, parameter, value and detail
  */
final case class RequestDiff(
    version: String,
    mediawiki: Option[String],
    failures: Vector[CrawlFailure],
    unreadable: Vector[CrawlFailure],
    added: Vector[String],
    removed: Vector[String],
    changed: Vector[ModuleDiff],
    library: Vector[LibraryMark]
):

  /** The file's content, in the order of its fields; `Snapshot.render` sorts the keys. */
  def toJson: ujson.Obj =
    ujson.Obj(
      "version" -> version,
      "mediawiki" -> RequestDiff.optional(mediawiki),
      "failures" -> RequestDiff.failuresJson(failures),
      "unreadable" -> RequestDiff.failuresJson(unreadable),
      "added" -> ujson.Arr.from(added.map(ujson.Str(_))),
      "removed" -> ujson.Arr.from(removed.map(ujson.Str(_))),
      "changed" -> ujson.Arr.from(changed.map { module =>
        ujson.Obj(
          "path" -> module.path,
          "changes" -> ujson.Arr.from(module.changes.map { c =>
            ujson.Obj(
              "kind" -> c.kind,
              "parameter" -> RequestDiff.optional(c.parameter),
              "base" -> RequestDiff.optional(c.base),
              "scanned" -> RequestDiff.optional(c.scanned)
            )
          })
        )
      }),
      "library" -> ujson.Arr.from(library.map { m =>
        ujson.Obj(
          "kind" -> m.kind,
          "module" -> m.module,
          "parameter" -> RequestDiff.optional(m.parameter),
          "value" -> RequestDiff.optional(m.value),
          "labels" -> ujson.Arr.from(m.labels.map(ujson.Str(_))),
          "detail" -> m.detail
        )
      })
    )

object RequestDiff:

  private def optional(value: Option[String]): ujson.Value =
    value.fold[ujson.Value](ujson.Null)(ujson.Str(_))

  private def failuresJson(failures: Vector[CrawlFailure]): ujson.Arr =
    ujson.Arr.from(failures.map(f => ujson.Obj("what" -> f.what, "message" -> f.message)))

/** Compares a scanned version's `paraminfo` with the baseline (`snapshots/core/`, MediaWiki 1.43)
  * and marks what the typed bindings send that the version lacks.
  *
  * Each wire name of a request is attributed to the first module the request selects (`main`, the
  * action, `query`'s `prop`, `list` and `meta` values, the generator) whose baseline parameter it
  * is: `{prefix}{name}`, `g{prefix}{name}` for the generator, a templated name by its pattern. A
  * name no selected module of the baseline has is left alone, as is a module the baseline lacks.
  * The fixed and the session parameters are checked once, not per request. A module the version
  * lacks whose `paraminfo` failed, or whose parent's did (the crawl never asked it), or every
  * module when the whole crawl failed, is neither removed nor marked: the crawl's failure is
  * reported instead.
  */
object ScanDiff:

  /** What the pipeline adds to every request. */
  val FixedParams: Vector[(String, String)] =
    Vector("format" -> "json", "formatversion" -> "2", "errorformat" -> "plaintext")

  /** What the session adds to every request while it is logged in. */
  val SessionParams: Vector[String] = Vector("assert", "assertuser")

  /** The detail of a mark of a typed write, which the scan never sends. */
  val WriteDetail: String = "judged from the diff alone: the scan sends no write"

  /** A module a request selects, and whether as the generator (its wire names then start with `g`).
    */
  final case class Selected(path: String, generator: Boolean)

  private val Main = "main"
  private val Action = "action"
  private val Query = "query"
  private val Generator = "generator"
  private val Format = "format"
  private val QueryGroups = Set("prop", "list", "meta")
  private val SubmoduleOf = "query+"
  private val GeneratorPrefix = "g"
  private val Enumeration = "enum"
  private val Pipe = '|'
  private val UnitSeparator = '\u001f'

  private val ParamInfoOf = "paraminfo of "
  private val ModuleFile = "modules/"
  private val JsonSuffix = ".json"

  /** The values of a multi-value parameter: split on `|`, or on U+001F when the value starts with
    * it; the empty ones left out.
    */
  def values(value: String): Vector[String] =
    val parts =
      if value.headOption.contains(UnitSeparator) then value.drop(1).split(UnitSeparator)
      else value.split(Pipe)
    parts.toVector.filter(_.nonEmpty)

  /** The modules a request selects, in order: `main`, the action, then for `action=query` each
    * value of `prop`, `list` and `meta` as `query+{value}` and the generator's.
    */
  def selected(pairs: Vector[(String, String)]): Vector[Selected] =
    val action = pairs.collectFirst { case (Action, value) => value }
    val modules = action.toVector.flatMap { name =>
      val submodules =
        if name != Query then Vector.empty
        else
          pairs.flatMap {
            case (group, value) if QueryGroups(group) =>
              values(value).map(v => Selected(s"$SubmoduleOf$v", generator = false))
            case (Generator, value) =>
              values(value).map(v => Selected(s"$SubmoduleOf$v", generator = true))
            case _ => Vector.empty
          }
      Selected(name, generator = false) +: submodules
    }
    (Selected(Main, generator = false) +: modules).distinct

  /** The diff of `scanned` against `base` (the baseline's modules) and the marks of `library`; the
    * same input in any order gives the same diff.
    */
  def apply(base: Vector[SnapshotModule], scanned: ScanSet, library: BindingRequests): RequestDiff =
    val baseByPath = base.map(m => m.path -> m).toMap
    val scannedByPath = scanned.modules.map(m => m.path -> m).toMap
    val failed = failedUnder(failedPaths(scanned))
    val crawlFailed = scanned.modules.isEmpty && (scanned.failures ++ scanned.unreadable).nonEmpty
    val compared = Compared(baseByPath, scannedByPath, failed)
    val (added, removed, changed) =
      if crawlFailed then (Vector.empty, Vector.empty, Vector.empty)
      else
        (
          scannedByPath.keys.filterNot(baseByPath.contains).toVector.sorted,
          baseByPath.keys.filterNot(p => scannedByPath.contains(p) || failed(p)).toVector.sorted,
          baseByPath.toVector
            .flatMap((path, b) => scannedByPath.get(path).map(s => ModuleDiff(path, changes(b, s))))
            .filter(_.changes.nonEmpty)
            .sortBy(_.path)
        )
    val marks =
      if crawlFailed then Vector.empty
      else
        library.requests.flatMap(r => requestMarks(r, compared)) ++
          fixedMarks(library, compared) ++ sessionMarks(compared) ++
          library.writes.distinct.flatMap(writeMarks(_, compared))
    RequestDiff(
      version = scanned.version,
      mediawiki = scanned.mediawiki,
      failures = scanned.failures.sortBy(f => (f.what, f.message)),
      unreadable = scanned.unreadable.sortBy(f => (f.what, f.message)),
      added = added,
      removed = removed,
      changed = changed,
      library = merged(marks)
    )

  /** The two sets by path, and the paths whose `paraminfo` failed. */
  private final case class Compared(
      base: Map[String, SnapshotModule],
      scanned: Map[String, SnapshotModule],
      failed: String => Boolean
  ):

    /** The version's module, `Right(None)` when it lacks it; `Left` when it lacks it and its crawl,
      * or its parent's, failed.
      */
    def scannedOf(path: String): Either[Unit, Option[SnapshotModule]] =
      scanned.get(path) match
        case None if failed(path) => Left(())
        case found                => Right(found)

  /** A mark before the labels are merged: `label` is the unit that sends it, if any. */
  private final case class Mark(
      kind: String,
      module: String,
      parameter: Option[String],
      value: Option[String],
      label: Option[String],
      detail: String
  )

  /** The marks with one entry per kind, module, parameter, value and detail, each with the labels
    * of every unit behind it, sorted.
    */
  private def merged(marks: Vector[Mark]): Vector[LibraryMark] =
    marks
      .groupBy(m => (m.module, m.kind, m.parameter, m.value, m.detail))
      .toVector
      .sortBy((key, _) => key)
      .map { case ((module, kind, parameter, value, detail), group) =>
        LibraryMark(kind, module, parameter, value, group.flatMap(_.label).distinct.sorted, detail)
      }

  /** Whether a path failed: it or one of its ancestors (`query+foo+bar` under `query+foo` and
    * `query`) is in `paths`. The crawl reaches a submodule only through its parent's `submodules`,
    * so the children of a failed parent were never asked, and their absence says nothing.
    */
  private def failedUnder(paths: Set[String]): String => Boolean =
    path =>
      path.split('+').inits.toVector.filter(_.nonEmpty).exists(parts => paths(parts.mkString("+")))

  /** The paths a failure or an unreadable file names: `crawlTolerant` asks a failed batch again
    * module by module, so a failure names one module (`paraminfo of {path}`), never a batch.
    */
  private def failedPaths(scanned: ScanSet): Set[String] =
    (scanned.failures.map(_.what).collect {
      case what if what.startsWith(ParamInfoOf) => what.stripPrefix(ParamInfoOf)
    } ++ scanned.unreadable.map(_.what).collect {
      case what if what.startsWith(ModuleFile) && what.endsWith(JsonSuffix) =>
        what.stripPrefix(ModuleFile).stripSuffix(JsonSuffix)
    }).toSet

  // the modules' diff

  private def all(module: SnapshotModule): Vector[SnapshotParam] =
    module.parameters ++ module.templated

  private def flag(value: Boolean): Option[String] = Some(value.toString)

  /** The flags of two forms of a module that differ, as changes `flag:{name}`. */
  private def flagChanges(
      b: SnapshotModule,
      s: SnapshotModule,
      generator: Boolean
  ): Vector[Change] =
    Vector(
      Some(("mustbeposted", b.mustBePosted, s.mustBePosted)),
      Some(("writerights", b.writeRights, s.writeRights)),
      Some(("readrights", b.readRights, s.readRights)),
      Option.when(generator)(("generator", b.generator, s.generator))
    ).flatten.collect {
      case (name, before, after) if before != after =>
        Change(s"flag:$name", None, flag(before), flag(after))
    }

  /** The limit keys of a parameter and their values. */
  private def limits(p: SnapshotParam): Vector[(String, Option[String])] =
    Vector(
      "lowlimit" -> p.lowLimit.map(_.toString),
      "highlimit" -> p.highLimit.map(_.toString),
      "min" -> p.min.map(_.toString),
      "max" -> p.max.map(_.toString),
      "highmax" -> p.highMax.map(_.toString)
    )

  /** What differs in two forms of a parameter, its values and token type left out. */
  private def aspectChanges(b: SnapshotParam, s: SnapshotParam): Vector[Change] =
    val name = Some(b.name)
    Vector(
      Option.when(b.typeName != s.typeName)(
        Change("type", name, Some(b.typeName), Some(s.typeName))
      ),
      Option.when(b.multi != s.multi)(Change("multi", name, flag(b.multi), flag(s.multi))),
      Option.when(b.required != s.required)(
        Change("required", name, flag(b.required), flag(s.required))
      )
    ).flatten ++ limits(b).zip(limits(s)).collect {
      case ((key, before), (_, after)) if before != after =>
        Change(
          "limit",
          name,
          Some(s"$key=${before.getOrElse("")}"),
          Some(s"$key=${after.getOrElse("")}")
        )
    }

  private def tokenChange(b: SnapshotParam, s: SnapshotParam): Option[Change] =
    Option.when(b.tokenType != s.tokenType)(
      Change("tokentype", Some(b.name), b.tokenType, s.tokenType)
    )

  private def isEnumeration(p: SnapshotParam): Boolean = p.typeName == Enumeration

  /** Every change of a parameter present in both forms. */
  private def parameterChanges(b: SnapshotParam, s: SnapshotParam): Vector[Change] =
    val values =
      if !isEnumeration(b) || !isEnumeration(s) then Vector.empty
      else
        Vector(
          Option(s.values.filterNot(b.values.contains))
            .filter(_.nonEmpty)
            .map(v => Change("values-added", Some(b.name), None, Some(v.sorted.mkString("|")))),
          Option(b.values.filterNot(s.values.contains))
            .filter(_.nonEmpty)
            .map(v => Change("values-removed", Some(b.name), Some(v.sorted.mkString("|")), None))
        ).flatten
    aspectChanges(b, s) ++ tokenChange(b, s) ++ values

  /** Whether two parameters could be one renamed: the same type, multi and values. */
  private def alike(b: SnapshotParam, s: SnapshotParam): Boolean =
    b.typeName == s.typeName && b.multi == s.multi && b.values == s.values

  /** Every change of a module present in both, sorted by kind, then parameter. */
  private def changes(b: SnapshotModule, s: SnapshotModule): Vector[Change] =
    val before = all(b).map(p => p.name -> p).toMap
    val after = all(s).map(p => p.name -> p).toMap
    val removed = before.keys.filterNot(after.contains).toVector.sorted
    val added = after.keys.filterNot(before.contains).toVector.sorted
    val pairs = for
      r <- removed
      a <- added
      if alike(before(r), after(a))
    yield (r, a)
    val renamed = if pairs.size == 1 then pairs else Vector.empty
    val renamedFrom = renamed.map((r, _) => r).toSet
    val renamedTo = renamed.map((_, a) => a).toSet
    val module = Vector(
      Option.when(b.prefix != s.prefix)(Change("prefix", None, Some(b.prefix), Some(s.prefix)))
    ).flatten ++ flagChanges(b, s, generator = true)
    val parameters =
      renamed.map((r, a) => Change("parameter-renamed", None, Some(r), Some(a))) ++
        added.filterNot(renamedTo).map(a => Change("parameter-added", Some(a), None, None)) ++
        removed.filterNot(renamedFrom).map(r => Change("parameter-removed", Some(r), None, None)) ++
        common(before, after)
    (module ++ parameters).sortBy(c => (c.kind, c.parameter, c.base, c.scanned))

  /** The changes of the parameters present in both. */
  private def common(
      before: Map[String, SnapshotParam],
      after: Map[String, SnapshotParam]
  ): Vector[Change] =
    for
      (name, p) <- before.toVector
      q <- after.get(name).toVector
      change <- parameterChanges(p, q)
    yield change

  // what the library sends

  /** `{what}: {base} in the baseline, {scanned} here`. */
  private def changedDetail(c: Change): String =
    val what = c.kind.stripPrefix("flag:")
    s"$what: ${c.base.getOrElse("none")} in the baseline, ${c.scanned.getOrElse("none")} here"

  /** The wire name of a parameter of a selected module (a templated one with its variables). */
  private def wireName(module: SnapshotModule, selected: Selected, p: SnapshotParam): String =
    (if selected.generator then GeneratorPrefix else "") + module.prefix + p.name

  private val Variable = "\\{[^}]+\\}"

  /** A templated name's pattern: each variable stands for one or more characters. */
  private def pattern(template: String): Regex =
    Regex(template.split(Variable, -1).map(Pattern.quote).mkString(".+"))

  private def owns(module: SnapshotModule, selected: Selected, p: SnapshotParam, wire: String) =
    val name = wireName(module, selected, p)
    if p.templateVars.isEmpty then name == wire else pattern(name).matches(wire)

  /** The version's form of a baseline parameter: the parameter of the same wire name. */
  private def counterpart(
      b: SnapshotModule,
      p: SnapshotParam,
      s: SnapshotModule
  ): Option[SnapshotParam] =
    all(s).find(q =>
      s.prefix + q.name == b.prefix + p.name && q.templateVars.isEmpty == p.templateVars.isEmpty
    )

  /** The marks of one request of a read binding. */
  private def requestMarks(request: BindingRequest, compared: Compared): Vector[Mark] =
    val label = Some(request.label)
    val modules = selected(request.pairs).flatMap(s => compared.base.get(s.path).map(s -> _))
    val ofModules = modules.flatMap { (sel, b) =>
      compared.scannedOf(b.path) match
        case Left(_)     => Vector.empty
        case Right(None) =>
          Vector(Mark("module-missing", b.path, None, None, label, s"the version has no ${b.path}"))
        case Right(Some(s)) =>
          (flagChanges(b, s, sel.generator) ++ tokenChanges(b, s)).map(c =>
            Mark(markKind(c), b.path, tokenParameter(b, sel, c), None, label, changedDetail(c))
          )
    }
    val skipped = FixedParams.map((name, _) => name).toSet ++ SessionParams
    val ofParameters = for
      (wire, value) <- request.pairs.filterNot((name, _) => skipped(name))
      (b, p) <- owner(modules, wire).toVector
      mark <- sentMarks(b, p, wire, value, label, compared)
    yield mark
    ofModules ++ ofParameters

  /** The first selected module whose baseline parameter `wire` is, and that parameter. */
  private def owner(
      modules: Vector[(Selected, SnapshotModule)],
      wire: String
  ): Option[(SnapshotModule, SnapshotParam)] =
    modules.iterator
      .map((sel, b) => all(b).find(owns(b, sel, _, wire)).map(p => (b, p)))
      .collectFirst { case Some(found) => found }

  private def markKind(c: Change): String =
    if c.kind == "tokentype" then "token-changed" else "flag-changed"

  /** The token parameters whose type differs. */
  private def tokenChanges(b: SnapshotModule, s: SnapshotModule): Vector[Change] =
    for
      p <- all(b).filter(_.tokenType.isDefined)
      q <- counterpart(b, p, s).toVector
      change <- tokenChange(p, q).toVector
    yield change

  private def tokenParameter(b: SnapshotModule, sel: Selected, c: Change): Option[String] =
    c.parameter.flatMap(name => all(b).find(_.name == name)).map(wireName(b, sel, _))

  /** The marks of one sent parameter of a module the version has. */
  private def sentMarks(
      b: SnapshotModule,
      p: SnapshotParam,
      wire: String,
      value: String,
      label: Option[String],
      compared: Compared
  ): Vector[Mark] =
    compared.scannedOf(b.path) match
      case Left(_) | Right(None) => Vector.empty
      case Right(Some(s))        =>
        counterpart(b, p, s) match
          case None =>
            Vector(
              Mark(
                "parameter-missing",
                b.path,
                Some(wire),
                None,
                label,
                s"the version's ${b.path} has no parameter $wire"
              )
            )
          case Some(q) =>
            val changed = aspectChanges(p, q).map(c =>
              Mark("parameter-changed", b.path, Some(wire), None, label, changedDetail(c))
            )
            val sent = if p.multi then values(value) else Vector(value).filter(_.nonEmpty)
            val missing =
              if !isEnumeration(q) || p.selectsSubmodules || q.selectsSubmodules then Vector.empty
              else
                sent.filterNot(v => q.values.contains(v) || q.allSpecifier.contains(v)).map { v =>
                  Mark(
                    "value-missing",
                    b.path,
                    Some(wire),
                    Some(v),
                    label,
                    s"$wire of the version has no value $v"
                  )
                }
            changed ++ missing

  /** The module a fixed parameter belongs to in the baseline: `main`, or the format module `format`
    * names (`formatversion` is a parameter of `json`, not of `main`); `main` when neither has it.
    */
  private def fixedOwner(name: String, compared: Compared): String =
    val format = FixedParams.collectFirst { case (Format, value) => value }
    (Main +: format.toVector)
      .find(path => compared.base.get(path).exists(_.parameters.exists(_.name == name)))
      .getOrElse(Main)

  /** The fixed parameters against the version's module of each, labelled by the units that send
    * them.
    */
  private def fixedMarks(library: BindingRequests, compared: Compared): Vector[Mark] =
    for
      (name, value) <- FixedParams
      mark <- fixedMark(name, value, compared).toVector
      label <- sending(library, name, value)
    yield mark.copy(label = label)

  /** The mark of one fixed parameter, without its label; `None` when the version has it. */
  private def fixedMark(name: String, value: String, compared: Compared): Option[Mark] =
    val owner = fixedOwner(name, compared)
    compared.scannedOf(owner) match
      case Left(_)     => None
      case Right(None) =>
        Some(Mark("fixed-missing", owner, Some(name), None, None, s"the version has no $owner"))
      case Right(Some(s)) =>
        s.parameters.find(_.name == name) match
          case None =>
            val detail = s"the version's $owner has no parameter $name"
            Some(Mark("fixed-missing", owner, Some(name), None, None, detail))
          case Some(q) if isEnumeration(q) && !q.values.contains(value) =>
            val detail = s"$name of the version has no value $value"
            Some(Mark("fixed-missing", owner, Some(name), Some(value), None, detail))
          case Some(_) => None

  /** The labels of the units that send a pair; one empty label when none does. */
  private def sending(
      library: BindingRequests,
      name: String,
      value: String
  ): Vector[Option[String]] =
    val labels = library.requests.filter(_.pairs.contains(name -> value)).map(r => Some(r.label))
    if labels.isEmpty then Vector(None) else labels

  /** The session's parameters against the version's `main`; no request of the export sends them. */
  private def sessionMarks(compared: Compared): Vector[Mark] =
    compared.scannedOf(Main).toOption.flatten.toVector.flatMap { main =>
      SessionParams.filterNot(name => main.parameters.exists(_.name == name)).map { name =>
        Mark(
          "session-param-missing",
          Main,
          Some(name),
          None,
          None,
          s"the session sends it while logged in; the version's $Main has no parameter $name"
        )
      }
    }

  /** The marks of a typed write, judged from the diff alone. */
  private def writeMarks(path: String, compared: Compared): Vector[Mark] =
    compared.base.get(path).toVector.flatMap { b =>
      compared.scannedOf(path) match
        case Left(_)     => Vector.empty
        case Right(None) =>
          Vector(
            Mark(
              "module-missing",
              path,
              None,
              None,
              None,
              s"the version has no $path; $WriteDetail"
            )
          )
        case Right(Some(s)) =>
          val write = Selected(path, generator = false)
          val missing = all(b).filter(p => counterpart(b, p, s).isEmpty).map { p =>
            Mark(
              "write-parameter-missing",
              path,
              Some(wireName(b, write, p)),
              None,
              None,
              WriteDetail
            )
          }
          val changed = (flagChanges(b, s, generator = false) ++ tokenChanges(b, s)).map(c =>
            Mark(
              markKind(c),
              path,
              tokenParameter(b, write, c),
              None,
              None,
              s"${changedDetail(c)}; $WriteDetail"
            )
          )
          missing ++ changed
    }
