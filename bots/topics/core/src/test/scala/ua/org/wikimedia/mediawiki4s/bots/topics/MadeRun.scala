package ua.org.wikimedia.mediawiki4s.bots.topics

import java.nio.file.{Files, Path}

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.DumpSite
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.sha1

/** A made-up run of `xx.wikipedia` in today's form: the category `Наука` holds `Фізика`, which
  * holds the article `Атом`. The project of physics has rated it III, and in a category whose name
  * only almost has the form of those.
  */
object MadeRun:

  val Wiki: String = "xx.wikipedia"

  private def page(id: Long, namespace: Int, title: String): String =
    s"($id,$namespace,'$title',0,0,0.5,'20260101000000',NULL,1,1,NULL,NULL)"

  private val pages: DumpSite.Job = DumpSite.done(
    "page",
    Vector(
      page(10, 14, "Наука"),
      page(20, 14, "Фізика"),
      page(101, 0, "Атом"),
      page(201, 1, "Атом")
    ).mkString(",")
  )
  private val properties: DumpSite.Job =
    DumpSite.done("page_props", "(101,'wikibase_item','Q103',NULL)")
  private val targets: DumpSite.Job =
    DumpSite.done(
      "linktarget",
      "(1,14,'Наука'),(2,14,'Фізика')," +
        "(3,14,'Статті_проєкту_Фізика_III_рівня'),(4,14,'Статті_проєкту_Фізика_V_рівня')"
    )
  private val memberships: DumpSite.Job = DumpSite.done(
    "categorylinks",
    "(20,'K','2026-01-01 00:00:00','','subcat',1,1),(101,'K','2026-01-01 00:00:00','','page',1,2)," +
      "(201,'K','2026-01-01 00:00:00','','page',1,3),(201,'K','2026-01-01 00:00:00','','page',1,4)"
  )

  /** The four tables, done. */
  val whole: Vector[DumpSite.Job] = Vector(pages, memberships, targets, properties)

  /** All but `linktarget`, which this run needs. */
  val withoutTargets: Vector[DumpSite.Job] = Vector(pages, memberships, properties)

  /** A run that has finished only its pages. */
  val started: Vector[DumpSite.Job] = Vector(
    pages,
    DumpSite.waiting("categorylinks"),
    DumpSite.waiting("linktarget"),
    DumpSite.waiting("page_props")
  )

  /** Writes the files of `jobs` to `folder` as the site lays them out, without the run's status. */
  def write(folder: Path, day: String, jobs: Vector[DumpSite.Job]): Unit =
    val run = Files.createDirectories(folder.resolve("xxwiki").resolve(day))
    for
      job <- jobs
      body <- job.body
    do
      Using.resource(body()) { in =>
        Files.write(run.resolve(s"xxwiki-$day-${job.table}.sql.gz"), in.readAllBytes())
      }

  /** Writes the status of the run of `day` in `folder`: every table whose file is there is done.
    */
  def describe(folder: Path, day: String): Unit =
    val run = folder.resolve("xxwiki").resolve(day)
    val jobs = whole.map(_.table).flatMap { table =>
      val name = s"xxwiki-$day-$table.sql.gz"
      Option.when(Files.exists(run.resolve(name))) {
        val bytes = Files.readAllBytes(run.resolve(name))
        s""""${table.replace("_", "")}table": {"status": "done", "files":
           | {"$name": {"size": ${bytes.length}, "sha1": "${sha1(bytes)}"}}}""".stripMargin
      }
    }
    Files.writeString(
      run.resolve("dumpstatus.json"),
      jobs.mkString("""{"jobs": {""", ",", "}}")
    ): Unit
