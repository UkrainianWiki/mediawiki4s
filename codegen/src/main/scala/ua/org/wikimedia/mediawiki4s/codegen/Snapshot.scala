package ua.org.wikimedia.mediawiki4s.codegen

import java.io.{IOException, UncheckedIOException}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.regex.Pattern
import java.util.{Arrays, Locale}

import scala.collection.immutable.{SortedMap, TreeSet}
import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

/** The configuration of a snapshot set, read from `snapshots/{name}/set.json`.
  *
  * @param enumsAsString
  *   the unprefixed names of parameters whose values people define on a wiki (tag names, wiki ids,
  *   language codes, ...): `write` records an enumeration of such a name as a plain string, so the
  *   snapshot keeps none of its values (the optional key `enumsAsString`)
  * @param excludedExamples
  *   examples of the help the set leaves out, as `{path}#{index}` (the example's position in the
  *   module's help; the optional key `excludedExamples`)
  * @param docsOutput
  *   the directory, inside the repository, of the set's docs resource `docs.json`; `None` writes
  *   none (the optional key `docsOutput`)
  * @param excludedValues
  *   wire values the recording wiki defines for its own tests (a user group of the test container):
  *   `write` drops them from every enumeration, so the snapshot and the generated code keep none,
  *   and `read` refuses a module file that still holds one (the optional key `excludedValues`)
  */
final case class SetConfig(
    name: String,
    source: String,
    mediawiki: Option[String],
    moduleSources: Vector[String],
    pkg: String,
    output: String,
    testOutput: String,
    registry: String,
    enumsAsString: Vector[String] = Vector.empty,
    excludedExamples: Vector[String] = Vector.empty,
    docsOutput: Option[String] = None,
    excludedValues: Vector[String] = Vector.empty
)

/** What a crawl wrote about a set, from `manifest.json`.
  *
  * @param help
  *   whether every module file has a help file beside it in `help/` (`false` when the key is
  *   missing: a set recorded before the help was kept)
  * @param unpairedHelp
  *   the help texts kept whole because their parts could not be told apart: `{path}` for a module's
  *   description or examples, `{path}:{param}` for a parameter's texts
  * @param droppedExamples
  *   the examples left out of the help files
  * @param excludedValues
  *   the values the recording dropped because the set excludes them (`SetConfig.excludedValues`),
  *   as `{path}:{param}={value}`, sorted; empty, and the key absent, when none was there
  */
final case class Manifest(
    set: String,
    mediawiki: String,
    source: String,
    date: LocalDate,
    modules: Vector[String],
    droppedKeys: Vector[String],
    help: Boolean,
    unpairedHelp: Vector[String],
    droppedExamples: Vector[String],
    excludedValues: Vector[String]
)

final case class SnapshotParam(
    index: Int,
    name: String,
    typeName: String,
    values: Vector[String],
    required: Boolean,
    multi: Boolean,
    default: Option[String],
    deprecated: Boolean,
    sensitive: Boolean,
    lowLimit: Option[Int],
    highLimit: Option[Int],
    min: Option[Long],
    max: Option[Long],
    highMax: Option[Long],
    maxBytes: Option[Int],
    maxChars: Option[Int],
    allSpecifier: Option[String],
    deprecatedValues: Set[String],
    internalValues: Set[String],
    subtypes: Vector[String],
    tokenType: Option[String],
    selectsSubmodules: Boolean,
    submoduleParamPrefix: Option[String],
    templateVars: Vector[String]
)

final case class SnapshotModule(
    path: String,
    name: String,
    prefix: String,
    group: Option[String],
    source: Option[String],
    generator: Boolean,
    mustBePosted: Boolean,
    readRights: Boolean,
    writeRights: Boolean,
    deprecated: Boolean,
    internal: Boolean,
    dynamicParameters: Boolean,
    parameters: Vector[SnapshotParam],
    templated: Vector[SnapshotParam]
)

/** A set as `snapshots/{name}/` stores it; `help` by module path, empty for a set without help. */
final case class SnapshotSet(
    config: SetConfig,
    manifest: Manifest,
    modules: Vector[SnapshotModule],
    help: Map[String, ModuleHelp],
    groups: Option[GroupsFile] = None
)

/** The normalised, stable form of `paraminfo` module objects, on disk and in memory. */
object Snapshot:

  val ModuleKeys: Vector[String] = Vector(
    "classname",
    "deprecated",
    "dynamicparameters",
    "generator",
    "group",
    "internal",
    "mustbeposted",
    "name",
    "parameters",
    "path",
    "prefix",
    "readrights",
    "source",
    "templatedparameters",
    "writerights"
  )

  val ParameterKeys: Vector[String] = Vector(
    "allowsduplicates",
    "allspecifier",
    "default",
    "deprecated",
    "deprecatedvalues",
    "extranamespaces",
    "highlimit",
    "highmax",
    "index",
    "internalvalues",
    "lowlimit",
    "max",
    "maxbytes",
    "maxchars",
    "min",
    "multi",
    "mustExist",
    "name",
    "required",
    "sensitive",
    "submoduleparamprefix",
    "submodules",
    "subtypes",
    "templatevars",
    "tokentype",
    "type"
  )

  private val DroppedModuleKeys =
    Set(
      "description",
      "examples",
      "helpurls",
      "licenselink",
      "licensetag",
      "sourcename",
      "deprecationhelp"
    )

  /** Parameter keys dropped without a report: help text, the session's limit, and Wikibase's
    * `allowId` (whether an entity id may stand for a title), which the generator does not read.
    */
  private val DroppedParameterKeys = Set("description", "info", "limit", "allowId")

  /** The object with every nested object's keys in sorted order; arrays keep their order. */
  private def sorted(value: ujson.Value): ujson.Value = value match
    case obj: ujson.Obj =>
      ujson.Obj.from(SortedMap.from(obj.value).map((k, v) => k -> sorted(v)))
    case arr: ujson.Arr => ujson.Arr.from(arr.value.map(sorted))
    case other          => other

  private def normaliseParameter(
      parameter: ujson.Value,
      reported: collection.mutable.Set[String]
  ): ujson.Value =
    val kept = parameter.obj.toVector.flatMap { (key, value) =>
      if ParameterKeys.contains(key) then Some(key -> sorted(value))
      else
        if !DroppedParameterKeys.contains(key) then reported += s"parameter:$key"
        None
    }
    ujson.Obj.from(SortedMap.from(kept))

  /** A module as the snapshot keeps it, and the keys it did not know, `module:{key}` or
    * `parameter:{key}`, sorted.
    */
  final case class Normalised(kept: ujson.Obj, reported: Vector[String])

  /** The kept object and the reported keys. */
  def normalise(module: ujson.Value): Normalised =
    val reported = collection.mutable.Set.empty[String]
    val kept = module.obj.toVector.flatMap { (key, value) =>
      if ModuleKeys.contains(key) then
        key match
          case "parameters" | "templatedparameters" =>
            Some(key -> ujson.Arr.from(value.arr.map(normaliseParameter(_, reported))))
          case "dynamicparameters" =>
            Some(key -> (if value == ujson.False then ujson.False else ujson.True))
          case _ => Some(key -> sorted(value))
      else
        if !DroppedModuleKeys.contains(key) then reported += s"module:$key"
        None
    }
    Normalised(ujson.Obj.from(SortedMap.from(kept)), TreeSet.from(reported).toVector)

  /** The kept module with every parameter or templated parameter that is an enumeration (its `type`
    * a list) and whose name is listed turned into a plain string: `"type": "string"`, without
    * `deprecatedvalues` and `internalvalues`. Other parameters are left as they are.
    */
  private def enumsAsString(module: ujson.Obj, names: Set[String]): ujson.Obj =
    if names.isEmpty then module
    else
      def plain(parameter: ujson.Value): ujson.Value = parameter match
        case p: ujson.Obj
            if p.value.get("name").exists(n => n.strOpt.exists(names)) &&
              p.value.get("type").exists(_.arrOpt.isDefined) =>
          ujson.Obj.from(p.value.toVector.collect {
            case ("type", _) => "type" -> ujson.Str("string")
            case (k, v) if k != "deprecatedvalues" && k != "internalvalues" => k -> v
          })
        case other => other
      ujson.Obj.from(module.value.toVector.map {
        case (key @ ("parameters" | "templatedparameters"), list: ujson.Arr) =>
          key -> ujson.Arr.from(list.value.map(plain))
        case other => other
      })

  /** The kept module without the excluded values, and what was dropped as `{path}:{param}={value}`.
    * A value goes from the `type` list of every parameter and templated parameter, from its
    * `deprecatedvalues` and `internalvalues`, and from the keys of its `submodules`; nothing else
    * changes.
    */
  private def excludeValues(module: ujson.Obj, values: Set[String]): (ujson.Obj, Vector[String]) =
    if values.isEmpty then (module, Vector.empty)
    else
      val path = module.value.get("path").collect { case ujson.Str(p) => p }.getOrElse("")
      val dropped = collection.mutable.Set.empty[String]
      def excluded(value: ujson.Value): Option[String] = value match
        case ujson.Str(v) if values(v)                                           => Some(v)
        case o: ujson.Obj if o.value.get("name").exists(_.strOpt.exists(values)) =>
          o.value.get("name").map(_.str)
        case _ => None
      def without(name: String, list: ujson.Arr): ujson.Arr =
        ujson.Arr.from(list.value.filter { v =>
          val hit = excluded(v)
          hit.foreach(value => dropped += s"$path:$name=$value")
          hit.isEmpty
        })
      def kept(parameter: ujson.Value): ujson.Value = parameter match
        case p: ujson.Obj =>
          val name = p.value.get("name").collect { case ujson.Str(n) => n }.getOrElse("")
          ujson.Obj.from(p.value.toVector.map {
            case (key @ ("type" | "deprecatedvalues" | "internalvalues"), list: ujson.Arr) =>
              key -> without(name, list)
            case ("submodules", map: ujson.Obj) =>
              "submodules" -> ujson.Obj.from(map.value.toVector.filter { (value, _) =>
                if values(value) then dropped += s"$path:$name=$value"
                !values(value)
              })
            case other => other
          })
        case other => other
      val result = ujson.Obj.from(module.value.toVector.map {
        case (key @ ("parameters" | "templatedparameters"), list: ujson.Arr) =>
          key -> ujson.Arr.from(list.value.map(kept))
        case other => other
      })
      (result, TreeSet.from(dropped).toVector)

  /** Sorted keys at every level, two-space indent, UTF-8 characters as they are, a final newline.
    */
  def render(value: ujson.Value): String =
    ujson.write(sorted(value), indent = Indent, escapeUnicode = false) + "\n"

  /** The indent of a rendered file. */
  private val Indent = 2

  /** Reads and parses one file of a set. A failure of any kind (not readable, not JSON, wrong
    * shape, a missing key, a number out of range) becomes an `IllegalArgumentException` of one
    * line: `snapshots/{set}/{file}: {what}`.
    */
  private def readFile[A](directory: Path, file: String)(read: ujson.Value => A): A =
    val where = s"snapshots/${Shown(directory.getFileName.toString)}/${Shown(file)}"
    try parseFile(directory.resolve(file))(read)
    catch
      case e: IllegalArgumentException =>
        throw IllegalArgumentException(s"$where: ${e.getMessage}", Option(e.getCause).orNull)

  /** Reads and parses one file; a failure of any kind becomes an `IllegalArgumentException` whose
    * message is what failed alone, without the file (`readFile` adds it).
    */
  private def parseFile[A](file: Path)(read: ujson.Value => A): A =
    val text =
      try Files.readString(file, StandardCharsets.UTF_8)
      catch
        case e: IOException =>
          throw IllegalArgumentException(s"cannot be read (${e.getClass.getSimpleName})")
    val json =
      try ujson.read(text)
      catch
        case NonFatal(e) =>
          throw IllegalArgumentException("not valid JSON", e)
    try read(json)
    catch
      case NonFatal(e) =>
        throw IllegalArgumentException(describe(e), e)

  /** How much of a failure's first line a message quotes. */
  private val MessageLength = 120

  /** The first line of a failure's message, cut short: a reader's message may quote the input. */
  private def describe(e: Throwable): String =
    val text = Option(e.getMessage).getOrElse(e.getClass.getSimpleName).linesIterator.nextOption()
    val line = text.getOrElse("").trim
    val short = Shown(line, MessageLength)
    if e.isInstanceOf[NoSuchElementException] then s"missing or wrong key ($short)"
    else if short.isEmpty then s"not valid (${e.getClass.getSimpleName})"
    else short

  def readConfig(directory: Path): SetConfig = readFile(directory, "set.json") { json =>
    SetConfig(
      name = directory.getFileName.toString,
      source = json("source").str,
      mediawiki = json.obj.get("mediawiki").map(_.str),
      moduleSources = json("moduleSources").arr.map(_.str).toVector,
      pkg = json("package").str,
      output = json("output").str,
      testOutput = json("testOutput").str,
      registry = json("registry").str,
      enumsAsString =
        json.obj.get("enumsAsString").map(_.arr.map(_.str).toVector).getOrElse(Vector.empty),
      excludedExamples =
        json.obj.get("excludedExamples").map(_.arr.map(_.str).toVector).getOrElse(Vector.empty),
      docsOutput = json.obj.get("docsOutput").map(_.str),
      excludedValues =
        json.obj.get("excludedValues").map(_.arr.map(_.str).toVector).getOrElse(Vector.empty)
    )
  }

  private def bytes(text: String): Array[Byte] = text.getBytes(StandardCharsets.UTF_8)

  /** Writes `text` unless the file already holds it; true when it was written. */
  private[codegen] def writeIfChanged(file: Path, text: String): Boolean =
    val content = bytes(text)
    if Files.exists(file) && Arrays.equals(Files.readAllBytes(file), content) then false
    else
      Files.write(file, content)
      true

  private[codegen] val PathPattern = "[A-Za-z0-9_-]+(\\+[A-Za-z0-9_-]+)*".r

  private def printable(text: String): String = Shown(text)

  /** Whether a set of these module sources keeps a module object: its `source` is one of them. A
    * module without a `source` is not kept; one whose `source` is not a string is refused, naming
    * its file.
    */
  def keeps(moduleSources: Vector[String]): ujson.Value => Boolean =
    module =>
      module.objOpt.flatMap(_.get("source")) match
        case None                    => false
        case Some(ujson.Str(source)) => moduleSources.contains(source)
        case Some(_)                 =>
          val file = module.objOpt
            .flatMap(_.get("path"))
            .collect { case ujson.Str(path) => s"modules/${printable(path)}.json" }
            .getOrElse("a module without a path")
          throw IllegalArgumentException(s"$file: the module's source is not a string")

  /** Every kept module has a path that is one safe file name, and no two share one. */
  private[codegen] def validatePaths(paths: Seq[Option[ujson.Value]]): Unit =
    val strings = paths.map {
      case Some(ujson.Str(p)) if PathPattern.matches(p) => p
      case Some(ujson.Str(p))                           =>
        throw new IllegalArgumentException(s"Module path is not a safe name: '${printable(p)}'")
      case other =>
        throw new IllegalArgumentException(s"Module path is missing or not a string: ${other
            .fold("absent")(v => printable(ujson.write(v)))}")
    }
    strings.groupBy(identity).collectFirst { case (p, list) if list.size > 1 => p }.foreach { p =>
      throw new IllegalArgumentException(s"Two modules have the path '${printable(p)}'")
    }
    strings
      .groupBy(_.toLowerCase(Locale.ROOT))
      .values
      .map(_.sorted)
      .toVector
      .sortBy(_.head)
      .find(_.size > 1)
      .foreach { clash =>
        throw new IllegalArgumentException(
          "Two modules have paths that differ only in case: " +
            clash.map(p => s"'${printable(p)}'").mkString(" and ")
        )
      }

  private def intField(module: String, param: String, key: String, value: ujson.Value): Int =
    longField(module, param, key, value) match
      case n if n.isValidInt => n.toInt
      case _                 => bad(module, param, key, value)

  /** 2^53: the largest whole number a double holds exactly, so a JSON number reads as a `Long`. */
  private val MaxExact = 9.007199254740992e15

  private def longField(module: String, param: String, key: String, value: ujson.Value): Long =
    value match
      case ujson.Num(n) if n.isWhole && n >= -MaxExact && n <= MaxExact =>
        n.toLong
      case _ => bad(module, param, key, value)

  private def bad(module: String, param: String, key: String, value: ujson.Value): Nothing =
    throw new IllegalArgumentException(
      s"Module '${printable(module)}', parameter '${printable(param)}', key '$key': " +
        s"not a whole number in range: ${printable(ujson.write(value))}"
    )

  /** Writes the files of a folder, `{name}{extension}` each, and removes its other files with that
    * extension (not those in a folder of it, nor files of another kind); true when a file was
    * written or removed.
    */
  private[codegen] def replaceFiles(
      folder: Path,
      extension: String,
      files: Vector[(String, String)]
  ): Boolean =
    Files.createDirectories(folder)
    // Every file is written, then whether any changed: counting reads the whole sequence, which
    // `exists` or a lazy `map` would not.
    val written =
      files.count((name, text) => writeIfChanged(folder.resolve(s"$name$extension"), text))
    val wanted = files.map((name, _) => s"$name$extension").toSet
    val present =
      val stream = Files.list(folder)
      try stream.iterator().asScala.toList
      finally stream.close()
    val stale = present.filter { file =>
      val name = file.getFileName.toString
      Files.isRegularFile(file) && name.endsWith(extension) && !wanted.contains(name)
    }
    stale.foreach(Files.delete)
    written > 0 || stale.nonEmpty

  /** The extension of a set's module and help files. */
  private val Json = ".json"

  private val NoHelp = "a recording needs help for every module"

  /** The help of every kept module, from its replies, and the texts that could not be paired. A
    * value keeps its text only when the module as written lists it, so a parameter recorded as a
    * string (`enumsAsString`) keeps none and the help file agrees with the module file. The help
    * then goes through `HelpFilter`, whose drops are the third part; a kept text that still names
    * an account through a user page, an account's special page or an account template
    * (`HelpFilter.accountLink`) is refused, by its file and place. The kept help is checked against
    * the module as written (`checkHelp`, as `read` checks it), so replies of the help passes that
    * differ from the module pass (a deploy between them) are refused, and so is an entry of
    * `excludedExamples` that names no example of the replies.
    */
  private def helpOf(
      kept: Vector[ujson.Obj],
      help: Map[String, HelpReply],
      config: SetConfig
  ): Vector[(ModuleHelp, Vector[String], Vector[String])] =
    if help.isEmpty then throw IllegalArgumentException(s"$NoHelp; the crawl gave none")
    val helps = kept.map { written =>
      val path = written("path").str
      val reply = help.getOrElse(
        path,
        throw IllegalArgumentException(s"$NoHelp; there is none for '${printable(path)}'")
      )
      val (module, unpaired) = Help.fromReply(reply, written)
      if module.path != path then
        throw IllegalArgumentException(
          s"the help given for '${printable(path)}' is of '${printable(module.path)}'"
        )
      val (filtered, dropped) = HelpFilter(written, module, config)
      val file = s"help/${printable(path)}.json"
      HelpFilter.accountLink(filtered).foreach { at =>
        throw IllegalArgumentException(
          s"$file: the text at ${printable(at)} names an account " +
            "outside the placeholders through a user page, an account's special page or an " +
            "account template; nothing is written (make HelpFilter " +
            "drop it, or list the example in excludedExamples, and record again)"
        )
      }
      checkHelp(file, filtered, readModule(written))
      (path, module.examples.size, (filtered, unpaired, dropped))
    }
    val examples = helps.map((path, count, _) => path -> count).toMap
    config.excludedExamples.foreach { entry =>
      val matches = entry match
        case ExampleId(path, index) => examples.get(path).exists(count => index.toInt < count)
        case _                      => false
      if !matches then
        throw IllegalArgumentException(
          s"set.json: excludedExamples lists ${Shown.quoted(entry)}, which names no example of " +
            "the modules the set keeps; nothing is written (an example's index is its place in " +
            "the module's help, from 0)"
        )
    }
    helps.map((_, _, result) => result)

  /** An entry of `excludedExamples`: `{path}#{index}`. */
  private val ExampleId = "(.+)#(0|[1-9][0-9]{0,8})".r

  /** A help file agrees with its module file: it names each parameter once, only the module's
    * parameters (plain or templated), every one of them or none (a module whose text was left out
    * under its licence), and of each only the values the module file records. `at` names the help
    * file in a message.
    */
  private def checkHelp(at: String, help: ModuleHelp, module: SnapshotModule): Unit =
    helpDisagreement(help, module).foreach(problem =>
      throw IllegalArgumentException(s"$at: $problem")
    )

  /** What makes a help disagree with its module file (see `checkHelp`), the first found; `None`
    * when it agrees.
    */
  private[codegen] def helpDisagreement(help: ModuleHelp, module: SnapshotModule): Option[String] =
    val moduleFile = s"modules/${printable(module.path)}.json"
    val all = module.parameters ++ module.templated
    val parameters = all.map(p => p.name -> p).toMap
    val named = help.parameters.map((name, _) => name)
    val twice = named
      .groupBy(identity)
      .collect { case (name, list) if list.size > 1 => name }
      .toVector
      .sorted
      .headOption
      .map(name => s"names parameter ${Shown.quoted(name)} more than once")
    def unknown = help.parameters.iterator
      .flatMap { (pname, text) =>
        parameters.get(pname) match
          case None            => Some(s"parameter ${Shown.quoted(pname)} is not in $moduleFile")
          case Some(parameter) =>
            text.values.collectFirst {
              case (value, _) if !parameter.values.contains(value) =>
                s"value ${Shown.quoted(value)} of ${Shown.quoted(pname)} is not in $moduleFile"
            }
      }
      .nextOption()
    def leftOut = Option
      .when(named.nonEmpty)(all.map(_.name).find(name => !named.contains(name)))
      .flatten
      .map(name => s"leaves out parameter ${Shown.quoted(name)} of $moduleFile")
    twice.orElse(unknown).orElse(leftOut)

  /** Writes modules, their help files and the manifest; returns true when a file was written or
    * removed. A value the set excludes (`SetConfig.excludedValues`) is dropped from every module
    * before the help is paired, so the help keeps no text of it, and the manifest lists each drop
    * under `excludedValues` (the key only when there is one). `help` holds the replies of every
    * module the set keeps (it may hold others, of modules the set leaves out); an empty map, or a
    * kept module without help, is refused before anything is written, and so are two modules whose
    * paths differ only in case.
    */
  def write(
      directory: Path,
      config: SetConfig,
      mediawiki: String,
      modules: Seq[ujson.Value],
      help: Map[String, HelpReply],
      today: LocalDate
  ): Boolean =
    val normalised = modules
      .filter(keeps(config.moduleSources))
      .map(normalise)
      .map(n => n.copy(kept = enumsAsString(n.kept, config.enumsAsString.toSet)))
      .sortBy(_.kept.value.get("path").collect { case ujson.Str(p) => p }.getOrElse(""))
    validatePaths(normalised.map(_.kept.value.get("path")))
    val (kept, drops) =
      normalised.map(n => excludeValues(n.kept, config.excludedValues.toSet)).toVector.unzip
    val excluded = TreeSet.from(drops.flatten).toVector
    val paths = kept.map(_("path").str)
    val helps = helpOf(kept, help, config)
    val files = paths.zip(kept.map(render))
    val helpFiles = paths.zip(helps.map((h, _, _) => render(Help.toJson(h))))
    val unpaired = helps.flatMap((_, u, _) => u)
    val droppedExamples = helps.flatMap((_, _, d) => d)
    val dropped = TreeSet.from(normalised.flatMap(_.reported)).toVector

    val modulesChanged = replaceFiles(directory.resolve("modules"), Json, files)
    val helpChanged = replaceFiles(directory.resolve("help"), Json, helpFiles)
    val changed = modulesChanged || helpChanged

    val manifestFile = directory.resolve("manifest.json")
    val stored =
      if Files.exists(manifestFile) then
        Some(
          try ujson.read(Files.readString(manifestFile, StandardCharsets.UTF_8))
          catch
            case NonFatal(e) =>
              throw IllegalArgumentException(
                s"snapshots/${Shown(directory.getFileName.toString)}/manifest.json: not valid JSON",
                e
              )
        )
      else None
    def strings(m: ujson.Value, key: String) =
      m.obj.get(key).map(_.arr.map(_.str).toVector)
    val unchanged = stored.exists { m =>
      m("mediawiki").str == mediawiki && m("droppedKeys").arr.map(_.str).toVector == dropped &&
      m.obj.get("help").contains(ujson.True) &&
      strings(m, "unpairedHelp").contains(unpaired) &&
      strings(m, "droppedExamples").contains(droppedExamples) &&
      strings(m, "excludedValues").getOrElse(Vector.empty) == excluded
    }
    if changed || !unchanged then
      val date = stored.filter(_ => !changed && unchanged).map(m => m("date").str)
      val manifest = ujson.Obj(
        "date" -> date.getOrElse(today.toString),
        "droppedExamples" -> ujson.Arr.from(droppedExamples.map(ujson.Str(_))),
        "droppedKeys" -> ujson.Arr.from(dropped.map(ujson.Str(_))),
        "help" -> ujson.True,
        "mediawiki" -> mediawiki,
        "modules" -> ujson.Arr.from(paths.map(ujson.Str(_))),
        "set" -> config.name,
        "source" -> config.source,
        "unpairedHelp" -> ujson.Arr.from(unpaired.map(ujson.Str(_)))
      )
      if excluded.nonEmpty then
        manifest("excludedValues") = ujson.Arr.from(excluded.map(ujson.Str(_)))
      writeIfChanged(manifestFile, render(manifest)): Unit
    changed || !unchanged

  private def flag(obj: ujson.Obj, key: String): Boolean =
    obj.value.get(key).exists(_ == ujson.True)

  /** Below this a whole number is written without a decimal point or an exponent. */
  private val PlainLimit = 1e15

  private def text(value: ujson.Value): String = value match
    case ujson.Str(s) => s
    case ujson.Num(n) =>
      if n.isWhole && math.abs(n) < PlainLimit then n.toLong.toString else n.toString
    case ujson.True  => "true"
    case ujson.False => "false"
    case other       => ujson.write(other)

  private def names(value: ujson.Value): Vector[String] =
    value.arr.toVector.map {
      case obj: ujson.Obj => obj("name").str
      case other          => text(other)
    }

  /** The variables of a templated parameter: the keys of `templatevars`, in the order their `{key}`
    * tokens first appear in the name. A key whose token is missing or repeated, or no
    * `templatevars` at all, is an error.
    */
  private def templateVariables(
      module: String,
      name: String,
      p: ujson.Obj,
      templated: Boolean
  ): Vector[String] =
    if !templated then Vector.empty
    else
      def stop(why: String) =
        throw IllegalArgumentException(s"${Shown(module)}: parameter ${quote(name)}: $why")
      val keys = p.value.get("templatevars") match
        case Some(o: ujson.Obj) if o.value.nonEmpty => o.value.keys.toVector
        case _ => stop("a templated parameter needs `templatevars` with at least one variable")
      keys.foreach { key =>
        val count = ("(?=" + Pattern.quote("{" + key + "}") + ")").r
          .findAllMatchIn(name)
          .size
        if count != 1 then
          stop(s"the variable ${quote(key)} has $count tokens {${Shown(key)}} in the name, not one")
      }
      keys.sortBy(k => name.indexOf("{" + k + "}"))

  private def quote(text: String): String = Naming.stringLiteral(text)

  private def readParameter(module: String, templated: Boolean)(
      value: ujson.Value
  ): SnapshotParam =
    val p = value.obj
    val pname = p.value.get("name").collect { case ujson.Str(n) => n }.getOrElse("?")
    def int(key: String): Option[Int] = p.value.get(key).map(intField(module, pname, key, _))
    def long(key: String): Option[Long] = p.value.get(key).map(longField(module, pname, key, _))
    def opt(key: String): Option[ujson.Value] = p.value.get(key)
    val (typeName, values) = p("type") match
      case ujson.Str(s) => (s, Vector.empty[String])
      case list         => ("enum", list.arr.toVector.map(text))
    SnapshotParam(
      index = int("index").getOrElse(bad(module, pname, "index", ujson.Null)),
      name = p("name").str,
      typeName = typeName,
      values = values,
      required = flag(p, "required"),
      multi = flag(p, "multi"),
      default = opt("default").map(text),
      deprecated = flag(p, "deprecated"),
      sensitive = flag(p, "sensitive"),
      lowLimit = int("lowlimit"),
      highLimit = int("highlimit"),
      min = long("min"),
      max = long("max"),
      highMax = long("highmax"),
      maxBytes = int("maxbytes"),
      maxChars = int("maxchars"),
      allSpecifier = opt("allspecifier").map(_.str),
      deprecatedValues = opt("deprecatedvalues").map(names(_).toSet).getOrElse(Set.empty),
      internalValues = opt("internalvalues").map(names(_).toSet).getOrElse(Set.empty),
      subtypes = opt("subtypes").map(names).getOrElse(Vector.empty),
      tokenType = opt("tokentype").map(_.str),
      selectsSubmodules = p.value.contains("submodules"),
      submoduleParamPrefix = opt("submoduleparamprefix").map(_.str),
      templateVars = templateVariables(module, p("name").str, p, templated)
    )

  private def readParameters(module: ujson.Obj, key: String): Vector[SnapshotParam] =
    module.value
      .get(key)
      .map(
        _.arr.toVector
          .map(readParameter(module("path").str, key == "templatedparameters"))
          .sortBy(_.index)
      )
      .getOrElse(Vector.empty)

  private def readModule(value: ujson.Value): SnapshotModule =
    val m = value.obj
    def str(key: String): Option[String] = m.value.get(key).map(_.str)
    SnapshotModule(
      path = m("path").str,
      name = m("name").str,
      prefix = str("prefix").getOrElse(""),
      group = str("group"),
      source = str("source"),
      generator = flag(m, "generator"),
      mustBePosted = flag(m, "mustbeposted"),
      readRights = flag(m, "readrights"),
      writeRights = flag(m, "writerights"),
      deprecated = flag(m, "deprecated"),
      internal = flag(m, "internal"),
      dynamicParameters = flag(m, "dynamicparameters"),
      parameters = readParameters(m, "parameters"),
      templated = readParameters(m, "templatedparameters")
    )

  /** The set stored in a directory: modules sorted by path, their parameters by index. An
    * `IllegalArgumentException` naming the place refuses a module file whose `path` is not its file
    * name or whose parameters hold a value the set excludes (the keys of `submodules` are not
    * looked at), a manifest that lists a module twice or whose list differs from the files either
    * way, and a help file that disagrees with its module or names an account in a form that
    * [[Help.namesAccount]] knows: a link, an address or a template, not a bare name in a sentence,
    * so a snapshot's diff is still read for names.
    */
  def read(directory: Path): SnapshotSet =
    val config = readConfig(directory)
    val manifest = readFile(directory, "manifest.json") { m =>
      Manifest(
        set = m("set").str,
        mediawiki = m("mediawiki").str match
          case v if Crawler.isVersion(v) => v
          case _ => throw IllegalArgumentException("mediawiki is not a version"),
        source = m("source").str,
        date = LocalDate.parse(m("date").str),
        modules = m("modules").arr.map(_.str).toVector,
        droppedKeys = m("droppedKeys").arr.map(_.str).toVector,
        help = m.obj.get("help").exists(_.bool),
        unpairedHelp = optionalStrings(m, "unpairedHelp"),
        droppedExamples = optionalStrings(m, "droppedExamples"),
        excludedValues = optionalStrings(m, "excludedValues")
      )
    }
    val modules = readModules(directory)
    refuseExcluded(directory, config, modules)
    manifest.modules.groupBy(identity).collectFirst { case (p, l) if l.size > 1 => p }.foreach {
      p =>
        throw IllegalArgumentException(
          s"snapshots/${Shown(directory.getFileName.toString)}/manifest.json: " +
            s"lists '${printable(p)}' more than once"
        )
    }
    val onDisk = modules.map(_.path).toSet
    val listed = manifest.modules.toSet
    (manifest.modules.filterNot(onDisk) ++ modules.map(_.path).filterNot(listed)).headOption
      .foreach { entry =>
        val where = s"snapshots/${Shown(directory.getFileName.toString)}"
        throw IllegalArgumentException(
          if listed(entry) then
            s"$where/manifest.json: lists '${printable(entry)}', which has no file in modules/"
          else s"$where/modules/${printable(entry)}.json: the manifest does not list this module"
        )
      }
    SnapshotSet(
      config,
      manifest,
      modules,
      readHelp(directory, manifest, modules),
      Groups.read(directory)
    )

  /** A module file that still holds a value the set excludes (`SetConfig.excludedValues`), in a
    * parameter's values, deprecated or internal values: a hand edit or a recording made before the
    * value was excluded. The first found is refused, naming its file, parameter and value.
    */
  private def refuseExcluded(
      directory: Path,
      config: SetConfig,
      modules: Vector[SnapshotModule]
  ): Unit =
    val values = config.excludedValues.toSet
    val found = for
      module <- modules.iterator
      parameter <- (module.parameters ++ module.templated).iterator
      value <- (parameter.values ++ parameter.deprecatedValues ++ parameter.internalValues)
        .find(values)
    yield (module.path, parameter.name, value)
    found.nextOption().foreach { (path, name, value) =>
      throw IllegalArgumentException(
        s"snapshots/${Shown(directory.getFileName.toString)}/modules/${printable(path)}.json: " +
          s"parameter ${Shown.quoted(name)} holds ${Shown.quoted(value)}, which set.json's " +
          "excludedValues drops; a module file is never edited by hand (record the set again)"
      )
    }

  /** The module files of a set alone, as `read` reads them: sorted by path, the first file that
    * cannot be read failing with its place.
    */
  def readModules(directory: Path): Vector[SnapshotModule] =
    jsonFiles(directory, "modules")
      .map { file =>
        val name = file.getFileName.toString
        try readModuleFile(file)
        catch
          case e: IllegalArgumentException =>
            throw IllegalArgumentException(
              s"snapshots/${Shown(directory.getFileName.toString)}/modules/${printable(name)}: " +
                e.getMessage,
              Option(e.getCause).orNull
            )
      }
      .sortBy(_.path)

  /** One module file: its module, whose path must be a safe name and the file's name. A failure is
    * an `IllegalArgumentException` whose message is what failed, without the file's place.
    */
  private[codegen] def readModuleFile(file: Path): SnapshotModule =
    val name = file.getFileName.toString
    val module = parseFile(file)(readModule)
    if !PathPattern.matches(module.path) then
      throw IllegalArgumentException(
        s"the module's path '${printable(module.path)}' is not a safe name"
      )
    if s"${module.path}.json" != name then
      throw IllegalArgumentException(
        s"the module's path is '${printable(module.path)}', not the file name"
      )
    module

  private def optionalStrings(m: ujson.Value, key: String): Vector[String] =
    m.obj.get(key).map(_.arr.map(_.str).toVector).getOrElse(Vector.empty)

  /** The `.json` files of a folder of the set. */
  private def jsonFiles(directory: Path, folder: String): Vector[Path] =
    try
      val stream = Files.list(directory.resolve(folder))
      try stream.iterator().asScala.toVector.filter(_.getFileName.toString.endsWith(".json"))
      finally stream.close()
    catch
      case _: IOException | _: UncheckedIOException =>
        throw IllegalArgumentException(
          s"snapshots/${Shown(directory.getFileName.toString)}/$folder: cannot be read"
        )

  /** The help files of a set, each checked against its module file: its path is its file name and a
    * module's, and it names only that module's parameters, each once, and their values
    * (`checkHelp`, which `write` runs on the help it writes), and none of its texts names an
    * account outside the placeholders (`HelpFilter.accountLink`) nor holds an example the recording
    * drops for naming one (`HelpFilter.examplesNamingAccounts`), each refused by its place, never
    * by the name. With `help` in the manifest every module has one; without it there is none.
    */
  private def readHelp(
      directory: Path,
      manifest: Manifest,
      modules: Vector[SnapshotModule]
  ): Map[String, ModuleHelp] =
    val where = s"snapshots/${Shown(directory.getFileName.toString)}"
    val byPath = modules.map(m => m.path -> m).toMap
    val files =
      if Files.isDirectory(directory.resolve("help")) then jsonFiles(directory, "help")
      else Vector.empty
    val help = files.map { file =>
      val name = file.getFileName.toString
      val help = readFile(directory, s"help/$name")(Help.fromJson)
      val at = s"$where/help/${printable(name)}"
      if s"${help.path}.json" != name then
        throw IllegalArgumentException(
          s"$at: the help's path is '${printable(help.path)}', not the file name"
        )
      val module =
        byPath.getOrElse(help.path, throw IllegalArgumentException(s"$at: no module file"))
      checkHelp(at, help, module)
      val users =
        module.parameters.filter(_.typeName == HelpFilter.UserType).map(module.prefix + _.name)
      val places = HelpFilter.accountLink(help).toVector ++
        HelpFilter.examplesNamingAccounts(help, users.toSet).map(i => s"/examples/$i")
      places.headOption.foreach { place =>
        throw IllegalArgumentException(
          s"$at: the text at ${printable(place)} names an account outside the placeholders; " +
            "a help file is never edited by hand (make HelpFilter drop it and record again)"
        )
      }
      help.path -> help
    }.toMap
    if manifest.help then
      modules.find(m => !help.contains(m.path)).foreach { m =>
        throw IllegalArgumentException(
          s"$where/modules/${printable(m.path)}.json: no help file in help/, " +
            "and the manifest says the set has help"
        )
      }
    else if help.nonEmpty then
      throw IllegalArgumentException(
        s"$where/help/: holds help files, but the manifest does not say the set has help"
      )
    help
