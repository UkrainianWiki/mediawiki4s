package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.{
  Affiliate,
  Checked,
  Direction,
  InputFiles,
  Programme
}

class PairsSpec extends AnyFlatSpec with Matchers with EitherValues with InputFiles:

  private def programme(id: String, name: String, direction: String): Programme =
    Programme(id, name, direction, BigDecimal(1), None)

  private def direction(id: String, name: String): Direction =
    Direction(id, name, BigDecimal(1), BigDecimal(1), BigDecimal(1), 10)

  private val Ours = Affiliate(
    Vector(
      programme("photos", "Example photos", "contests"),
      programme("articles", "Example articles", "contests"),
      programme("contest-training", "Training", "contests"),
      programme("people-training", "Training", "people")
    ),
    Vector(direction("contests", "Example contests"), direction("people", "Example people")),
    Vector.empty
  )

  private val NoneYet = Pairs(Map.empty)

  private def programmes(ids: String*): PairedWith = PairedWith.Programmes(ids.toVector)

  private def ofProgramme(
      pairs: Pairs,
      name: String,
      in: Option[String]
  ): Option[PairedWith] = pairs.of(name, Level.Programme, in, Ours)

  private def file(text: String): Path =
    Files.writeString(folder().resolve("published-names.tsv"), text, UTF_8)

  private def read(rows: String*): Checked[Pairs] =
    Pairs.read(file(("name\tprogramme" +: rows).mkString("", "\n", "\n")))

  "A published name" should "pair with an equal one, in any case and with other spaces" in {
    ofProgramme(NoneYet, "example  PHOTOS ", None) shouldBe Some(programmes("photos"))
    ofProgramme(NoneYet, "Example photo", None) shouldBe None
    for level <- Vector(Level.Direction, Level.Rows) do
      NoneYet.of("EXAMPLE contests:", level, None, Ours) shouldBe
        Some(PairedWith.Direction("contests"))
      NoneYet.of("Example photos", level, None, Ours) shouldBe None
    ofProgramme(NoneYet, "Example contests", None) shouldBe None
    NoneYet.of("", Level.Year, None, Ours) shouldBe None
  }

  it should "pair by itself with neither of two in two directions, unless the direction is equal" in {
    ofProgramme(NoneYet, "Training", None) shouldBe None
    ofProgramme(NoneYet, "Training", Some("direction 2")) shouldBe None
    ofProgramme(NoneYet, "Training", Some("example People")) shouldBe
      Some(programmes("people-training"))
  }

  it should "go by a direction that a person paired as by an equal one" in {
    val pairs = Pairs(Map("direction 2" -> PairedWith.Direction("people")))

    ofProgramme(pairs, "Training", Some("Direction 2")) shouldBe
      Some(programmes("people-training"))
    ofProgramme(pairs, "Training", Some("direction 1")) shouldBe None
  }

  it should "not pair by itself with a programme of another direction than its own" in {
    ofProgramme(NoneYet, "Example photos", Some("Example people")) shouldBe None
    ofProgramme(NoneYet, "Example photos", Some("Example contests")) shouldBe
      Some(programmes("photos"))
    ofProgramme(NoneYet, "Example photos", Some("direction 1")) shouldBe
      Some(programmes("photos"))
  }

  it should "pair as the file says, before any equal name" in {
    val pairs = Pairs(
      Map(
        "Example Photos" -> programmes("articles", "people-training"),
        "Example articles" -> PairedWith.NoneOfOurs,
        "Example people" -> PairedWith.Direction("contests")
      )
    )

    ofProgramme(pairs, "example photos", Some("Example contests")) shouldBe
      Some(programmes("articles", "people-training"))
    ofProgramme(pairs, "Example articles", None) shouldBe Some(PairedWith.NoneOfOurs)
    pairs.of("Example people", Level.Direction, None, Ours) shouldBe
      Some(PairedWith.Direction("contests"))
  }

  it should "pair by itself as a programme when the file has it as a direction, and the reverse" in {
    val pairs = Pairs(
      Map(
        "Example photos" -> PairedWith.Direction("people"),
        "Example contests" -> programmes("articles")
      )
    )

    ofProgramme(pairs, "Example photos", None) shouldBe Some(programmes("photos"))
    pairs.of("Example contests", Level.Rows, None, Ours) shouldBe
      Some(PairedWith.Direction("contests"))
  }

  it should "not pair with what the project has no more" in {
    val pairs = Pairs(
      Map(
        "Example photos" -> programmes("articles", "gone"),
        "Example contests" -> PairedWith.Direction("gone")
      )
    )

    ofProgramme(pairs, "Example photos", None) shouldBe None
    pairs.of("Example contests", Level.Direction, None, Ours) shouldBe None
  }

  "The unpaired names" should "be told once each, without the year and those of none of ours" in {
    def figure(level: Level, name: String, in: Option[String], metric: String) =
      PublishedFigure(Part.Result, level, name, in, metric, 1, "", None, None)
    val contests = Some("Example contests")
    val pairs = Pairs(Map("Example grants" -> PairedWith.NoneOfOurs))

    pairs.unpaired(
      Vector(
        figure(Level.Year, "", None, "files"),
        figure(Level.Programme, "Example photos", contests, "files"),
        figure(Level.Programme, "Example talks", contests, "files"),
        figure(Level.Programme, "example  talks", contests, "editors"),
        figure(Level.Programme, "Example grants", contests, "files"),
        figure(Level.Direction, "direction 2", Some("direction 2"), "files"),
        figure(Level.Programme, "Training", Some("direction 2"), "files")
      ),
      Ours
    ) shouldBe Vector("Example talks", "direction 2", "Training")
  }

  "The file of names" should "be written and read back the same" in {
    val pairs = Pairs(
      Map(
        "Example talks" -> programmes("photos", "articles"),
        "#1 example" -> PairedWith.NoneOfOurs,
        "\"Example\"" -> programmes("photos"),
        "direction 1" -> PairedWith.Direction("people")
      )
    )

    Pairs.write(pairs) shouldBe Vector(
      "name\tprogramme",
      "\"\"\"Example\"\"\"\tphotos",
      "\"#1 example\"\t-",
      "Example talks\tphotos",
      "Example talks\tarticles",
      "direction 1\tdirection:people"
    ).mkString("", "\n", "\n")
    Pairs.read(file(Pairs.write(pairs))).value shouldBe pairs
    Pairs.read(file(Pairs.write(NoneYet))).value shouldBe NoneYet
  }

  it should "be read as a spreadsheet program saves it, with several rows for one name" in {
    val saved = "\uFEFFname\tprogramme\r\n\"Example, talks\"\tphotos\r\n\t\r\n" +
      "example,  talks\tarticles\r\n"

    Pairs.read(file(saved)).value shouldBe
      Pairs(Map("Example, talks" -> programmes("photos", "articles")))
  }

  it should "tell what does not read, with its line" in {
    read("\tphotos", "Example talks\t", "Example grants\tdirection:").left.value
      .map(problem => (problem.line, problem.column)) shouldBe Vector(
      (Some(2L), Some("name")),
      (Some(3L), Some("programme")),
      (Some(4L), Some("programme"))
    )
    Pairs.read(folder().resolve("none.tsv")).left.value.map(_.message) shouldBe
      Vector("the published names cannot be read")
  }

  it should "tell a name given twice alike, or in ways that cannot be together" in {
    read(
      "Example talks\tphotos",
      "Example grants\tarticles",
      "example talks\tphotos",
      "Example grants\t-",
      "direction 1\tdirection:people",
      "direction 1\tdirection:contests",
      "direction 1\tphotos"
    ).left.value.map(problem => (problem.line, problem.message)) shouldBe Vector(
      (Some(4L), "line 2 pairs this name with the same"),
      (
        Some(5L),
        "line 3 pairs this name with something else: only programmes can be several for one name"
      ),
      (
        Some(7L),
        "line 6 pairs this name with something else: only programmes can be several for one name"
      ),
      (
        Some(8L),
        "line 6 pairs this name with something else: only programmes can be several for one name"
      )
    )
  }
