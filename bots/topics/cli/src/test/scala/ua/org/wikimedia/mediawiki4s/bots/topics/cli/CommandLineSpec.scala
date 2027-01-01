package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.nio.file.Path
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class CommandLineSpec extends AnyFlatSpec with Matchers:

  private val Wiki = Vector("--wiki", "uk.wikipedia")
  private val bare = Common("uk.wikipedia", None, None, None)
  private val whole =
    Vector("--run", "20261201", "--folder", "dumps", "--rules", "my rules")
  private val full = Common(
    "uk.wikipedia",
    Some(LocalDate.of(2026, 12, 1)),
    Some(Path.of("dumps")),
    Some(Path.of("my rules"))
  )

  private def read(args: String*): Either[CommandLine.Stop, Invocation] =
    CommandLine.parse(args.toVector)

  private def refusal(args: String*): String =
    val stop = read(args*).left.toOption.get
    stop.helpWanted shouldBe false
    stop.text

  "The command line" should "read each command with its options" in {
    val statements = Vector("--statements", "s.tsv.gz")
    val file = Some(Path.of("s.tsv.gz"))
    def prepare(common: Common, replicas: Boolean = true, wikidata: Option[Path] = None) =
      Right(Invocation.Prepare(common, false, replicas, wikidata))
    read("prepare" +: Wiki*) shouldBe prepare(bare)
    read("prepare" +: (Wiki :+ "--no-replicas")*) shouldBe prepare(bare, replicas = false)
    read("prepare" +: (Wiki ++ Vector("--wikidata", "links"))*) shouldBe
      prepare(bare, wikidata = Some(Path.of("links")))
    read("prepare" +: (Wiki ++ whole)*) shouldBe prepare(full)
    read("prepare" +: "--graph-only" +: Wiki*) shouldBe
      Right(Invocation.Prepare(bare, true, true, None))
    read("status" +: Wiki*) shouldBe Right(Invocation.Status(bare, None))
    read("status" +: (Wiki ++ whole ++ statements)*) shouldBe Right(Invocation.Status(full, file))
    val list = "list" +: (Wiki ++ Vector("--topic", "Фізика", "--out", "f.tsv"))
    read(list*) shouldBe
      Right(Invocation.ListOf(bare, None, "Фізика", Path.of("f.tsv"), None, None, false))
    val more = Vector("--undecided", "u.tsv", "--beside", "b.tsv")
    val (undecided, beside) = (Some(Path.of("u.tsv")), Some(Path.of("b.tsv")))
    read((list ++ whole ++ statements ++ more)*) shouldBe
      Right(Invocation.ListOf(full, file, "Фізика", Path.of("f.tsv"), undecided, beside, false))
    read((list :+ "--past-discussed")*) shouldBe
      Right(Invocation.ListOf(bare, None, "Фізика", Path.of("f.tsv"), None, None, true))
    val explain = "explain" +: (Wiki ++ Vector("--topic", "Фізика", "--article", "Атом"))
    read(explain*) shouldBe Right(Invocation.Explain(bare, None, "Фізика", "Атом", 10))
    read((explain ++ Vector("--most", "3"))*) shouldBe
      Right(Invocation.Explain(bare, None, "Фізика", "Атом", 3))
  }

  it should "read the commands that look for findings" in {
    val statements = Vector("--statements", "s.tsv.gz")
    val file = Some(Path.of("s.tsv.gz"))
    read("wrongs" +: "Фізика" +: Wiki*) shouldBe Right(Invocation.Wrongs(bare, None, "Фізика", 10))
    val rest = Wiki ++ whole ++ statements ++ Vector("--most", "3")
    read("wrongs" +: "Фізика" +: rest*) shouldBe
      Right(Invocation.Wrongs(full, file, "Фізика", 3))
    read("leaks" +: rest*) shouldBe Right(Invocation.Leaks(full, file, 3))
    read("gaps" +: rest*) shouldBe Right(Invocation.Gaps(full, file, 3))
    read("overlaps" +: rest*) shouldBe Right(Invocation.Overlaps(full, file, 3))
    read("cuts" +: rest*) shouldBe Right(Invocation.Cuts(full, file, 3))
    read("discuss" +: rest*) shouldBe Right(Invocation.Discuss(full, file, 3, false))
    read("discuss" +: "--wikitext" +: Wiki*) shouldBe
      Right(Invocation.Discuss(bare, None, 10, true))
    refusal("wrongs" +: Wiki*) should include("topic")
    refusal("gaps" +: (Wiki ++ Vector("--most", "0"))*) should include("--most is at least 1")
  }

  it should "read the commands that try an entry" in {
    val mark = "lock | Час | vague"
    read("test" +: mark +: Wiki*) shouldBe
      Right(Invocation.Test(bare, None, Entries.Typed(Vector(mark))))
    read("test" +: mark +: "my.rq" +: mark +: Wiki*) shouldBe
      Right(Invocation.Test(bare, None, Entries.Typed(Vector(mark, "my.rq", mark))))
    read("test" +: "--all" +: Wiki*) shouldBe
      Right(Invocation.Test(bare, None, Entries.OfRulebook))
    refusal("test" +: "--all" +: mark +: Wiki*) should not be empty
    read("accept" +: "my.rq" +: Wiki*) shouldBe Right(Invocation.Accept(bare, None, "my.rq", None))
    val reason = Vector("--reason", " it is vague ")
    read("accept" +: mark +: (Wiki ++ reason)*) shouldBe
      Right(Invocation.Accept(bare, None, mark, Some("it is vague")))
    read("reject" +: mark +: (Wiki ++ reason)*) shouldBe
      Right(Invocation.Reject(bare, None, mark, "it is vague"))
    refusal("reject" +: mark +: Wiki*) should include("--reason")
    refusal("test" +: Wiki*) should include("entry")
    Vector(" ", "a\tb", "a\nb", "a\u2028b").foreach { text =>
      refusal("reject" +: mark +: (Wiki ++ Vector("--reason", text))*) should
        include("--reason is one line without tabs")
    }
  }

  it should "read diff" in {
    read("diff" +: "a.rq" +: "now" +: Wiki*) shouldBe
      Right(Invocation.Diff(bare, None, "a.rq", "now", false, 20))
    read("diff" +: "a" +: "b" +: "--blame" +: "--most" +: "3" +: Wiki*) shouldBe
      Right(Invocation.Diff(bare, None, "a", "b", true, 3))
    refusal("diff" +: "a.rq" +: Wiki*) should include("B")
  }

  it should "refuse what it does not know or cannot read" in {
    refusal() should include("Usage:")
    refusal("remove") should include("remove")
    refusal("status") should include("--wiki")
    refusal("status", "--wiki", "../uk") should include("--wiki is {language}.{project}")
    refusal("status" +: (Wiki ++ Vector("--run", "2026-12-01"))*) should
      include("--run is a day, such as 20261201")
    refusal("status" +: (Wiki ++ Vector("--topic", "Фізика"))*) should include("--topic")
    // prepare makes the statements' file itself.
    refusal("prepare" +: (Wiki ++ Vector("--statements", "s"))*) should include("--statements")
    refusal("status" +: "--graph-only" +: Wiki*) should include("--graph-only")
    refusal("prepare" +: "--graph-only" +: (Wiki ++ Vector("--wikidata", "links"))*) should
      include("--graph-only takes no statements, so --wikidata has nothing to give")
    refusal("prepare" +: "--graph-only" +: (Wiki ++ Vector("--rules", "book"))*) should
      include("--graph-only reads no rulebook, so --rules has nothing to give")
    refusal("list" +: (Wiki ++ Vector("--topic", "Фізика"))*) should include("--out")
    val explain = Wiki ++ Vector("--topic", "Фізика", "--article", "Атом", "--most", "0")
    refusal("explain" +: explain*) should include("--most is at least 1")
  }

  it should "refuse one file for two outputs" in {
    def outputs(out: String, undecided: String) =
      refusal(
        "list" +: (Wiki ++ Vector("--topic", "T", "--out", out, "--undecided", undecided))*
      )
    outputs("f.tsv", "./f.tsv") should include("--undecided is a file of its own")
    outputs("f.tsv", "f.tsv.about.txt") should include("--undecided is a file of its own")
    Vector("./f.tsv", "f.tsv.about.txt", "u.tsv").foreach { beside =>
      val files = Vector("--out", "f.tsv", "--undecided", "u.tsv", "--beside", beside)
      refusal("list" +: (Wiki ++ Vector("--topic", "T") ++ files)*) should
        include("--beside is a file of its own")
    }
  }

  it should "give the help when asked, also of one command" in {
    val help = read("--help").left.toOption.get
    help.helpWanted shouldBe true
    Vector("prepare", "status", "list", "explain").foreach(help.text should include(_))
    val one = read("list", "--help").left.toOption.get
    one.helpWanted shouldBe true
    one.text should include("--undecided")
  }
