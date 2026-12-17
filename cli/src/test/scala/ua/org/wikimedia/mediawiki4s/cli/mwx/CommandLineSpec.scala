package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.cli.Shell
import ua.org.wikimedia.mediawiki4s.cli.UsageError

class CommandLineSpec extends AnyFlatSpec with Matchers with EitherValues:

  private def parse(args: String*): Either[UsageError, Invocation] =
    CommandLine.parse(args, Map.empty, Facts.default)

  private def parsed(args: String*): Invocation = parse(args*).value

  private def error(args: String*): UsageError = parse(args*).left.value

  private def words(texts: String*): Vector[Word] = texts.toVector.map(Word.of)

  "CommandLine.parse" should "read options before, between and after the words the same" in {
    val before = parsed("--trace", "query", "list=allpages", "-o", "table")
    val between = parsed("query", "--trace", "list=allpages", "-o", "table")
    val after = parsed("query", "list=allpages", "--trace", "-o", "table")
    before shouldBe between
    before shouldBe after
    before.command shouldBe Command.Action("query", words("list=allpages"))
    before.options.trace shouldBe TraceLevel.Exchanges
    before.options.output shouldBe Some(Output.Table)
  }

  it should "read every tool option" in {
    val options = parsed(
      "query",
      "--wiki",
      "example.org",
      "--output=csv",
      "--rows",
      "7",
      "--resume",
      """{"continue":{},"skip":1}""",
      "--raw",
      "--explain",
      "--check",
      "--high-limits",
      "--print-code",
      "--confirm",
      "--no-login",
      "--unknown",
      "--help"
    ).options
    options shouldBe Options(
      wiki = Some("example.org"),
      output = Some(Output.Csv),
      rows = Some(7),
      all = false,
      resume = Some("""{"continue":{},"skip":1}"""),
      raw = true,
      trace = TraceLevel.Off,
      explain = true,
      check = true,
      highLimits = true,
      printCode = true,
      confirm = true,
      noLogin = true,
      unknown = true,
      help = true
    )
    parsed("query", "--all").options.all shouldBe true
  }

  it should "give no option for none" in {
    parsed("query").options shouldBe Options.Default
  }

  it should "read --trace=bodies, and keep --trace a plain flag" in {
    parsed("query", "--trace=bodies").options.trace shouldBe TraceLevel.Bodies
    parsed("query", "--trace").options.trace shouldBe TraceLevel.Exchanges
    parse("query", "--trace=all").isLeft shouldBe true
  }

  it should "take the wiki from MWX_WIKI when --wiki is not given" in {
    val env = Map("MWX_WIKI" -> "example.org")
    CommandLine.parse(Seq("query"), env, Facts.default).value.options.wiki shouldBe
      Some("example.org")
    CommandLine
      .parse(Seq("query", "--wiki", "other.example.org"), env, Facts.default)
      .value
      .options
      .wiki shouldBe Some("other.example.org")
    CommandLine
      .parse(Seq("query"), Map("MWX_WIKI" -> ""), Facts.default)
      .value
      .options
      .wiki shouldBe
      None
  }

  it should "read every word after -- as a word" in {
    val line = parsed("query", "--", "--x=1", "-o", "--trace=bodies")
    line.command shouldBe Command.Action("query", words("--x=1", "-o", "--trace=bodies"))
    line.options shouldBe Options.Default
  }

  it should "keep words named like options as parameters" in {
    parsed("query", "maxlag=5", "format=json").command shouldBe
      Command.Action("query", words("maxlag=5", "format=json"))
  }

  it should "refuse an option the tool lacks with the nearest names, without its value" in {
    val maxlag = error("query", "--maxlag=5")
    maxlag.message shouldBe "unknown option --maxlag"
    val typo = error("query", "--trcae")
    typo.message shouldBe "unknown option --trcae"
    typo.suggestions should contain("--trace")
    val secret = error("query", "--lgpassword=v4lue")
    secret.render should not include "v4lue"
    error("query", "-x").message shouldBe "unknown option -x"
  }

  it should "not read an option's value as an option" in {
    parsed("query", "--wiki", "--odd").options.wiki shouldBe Some("--odd")
  }

  it should "suggest the nearest command for an unknown one" in {
    val typo = error("qeury")
    typo.message shouldBe "unknown command qeury"
    typo.suggestions should contain("query")
    error("whoamii").suggestions should contain("whoami")
  }

  it should "not show a parameter given without a command" in {
    error("lgpassword=v4lue").render should not include "v4lue"
  }

  it should "refuse --rows below 1 and with --all" in {
    error("query", "--rows", "0").message shouldBe "--rows takes a number of 1 or more"
    error("query", "--rows", "5", "--all").message shouldBe "--rows and --all exclude each other"
    parse("query", "--rows", "many").isLeft shouldBe true
  }

  it should "refuse an unknown output with the nearest names" in {
    val e = error("query", "-o", "tabel")
    e.message shouldBe "unknown output tabel"
    e.suggestions should contain("table")
  }

  it should "read request, from a string or from stdin" in {
    parsed("request", "-").command shouldBe Command.Request(None)
    parsed("request", "action=query&list=allpages").command shouldBe
      Command.Request(Some("action=query&list=allpages"))
    parse("request").isLeft shouldBe true
    parse("request", "a", "b").isLeft shouldBe true
  }

  it should "read whoami, help and examples" in {
    parsed("whoami").command shouldBe Command.WhoAmI
    parse("whoami", "x").isLeft shouldBe true
    parsed().command shouldBe Command.Help(Vector.empty)
    parsed("--help").options.help shouldBe true
    parsed("help", "query", "list=allpages").command shouldBe
      Command.Help(Vector("query", "list=allpages"))
    parsed("examples", "query+allpages").command shouldBe Command.Examples("query+allpages")
    parse("examples").isLeft shouldBe true
  }

  it should "read completion install with a shell" in {
    parsed("completion", "install", "fish").command shouldBe
      Command.CompletionInstall(Shell.Fish)
    val e = error("completion", "install", "bsh")
    e.message shouldBe "unknown shell bsh"
    e.suggestions should contain("bash")
    parse("completion").isLeft shouldBe true
  }

  it should "pass the completion callback's words through unread" in {
    parsed("__complete", "bash", "2", "mwx", "query").command shouldBe
      Command.Complete(Shell.Bash, 2, Vector("mwx", "query"))
    parsed("__complete", "zsh", "2", "mwx", "--tr").command shouldBe
      Command.Complete(Shell.Zsh, 2, Vector("mwx", "--tr"))
    parse("__complete", "bash", "x").isLeft shouldBe true
  }

  "Io.width" should "come from COLUMNS, else 100" in {
    Io.width(Map("COLUMNS" -> "60")) shouldBe 60
    Io.width(Map("COLUMNS" -> "wide")) shouldBe Io.DefaultWidth
    Io.width(Map.empty) shouldBe 100
  }
