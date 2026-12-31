package ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Affiliate, Checked, Direction, Programme}
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{Level, Part, PublishedFigure}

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

  private val NoneYet = Pairs(Map.empty, Map.empty)

  private def ofProgrammes(pairs: (ProgrammeName, Vector[String])*): Pairs =
    Pairs(pairs.toMap, Map.empty)

  private def ofDirections(pairs: (String, Option[String])*): Pairs =
    Pairs(Map.empty, pairs.toMap)

  private def anywhere(name: String): ProgrammeName = ProgrammeName(name, None)

  private def programmes(ids: String*): Option[PairedWith] =
    Some(PairedWith.Programmes(ids.toVector))

  private def figure(level: Level, name: String, in: Option[String]): PublishedFigure =
    PublishedFigure(Part.Result, level, name, in, "files", 1, "", None, None)

  /** What the one figure of a programme is. */
  private def ofProgramme(
      pairs: Pairs,
      name: String,
      in: Option[String]
  ): Option[PairedWith] = of(pairs, figure(Level.Programme, name, in))

  private def of(pairs: Pairs, one: PublishedFigure): Option[PairedWith] =
    pairs.pairing(Vector(one), Ours).of(one)

  private def file(text: String): Path =
    Files.writeString(folder().resolve("published-names.tsv"), text, UTF_8)

  private def read(rows: String*): Checked[Pairs] =
    Pairs.read(file(("name\tdirection\tprogramme" +: rows).mkString("", "\n", "\n")))

  "A published name" should "pair with an equal one, in any case and with other spaces" in {
    ofProgramme(NoneYet, "example  PHOTOS ", None) shouldBe programmes("photos")
    ofProgramme(NoneYet, "\"Example photos\"", None) shouldBe programmes("photos")
    ofProgramme(NoneYet, "Example photo", None) shouldBe None
    for level <- Vector(Level.Direction, Level.Rows) do
      of(NoneYet, figure(level, "EXAMPLE contests:", None)) shouldBe
        Some(PairedWith.Direction("contests"))
      of(NoneYet, figure(level, "Example photos", None)) shouldBe None
    ofProgramme(NoneYet, "Example contests", None) shouldBe None
    of(NoneYet, figure(Level.Year, "", None)) shouldBe None
  }

  it should "pair by itself with neither of two in two directions, unless the direction is equal" in {
    ofProgramme(NoneYet, "Training", None) shouldBe None
    ofProgramme(NoneYet, "Training", Some("direction 2")) shouldBe None
    ofProgramme(NoneYet, "Training", Some("example People")) shouldBe
      programmes("people-training")
  }

  it should "go by a direction that a person paired as by an equal one" in {
    val pairs = ofDirections("direction 2" -> Some("people"))

    ofProgramme(pairs, "Training", Some("Direction 2")) shouldBe programmes("people-training")
    ofProgramme(pairs, "Training", Some("direction 1")) shouldBe None
  }

  it should "not pair by itself with a programme of another direction than its own" in {
    ofProgramme(NoneYet, "Example photos", Some("Example people")) shouldBe None
    ofProgramme(NoneYet, "Example photos", Some("Example contests")) shouldBe programmes("photos")
    ofProgramme(NoneYet, "Example photos", Some("direction 1")) shouldBe programmes("photos")
  }

  it should "pair only by a person's own row in a direction that is none of ours or gone" in {
    for id <- Vector(None, Some("gone")) do
      val pairs = Pairs(
        Map(anywhere("Example talks") -> Vector("photos")),
        Map("direction 2" -> id)
      )
      ofProgramme(pairs, "Example photos", Some("direction 2")) shouldBe None
      ofProgramme(pairs, "Training", Some("direction 2")) shouldBe None
      ofProgramme(pairs, "Example talks", Some("direction 2")) shouldBe programmes("photos")
  }

  it should "pair as the file says, before any equal name" in {
    val pairs = Pairs(
      Map(
        anywhere("Example Photos") -> Vector("articles", "people-training"),
        anywhere("Example articles") -> Vector.empty
      ),
      Map("Example people" -> Some("contests"), "Example contests" -> None)
    )

    ofProgramme(pairs, "example photos", Some("Example contests")) shouldBe
      programmes("articles", "people-training")
    ofProgramme(pairs, "Example articles", None) shouldBe Some(PairedWith.NoneOfOurs)
    of(pairs, figure(Level.Direction, "Example people", None)) shouldBe
      Some(PairedWith.Direction("contests"))
    of(pairs, figure(Level.Rows, "Example contests", None)) shouldBe Some(PairedWith.NoneOfOurs)
  }

  it should "pair by the row for its direction before the one for any" in {
    val pairs = ofProgrammes(
      anywhere("Example talks") -> Vector("photos"),
      ProgrammeName("example talks", Some("Direction 2")) -> Vector("articles"),
      ProgrammeName("Example talks", Some("direction 3")) -> Vector.empty,
      ProgrammeName("Example photos", Some("direction 3")) -> Vector("articles")
    )

    ofProgramme(pairs, "Example talks", Some("direction 1")) shouldBe programmes("photos")
    ofProgramme(pairs, "Example talks", Some("direction 2")) shouldBe programmes("articles")
    ofProgramme(pairs, "Example talks", Some("direction 3")) shouldBe Some(PairedWith.NoneOfOurs)
    ofProgramme(pairs, "Example photos", Some("direction 1")) shouldBe programmes("photos")
  }

  it should "pair as a programme and as a direction apart" in {
    val pairs = Pairs(
      Map(anywhere("Example talks") -> Vector.empty),
      Map("Example talks" -> Some("people"))
    )

    ofProgramme(pairs, "Example talks", None) shouldBe Some(PairedWith.NoneOfOurs)
    of(pairs, figure(Level.Direction, "Example talks", None)) shouldBe
      Some(PairedWith.Direction("people"))
  }

  it should "not pair with what the project has no more, which is told" in {
    val pairs = Pairs(
      Map(
        anywhere("Example photos") -> Vector("articles", "gone"),
        anywhere("Example articles") -> Vector("photos")
      ),
      Map("Example contests" -> Some("gone"), "Example people" -> None)
    )

    ofProgramme(pairs, "Example photos", None) shouldBe None
    of(pairs, figure(Level.Direction, "Example contests", None)) shouldBe None
    pairs.gone(Ours) shouldBe
      PublishedNames(Vector(anywhere("Example photos")), Vector("Example contests"))
  }

  "One name in two published directions" should "pair with none where nothing tells them apart" in {
    val first = figure(Level.Programme, "Example photos", Some("direction 1"))
    val second = figure(Level.Programme, "Example photos", Some("direction 2"))
    val both = Vector(first, second, first.copy(metric = "editors"))
    def paired(pairs: Pairs) = Vector(first, second).map(pairs.pairing(both, Ours).of)

    paired(NoneYet) shouldBe Vector(None, None)
    NoneYet.pairing(both, Ours).unpaired shouldBe PublishedNames(
      Vector(
        ProgrammeName("Example photos", Some("direction 1")),
        ProgrammeName("Example photos", Some("direction 2"))
      ),
      Vector.empty
    )
    paired(ofDirections("direction 1" -> Some("contests"))) shouldBe
      Vector(programmes("photos"), None)
    paired(ofProgrammes(anywhere("Example photos") -> Vector("photos"))) shouldBe
      Vector(programmes("photos"), programmes("photos"))
  }

  it should "pair with none where two rows of a sheet have it and no direction is known" in {
    val first = figure(Level.Programme, "Example photos", None).copy(place = "2025 Results!B5")
    val below = first.copy(place = "2025 Results!B15")
    val ofPlan = first.copy(part = Part.Target, place = "2025 Plan!B5")
    def paired(figures: PublishedFigure*) = NoneYet.pairing(figures.toVector, Ours).of(first)

    paired(first, below) shouldBe None
    paired(first, below.copy(metric = "editors", place = "2025 Results!C15")) shouldBe None
    paired(first, ofPlan, first.copy(metric = "editors", place = "2025 Results!C5")) shouldBe
      programmes("photos")
  }

  it should "pair with none where two rows of one direction differ by quotation marks alone" in {
    val in = Some("Example contests")
    val first = figure(Level.Programme, "Example photos", in).copy(place = "2025 Results!B5")
    val quoted =
      first.copy(name = "\"Example photos\"", metric = "editors", place = "2025 Results!C6")
    def paired(pairs: Pairs, all: PublishedFigure*) =
      all.toVector.map(pairs.pairing(all.toVector, Ours).of)

    paired(NoneYet, first, quoted) shouldBe Vector(None, None)
    NoneYet.pairing(Vector(first, quoted), Ours).unpaired.programmes shouldBe
      Vector(ProgrammeName("Example photos", in))
    paired(ofProgrammes(anywhere("Example photos") -> Vector("photos")), first, quoted) shouldBe
      Vector(programmes("photos"), programmes("photos"))
    // One row, and one of the plan's tab, are of one programme.
    paired(
      NoneYet,
      first,
      first.copy(metric = "editors", place = "2025 Results!C5"),
      quoted.copy(part = Part.Target, place = "2025 Plan!C6")
    ) shouldBe Vector.fill(3)(programmes("photos"))
  }

  "The unpaired names" should "be told once each, without the year and those of none of ours" in {
    val contests = Some("Example contests")
    val pairs = ofProgrammes(anywhere("Example grants") -> Vector.empty)

    pairs
      .pairing(
        Vector(
          figure(Level.Year, "", None),
          figure(Level.Programme, "Example photos", contests),
          figure(Level.Programme, "Example talks", contests),
          figure(Level.Programme, "example  talks", contests).copy(metric = "editors"),
          figure(Level.Programme, "Example grants", contests),
          figure(Level.Direction, "direction 2", Some("direction 2")),
          figure(Level.Rows, "direction 2", Some("direction 2")),
          figure(Level.Programme, "Training", Some("direction 2"))
        ),
        Ours
      )
      .unpaired shouldBe PublishedNames(
      Vector(
        ProgrammeName("Example talks", contests),
        ProgrammeName("Training", Some("direction 2"))
      ),
      Vector("direction 2")
    )
  }

  "The file of names" should "be written and read back the same" in {
    val pairs = Pairs(
      Map(
        anywhere("Example talks") -> Vector("photos", "articles"),
        ProgrammeName("Example talks", Some("direction 1")) -> Vector("articles"),
        anywhere("#1 example") -> Vector.empty,
        anywhere("\"Example\"") -> Vector("photos")
      ),
      Map("direction 1" -> Some("people"), "Example talks" -> None)
    )

    Pairs.write(pairs) shouldBe Vector(
      "name\tdirection\tprogramme",
      "Example talks\t\tdirection:-",
      "direction 1\t\tdirection:people",
      "\"\"\"Example\"\"\"\t\tphotos",
      "#1 example\t\t-",
      "Example talks\t\tphotos",
      "Example talks\t\tarticles",
      "Example talks\tdirection 1\tarticles"
    ).mkString("", "\n", "\n")
    Pairs.read(file(Pairs.write(pairs))).value shouldBe pairs
    Pairs.read(file(Pairs.write(NoneYet))).value shouldBe NoneYet
  }

  it should "be read as a spreadsheet program saves it, with several rows for one name" in {
    val saved = "\uFEFFname\tprogramme\tdirection\r\n\"Example, talks\"\tphotos\t\r\n\t\t\r\n" +
      "example,  talks\tarticles\r\n#1 example\t-\t\r\n"

    Pairs.read(file(saved)).value shouldBe ofProgrammes(
      anywhere("Example, talks") -> Vector("photos", "articles"),
      anywhere("#1 example") -> Vector.empty
    )
  }

  it should "be read with every cell in quotation marks" in {
    Pairs
      .read(file("\"name\"\t\"direction\"\t\"programme\"\n\"Example talks\"\t\t\"photos\"\n"))
      .value shouldBe
      ofProgrammes(anywhere("Example talks") -> Vector("photos"))
  }

  it should "need the column direction, so that a misspelt one does not hold for any" in {
    val told = Pairs.read(file("name\tdirecton\tprogramme\nTraining\tdirection 2\tphotos\n"))
    told.left.value.map(_.message) shouldBe Vector("the header has no direction column")
  }

  it should "tell what does not read, with its line" in {
    read(
      "\t\tphotos",
      "Example talks\t\t",
      "Example grants\t\tdirection:",
      "direction 1\tdirection 1\tdirection:people",
      "Example talks\t\tphotos\tarticles"
    ).left.value.map(problem => (problem.line, problem.column)) shouldBe Vector(
      (Some(2L), Some("name")),
      (Some(3L), Some("programme")),
      (Some(4L), Some("programme")),
      (Some(5L), Some("direction")),
      (Some(6L), None)
    )
    Pairs.read(folder().resolve("none.tsv")).left.value.map(_.message) shouldBe
      Vector("the published names cannot be read")
  }

  it should "tell a name given twice alike, or in ways that cannot be together" in {
    val other = "pairs this name with something else: only programmes can be several for one name"
    read(
      "Example talks\t\tphotos",
      "Example grants\tdirection 1\tarticles",
      "example talks\t\tphotos",
      "Example grants\tDirection 1\t-",
      "direction 1\t\tdirection:people",
      "direction 1\t\tdirection:contests",
      "direction 1\t\tdirection:-",
      "direction 1\t\tphotos",
      "Example grants\t\t-"
    ).left.value.map(problem => (problem.line, problem.message)) shouldBe Vector(
      (Some(4L), "line 2 pairs this name with the same"),
      (Some(5L), s"line 3 $other"),
      (Some(7L), s"line 6 $other"),
      (Some(8L), s"line 6 $other")
    )
  }

  private def row(part: Part, name: String, in: String): PublishedFigure =
    figure(Level.Programme, name, Some(in)).copy(part = part)

  /** The programmes of a reading, each in the direction of this number. */
  private def reading(rows: (Int, String)*): Vector[PublishedFigure] =
    rows.toVector.map((at, name) => row(Part.Result, name, s"direction ${at.toString}"))

  private val ByOrder = NoneYet
    .paired(2025, "direction 1", Some(Some("contests")))
    .paired(2025, ProgrammeName("Talks", Some("direction 1")), Some(Vector("photos")))

  "A person's pair" should "take the place of one of the same name as compared, and be taken back" in {
    val named = NoneYet.paired(2025, anywhere("Example talks"), Some(Vector("photos", "articles")))
    named shouldBe ofProgrammes(anywhere("Example talks") -> Vector("photos", "articles"))
    val none = named.paired(2025, anywhere("\"example  TALKS\""), Some(Vector.empty))
    none shouldBe ofProgrammes(anywhere("\"example  TALKS\"") -> Vector.empty)
    none.paired(2025, anywhere("Example talks"), None) shouldBe NoneYet
    // The pair of another direction is another pair.
    val within = named.paired(2025, ProgrammeName("Example talks", Some("Fairs")), Some(Vector()))
    within.programmes should have size 2

    val direction = NoneYet.paired(2025, "Fairs", Some(Some("people")))
    direction shouldBe ofDirections("Fairs" -> Some("people"))
    direction.paired(2025, "FAIRS:", Some(None)) shouldBe ofDirections("FAIRS:" -> None)
    direction.paired(2025, "fairs", None) shouldBe NoneYet
  }

  it should "hold for a direction called by its order only in the year it was made for" in {
    Pairs.write(ByOrder) shouldBe
      "name\tdirection\tprogramme\ndirection 1 (2025)\t\tdirection:contests\n" +
      "Talks\tdirection 1 (2025)\tphotos\n"
    Pairs.read(file(Pairs.write(ByOrder))).value shouldBe ByOrder
    ByOrder.of(2024) shouldBe NoneYet
    val held = ByOrder.of(2025)
    of(held, figure(Level.Direction, "direction 1", None)) shouldBe
      Some(PairedWith.Direction("contests"))
    ofProgramme(held, "Talks", Some("direction 1")) shouldBe programmes("photos")
  }

  it should "come before one that a person typed for the direction in any year" in {
    val typed = ofDirections("Direction 1" -> Some("people"))
    typed.of(2024) shouldBe typed
    val both = typed.paired(2025, "direction 1", Some(Some("contests")))
    both.of(2024) shouldBe typed
    of(both.of(2025), figure(Level.Rows, "direction 1", None)) shouldBe
      Some(PairedWith.Direction("contests"))
    both.paired(2025, "direction 1", None) shouldBe NoneYet
  }

  it should "hold after a new reading while its direction by order has the same rows" in {
    val before = reading(1 -> "Talks", 1 -> "Walks", 2 -> "Quizzes")
    ByOrder.reread(2025, before, before) shouldBe ByOrder
    ByOrder.reread(2025, before, reading(1 -> "WALKS", 1 -> "Talks", 2 -> "Fairs")) shouldBe ByOrder
    // Nothing of the pairs of another year is changed.
    ByOrder.reread(2024, before, reading(1 -> "Quizzes")) shouldBe ByOrder
  }

  it should "be dropped when other rows stand under a name by order, and then told as unpaired" in {
    val before = reading(1 -> "Talks", 1 -> "Walks", 2 -> "Quizzes")
    val now = reading(1 -> "Quizzes", 2 -> "Talks", 2 -> "Walks")
    ByOrder.reread(2025, before, now) shouldBe NoneYet
    ByOrder.reread(2025, Vector.empty, before) shouldBe NoneYet
    // What was typed for any year before a first reading was made for no other rows.
    val typed = ofDirections("direction 1" -> Some("people"))
    typed.reread(2025, Vector.empty, now) shouldBe typed
    typed.reread(2025, before, now) shouldBe NoneYet
    ByOrder.without(NoneYet) shouldBe ByOrder
    val headed = NoneYet.paired(2025, "Fairs", Some(Some("people")))
    headed.reread(2025, before, now) shouldBe headed
    val direction = figure(Level.Direction, "direction 1", Some("direction 1"))
    NoneYet.pairing(now :+ direction, Ours).unpaired.directions shouldBe Vector("direction 1")
  }

  it should "be dropped when one of two rows that differ by quotation marks alone is gone" in {
    val both = reading(1 -> "Talks", 1 -> "\"Talks\"")
    ByOrder.reread(2025, both, both.reverse) shouldBe ByOrder
    for left <- both do ByOrder.reread(2025, both, Vector(left)).directions shouldBe empty
    ByOrder.reread(2025, both.take(1), both).directions shouldBe empty
    // The marks of one row alone make no other row of it.
    ByOrder.reread(2025, both.take(1), both.drop(1)) shouldBe ByOrder
  }

  it should "stay with a programme that stands in the one direction whose other rows changed" in {
    val before = reading(1 -> "Talks", 1 -> "Walks")
    val of = ByOrder.reread(2025, before, reading(1 -> "Talks", 1 -> "Walks", 1 -> "Fairs"))
    of.directions shouldBe empty
    of.programmes shouldBe ByOrder.programmes
    ByOrder
      .reread(2025, before, reading(1 -> "Talks", 2 -> "Talks"))
      .programmes shouldBe empty
  }

  it should "be compared by results and targets each, and by what was there for a part that is new" in {
    val results = reading(1 -> "Talks", 2 -> "Quizzes")
    def plan(first: String) = results :+ row(Part.Target, first, "direction 1")
    ByOrder.reread(2025, results, plan("talks")) shouldBe ByOrder
    ByOrder.reread(2025, plan("Talks"), results) shouldBe ByOrder
    ByOrder.reread(2025, results, plan("Quizzes")).directions shouldBe empty
  }

  it should "hold for a direction with a total alone while that is the same" in {
    val total = figure(Level.Direction, "direction 1", Some("direction 1"))
    ByOrder.reread(2025, Vector(total), Vector(total)) shouldBe ByOrder
    ByOrder.reread(2025, Vector(total), Vector(total.copy(figure = 9))) shouldBe NoneYet
  }

  "The names of a report" should "be found as they are compared" in {
    val names = PublishedNames.of(
      reading(1 -> "Talks", 1 -> "talks") :+ figure(Level.Rows, "Fairs", Some("Fairs"))
    )
    names shouldBe
      PublishedNames(Vector(ProgrammeName("Talks", Some("direction 1"))), Vector("Fairs"))
    names.has(ProgrammeName("TALKS", Some("Direction 1"))) shouldBe true
    names.has(anywhere("talks")) shouldBe true
    names.has(ProgrammeName("Talks", Some("direction 2"))) shouldBe false
    names.hasDirection("fairs:") shouldBe true
    names.hasDirection("Talks") shouldBe false
  }
