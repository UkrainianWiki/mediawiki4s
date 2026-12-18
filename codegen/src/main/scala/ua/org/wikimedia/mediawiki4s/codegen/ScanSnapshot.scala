package ua.org.wikimedia.mediawiki4s.codegen

import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate

import scala.collection.immutable.TreeSet
import scala.jdk.CollectionConverters.*
import scala.util.Using
import scala.util.control.NonFatal

/** A version's crawl as `target/version-scan/{version}/paraminfo/` stores it.
  *
  * @param version
  *   the minor version the scan asked for (`1.35`)
  * @param mediawiki
  *   the version the wiki reported (`1.35.14`), `None` when `siteinfo` failed
  * @param modules
  *   the module files that could be read, sorted by path
  * @param failures
  *   the steps of the crawl that failed, as `scan.json` records them
  * @param unreadable
  *   the module files that could not be read, as `modules/{file}` and why, sorted
  * @param repairs
  *   what the crawl repaired so that a module could be read: `{path}:{param}:index` or
  *   `{path}:{param}:tokentype`
  */
final case class ScanSet(
    version: String,
    mediawiki: Option[String],
    modules: Vector[SnapshotModule],
    failures: Vector[CrawlFailure],
    unreadable: Vector[CrawlFailure],
    repairs: Vector[String]
)

/** The snapshot of a version scan: the module files in the form a set keeps them
  * (`Snapshot.normalise` and `Snapshot.render`), with a manifest of its own, `scan.json`, and no
  * `set.json`, so `generate` never reads it.
  */
object ScanSnapshot:

  private val Modules = "modules"
  private val VersionScan = "version-scan"
  private val JsonSuffix = ".json"
  private val ParameterLists = Vector("parameters", "templatedparameters")

  /** The module with what an older `paraminfo` leaves out or writes otherwise made readable: a
    * parameter without `index` gets its position in its list (from 1), and a `tokentype` that is
    * not a string (`false`) is dropped. Each repair is named `{path}:{param}:index` or
    * `{path}:{param}:tokentype`, in the order of the lists.
    */
  def repair(module: ujson.Value): (ujson.Value, Vector[String]) =
    module match
      case obj: ujson.Obj =>
        val path = obj.value.get("path").collect { case ujson.Str(p) => p }.getOrElse("?")
        val lists = ParameterLists.flatMap { key =>
          obj.value.get(key).collect { case list: ujson.Arr =>
            val parameters = list.value.toVector.zipWithIndex
              .map((parameter, position) => repairParameter(path, parameter, position + 1))
            Repaired(
              key,
              ujson.Arr.from(parameters.map((p, _) => p)),
              parameters.flatMap((_, r) => r)
            )
          }
        }
        val repairs = lists.flatMap(_.repairs)
        if repairs.isEmpty then (module, Vector.empty)
        else
          val byKey = lists.map(l => l.key -> l.list).toMap
          (ujson.Obj.from(obj.value.toVector.map((k, v) => k -> byKey.getOrElse(k, v))), repairs)
      case other => (other, Vector.empty)

  /** A parameter list as `repair` leaves it, and its repairs. */
  private final case class Repaired(key: String, list: ujson.Arr, repairs: Vector[String])

  private def repairParameter(
      path: String,
      parameter: ujson.Value,
      position: Int
  ): (ujson.Value, Vector[String]) =
    parameter match
      case p: ujson.Obj =>
        val name = p.value.get("name").collect { case ujson.Str(n) => n }.getOrElse(s"#$position")
        val index = Option.unless(p.value.contains("index"))("index" -> ujson.Num(position))
        val badToken = p.value.get("tokentype").exists(_.strOpt.isEmpty)
        val kept = p.value.toVector.filterNot((key, _) => badToken && key == "tokentype")
        val repairs = index.map(_ => s"$path:$name:index").toVector ++
          Option.when(badToken)(s"$path:$name:tokentype")
        if repairs.isEmpty then (parameter, Vector.empty)
        else (ujson.Obj.from(kept ++ index), repairs)
      case other => (other, Vector.empty)

  /** Writes a crawl to `directory`, `target/version-scan/{version}/paraminfo/`, which it replaces
    * whole: the repaired and normalised module files, `modules/{path}.json`, and `scan.json`. A
    * module that cannot be normalised is a failure of its own. Nothing is removed or written before
    * the whole snapshot is ready, and a folder of another name is refused.
    */
  def write(directory: Path, version: String, crawl: TolerantCrawl, today: LocalDate): Unit =
    ScanPaths.requireVersion(version): Unit
    if !named(directory.normalize, List(ScanPaths.ParamInfo, version, VersionScan)) then
      throw CrawlError(
        s"not the paraminfo folder of a scan of $version: ${Shown(directory.toString)}"
      )

    val repaired = crawl.modules.map(repair)
    val normalised = repaired.map { (module, _) =>
      val path = module.objOpt.flatMap(_.get("path")).collect { case ujson.Str(p) => p }
      try Right(Snapshot.normalise(module))
      catch
        case NonFatal(e) =>
          Left(
            CrawlFailure(
              s"paraminfo of ${Shown(path.getOrElse("?"))}",
              s"cannot be normalised (${e.getClass.getSimpleName})"
            )
          )
    }
    val kept = normalised
      .collect { case Right(n) => n }
      .sortBy(_.kept.value.get("path").collect { case ujson.Str(p) => p }.getOrElse(""))
    Snapshot.validatePaths(kept.map(_.kept.value.get("path")))
    val paths = kept.map(_.kept("path").str)
    val failures = (crawl.failures ++ normalised.collect { case Left(f) => f })
      .sortBy(f => (f.what, f.message))
    val manifest = ujson.Obj(
      "date" -> today.toString,
      "droppedKeys" -> ujson.Arr.from(
        TreeSet.from(kept.flatMap(_.reported)).toVector.map(ujson.Str(_))
      ),
      "failures" -> ujson.Arr.from(
        failures.map(f => ujson.Obj("message" -> f.message, "what" -> f.what))
      ),
      "mediawiki" -> crawl.mediawiki.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
      "modules" -> ujson.Arr.from(paths.map(ujson.Str(_))),
      "repairs" -> ujson.Arr.from(repaired.flatMap((_, r) => r).sorted.map(ujson.Str(_))),
      "version" -> version
    )
    val files = paths.zip(kept.map(n => Snapshot.render(n.kept)))

    deleteTree(directory)
    Files.createDirectories(directory)
    if files.nonEmpty then
      val folder = Files.createDirectories(directory.resolve(Modules))
      files.foreach((path, text) => write(folder.resolve(s"$path$JsonSuffix"), text))
    write(directory.resolve(ScanPaths.Manifest), Snapshot.render(manifest))

  /** Whether `path` is named the first of `names`, its parent the next, and so on up. */
  private def named(path: Path, names: List[String]): Boolean = names match
    case Nil          => true
    case name :: rest =>
      Option(path).exists(p =>
        Option(p.getFileName).exists(_.toString == name) && named(p.getParent, rest)
      )

  private def write(file: Path, text: String): Unit =
    Files.writeString(file, text, StandardCharsets.UTF_8): Unit

  /** Removes a file or a folder with everything in it; a symbolic link is removed, never followed.
    */
  private def deleteTree(path: Path): Unit =
    if Files.isDirectory(path) && !Files.isSymbolicLink(path) then
      Using.resource(Files.list(path))(_.iterator().asScala.toVector).foreach(deleteTree)
    Files.deleteIfExists(path): Unit

  /** The scan stored in `directory`. A module file that cannot be read, a module `scan.json` lists
    * without a file and a file it does not list are each in `unreadable`; a `scan.json` that cannot
    * be read fails the whole read with an `IllegalArgumentException`.
    */
  def read(directory: Path): ScanSet =
    val where = s"${ScanPaths.Manifest} in ${Shown(directory.toString)}"
    val manifest =
      try
        ujson.read(Files.readString(directory.resolve(ScanPaths.Manifest), StandardCharsets.UTF_8))
      catch
        case e: IOException =>
          throw IllegalArgumentException(s"$where: cannot be read (${e.getClass.getSimpleName})")
        case NonFatal(e) => throw IllegalArgumentException(s"$where: not valid JSON", e)
    val (version, mediawiki, failures, repairs, listed) =
      try
        val mediawiki = manifest("mediawiki") match
          case ujson.Null                           => None
          case ujson.Str(v) if Crawler.isVersion(v) => Some(v)
          case _ => throw IllegalArgumentException("mediawiki is not a version")
        (
          ScanPaths.requireVersion(manifest("version").str),
          mediawiki,
          manifest("failures").arr.toVector.map(f => CrawlFailure(f("what").str, f("message").str)),
          manifest("repairs").arr.toVector.map(_.str),
          manifest("modules").arr.toVector.map(_.str)
        )
      catch
        case NonFatal(e) =>
          throw IllegalArgumentException(
            s"$where: ${Shown(Option(e.getMessage).getOrElse(e.getClass.getSimpleName))}",
            e
          )
    val folder = directory.resolve(Modules)
    val files =
      if !Files.isDirectory(folder) then Map.empty[String, Path]
      else
        Using
          .resource(Files.list(folder))(_.iterator().asScala.toVector)
          .filter(_.getFileName.toString.endsWith(JsonSuffix))
          .map(f => f.getFileName.toString -> f)
          .toMap
    val wanted = listed.map(path => s"$path$JsonSuffix")
    val read = wanted.map { name =>
      val what = s"$Modules/${Shown(name)}"
      files.get(name) match
        case None =>
          Left(CrawlFailure(what, s"${ScanPaths.Manifest} lists it, but there is no file"))
        case Some(file) =>
          try Right(Snapshot.readModuleFile(file))
          catch case e: IllegalArgumentException => Left(CrawlFailure(what, e.getMessage))
    }
    val unlisted = files.keys.toVector.filterNot(wanted.toSet).map { name =>
      CrawlFailure(s"$Modules/${Shown(name)}", s"${ScanPaths.Manifest} does not list it")
    }
    ScanSet(
      version = version,
      mediawiki = mediawiki,
      modules = read.collect { case Right(m) => m }.sortBy(_.path),
      failures = failures,
      unreadable = (read.collect { case Left(f) => f } ++ unlisted).sortBy(_.what),
      repairs = repairs
    )
