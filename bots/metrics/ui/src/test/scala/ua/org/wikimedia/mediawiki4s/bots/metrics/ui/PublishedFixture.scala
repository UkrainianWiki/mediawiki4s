package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import scala.annotation.targetName

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.*
import ua.org.wikimedia.mediawiki4s.bots.ui.{Method, Request, Response}
import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A project in `dir` whose published report of 2025 is what `report` has, read from nowhere. */
private final class PublishedFixture(dir: Path, contact: Option[String], outcome: () => Outcome):
  import PublishedFixture.*

  val report: AtomicReference[ReadPublished] =
    AtomicReference((_, _, _) => Right(PublishedFixture.report(Published)))

  /** Why the write of a file is to fail; it does not without a reason. */
  private val fails: AtomicReference[String => Option[NotSaved]] = AtomicReference(_ => None)

  val project: ProjectFolder = ProjectFolder(dir, dir.resolveSibling("cache"))

  private object held extends HeldFiles:
    private def written(name: String)(write: => Either[NotSaved, Unit]) =
      fails.get()(name).fold(write)(Left(_))
    def held(name: String): HeldFile = project.held(name)
    def replaceHeld(name: String, version: String, bytes: Array[Byte]): Either[NotSaved, Unit] =
      written(name)(project.replaceHeld(name, version, bytes))
    def removeHeld(name: String, version: String): Either[NotSaved, Unit] =
      written(name)(project.removeHeld(name, version))

  /** Has the writes fail for which `which` holds, given the file and how often it was written from
    * now on.
    */
  def failing(which: (String, Int) => Boolean): Unit =
    failing((name, times) => Option.when(which(name, times))(NotSaved.NotWritten("IOException")))

  /** The same, for the reason that `which` gives. */
  @targetName("failingFor")
  def failing(which: (String, Int) => Option[NotSaved]): Unit =
    val counted = AtomicReference(Map.empty[String, Int])
    fails.set { name =>
      val before = counted.getAndUpdate(of => of.updated(name, of.getOrElse(name, 0) + 1))
      which(name, before.getOrElse(name, 0))
    }
  val published: PublishedFiles =
    PublishedFiles(
      project,
      (page, year, book) => report.get()(page, year, book),
      contact,
      () => Now,
      held
    )
  val workspace: Workspace = Workspace((_, _, _) => outcome(), () => Now)
  val handlers: Handlers =
    Handlers(project, workspace, contact, false, () => Now, _ => None, published)

  def path(name: String): Path = dir.resolve(name)
  def write(name: String, text: String): Unit =
    Files.createDirectories(path(name).getParent)
    Files.writeString(path(name), text, UTF_8): Unit
  def text(name: String): String = Files.readString(path(name), UTF_8)
  def has(name: String): Boolean = Files.exists(path(name))

  /** The next reading gives these figures. */
  def gives(figures: PublishedFigure*): Unit =
    report.set((_, _, _) => Right(PublishedFixture.report(figures.toVector)))

  def settings(address: String): Unit =
    write(
      "project.json",
      s"""{"zone": "UTC", "language": "en", "own": 1, "links": {"reports": {"2025": "$address"}}}"""
    )

  def affiliate(): Unit =
    write(
      "programmes.tsv",
      "programme\tname\tdirection\toverlap\nphotos\tExample photos\tcontests\t\n" +
        "talks\tExample talks\tcontests\t\n"
    )
    write(
      "directions.tsv",
      "direction\tname\tpeople\torganisers\tpartnerships\tpartnerships_to\n" +
        "contests\tExample contests\t0.9\t0.5\t0.9\t10\n"
    )

  def request(method: Method, path: String, body: ujson.Value): Response = handlers(
    Request(
      method,
      Vector("api", "reports", "2025", "published") ++ path.split('/').filter(_.nonEmpty),
      None,
      Some("application/json"),
      ujson.write(body).getBytes(UTF_8).toVector
    )
  )

  def get(): Response = request(Method.Get, "", ujson.Null)
  def post(path: String, body: ujson.Value): Response = request(Method.Post, path, body)
  def put(path: String, body: ujson.Value): Response = request(Method.Put, path, body)

  settings(Address)
  affiliate()

private object PublishedFixture:
  val Now: Instant = Instant.parse("2026-02-03T04:05:06Z")
  val Address: String = "https://meta.wikimedia.org/wiki/Example_affiliate/Report_2025"
  val Tab: String = "2025 Results"
  val Fairs: String = "direction 1"

  private def cell(
      level: Level,
      name: String,
      metric: String,
      figure: Long,
      at: String,
      sum: Option[PublishedSum]
  ): PublishedFigure = PublishedFigure(
    Part.Result,
    level,
    name,
    Some(Fairs),
    metric,
    figure,
    s"$Tab!$at",
    None,
    sum
  )

  def row(name: String, figure: Long, at: String): PublishedFigure =
    cell(Level.Programme, name, "files", figure, at, None)

  val Photos: PublishedFigure = row("Example photos", 100, "B2")
  val Walks: PublishedFigure = row("Example walks", 200, "B3").copy(comment = Some("two walks"))
  val Rows: PublishedFigure = cell(
    Level.Rows,
    Fairs,
    "files",
    100,
    "B4",
    Some(PublishedSum(Vector("Example photos"), Vector.empty, None, None))
  )
  val OfYear: PublishedFigure =
    PublishedFigure(Part.Result, Level.Year, "", None, "files", 100, "Content: files", None, None)

  val Published: Vector[PublishedFigure] = Vector(OfYear, Photos, Walks, Rows)

  def report(figures: Vector[PublishedFigure]): ReadReport = ReadReport(
    figures,
    Vector(
      SourceRead.Page(
        PageAddress("meta.wikimedia", PageTitle("Example affiliate/Report 2025")),
        RevisionId(7001),
        Instant.parse("2026-01-02T03:04:05Z"),
        "Fund report"
      ),
      SourceRead.Tab(Tab, Some(SheetAddress("Example_Sheet-1", Some(11))), "Sheet of programmes")
    ),
    Vector(
      NotRead("Spreadsheet", Reason.NoTargets),
      NotRead(Tab, Reason.ByOrder, Vector(Fairs))
    )
  )
