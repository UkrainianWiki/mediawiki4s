package ua.org.wikimedia.mediawiki4s.codegen

import java.io.PrintStream
import java.nio.charset.{CharacterCodingException, StandardCharsets}
import java.nio.file.{Files, InvalidPathException, Path}
import java.time.LocalDate

import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

import sttp.client4.{DefaultSyncBackend, SyncBackend}
import sttp.model.Uri

/** The generator's commands: `snapshot {set} [{endpoint}]`, `snapshot-groups {set} [{endpoint}]`,
  * `snapshot-tables`, `record-binding {set} {path}`, `generate`, `coverage` and the version scan's
  * `scan-crawl {version} [{endpoint}]`, `scan-diff {version}`, `scan-report [{date}]` and
  * `scan-shapes`.
  */
object Main:

  private val Usage =
    "usage: snapshot {set} [{endpoint}] | snapshot-groups {set} [{endpoint}] | snapshot-tables" +
      " | record-binding {set} {path} | generate | coverage" +
      " | scan-crawl {version} [{endpoint}] | scan-diff {version} | scan-report [{date}]" +
      " | scan-shapes"

  def main(args: Array[String]): Unit =
    val status = execute(args.toList, Path.of("").toAbsolutePath, System.err)
    if status != 0 then sys.exit(status)

  /** Runs a command; a failure prints one line with its message to `err` and gives status 1, an
    * unknown command prints the usage and gives status 2.
    */
  private[codegen] def execute(
      args: List[String],
      root: Path,
      err: PrintStream,
      generator: Path => Vector[String] = generate
  ): Int =
    // Main is the command line's edge, where the tool prints (each print carries the marker).
    def failing(body: => Unit): Int =
      try
        body
        0
      catch
        case NonFatal(e) =>
          err.println(oneLine(e)) // scalafix:ok DisableSyntax.println
          1
    def crawl(set: String, endpoint: Option[String]) = failing {
      val backend = DefaultSyncBackend()
      try
        snapshot(root, set, endpoint, sys.env, backend, LocalDate.now()): Unit
      finally backend.close()
    }
    def scan(version: String, endpoint: Option[String]) = failing {
      ScanPaths.requireVersion(version): Unit
      val backend = DefaultSyncBackend()
      try scanCrawl(root, version, endpoint, sys.env, backend, LocalDate.now())
      finally backend.close()
    }
    def groups(set: String, endpoint: Option[String]) = failing {
      val backend = DefaultSyncBackend()
      try
        // the recording's one line of output, at the command line's edge
        err.println(
          snapshotGroups(root, set, endpoint, sys.env, backend)
        ) // scalafix:ok DisableSyntax.println
      finally backend.close()
    }
    def tables() = failing {
      val backend = DefaultSyncBackend()
      try snapshotTables(root, sys.env, backend)
      finally backend.close()
    }
    args match
      case List("snapshot-tables")                => tables()
      case List("snapshot-groups", set)           => groups(set, None)
      case List("snapshot-groups", set, endpoint) => groups(set, Some(endpoint))
      case List("snapshot", set)                  => crawl(set, None)
      case List("snapshot", set, endpoint)        => crawl(set, Some(endpoint))
      case List("generate")                       =>
        failing(
          generator(root).foreach { w =>
            err.println(s"warning: ${oneLine(w)}") // scalafix:ok DisableSyntax.println
          }
        )
      case List("record-binding", set, path) =>
        failing {
          val recorded = recordBinding(root, set, path)
          recorded.lines.foreach(line => err.println(line)) // scalafix:ok DisableSyntax.println
          if recorded.contradictions.nonEmpty then
            throw GenerationError(
              s"the sources contradict each other: ${recorded.contradictions.mkString("; ")}"
            )
        }
      case List("coverage") =>
        failing(Coverage.write(root, ModuleNames.load()))
      case List("scan-crawl", version)           => scan(version, None)
      case List("scan-crawl", version, endpoint) => scan(version, Some(endpoint))
      case List("scan-diff", version)            => failing(scanDiff(root, version))
      case List("scan-report")                   => failing(scanReport(root, LocalDate.now()))
      case List("scan-report", date)             =>
        failing(scanReport(root, LocalDate.parse(date)))
      case List("scan-shapes") => failing(scanShapes(root))
      case _                   =>
        err.println(Usage) // scalafix:ok DisableSyntax.println
        UsageExit

  /** The exit code of a command line the tool does not know. */
  private val UsageExit = 2

  private def oneLine(e: Throwable): String =
    oneLine(Option(e.getMessage).filter(_.nonEmpty).getOrElse(e.toString))

  private def oneLine(text: String): String = text.replaceAll("\\s*\\R\\s*", " ")

  private val SetName = "[A-Za-z0-9_-]+".r

  /** The folder of `snapshots/` that holds the dump tables' schemas, which is no set. */
  private val TablesFolder = "tables"

  /** The set of stock MediaWiki, whose classes the other sets' help may link to. */
  private val CoreSet = "core"
  private val DefaultContainerEndpoint = "http://localhost:8080/api.php"

  /** The User-Agent of a crawl run by this project: the project page is its operator contact (the
    * Wikimedia User-Agent policy accepts a website). `MEDIAWIKI4S_USER_AGENT` overrides it. It is
    * the crawler's own and is never the library's default, whose traffic is other operators'.
    */
  val ProjectAgent: String =
    "mediawiki4s-codegen/0.1 (https://github.com/UkrainianWiki/mediawiki4s; snapshot crawler)"

  /** What `record-binding` says of the file it wrote: a line for the file, one for the cells by
    * what settled them, one for each source that is missing, one for each key with an open cell and
    * one for each key that a source does not have; and apart from them where a source contradicts a
    * settled cell.
    */
  final case class RecordedBinding(lines: Vector[String], contradictions: Vector[String])

  /** Merges what is known of the module `path` into `bindings/{set}/{path}.tsv`, which it makes
    * when there is none: the facts of made-up rows (`target/binding-rows/`, by
    * `scripts/binding-rows.sh`), then the response oracle's recording (`target/response-oracle/`,
    * in core's tests). Either may be missing. The rows are merged once more after the recording,
    * for a type that it settled lets them judge the presence. The file is written although a source
    * contradicts it: its settled cells stay.
    */
  def recordBinding(root: Path, set: String, path: String): RecordedBinding =
    if !SetName.matches(set) then throw GenerationError(s"not a set name: ${Shown(set)}")
    val module = root.resolve("snapshots").resolve(set).resolve("modules").resolve(s"$path.json")
    if !Snapshot.PathPattern.matches(path) || !Files.isRegularFile(module) then
      throw GenerationError(s"snapshots/$set has no module ${Shown(path)}")
    def source[A](folder: String, parse: String => A, pathOf: A => String): Option[A] =
      val name = s"target/$folder/$path.json"
      val file = root.resolve("target").resolve(folder).resolve(s"$path.json")
      Option.when(Files.isRegularFile(file)) {
        val read = parse(readText(file, name))
        if pathOf(read) != path then throw GenerationError(s"$name is of ${Shown(pathOf(read))}")
        read
      }
    val facts = source(RowsFolder, RowFacts.parse, _.path)
    val recording = source(OracleFolder, Recording.parse, _.path)
    val missing = Vector(
      Option.when(facts.isEmpty)(
        s"no target/$RowsFolder/$path.json: run scripts/binding-rows.sh facts"
      ),
      Option.when(recording.isEmpty)(
        s"no target/$OracleFolder/$path.json: run core's ResponseOracleSpec with the container"
      )
    ).flatten
    if facts.isEmpty && recording.isEmpty then throw GenerationError(missing.mkString("; "))
    val name = s"$BindingFolder/$set/$path$BindingExtension"
    val file = root.resolve(ResourceFolder).resolve(name)
    val before = Option.when(Files.exists(file))(
      BindingFile.parse(path, readText(file, name))
    )
    val everywhere = IdKeys.load().rules.collect {
      case rule if rule.module == IdKeys.AnyModule => rule.path -> rule.kind
    }
    val asked = BindingMerge.Asked.of(Snapshot.readModuleFile(module))
    def ofRows(before: Option[BindingFile]) = facts.map(RowMerge(_, asked, before))
    val first = ofRows(before)
    val recorded = recording.map(
      BindingMerge(_, asked, everywhere.toMap, first.map(_.file).orElse(before))
    )
    val last = recorded.flatMap(merged => ofRows(Some(merged.file))).orElse(first)
    val merged = (last ++ recorded).head.file
    val text = merged.render
    Files.createDirectories(file.getParent)
    Snapshot.writeIfChanged(file, text): Unit
    val own = merged.lines.map(_.key).toSet
    RecordedBinding(
      Vector(
        s"$path: ${merged.lines.size} keys, ${merged.open.size} open cells in $name",
        s"  settled: ${settledBy(merged)}"
      ) ++ missing.map(text => s"  $text") ++
        merged.lines
          .filter(_.open.nonEmpty)
          .map(line => s"  ${Shown(line.key)}: ${line.open.mkString(", ")}") ++
        last.toVector.flatMap(_.notSeen).map(key => s"  ${Shown(key)}: in no row") ++
        facts.toVector
          .flatMap(_.onlyImpossible)
          .filterNot(own)
          .map(key => s"  ${Shown(key)}: in impossible rows only, not in the file") ++
        withoutLine(
          merged,
          facts.toVector.flatMap(_.keys.map(_.path)) ++
            recording.toVector.flatMap(_.keys.map(_.path)),
          recording.toVector.flatMap(_.foreign)
        ).map(text => s"  without a line: $text") ++
        recorded.toVector
          .flatMap(_.notSeen)
          .map(key => s"  ${Shown(key)}: not in this recording") ++
        recording.toVector
          .flatMap(_.outside)
          .map(key => s"  ${Shown(key)}: outside the rows, not in the file"),
      (recorded.toVector ++ last).flatMap(_.contradictions).distinct
    )

  /** The keys of the sources that the file has no line of, by the reason: nothing is left out
    * without a word.
    */
  private def withoutLine(
      file: BindingFile,
      paths: Vector[String],
      foreign: Vector[String]
  ): Vector[String] =
    val own = file.lines.map(_.key).toSet
    def why(path: String): String =
      val held = Holders.find(path.endsWith).map(path.stripSuffix(_))
      val inside = file.lines.map(_.key).filter(BindingMerge.under(_, path)).maxByOption(_.length)
      val dot = path.lastIndexOf('.') + 1
      val user = s"${path.take(dot)}user"
      if BindingMerge.ActorFlags(path.drop(dot)) && own(user) then s"read with ${Shown(user)}"
      else if held.exists(own) then s"in the line of ${held.fold("")(Shown(_))}"
      else
        inside.fold("nothing says why")(key => s"inside ${Shown(key)}, which is JSON of any shape")
    val left = paths.distinct.filterNot(own)
    left
      .map(why)
      .distinct
      .map(reason => left.filter(why(_) == reason) -> reason)
      .appended(foreign.filterNot(own) -> "not of this module")
      .collect {
        case (keys, reason) if keys.nonEmpty =>
          s"${keys.sorted.map(Shown(_)).mkString(", ")} ($reason)"
      }

  /** The ends of a path for the elements of an array and the values of an object. */
  private val Holders = Vector("[]", "{}")

  /** How many cells each source settled, of the three that have a basis. */
  private def settledBy(file: BindingFile): String =
    val bases =
      file.lines.flatMap(line => line.propBasis ++ line.typeBasis ++ line.presenceBasis)
    Basis.values.toVector
      .map(basis => s"${basis.text} ${bases.count(_ == basis)}")
      .mkString(", ")

  private val RowsFolder = "binding-rows"
  private val OracleFolder = "response-oracle"

  /** The text of a file, or a [[GenerationError]] with its name when it is not UTF-8. */
  private def readText(file: Path, name: String): String =
    try Files.readString(file, StandardCharsets.UTF_8)
    catch case _: CharacterCodingException => throw GenerationError(s"$name is not UTF-8")

  /** Where the files kept by hand are. */
  private val ResourceFolder = "codegen/src/main/resources"
  private val BindingFolder = "bindings"
  private val BindingExtension = ".tsv"

  /** The file beside the sets' folders with the types that they share. */
  private val SharedTypes = "shared.tsv"

  /** Crawls the set's source and writes `snapshots/{set}/`; true when a file changed. */
  def snapshot(
      root: Path,
      set: String,
      endpoint: Option[String],
      env: Map[String, String],
      backend: SyncBackend,
      today: LocalDate
  ): Boolean =
    if !SetName.matches(set) then throw CrawlError(s"not a set name: $set")
    val directory = root.resolve("snapshots").resolve(set)
    if !Files.isRegularFile(directory.resolve("set.json")) then
      throw CrawlError(s"no snapshots/$set/set.json")
    val config = Snapshot.readConfig(directory)

    val (target, agent) =
      if config.source == "stock-container" then
        if !env.get("MEDIAWIKI4S_CONTAINER").contains("1") then
          throw CrawlError(s"set $set reads the local container: set MEDIAWIKI4S_CONTAINER=1")
        val target = parse(
          endpoint.orElse(env.get("MEDIAWIKI4S_CONTAINER_URL")).getOrElse(DefaultContainerEndpoint)
        )
        if !target.host.exists(loopback) then
          throw CrawlError(
            s"set $set reads the local container, but $target is not on a loopback host"
          )
        (target, env.getOrElse("MEDIAWIKI4S_USER_AGENT", ProjectAgent))
      else
        val target = parse(endpoint.getOrElse {
          throw CrawlError(
            s"set $set has source ${config.source}: give the endpoint as an argument"
          )
        })
        (target, env.getOrElse("MEDIAWIKI4S_USER_AGENT", ProjectAgent))

    val crawl = Crawler.crawl(
      target,
      agent,
      backend,
      CrawlLimits.Default,
      Snapshot.keeps(config.moduleSources)
    )
    config.mediawiki.foreach { expected =>
      if !crawl.mediawiki.startsWith(s"$expected.") then
        throw CrawlError(
          s"set $set is MediaWiki $expected, but the wiki reports ${crawl.mediawiki}"
        )
    }
    val changed =
      Snapshot.write(directory, config, crawl.mediawiki, crawl.modules, crawl.help, today)

    val manifest = ujson.read(
      Files.readString(directory.resolve("manifest.json"), StandardCharsets.UTF_8)
    )
    // The crawl's one line of output, at the command line's edge.
    println(
      recordedLine(set, crawl.mediawiki, manifest, changed)
    ) // scalafix:ok DisableSyntax.println
    changed

  /** The crawl's line of output: the counts of the manifest it wrote and whether anything changed.
    */
  def recordedLine(
      set: String,
      mediawiki: String,
      manifest: ujson.Value,
      changed: Boolean
  ): String =
    val modules = manifest("modules").arr.size
    val dropped = manifest("droppedKeys").arr.map(_.str)
    val unpaired = manifest("unpairedHelp").arr.size
    val droppedExamples = manifest("droppedExamples").arr.size
    s"snapshots/$set: $modules modules of MediaWiki $mediawiki; " +
      s"help: $modules files, $unpaired texts unpaired, $droppedExamples examples dropped; " +
      "dropped keys: " +
      s"${if dropped.isEmpty then "none" else dropped.mkString(", ")}; " +
      (if changed then "changed" else "unchanged")

  /** Records which parameters of each module of `set` exclude each other, as
    * `snapshots/{set}/groups.json` ([[GroupProbe]]), from the container the set is recorded from:
    * only a set of source `stock-container`, only with `MEDIAWIKI4S_CONTAINER=1`, only on a
    * loopback host. It logs in as the container's admin (`MEDIAWIKI4S_CONTAINER_ADMIN_USER` and
    * `MEDIAWIKI4S_CONTAINER_ADMIN_PASSWORD`, of `scripts/mediawiki-container.sh env`) and probes
    * the authentication modules in a session of their own, anonymously; `main`, `logout` and the
    * formats are not probed. Its requests write to the wiki. Gives the line to print.
    */
  def snapshotGroups(
      root: Path,
      set: String,
      endpoint: Option[String],
      env: Map[String, String],
      backend: SyncBackend
  ): String =
    if !SetName.matches(set) then throw CrawlError(s"not a set name: $set")
    val directory = root.resolve("snapshots").resolve(set)
    if !Files.isRegularFile(directory.resolve("set.json")) then
      throw CrawlError(s"no snapshots/$set/set.json")
    val config = Snapshot.readConfig(directory)
    if config.source != "stock-container" then
      throw CrawlError(
        s"set $set has source ${config.source}: only a stock-container set is probed"
      )
    if !env.get("MEDIAWIKI4S_CONTAINER").contains("1") then
      throw CrawlError(s"set $set is probed in the local container: set MEDIAWIKI4S_CONTAINER=1")
    val target = parse(
      endpoint.orElse(env.get("MEDIAWIKI4S_CONTAINER_URL")).getOrElse(DefaultContainerEndpoint)
    )
    if !target.host.exists(loopback) then
      throw CrawlError(s"the probe writes to the wiki, but $target is not on a loopback host")
    def variable(name: String): String =
      env.get(name).filter(_.nonEmpty).getOrElse(throw CrawlError(s"$name is not set"))
    val user = variable("MEDIAWIKI4S_CONTAINER_ADMIN_USER")
    val password = variable("MEDIAWIKI4S_CONTAINER_ADMIN_PASSWORD")
    val agent = env.getOrElse("MEDIAWIKI4S_USER_AGENT", ProjectAgent)

    val admin = ContainerSession(target, agent, backend)
    val version = admin.version
    config.mediawiki.foreach { expected =>
      if !version.startsWith(s"$expected.") then
        throw CrawlError(s"set $set is MediaWiki $expected, but the wiki reports $version")
    }
    admin.login(user, password)
    val anonymous = ContainerSession(target, agent, backend)
    val modules = Snapshot
      .read(directory)
      .modules
      .filterNot(m => NotProbed(m.path) || m.group.contains(FormatGroup))
      .sortBy(_.path)
    val probed = modules.map { module =>
      val alone = Anonymous(module.path)
      val found = GroupProbe.probe(module, if alone then anonymous else admin)
      if !alone && !admin.loggedIn then admin.login(user, password)
      found
    }
    val file = GroupsFile(version, probed)
    val changed = Snapshot.writeIfChanged(directory.resolve(Groups.FileName), Groups.render(file))
    s"snapshots/$set/${Groups.FileName}: ${probed.size} modules of MediaWiki $version; " +
      s"${probed.map(_.groups.size).sum} groups, ${probed.map(_.unreached.size).sum} unreached; " +
      (if changed then "changed" else "unchanged")

  /** The modules the group probe leaves out: the entry point, and one that would end its session.
    */
  private val NotProbed = Set("main", "logout")

  /** The group of the output formats, which take no parameters of a module's own. */
  private val FormatGroup = "format"

  /** The modules of logging in and of accounts, probed anonymously: logged in, they refuse. */
  private val Anonymous = Set(
    "login",
    "clientlogin",
    "createaccount",
    "linkaccount",
    "unlinkaccount",
    "changeauthenticationdata",
    "removeauthenticationdata",
    "resetpassword"
  )

  /** Records the schemas of the published dump tables in `snapshots/tables/`
    * ([[TableCrawl.record]]).
    */
  def snapshotTables(root: Path, env: Map[String, String], backend: SyncBackend): Unit =
    val agent = env.getOrElse("MEDIAWIKI4S_USER_AGENT", ProjectAgent)
    val directory = root.resolve("snapshots").resolve(TablesFolder)
    val recorded = TableCrawl.record(directory, TableCrawl.Wikis, agent, backend)
    // The crawl's one line of output, at the command line's edge.
    println( // scalafix:ok DisableSyntax.println
      s"snapshots/tables: ${recorded.schemas} schema files, ${recorded.tables} tables; " +
        (if recorded.changed then "changed" else "unchanged")
    )

  /** The scan's container: one wiki on the loopback port `MEDIAWIKI4S_SCAN_PORT`, by default 8090.
    */
  private val ScanPortVariable = "MEDIAWIKI4S_SCAN_PORT"
  private val DefaultScanPort = 8090
  private val MaxPort = 65535
  private val PortPattern = "[1-9][0-9]{0,4}".r

  /** The endpoint of the scan's container on its port. */
  private def scanEndpoint(env: Map[String, String]): String =
    val port = env.get(ScanPortVariable) match
      case None                                                    => DefaultScanPort
      case Some(p) if PortPattern.matches(p) && p.toInt <= MaxPort => p.toInt
      case Some(p) => throw CrawlError(s"$ScanPortVariable is not a port: ${Shown(p)}")
    s"http://localhost:$port/api.php"

  /** Crawls the scan's container for `version` (`1.27` to `1.48`) and writes
    * `target/version-scan/{version}/paraminfo/`, replacing it whole, never under `snapshots/`. The
    * endpoint is the argument, else `http://localhost:{MEDIAWIKI4S_SCAN_PORT}/api.php` (8090), and
    * must be on a loopback host; `MEDIAWIKI4S_CONTAINER_URL` is never read, since after the
    * container's `env` it names the everyday wiki. The crawl goes on past a module the wiki will
    * not describe (`Crawler.crawlTolerant`); a wiki that reports another version is refused and
    * nothing is written. When `siteinfo` fails, `scan.json` alone is written, with the failure and
    * no version.
    */
  def scanCrawl(
      root: Path,
      version: String,
      endpoint: Option[String],
      env: Map[String, String],
      backend: SyncBackend,
      today: LocalDate
  ): Unit =
    val directory = ScanPaths.of(root, version).resolve(ScanPaths.ParamInfo)
    val target = parse(endpoint.getOrElse(scanEndpoint(env)))
    if !target.host.exists(loopback) then
      throw CrawlError(s"the scan reads a local container, but $target is not on a loopback host")
    val agent = env.getOrElse("MEDIAWIKI4S_USER_AGENT", ProjectAgent)
    val crawl = Crawler.crawlTolerant(target, agent, backend, CrawlLimits.Scan)
    crawl.mediawiki.foreach { reported =>
      if !reported.startsWith(s"$version.") then
        throw CrawlError(s"the wiki reports MediaWiki $reported, not $version")
    }
    ScanSnapshot.write(directory, version, crawl, today)
    val set = ScanSnapshot.read(directory)
    // The crawl's one line of output, at the command line's edge.
    println(scanLine(version, set)) // scalafix:ok DisableSyntax.println

  /** The scan crawl's line of output: the counts of what it wrote. */
  private def scanLine(version: String, set: ScanSet): String =
    val unreadable =
      if set.unreadable.isEmpty then "" else s"; ${set.unreadable.size} unreadable"
    s"target/version-scan/$version/${ScanPaths.ParamInfo}: ${set.modules.size} modules of " +
      s"MediaWiki ${set.mediawiki.getOrElse("(unknown)")}; ${set.failures.size} failures; " +
      s"${set.repairs.size} repairs$unreadable"

  /** The message of a `scan-diff` run before the export of what the bindings send. */
  private val NoExport = "run the export first: scripts/version-scan.sh request does"

  /** Compares the scan of `version` (`target/version-scan/{version}/paraminfo/`) with
    * `snapshots/core/` and what the typed bindings send
    * (`target/version-scan/binding-requests.json`) and writes
    * `target/version-scan/{version}/request-diff.json`. A missing export fails with a `CrawlError`
    * that says how to make it, and a `scan.json` of another version is refused; nothing is written
    * then.
    */
  def scanDiff(root: Path, version: String): Unit =
    val folder = ScanPaths.of(root, version)
    val exported = ScanPaths.root(root).resolve(ScanPaths.BindingRequests)
    if !Files.isRegularFile(exported) then throw CrawlError(NoExport)
    val library = BindingRequests.read(exported)
    val scanned = ScanSnapshot.read(folder.resolve(ScanPaths.ParamInfo))
    if scanned.version != version then
      throw CrawlError(s"the scan in ${ScanPaths.ParamInfo} is of ${scanned.version}, not $version")
    val base = Snapshot.read(root.resolve("snapshots").resolve(CoreSet)).modules
    val diff = ScanDiff(base, scanned, library)
    Files.writeString(
      folder.resolve(ScanPaths.RequestDiff),
      Snapshot.render(diff.toJson),
      StandardCharsets.UTF_8
    ): Unit
    // The diff's one line of output, at the command line's edge.
    println(diffLine(diff)) // scalafix:ok DisableSyntax.println

  /** The diff's line of output: the counts of what it wrote. */
  private def diffLine(diff: RequestDiff): String =
    s"target/version-scan/${diff.version}/${ScanPaths.RequestDiff}: ${diff.added.size} added, " +
      s"${diff.removed.size} removed, ${diff.changed.size} changed modules; " +
      s"${diff.library.size} library marks; " +
      s"${diff.failures.size + diff.unreadable.size} failures"

  /** Writes the version scan's report of `date` (`docs/version-scan/{date}-report.md`) and its
    * copies of the layers' files from `target/version-scan/` ([[ScanReport.write]]).
    */
  def scanReport(root: Path, date: LocalDate): Unit =
    val report = ScanReport.write(root, date)
    // The report's one line of output, at the command line's edge.
    println(s"${root.relativize(report)}") // scalafix:ok DisableSyntax.println

  /** Compares the response shapes of the scanned versions in `target/version-scan/` and writes
    * `shapes.md` and `shapes.json` there ([[ScanShapes.run]]), `snapshots/core/` standing in for
    * 1.47's prop values without its `paraminfo` crawl; a failure is a `CrawlError` with its
    * message.
    */
  def scanShapes(root: Path): Unit =
    ScanShapes.run(ScanPaths.root(root), root.resolve("snapshots").resolve(CoreSet)) match
      case Left(message) => throw CrawlError(message)
      case Right(line)   =>
        // The comparison's one line of output, at the command line's edge.
        println(line) // scalafix:ok DisableSyntax.println

  /** One set's generated files and the directories its main and test files and its docs resource go
    * to.
    */
  private final case class SetOutput(
      output: Path,
      testOutput: Path,
      docsOutput: Option[Path],
      files: Generated
  )

  /** Files of one kind (main or test) and the directory they go to. */
  private final case class Target(directory: Path, files: Map[String, String])

  /** A set's docs resource and the directory it goes to. */
  private final case class Resource(directory: Path, content: String)

  /** Generates every set under `snapshots/` that has a `set.json` and returns the warnings. Every
    * set is generated, and every output directory and file checked, the docs resources' too, before
    * any file is written, so a failure leaves all of them as they were. A set's `output`,
    * `testOutput` and `docsOutput` are paths inside `root`, each the output of one set and kind.
    * The objects of the dump tables, from `snapshots/tables/`, are written with them.
    */
  def generate(root: Path): Vector[String] =
    val snapshots = root.resolve("snapshots")
    val sets =
      if !Files.isDirectory(snapshots) then Vector.empty
      else
        val stream = Files.list(snapshots)
        try
          stream
            .iterator()
            .asScala
            .filter(d => Files.isRegularFile(d.resolve("set.json")))
            .toVector
            .sortBy(_.getFileName.toString)
        finally stream.close()
    val names = ModuleNames.load()
    val open = OpenEnums.load()
    val read = sets.map { directory =>
      val name = directory.getFileName.toString
      if !SetName.matches(name) then throw GenerationError(s"not a set name: snapshots/$name")
      val set = Snapshot.read(directory)
      if set.config.name != name then
        throw GenerationError(s"snapshots/$name/set.json names the set ${set.config.name}")
      set
    }
    namesIn(root.resolve(ResourceFolder).resolve(BindingFolder))
      .filterNot(_ == SharedTypes)
      .diff(read.map(_.config.name))
      .foreach(name => throw GenerationError(s"$BindingFolder/$name: there is no set $name"))
    val ids = IdParams.load()
    val idProblems = ids.typeProblems(read)
    if idProblems.nonEmpty then
      throw GenerationError(idProblems.mkString("id-params.tsv: ", "; ", ""))
    val titles = TitleParams.load()
    val sums = SumParams.load()
    val titleProblems = titles.typeProblems(read)
    if titleProblems.nonEmpty then
      throw GenerationError(titleProblems.mkString("title-params.tsv: ", "; ", ""))
    // A line whose module no set generates is written nowhere; NameFilesSpec holds the table to
    // the repository's sets, as SumParamsSpec holds sum-params.tsv, since a root of the tests has
    // sets of its own.
    val keys = IdKeys.load()
    // A pack's help may link to a module of the core set, on which every pack depends.
    val coreLinks =
      read.find(_.config.name == CoreSet).map(Generator.links(_, names, open)).getOrElse(Map.empty)
    val generated = read.map { set =>
      val name = set.config.name
      val output = inside(root, name, "output", set.config.output)
      val testOutput = inside(root, name, "testOutput", set.config.testOutput)
      val docsOutput = set.config.docsOutput.map(inside(root, name, "docsOutput", _))
      val linked = if name == CoreSet then Map.empty[String, String] else coreLinks
      // The table names core's modules by their paths alone; a pack's module of the same path is
      // another module, which gets no sum from it.
      val setSums = if name == CoreSet then sums else SumParams(Vector.empty)
      SetOutput(
        output,
        testOutput,
        docsOutput,
        Generator
          .generate(set, names, open, ids, titles, setSums, keys, bindingsOf(root, name), linked)
      )
    }
    val tables = Option.when(Files.isDirectory(snapshots.resolve(TablesFolder))) {
      TableRenderer.generate(snapshots.resolve(TablesFolder), TableNotes.load())
    }
    val setTargets = generated.flatMap { set =>
      Vector(
        Option.when(set.files.main.nonEmpty)(Target(set.output, set.files.main)),
        Option.when(set.files.test.nonEmpty)(Target(set.testOutput, set.files.test))
      ).flatten
    }
    val targets = setTargets ++ tables.map { t =>
      Target(inside(root, "the dump tables' folder", TableRenderer.Folder), t.files)
    }
    val resources = generated.flatMap { set =>
      for
        directory <- set.docsOutput
        content <- set.files.docs
      yield Resource(directory, content)
    }
    (targets.map(_.directory) ++ resources.map(_.directory))
      .groupBy(identity)
      .collect { case (directory, group) if group.size > 1 => directory }
      .minByOption(_.toString)
      .foreach { directory =>
        throw GenerationError(
          s"${root.relativize(directory)} is the output of more than one set or kind of file"
        )
      }
    val plans = targets.map(target => Output.plan(target.directory, target.files)) ++
      resources.map(resource =>
        Output.planResource(resource.directory.resolve(DocsResource.FileName), resource.content)
      )
    plans.foreach(Output.apply)
    generated.flatMap(_.files.warnings) ++ tables.toVector.flatMap(_.warnings)

  /** The names in a folder, sorted; none where there is no folder. */
  private def namesIn(folder: Path): Vector[String] =
    if !Files.isDirectory(folder) then Vector.empty
    else
      val stream = Files.list(folder)
      try stream.iterator().asScala.map(_.getFileName.toString).toVector.sorted
      finally stream.close()

  /** The metadata files of a set, `bindings/{set}/{path}.tsv`; none where there is no folder. */
  private def bindingsOf(root: Path, set: String): Vector[BindingFile] =
    val folder = root.resolve(ResourceFolder).resolve(BindingFolder).resolve(set)
    namesIn(folder).map { file =>
      val name = s"$BindingFolder/$set/$file"
      if !file.endsWith(BindingExtension) then
        throw GenerationError(s"$name is no metadata of a module")
      BindingFile.parse(file.stripSuffix(BindingExtension), readText(folder.resolve(file), name))
    }

  /** `value` of a set's `key`, resolved against `root`, which it must not leave. */
  private def inside(root: Path, set: String, key: String, value: String): Path =
    inside(root, s"snapshots/$set/set.json: $key", value)

  /** The path `value`, which an error calls `what`, resolved against `root`, which it must not
    * leave, nor go through a link below it.
    */
  private def inside(root: Path, what: String, value: String): Path =
    def bad(why: String) = GenerationError(s"$what ${Naming.stringLiteral(value)} $why")
    val path =
      try Path.of(value)
      catch case _: InvalidPathException => throw bad("is not a path")
    if value.isEmpty || path.isAbsolute then throw bad("is not a path inside the repository")
    val base = root.toAbsolutePath.normalize
    val resolved = base.resolve(path).normalize
    if resolved == base || !resolved.startsWith(base) then
      throw bad("is not a path inside the repository")
    // each component below the root, as it is named: a root reached through a link is fine
    val parts = base.relativize(resolved)
    (1 to parts.getNameCount).map(n => base.resolve(parts.subpath(0, n))).foreach { prefix =>
      if Files.isSymbolicLink(prefix) then
        throw bad(s"goes through the symbolic link ${base.relativize(prefix)}")
    }
    resolved

  private def parse(endpoint: String): Uri =
    Uri.parse(endpoint) match
      case Right(uri) if uri.scheme.exists(Set("http", "https")) && uri.host.isDefined => uri
      case _ => throw CrawlError(s"not an http or https endpoint: $endpoint")

  private val Ipv4Loopback = "127\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}".r

  private def loopback(host: String): Boolean =
    host == "localhost" || host == "::1" || host == "[::1]" || Ipv4Loopback.matches(host)
