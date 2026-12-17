package ua.org.wikimedia.mediawiki4s.codegen

import java.io.IOException
import java.io.UncheckedIOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.util.Arrays
import java.util.Locale
import java.util.regex.Pattern

import scala.collection.immutable.SortedMap
import scala.collection.immutable.TreeSet
import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

/** The configuration of a snapshot set, read from `snapshots/{name}/set.json`.
  *
  * @param enumsAsString
  *   the unprefixed names of parameters whose values people define on a wiki (tag names, wiki ids,
  *   language codes, ...): `write` records an enumeration of such a name as a plain string, so the
  *   snapshot keeps none of its values (the optional key `enumsAsString`)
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
    enumsAsString: Vector[String] = Vector.empty
)

/** What a crawl wrote about a set, from `manifest.json`. */
final case class Manifest(
    set: String,
    mediawiki: String,
    source: String,
    date: LocalDate,
    modules: Vector[String],
    droppedKeys: Vector[String]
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

final case class SnapshotSet(
    config: SetConfig,
    manifest: Manifest,
    modules: Vector[SnapshotModule]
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
  private val DroppedParameterKeys = Set("description", "info", "limit")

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
    val text =
      try Files.readString(directory.resolve(file), StandardCharsets.UTF_8)
      catch
        case e: IOException =>
          throw IllegalArgumentException(s"$where: cannot be read (${e.getClass.getSimpleName})")
    val json =
      try ujson.read(text)
      catch
        case NonFatal(e) =>
          throw IllegalArgumentException(s"$where: not valid JSON", e)
    try read(json)
    catch
      case NonFatal(e) =>
        throw IllegalArgumentException(s"$where: ${describe(e)}", e)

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
        json.obj.get("enumsAsString").map(_.arr.map(_.str).toVector).getOrElse(Vector.empty)
    )
  }

  private def bytes(text: String): Array[Byte] = text.getBytes(StandardCharsets.UTF_8)

  private def writeIfChanged(file: Path, text: String): Boolean =
    val content = bytes(text)
    if Files.exists(file) && Arrays.equals(Files.readAllBytes(file), content) then false
    else
      Files.write(file, content)
      true

  private val PathPattern = "[A-Za-z0-9_-]+(\\+[A-Za-z0-9_-]+)*".r

  private def printable(text: String): String = Shown(text)

  /** Every kept module has a path that is one safe file name, and no two share one. */
  private def validatePaths(paths: Seq[Option[ujson.Value]]): Unit =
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

  /** Writes modules and manifest; returns true when a file was written or removed. */
  def write(
      directory: Path,
      config: SetConfig,
      mediawiki: String,
      modules: Seq[ujson.Value],
      today: LocalDate
  ): Boolean =
    val modulesDirectory = directory.resolve("modules")
    val normalised = modules
      .filter(_.obj.get("source").exists(s => config.moduleSources.contains(s.str)))
      .map(normalise)
      .map(n => n.copy(kept = enumsAsString(n.kept, config.enumsAsString.toSet)))
      .sortBy(_.kept.value.get("path").collect { case ujson.Str(p) => p }.getOrElse(""))
    validatePaths(normalised.map(_.kept.value.get("path")))
    Files.createDirectories(modulesDirectory)
    val paths = normalised.map(_.kept("path").str).toVector
    val files = paths.zip(normalised.map(n => render(n.kept)))
    val dropped = TreeSet.from(normalised.flatMap(_.reported)).toVector

    // Every file is written, then whether any changed: counting reads the whole sequence, which
    // `exists` or a lazy `map` would not.
    val written =
      files.count((path, text) => writeIfChanged(modulesDirectory.resolve(s"$path.json"), text))
    val wanted = paths.map(path => s"$path.json").toSet
    val present =
      val stream = Files.list(modulesDirectory)
      try stream.iterator().asScala.toList
      finally stream.close()
    val stale = present.filter { file =>
      val name = file.getFileName.toString
      Files.isRegularFile(file) && name.endsWith(".json") && !wanted.contains(name)
    }
    stale.foreach(Files.delete)
    val changed = written > 0 || stale.nonEmpty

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
    val unchanged = stored.exists { m =>
      m("mediawiki").str == mediawiki && m("droppedKeys").arr.map(_.str).toVector == dropped
    }
    if changed || !unchanged then
      val date = stored.filter(_ => !changed && unchanged).map(m => m("date").str)
      val manifest = ujson.Obj(
        "date" -> date.getOrElse(today.toString),
        "droppedKeys" -> ujson.Arr.from(dropped.map(ujson.Str(_))),
        "mediawiki" -> mediawiki,
        "modules" -> ujson.Arr.from(paths.map(ujson.Str(_))),
        "set" -> config.name,
        "source" -> config.source
      )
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

  /** The set stored in a directory: modules sorted by path, their parameters by index. */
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
        droppedKeys = m("droppedKeys").arr.map(_.str).toVector
      )
    }
    val files =
      try
        val stream = Files.list(directory.resolve("modules"))
        try stream.iterator().asScala.toVector.filter(_.getFileName.toString.endsWith(".json"))
        finally stream.close()
      catch
        case _: IOException | _: UncheckedIOException =>
          throw IllegalArgumentException(
            s"snapshots/${Shown(directory.getFileName.toString)}/modules: cannot be read"
          )
    val modules = files
      .map { file =>
        val name = file.getFileName.toString
        val module = readFile(directory, s"modules/$name")(readModule)
        if !PathPattern.matches(module.path) then
          throw IllegalArgumentException(
            s"snapshots/${Shown(directory.getFileName.toString)}/modules/${printable(name)}: " +
              s"the module's path '${printable(module.path)}' is not a safe name"
          )
        if s"${module.path}.json" != name then
          throw IllegalArgumentException(
            s"snapshots/${Shown(directory.getFileName.toString)}/modules/${printable(name)}: " +
              s"the module's path is '${printable(module.path)}', not the file name"
          )
        module
      }
      .sortBy(_.path)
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
    SnapshotSet(config, manifest, modules)
