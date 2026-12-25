package ua.org.wikimedia.mediawiki4s.bots.popular.cli.offline

import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.net.{URI, URLEncoder}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.Duration
import java.util.concurrent.{CompletableFuture, TimeUnit}

import scala.annotation.tailrec
import scala.util.Using
import scala.util.control.NonFatal

/** What a program's runs left: the files by their scenario and path, what went wrong, and the lines
  * in which Java (or the executable's own runtime) warns of something.
  */
final case class Outputs(
    files: Map[String, Array[Byte]],
    problems: Vector[String],
    warnings: Vector[String]
)

/** Whole runs of the bot as a person makes them, on the made-up wiki of [[OfflineSites]]. */
object Scenarios:

  private val RunSeconds = 120L
  private val StopSeconds = 20L
  private val PollMillis = 100L
  private val IdleMillis = 1000L
  private val Ok = 200
  private val AddressLine = "popular ui: "

  /** What `java` and a native executable print when a library uses what Java is to remove. */
  private val Warning = "WARNING"

  /** The runs of `program`, in turn, in a folder of its name under `folder`. */
  def run(program: Program, proxy: OfflineProxy, folder: Path): Outputs =
    val base = Files.createDirectory(folder.resolve(program.name.replace(' ', '-')))
    val runs = Runs(program, proxy, base)
    val problems = Vector(
      "help" -> (() => runs.help()),
      "count" -> (() => runs.count()),
      "reviewed" -> (() => runs.reviewed()),
      "ui" -> (() => runs.ui()),
      "service" -> (() => runs.service())
    ).flatMap { (name, scenario) =>
      Files.createDirectory(base.resolve(name))
      val found =
        try scenario()
        catch case NonFatal(e) => Vector(e.toString)
      found.map(problem => s"${program.name}, $name: $problem")
    }
    val files = Folders.files(base).filterNot((name, _) => name.startsWith("cache/"))
    val (said, outputs) = files.partition((name, _) => name.endsWith(Runs.Said))
    val warnings = said.values
      .flatMap(String(_, UTF_8).linesIterator.filter(_.contains(Warning)))
      .map(line => s"${program.name}: $line")
      .toVector
    Outputs(outputs, problems, warnings.distinct)

  private object Runs:
    /** The file of a scenario that keeps the program's lines, which no comparison reads. */
    val Said = "said.txt"

  private final class Runs(program: Program, proxy: OfflineProxy, base: Path):
    private val cache = base.resolve("cache")

    private def start(scenario: String, stdout: Option[String], words: Seq[String]): Process =
      val folder = base.resolve(scenario)
      val builder = ProcessBuilder((program.command(proxy.settings) ++ words)*)
      val environment = builder.environment
      environment.keySet.removeIf(_.startsWith("MEDIAWIKI4S_"))
      environment.put("MEDIAWIKI4S_USER_AGENT", "Example/1.0 (https://example.org)")
      // The bot's default cache, which the UI uses.
      environment.put("XDG_CACHE_HOME", cache.toString)
      if scenario == "service" then environment.put("PATH", "/nonexistent")
      stdout.foreach(name => builder.redirectOutput(folder.resolve(name).toFile))
      builder.redirectError(folder.resolve(Runs.Said).toFile).start()

    private def said(scenario: String): String =
      Files.readString(base.resolve(scenario).resolve(Runs.Said))

    /** Runs to the end; `problems` reads what the run said. */
    private def whole(scenario: String, stdout: String, words: String*)(
        problems: String => Vector[String]
    ): Vector[String] =
      val process = start(scenario, Some(stdout), words)
      process.getOutputStream.close()
      if !process.waitFor(RunSeconds, TimeUnit.SECONDS) then
        process.destroyForcibly()
        Vector(s"still running after $RunSeconds s: ${said(scenario)}")
      else if process.exitValue != 0 then Vector(s"exit ${process.exitValue}: ${said(scenario)}")
      else problems(said(scenario))

    private def lacks(what: String, text: String, parts: String*): Vector[String] =
      parts.filterNot(text.contains(_)).map(part => s"$what lacks '$part': $text").toVector

    private def text(scenario: String, name: String): String =
      Files.readString(base.resolve(scenario).resolve(name))

    private def at(scenario: String, name: String): String =
      base.resolve(scenario).resolve(name).toString

    // The help is told on the standard error, so it is kept here to be compared.
    def help(): Vector[String] =
      whole("help", "out.txt", "--help") { said =>
        Files.writeString(
          base.resolve("help/help.txt"),
          said.linesIterator.filterNot(_.contains(Warning)).mkString("\n")
        )
        lacks("the help", said, "popular ui", "--publish-cards")
      }

    private val day = Vector(
      "--wiki",
      OfflineSites.WikiName,
      "--from",
      OfflineSites.Day.toString,
      "--to",
      OfflineSites.Day.toString,
      "--top",
      "3",
      "--spare",
      "2",
      "--card-rows",
      "3",
      "--cache",
      cache.resolve("cli").toString
    )

    def count(): Vector[String] =
      val words = day ++ Vector(
        "--out",
        at("count", "list.txt"),
        "--review-out",
        at("count", "review.tsv"),
        "--cards",
        at("count", "cards")
      )
      whole("count", "out.txt", words*) { _ =>
        val rows = text("count", "list.txt").linesIterator.toVector
        val order = Vector("Приклад", "Зразок", "Калина")
        val places = order.map(title => rows.indexWhere(_.contains(title)))
        val ordered = places.forall(_ >= 0) && places == places.sorted
        val cards = Folders.files(base.resolve("count/cards"))
        Option.when(!ordered)(s"the list is not $order: $rows").toVector ++
          cards.collect {
            case (name, svg) if name.endsWith(".svg") =>
              lacks(name, String(svg, UTF_8), "січня")
          }.flatten
      }

    def reviewed(): Vector[String] =
      val table = Files.writeString(
        base.resolve("reviewed/review.tsv"),
        "page_id\ttitle\tleave_out\tcard_name\n101\tПриклад\tне стаття\t\n"
      )
      val words = day ++ Vector(
        "--review",
        table.toString,
        "--format",
        "wiki",
        "--all-traffic",
        "--cards",
        at("reviewed", "cards"),
        "--publish-list",
        OfflineSites.ListPage,
        "--publish-cards"
      )
      whole("reviewed", "out.txt", words*) { said =>
        // The list goes to the standard output, as it does unless a file is named.
        val list = text("reviewed", "out.txt")
        val page =
          if program.readsAnyWord then Vector(OfflineSites.ListPage, "Вступ") else Vector.empty
        lacks("the list", list, "Зразок", "Річка") ++
          Option.when(list.contains("Приклад"))("the list holds the article left out") ++
          lacks("the dry run", said, Vector("{{Information", "+ ") ++ page*)
      }

    def ui(): Vector[String] =
      val process = start("ui", None, Vector("ui", "--no-browser"))
      try
        Option(firstLine(process)) match
          case None          => Vector(s"no address: ${said("ui")}")
          case Some(address) =>
            val found = Using.resource(HttpClient.newHttpClient()) { client =>
              page(Page(client, URI.create(address)))
            }
            found ++ stopped(process)
      finally process.destroyForcibly(): Unit

    /** The first line of the program's output; one that says none in time is a problem. */
    private def firstLine(process: Process): String =
      CompletableFuture
        .supplyAsync(() => process.inputReader(UTF_8).readLine())
        .get(RunSeconds, TimeUnit.SECONDS)

    /** Without `--no-browser` the UI serves on when its input has ended, as a service's has, and a
      * system without a browser to open is no failure. On Windows the opener is always found and
      * would open one.
      */
    def service(): Vector[String] =
      if System.getProperty("os.name").startsWith("Windows") then Vector.empty
      else
        val process = start("service", Some("out.txt"), Vector("ui"))
        try
          process.getOutputStream.close()
          address(System.nanoTime + TimeUnit.SECONDS.toNanos(RunSeconds)) match
            case None         => Vector(s"no address: ${said("service")}")
            case Some(served) =>
              Thread.sleep(IdleMillis)
              Using.resource(HttpClient.newHttpClient()) { client =>
                val ui = Page(client, URI.create(served))
                ui.refused("", ui.get(""))
              }
        finally process.destroyForcibly(): Unit

    @tailrec private def address(until: Long): Option[String] =
      val line = said("service").linesIterator.find(_.startsWith(AddressLine))
      if line.nonEmpty || System.nanoTime > until then line.map(_.stripPrefix(AddressLine))
      else
        Thread.sleep(PollMillis)
        address(until)

    private def page(ui: Page): Vector[String] =
      val review = at("ui", "review.tsv")
      def form(day: String) = Vector(
        "wiki" -> OfflineSites.WikiName,
        "period" -> "dates",
        "from" -> day,
        "to" -> day,
        "selection" -> "top",
        "top" -> "3",
        "spare" -> "2",
        "card-rows" -> "3",
        "review" -> review
      )
      val opened = Vector("", "assets/htmx.min.js", "assets/codex.style.css", "assets/page.css")
        .flatMap(path => ui.refused(path, ui.get(path)))
      val counted = ui.refused("count", ui.post("count", form(OfflineSites.Day.toString))) ++
        ui.counted(System.nanoTime + TimeUnit.SECONDS.toNanos(RunSeconds))
      val decided = ui.post("review/102", Vector("leave_out" -> "", "card_name" -> "Зразок & <Ко>"))
      val written = ui.post(
        "write",
        Vector(
          "format" -> "text",
          "list" -> at("ui", "list.txt"),
          "cards" -> at("ui", "cards"),
          "table" -> review
        )
      )
      val table = lacks("the table", text("ui", "review.tsv"), "Зразок & <Ко>")
      // Left running when its standard input closes.
      val held = ui.refused("held", ui.post("count", form(OfflineSites.HeldDay.toString)))
      val running =
        Option.when(!proxy.sites.awaitHeld(StopSeconds))("the second count did not start")
      opened ++ counted ++ ui.refused("review", decided) ++ ui.refused("write", written) ++ table ++
        held ++ running

    private def stopped(process: Process): Vector[String] =
      process.getOutputStream.close()
      if !process.waitFor(StopSeconds, TimeUnit.SECONDS) then
        Vector(s"still serving $StopSeconds s after its input closed")
      else Option.when(process.exitValue != 0)(s"exit ${process.exitValue}: ${said("ui")}").toVector

  /** The UI's page as a browser asks for it. */
  private final class Page(client: HttpClient, address: URI):
    private val Patience = Duration.ofSeconds(RunSeconds)

    def get(path: String): HttpResponse[String] =
      client.send(
        HttpRequest.newBuilder(address.resolve(path)).timeout(Patience).build(),
        BodyHandlers.ofString(UTF_8)
      )

    def post(path: String, fields: Vector[(String, String)]): HttpResponse[String] =
      val body = fields
        .map((name, value) => s"$name=${URLEncoder.encode(value, UTF_8)}")
        .mkString("&")
      val request = HttpRequest
        .newBuilder(address.resolve(path))
        .header("Content-Type", "application/x-www-form-urlencoded")
        .timeout(Patience)
        .POST(BodyPublishers.ofString(body, UTF_8))
        .build()
      client.send(request, BodyHandlers.ofString(UTF_8))

    def refused(what: String, response: HttpResponse[String]): Vector[String] =
      Option
        .when(response.statusCode != Ok)(
          s"'$what' answered ${response.statusCode}: ${response.body}"
        )
        .toVector

    /** Asks for the progress until it brings the review. */
    @tailrec def counted(until: Long): Vector[String] =
      val progress = get("progress").body
      if progress.contains("id=\"review\"") then Vector.empty
      else if !progress.contains("every 1s") || System.nanoTime > until then
        Vector(s"the count did not end well: $progress")
      else
        Thread.sleep(PollMillis)
        counted(until)
