package ua.org.wikimedia.mediawiki4s.bots.oversight.run

import ua.org.wikimedia.mediawiki4s.bots.oversight.text.NameLevel
import ua.org.wikimedia.mediawiki4s.bots.oversight.write.Texts
import java.nio.file.Path
import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.user.UserName

class OptionsSpec extends AnyFlatSpec with Matchers:

  private val base = Seq("--account", "ExampleVandal", "--site", "a=http://localhost:8080/api.php")

  "Options.parse" should "read a full argument list" in {
    val parsed = Options.parse(
      Seq(
        "--account",
        "ExampleVandal",
        "--name-level",
        "everywhere",
        "--global",
        "--lock",
        "--site",
        "a=http://localhost:8080/api.php",
        "--site",
        "b=http://localhost:8081/api.php",
        "--central",
        "meta.example.org",
        "--since",
        "2026-01-01T00:00:00Z",
        "--strings-file",
        "strings.txt",
        "--search-strings",
        "--parallelism",
        "3",
        "--writers",
        "2",
        "--exclude",
        "a,c",
        "--exclude",
        "d",
        "--plan-out",
        "plan.txt",
        "--stop-first",
        "--summary",
        "Cleanup",
        "--reason",
        "Private data",
        "--lock-reason",
        "Abuse everywhere",
        "--block-reason",
        "Abuse here"
      )
    )
    parsed shouldBe Right(
      Options(
        account = UserName("ExampleVandal"),
        level = NameLevel.Everywhere,
        sites = Vector(
          Site("a", uri"http://localhost:8080/api.php"),
          Site("b", uri"http://localhost:8081/api.php")
        ),
        global = true,
        lock = true,
        central = Site("meta.example.org", uri"https://meta.example.org/w/api.php"),
        since = Some(Instant.parse("2026-01-01T00:00:00Z")),
        stringsFile = Some(Path.of("strings.txt")),
        searchStrings = true,
        parallelism = Some(3),
        writers = 2,
        excluded = Set("a", "c", "d"),
        planOut = Some(Path.of("plan.txt")),
        stopFirst = true,
        texts = Texts("Cleanup", "Private data", "Abuse everywhere", "Abuse here")
      )
    )
  }

  it should "default to metadata, meta.wikimedia.org, every wiki at once, four writers and the fixed texts" in {
    val options = Options.parse(base).toOption.get
    options.level shouldBe NameLevel.Metadata
    options.central shouldBe Site("meta.wikimedia.org", uri"https://meta.wikimedia.org/w/api.php")
    options.global shouldBe false
    options.lock shouldBe false
    options.parallelism shouldBe None
    options.writers shouldBe 4
    options.texts shouldBe Texts.Default
    options.since shouldBe None
    options.stopFirst shouldBe false
    options.excluded shouldBe empty
  }

  it should "give a site from ID=ENDPOINT" in {
    Options.parse(base).map(_.sites) shouldBe
      Right(Vector(Site("a", uri"http://localhost:8080/api.php")))
  }

  it should "refuse an unknown name level, naming the option" in {
    val left = Options.parse(base ++ Seq("--name-level", "x"))
    left.isLeft shouldBe true
    left.left.toOption.get should include("--name-level")
  }

  it should "refuse a missing account, naming the option" in {
    val left = Options.parse(Seq("--site", "a=http://localhost:8080/api.php"))
    left.left.toOption.get should include("--account")
  }

  it should "refuse an account name without a letter or a digit, naming the option" in {
    val left = Options.parse(Seq("--account", "!?", "--site", "a=http://localhost:8080/api.php"))
    left.left.toOption.get should include("--account")
  }

  it should "take the lock on a given list of sites" in {
    val options = Options.parse(base :+ "--lock").toOption.get
    options.lock shouldBe true
    options.global shouldBe false
    Options.Usage should include("--lock")
  }

  it should "refuse a run without sites" in {
    val left = Options.parse(Seq("--account", "ExampleVandal"))
    left.left.toOption.get should (include("--global") and include("--site"))
  }

  it should "refuse a malformed site, a bad number and a missing value, naming the option" in {
    Options.parse(base ++ Seq("--site", "noequals")).left.toOption.get should include("--site")
    Options.parse(base ++ Seq("--site", "b=not a url")).left.toOption.get should include("--site")
    Options.parse(base ++ Seq("--writers", "0")).left.toOption.get should include("--writers")
    Options.parse(base ++ Seq("--parallelism", "x")).left.toOption.get should
      include("--parallelism")
    Options.parse(base ++ Seq("--since", "soon")).left.toOption.get should include("--since")
    Options.parse(base :+ "--plan-out").left.toOption.get should include("--plan-out")
    Options.parse(base ++ Seq("--summary", " ")).left.toOption.get should include("--summary")
  }

  it should "never repeat an argument that is not an option" in {
    val left = Options.parse(base :+ "1 Example Street").left.toOption.get
    left should not include "Example Street"
    Options.parse(base :+ "--budget").left.toOption.get should include("--budget")
  }

  it should "read a date alone as its start in UTC" in {
    Options.parse(base ++ Seq("--since", "2026-01-02")).map(_.since) shouldBe
      Right(Some(Instant.parse("2026-01-02T00:00:00Z")))
  }

  it should "suggest the nearest option for a mistyped one, never showing its value" in {
    val street = "1 Example Street"
    val separate = Options.parse(base ++ Seq("--acount", street)).left.toOption.get
    separate shouldBe "unknown option --acount, did you mean --account?"
    val joined = Options.parse(base :+ s"--acount=$street").left.toOption.get
    joined shouldBe "unknown option --acount, did you mean --account?"
    Options.parse(base :+ s"--typo=$street").left.toOption.get should not include "Example"
  }

  it should "refuse a value on a flag and an empty value, never showing the value" in {
    val flag = Options.parse(base :+ "--global=1 Example Street").left.toOption.get
    flag shouldBe "--global takes no value"
    Options.parse(base :+ "--summary=").left.toOption.get shouldBe "--summary needs a value"
  }

  it should "refuse a word that only looks like an option at its position, without the word" in {
    val left = Options.parse(base ++ Seq("--Example-Street", "--")).left.toOption.get
    left shouldBe "unexpected argument at position 5"
    Options.parse(base :+ "--").left.toOption.get shouldBe "unexpected argument at position 5"
    Options.parse(base :+ "-x").left.toOption.get shouldBe "unexpected argument at position 5"
  }

  it should "take an option's value after '=' as well" in {
    Options.parse(Seq("--account=ExampleVandal", "--site=a=http://localhost:8080/api.php")) shouldBe
      Options.parse(base)
  }

  it should "take the last value of a repeated option and accept a repeated flag" in {
    val options =
      Options.parse(base ++ Seq("--writers", "2", "--writers", "3", "--global", "--global"))
    options.map(_.writers) shouldBe Right(3)
    options.map(_.global) shouldBe Right(true)
  }

  it should "take a value that starts with dashes as the value of the option before it" in {
    Options
      .parse(base ++ Seq("--summary", "--global"))
      .map(o => (o.texts.summary, o.global)) shouldBe
      Right(("--global", false))
  }

  it should "list every option in the usage text" in {
    Seq(
      "--account",
      "--name-level",
      "--global",
      "--site",
      "--lock",
      "--central",
      "--since",
      "--strings-file",
      "--search-strings",
      "--parallelism",
      "--writers",
      "--exclude",
      "--plan-out",
      "--stop-first",
      "--summary",
      "--reason",
      "--lock-reason",
      "--block-reason"
    ).foreach(name => Options.Usage should include(name))
  }
