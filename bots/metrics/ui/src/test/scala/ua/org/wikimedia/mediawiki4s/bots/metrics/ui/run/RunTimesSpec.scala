package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.ProjectFolder
import ua.org.wikimedia.mediawiki4s.cache.KeptFile
import upickle.default.write as json

class RunTimesSpec extends AnyFlatSpec with Matchers with InputFiles:

  private val Times =
    RunTimes(
      Map("counting" -> 12.5),
      Map("lists" -> Map("photos" -> 11.0, "contest" -> 1.5)),
      Map(RunTimes.keyOf(Vector("uk.wikiquote", "en.wikiquote")) -> PassTime(4.5, 1000)),
      Map("photos" -> 900)
    )

  private def options(project: Path, cache: Path, year: Int): Options =
    ProjectFolder(project, cache).options(year, keep = false, history = true, None).toOption.get

  private def files(in: Path): Vector[Path] =
    Using.resource(Files.list(in))(_.iterator.asScala.toVector)

  "The times" should "be read back for the same project and year alone" in {
    val (project, cache) = (folder(), folder().resolve("cache"))
    val of = options(project, cache, 2025)
    RunTimes.read(of, ReadSource.Api) shouldBe None
    RunTimes.keep(of, ReadSource.Api, Times)
    RunTimes.read(of, ReadSource.Api) shouldBe Some(Times)
    RunTimes.read(options(project, cache, 2024), ReadSource.Api) shouldBe None
    RunTimes.read(options(folder(), cache, 2025), ReadSource.Api) shouldBe None
    files(cache)
      .map(_.getFileName.toString)
      .filter(_.contains(project.getFileName.toString)) shouldBe
      empty
  }

  it should "be none for a file that is broken or holds something else" in {
    val cache = folder().resolve("cache")
    val of = options(folder(), cache, 2025)
    RunTimes.keep(of, ReadSource.Api, Times)
    val file = files(cache).head
    Files.writeString(file, "no gzip"): Unit
    RunTimes.read(of, ReadSource.Api) shouldBe None
    val others = Vector("[]", """{"stages":{"lists":"x"},"activities":{}}""", """{"stages":{}}""")
    for other <- others :+
        """{"stages":{"counting":-1},"activities":{},"passes":{},"sizes":{}}""" :+
        """{"stages":{},"activities":{},"passes":{"a":{"seconds":-1,"bytes":1}},"sizes":{}}""" :+
        """{"stages":{},"activities":{},"passes":{},"sizes":{"a":-1}}"""
    do
      KeptFile.write(file)(_.write(other.getBytes(UTF_8)))
      withClue(s"$other: ")(RunTimes.read(of, ReadSource.Api) shouldBe None)
  }

  it should "not be read from a file of an earlier form: short recounts, no sizes, stages in turn, or whole files" in {
    val of = options(folder(), folder().resolve("cache"), 2025)
    for form <- 1 to 4 do
      val key = json((form, of.register.toAbsolutePath.toString, of.year))
      val file = of.cache.resolve(s"run-times-${KeptFile.digest(key)}.json.gz")
      KeptFile.write(file)(_.write(json(Times).getBytes(UTF_8)))
      withClue(s"${form.toString}: ")(RunTimes.read(of, ReadSource.Api) shouldBe None)
  }

  it should "fail nothing when they cannot be kept" in {
    val cache = Files.writeString(folder().resolve("cache"), "no folder")
    val of = options(folder(), cache, 2025)
    RunTimes.keep(of, ReadSource.Api, Times)
    RunTimes.read(of, ReadSource.Api) shouldBe None
  }
