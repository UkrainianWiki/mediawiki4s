package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.nio.file.Paths

import scala.concurrent.duration.*

import org.scalactic.Prettifier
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
      "--help",
      "--version"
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
      printCode = Some(Help.CodeOptions),
      confirm = true,
      noLogin = true,
      unknown = true,
      help = true,
      version = true,
      cache = None,
      cacheAge = None
    )
    parsed("query", "--all").options.all shouldBe true
  }

  it should "read --cache with its age and refuse either alone or an age it cannot read" in {
    val cached = parsed("--cache", "answers", "--cache-age", "12h", "query", "list=allpages")
    cached.options.cacheAge shouldBe Some(12.hours)
    cached.options.cache shouldBe Some(Paths.get("answers"))
    parsed("--cache=answers", "--cache-age=1d", "query").options.cacheAge shouldBe Some(1.day)
    parsed("--cache=answers", "--cache-age=30m", "query").options.cacheAge shouldBe Some(30.minutes)
    error(
      "--cache",
      "answers",
      "query",
      "list=allpages"
    ).render shouldBe "--cache needs --cache-age"
    error("--cache-age", "1d", "query", "list=allpages").render shouldBe "--cache-age needs --cache"
    error("--cache", "answers", "--cache-age", "soon", "query").render should
      include("--cache-age takes a whole number and d, h or m")
    error("--cache", "answers", "--cache-age", "0h", "query").render should
      include("--cache-age takes a whole number and d, h or m")
  }

  it should "refuse a cache age too long for a duration" in {
    error("--cache=answers", "--cache-age=99999999999999d", "query").render shouldBe
      "--cache-age takes a whole number and d, h or m (1d, 12h, 30m), not 99999999999999d"
  }

  it should "refuse --then with a value" in {
    error("query", "list=allpages", "--then=x").render shouldBe
      s"${CommandLine.ThenWord} takes no value: ${CommandLine.Program} {action} ... " +
      s"${CommandLine.ThenWord} {action} ..."
  }

  it should "give no option for none" in {
    parsed("query").options shouldBe Options.Default
  }

  it should "read --trace=bodies, and keep --trace a plain flag" in {
    parsed("query", "--trace=bodies").options.trace shouldBe TraceLevel.Bodies
    parsed("query", "--trace").options.trace shouldBe TraceLevel.Exchanges
    parse("query", "--trace=all").isLeft shouldBe true
  }

  it should "read --print-code as the typed form, and --print-code=raw as the raw one" in {
    parsed("query", "--print-code").options.printCode shouldBe Some(Help.CodeOptions)
    parsed("query", "--print-code=raw").options.printCode shouldBe Some(Help.RawCodeOptions)
    Help.CodeOptions.typed shouldBe true
    Help.RawCodeOptions.typed shouldBe false
    parsed("query").options.printCode shouldBe None
    val other = error("query", "--print-code=other")
    other.message should include("--print-code")
    other.message should include("raw")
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

  it should "take an action the docs lack as a command only with --unknown" in {
    parsed("someaction", "x=1", "--unknown").command shouldBe
      Command.Action("someaction", Vector(Word.of("x=1")))
    error("someaction", "x=1").message shouldBe "unknown command someaction"
    error("x=1", "--unknown").message should include("the command comes first")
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

  it should "keep the action with --help after it" in {
    val line = parsed("query", "list=allpages", "--help")
    line.command shouldBe Command.Action("query", words("list=allpages"))
    line.options.help shouldBe true
  }

  it should "skip -o's value in the scan for unknown options, also when it starts with -" in {
    error("query", "-o", "-table").message shouldBe "unknown output -table"
  }

  it should "never show a typed secret in an invocation's text or a test failure's" in {
    val action = parsed("login", "lgname=ExampleBot", "lgpassword=v4lue-on-the-line")
    action.toString should not include "v4lue"
    action.toString should include("Param{lgname,Some(ExampleBot)}")
    Prettifier.default(action) should not include "v4lue"
    Prettifier.default(Right(action)) should not include "v4lue"
    val request =
      parsed("request", "action=login&lgname=ExampleBot&lg%70assword=v4lue&lgtoken=t0ken")
    request.toString should not include "v4lue"
    request.toString should not include "t0ken"
    request.toString should include("lg%70assword=<redacted>")
    request.toString should include("lgname=ExampleBot")
    Prettifier.default(request) should not include "v4lue"
    Prettifier.default(Right(request)) should not include "v4lue"
  }

  it should "never show a typed secret in the text of help or of the completion callback" in {
    val help = parsed("help", "login", "lgname=ExampleBot", "lgpassword=v4lue")
    help.command.toString should not include "v4lue"
    help.command.toString should include("lgpassword=<redacted>")
    help.command.toString should include("lgname=ExampleBot")
    help.command.toString should not startWith "Help("
    Prettifier.default(help) should not include "v4lue"
    Prettifier.default(Right(help)) should not include "v4lue"
    val complete = parsed("__complete", "bash", "2", "mwx", "login", "lgpassword=v4lue")
    complete.command.toString should not include "v4lue"
    complete.command.toString should include("lgpassword=<redacted>")
    complete.command.toString should not startWith "Complete("
    Prettifier.default(complete) should not include "v4lue"
    Prettifier.default(Right(complete)) should not include "v4lue"
  }

  it should "keep the plain text of the other commands" in {
    parsed("whoami").command.toString shouldBe "WhoAmI"
    parsed("examples", "query+allpages").command.toString shouldBe "Examples(query+allpages)"
    parsed("request", "-").command.toString shouldBe "Request{None}"
  }

  "Io.terminal" should "ask isTerminal where the console has it, else its presence" in {
    Io.terminal(Some(CommandLineSpec.Answering(false)), classOf[CommandLineSpec.Answering]) shouldBe
      false
    Io.terminal(Some(CommandLineSpec.Answering(true)), classOf[CommandLineSpec.Answering]) shouldBe
      true
    Io.terminal(Some(CommandLineSpec.Silent()), classOf[CommandLineSpec.Silent]) shouldBe true
    Io.terminal(Option.empty[CommandLineSpec.Silent], classOf[CommandLineSpec.Silent]) shouldBe
      false
  }

  "Io.width" should "come from COLUMNS, else 100" in {
    Io.width(Map("COLUMNS" -> "60")) shouldBe 60
    Io.width(Map("COLUMNS" -> "wide")) shouldBe Io.DefaultWidth
    Io.width(Map.empty) shouldBe 100
  }

  "CommandLine.parse with --then" should "read steps after --then, the options before the first" in {
    parse(
      "--wiki",
      "example.org",
      "query",
      "list=recentchanges",
      "--then",
      "query",
      "prop=revisions",
      "revids={revid}"
    ).map(_.command) shouldBe Right(
      Command.Chain(
        Command.Action("query", Vector(Word.of("list=recentchanges"))),
        Vector(
          Command.Action("query", Vector(Word.of("prop=revisions"), Word.of("revids={revid}")))
        )
      )
    )
  }

  it should "refuse an option after --then" in {
    error("query", "list=recentchanges", "--then", "query", "--all", "revids={revid}").render should
      include("a step has no options of its own: put --all before the first --then")
  }

  it should "refuse an empty step and a step that is not an action" in {
    error("query", "list=recentchanges", "--then").render should include("--then needs a step")
    error("query", "list=recentchanges", "--then", "--then", "query").render should
      include("--then needs a step")
    error("query", "list=recentchanges", "--then", "whoami").render should
      include("a step is an action")
    error("whoami", "--then", "query", "prop=info").render should include("a chain begins with")
  }

object CommandLineSpec:

  /** A console of JDK 22 and later, which says whether it is a terminal. */
  final class Answering(answer: Boolean):
    def isTerminal(): Boolean = answer

  /** A console of an earlier JDK, without `isTerminal`. */
  final class Silent
