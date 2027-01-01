package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.nio.charset.StandardCharsets
import java.nio.file.Files

import scala.sys.process.*
import scala.util.Try

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.cli.Completion
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.cli.Shell
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.testkit.ScriptedBackend
import ua.org.wikimedia.mediawiki4s.testkit.VirtualTime

class CompleteSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private given ApiRuntime[Identity] = VirtualTime[Identity]

  private val facts = Facts.default
  private val homeFolder = Files.createTempDirectory("mwx-complete-home")

  override def afterAll(): Unit = TempFolders.delete(homeFolder)

  private val aliases = Map("example" -> "https://example.org/w/api.php", "other" -> "example.net")

  private def candidates(typed: Vector[String], current: String): Vector[String] =
    Complete.candidates("mwx" +: typed, current, facts, aliases)

  private val inQuery = Vector("query", "list=categorymembers")

  "Complete.candidates" should "offer the commands and actions with the prefix" in {
    candidates(Vector.empty, "qu") should contain("query")
    candidates(Vector.empty, "who") shouldBe Vector("whoami")
    candidates(Vector.empty, "") should contain allOf ("request", "query", "completion")
  }

  it should "offer the parameter names of the layout's owners, with the flags bare" in {
    val found = candidates(inQuery, "cm")
    found should contain allOf ("cmtitle=", "cmtype=")
    found.foreach(_ should startWith("cm"))
    candidates(Vector("query", "list=allpages"), "apfilterredir") shouldBe
      Vector("apfilterredir=")
    candidates(Vector("query", "list=allusers"), "auwitheditsonly") should contain(
      "auwitheditsonly"
    )
  }

  it should "leave out the action, the token, the pipeline's parameters and what a single-valued word gave" in {
    val found = candidates(Vector("query"), "")
    found should not contain "action="
    found should not contain "token="
    found should not contain "format="
    candidates(Vector("query", "list=allpages", "apfrom=A"), "apfrom") shouldBe empty
  }

  it should "offer an enumeration's values, keeping what precedes the last | of a multi-valued one" in {
    candidates(inQuery, "cmtype=pa") shouldBe Vector("cmtype=page")
    candidates(Vector("query", "prop=revisions"), "rvprop=ids|con") should contain(
      "rvprop=ids|content"
    )
    candidates(Vector("query", "prop=revisions"), "rvprop=ids|") should contain(
      "rvprop=ids|content"
    )
  }

  it should "read a quoted word without its quotes" in {
    candidates(Vector("query", "prop=revisions"), "'rvprop=ids|con") should contain(
      "rvprop=ids|content"
    )
    candidates(Vector("query", "prop=revisions"), "\"rvprop=ids|con\"") should contain(
      "rvprop=ids|content"
    )
    candidates(Vector("query", "'list=categorymembers'"), "cmtype=pa") shouldBe
      Vector("cmtype=page")
    candidates(Vector("query", "list=categorymembers"), "'cmti") shouldBe Vector("cmtitle=")
  }

  it should "read a value whose quote opens after = or after the last |" in {
    val revisions = Vector("query", "prop=revisions")
    candidates(revisions, "rvprop='con") should contain("rvprop=content")
    candidates(revisions, "rvprop=\"con") should contain("rvprop=content")
    candidates(revisions, "rvprop='ids|con") should contain("rvprop=ids|content")
    candidates(revisions, "rvprop=ids|'con") should contain("rvprop=ids|content")
    candidates(Vector("query", "list='categorymembers'"), "cmtype=pa") shouldBe
      Vector("cmtype=page")
    candidates(Vector("query", "list=\"categorymembers\""), "cmtype='pa") shouldBe
      Vector("cmtype=page")
  }

  it should "offer max for a limit and nothing for a free value or an unknown name" in {
    candidates(inQuery, "cmlimit=m") shouldBe Vector("cmlimit=max")
    candidates(inQuery, "cmtitle=Cat") shouldBe empty
    candidates(inQuery, "nosuchname=") shouldBe empty
  }

  it should "offer no value for a parameter it would not offer by name" in {
    candidates(Vector("query", "list=allpages", "apfilterredir=all"), "apfilterredir=r") shouldBe
      empty
    candidates(Vector("query"), "format=j") shouldBe empty
    candidates(Vector("query"), "errorformat=") shouldBe empty
    // A multi-valued parameter given once is still offered.
    candidates(Vector("query", "prop=revisions", "rvprop=ids"), "rvprop=con") should contain(
      "rvprop=content"
    )
  }

  it should "never offer a value for a secret parameter" in {
    candidates(Vector("login"), "lgpassword=") shouldBe empty
    candidates(Vector("login"), "lgpass") should not contain "lgpassword="
  }

  it should "offer the tool options for a word starting with -" in {
    candidates(Vector.empty, "--tr") should contain allOf ("--trace", "--trace=bodies")
    candidates(inQuery, "--print") shouldBe Vector("--print-code", "--print-code=raw")
    candidates(inQuery, "--tr") should contain("--trace")
    candidates(inQuery, "--wi") shouldBe Vector("--wiki")
    candidates(Vector.empty, "--ve") shouldBe Vector("--version")
  }

  it should "offer the aliases after --wiki and the formats after -o" in {
    candidates(Vector("--wiki"), "") shouldBe Vector("example", "other")
    candidates(Vector("--wiki"), "ot") shouldBe Vector("other")
    candidates(Vector("-o"), "j") shouldBe Vector("jsonl", "json")
  }

  it should "find the action past options and their values" in {
    candidates(Vector("--wiki", "example", "query", "list=categorymembers"), "cmty") shouldBe
      Vector("cmtype=")
  }

  it should "offer no option values after --, where an option's name is a positional word" in {
    candidates(Vector("query", "--", "--wiki"), "") should not contain "example"
    candidates(Vector("query", "--", "--wiki"), "ot") shouldBe empty
    candidates(Vector("query", "--", "-o"), "j") shouldBe empty
    candidates(Vector("query", "--", "--output"), "") should not contain "json"
    candidates(Vector("--", "--wiki"), "") shouldBe empty
  }

  it should "offer nothing for the value of an option that takes a free value" in {
    candidates(Vector("--rows"), "") shouldBe empty
    candidates(Vector("query", "--resume"), "") shouldBe empty
  }

  it should "not count an option's value as a parameter given, on either side of the action" in {
    val alias = Map("cmtitle" -> "https://example.org/w/api.php")
    def withAlias(typed: Vector[String], current: String) =
      Complete.candidates("mwx" +: typed, current, facts, alias)
    withAlias(Vector("query", "--wiki", "cmtitle", "list=categorymembers"), "cm") should contain(
      "cmtitle="
    )
    withAlias(Vector("--wiki", "cmtitle", "query", "list=categorymembers"), "cm") should contain(
      "cmtitle="
    )
    withAlias(Vector("query", "list=categorymembers", "-o", "cmtitle", "--rows", "2"), "cm") should
      contain("cmtitle=")
    // After `--` the words are positional: `cmtitle` is a parameter given.
    withAlias(Vector("query", "list=categorymembers", "--", "--wiki", "cmtitle"), "cm") should
      not contain "cmtitle="
  }

  it should "complete the words of completion and help" in {
    candidates(Vector("completion"), "") shouldBe Vector("install")
    candidates(Vector("completion", "install"), "") shouldBe Vector("bash", "zsh", "fish")
    candidates(Vector("help"), "quer") shouldBe Vector("query")
  }

  private def run(
      env: Map[String, String],
      args: String*
  ): (ExitStatus, RecordingIo, ScriptedBackend[?]) =
    val io = RecordingIo()
    val backend = ScriptedBackend.sync()
    (
      Run.line(
        args.toVector,
        env,
        io,
        backend,
        facts,
        StopSignal()
      ),
      io,
      backend
    )

  private val env = Map("HOME" -> homeFolder.toString)

  "Run of __complete" should "print one candidate per line, nothing else, and reach no wiki" in {
    val (status, io, backend) =
      run(env, "__complete", "bash", "3", "mwx", "query", "list=categorymembers", "cmtype=pa")
    status shouldBe ExitStatus.Ok
    io.outText shouldBe Vector("cmtype=page")
    io.errText shouldBe empty
    backend.sent shouldBe empty
  }

  it should "read only the docs, never the generated registries" in {
    // Facts whose module metadata fails if asked: the callback must not need it.
    val docsOnly = Facts(facts.docs, throw IllegalStateException("the registries were read"))
    val io = RecordingIo()
    val args =
      Vector("__complete", "bash", "3", "mwx", "query", "list=categorymembers", "cmtype=pa")
    Run.line(args, env, io, ScriptedBackend.sync(), docsOnly, StopSignal()) shouldBe ExitStatus.Ok
    io.outText shouldBe Vector("cmtype=page")
  }

  it should "complete the word after the last typed one when the cursor is past the end" in {
    val (_, io, _) = run(env, "__complete", "fish", "1", "mwx")
    io.outText should contain("query")
  }

  it should "print no candidates, and nothing on stderr, when it cannot read the aliases" in {
    val folder = Files.createTempDirectory("mwx-complete-aliases")
    try
      val file = folder.resolve("mwx/wikis")
      Files.createDirectories(file.getParent)
      Files.writeString(file, "broken line without a separator\n")
      val (status, io, _) =
        run(
          Map("HOME" -> homeFolder.toString, "XDG_CONFIG_HOME" -> folder.toString),
          "__complete",
          "bash",
          "2",
          "mwx",
          "--wiki",
          ""
        )
      status shouldBe ExitStatus.Ok
      io.outText shouldBe empty
      io.errText shouldBe empty
    finally TempFolders.delete(folder)
  }

  "Run of completion install" should "write the stub under the given home and print its path" in {
    for shell <- Shell.values do
      val home = Files.createTempDirectory("mwx-install-home")
      try
        val (status, io, _) =
          run(Map("HOME" -> home.toString), "completion", "install", shell.toString.toLowerCase)
        status shouldBe ExitStatus.Ok
        val file = Completion
          .installPath(shell, Map.empty, home)
          .resolve(Completion.fileName(shell, "mwx"))
        io.outText shouldBe Vector(file.toString)
        Files.readString(file, StandardCharsets.UTF_8) shouldBe Completion.stub(shell, "mwx")
        if shell == Shell.Zsh then
          io.errText shouldBe Vector(s"add ${file.getParent} to fpath before compinit")
        else io.errText shouldBe empty
      finally TempFolders.delete(home)
  }

  it should "refuse without a home folder, writing nothing" in {
    val io = RecordingIo()
    Run.install(Shell.Bash, Map.empty, None, io) shouldBe Left(
      UsageError("no home folder: set HOME")
    )
    io.outText shouldBe empty
    io.errText shouldBe empty
  }

  /** Runs the bash stub as bash runs it for `line` (the cursor at its end), with a fake `mwx` that
    * prints `candidates` and says how it was called; gives that call and the replies.
    */
  private final case class BashRun(call: String, replies: Vector[String])

  private def bashRun(line: String, candidates: String*): BashRun =
    val script =
      s"""mwx() { local IFS=' '; echo "call:$$*" >&2; printf '%s\\n' ${candidates
          .map(c => "'" + c + "'")
          .mkString(" ")}; }
         |source <(cat <<'STUB'
         |${Completion.stub(Shell.Bash, "mwx")}
         |STUB
         |)
         |COMP_LINE='${line.replace("'", "'\\''")}'; COMP_POINT=$${#COMP_LINE}
         |_mwx_complete
         |printf 'reply:%s\\n' "$${COMPREPLY[@]}"
         |""".stripMargin
    val err = new StringBuilder
    val out =
      Seq("bash", "-c", script).!!(ProcessLogger(_ => (), line => err.append(line).append('\n')))
    BashRun(err.toString, out.linesIterator.toVector.map(_.stripPrefix("reply:")))

  private def needBash(): Unit =
    assume(Try(Seq("bash", "--version").!!).isSuccess, "bash is not on the PATH")

  "The bash stub" should "pass the line to __complete and trim what bash keeps" in {
    needBash()
    bashRun("mwx query cmtype=p", "cmtype=page", "cmtype=subcat") shouldBe
      BashRun("call:__complete bash 2 mwx query cmtype=p\n", Vector("page", "subcat"))
  }

  it should "give an empty current word after a space" in {
    needBash()
    bashRun("mwx ", "query") shouldBe BashRun("call:__complete bash 1 mwx \n", Vector("query"))
  }

  it should "trim an unquoted multi-value at the last pipe, which bash breaks the word at" in {
    needBash()
    bashRun("mwx query prop=revisions rvprop=ids|con", "rvprop=ids|content") shouldBe
      BashRun("call:__complete bash 3 mwx query prop=revisions rvprop=ids|con\n", Vector("content"))
  }

  it should "keep the quote and trim nothing in a quoted word" in {
    needBash()
    bashRun("mwx query prop=revisions 'rvprop=ids|con", "rvprop=ids|content") shouldBe
      BashRun(
        "call:__complete bash 3 mwx query prop=revisions 'rvprop=ids|con\n",
        Vector("'rvprop=ids|content")
      )
    bashRun("mwx query \"cmtitle=a:b", "cmtitle=a:bc").replies shouldBe Vector("\"cmtitle=a:bc")
  }

  it should "give what follows a quote that opens inside the word, which bash replaces" in {
    needBash()
    bashRun("mwx query prop=revisions rvprop='con", "rvprop=content") shouldBe
      BashRun("call:__complete bash 3 mwx query prop=revisions rvprop='con\n", Vector("content"))
    bashRun("mwx query prop=revisions rvprop=\"con", "rvprop=content").replies shouldBe
      Vector("content")
    bashRun("mwx query prop=revisions rvprop='ids|con", "rvprop=ids|content").replies shouldBe
      Vector("ids|content")
    bashRun("mwx query cmtitle='Category:Ex", "cmtitle=Category:Example").replies shouldBe
      Vector("Category:Example")
  }

  it should "trim at a colon" in {
    needBash()
    bashRun("mwx query cmtitle=Category:Ex", "cmtitle=Category:Example").replies shouldBe
      Vector("Example")
  }

  it should "start at the program's word after a command separator" in {
    needBash()
    bashRun("cd x && mwx qu", "query").call shouldBe "call:__complete bash 1 mwx qu\n"
    bashRun("foo | mwx qu", "query").call shouldBe "call:__complete bash 1 mwx qu\n"
    bashRun("cd x; mwx qu", "query").call shouldBe "call:__complete bash 1 mwx qu\n"
    bashRun("mwx query title=mwx qu", "x").call shouldBe
      "call:__complete bash 3 mwx query title=mwx qu\n"
  }

  it should "split the line at a tab as at a space, but not inside quotes" in {
    needBash()
    bashRun("mwx\tqu", "query") shouldBe
      BashRun("call:__complete bash 1 mwx qu\n", Vector("query"))
    bashRun("mwx query\tlist=categorymembers\t", "x").call shouldBe
      "call:__complete bash 3 mwx query list=categorymembers \n"
    bashRun("mwx query cmtitle='a\tb", "x").call shouldBe
      "call:__complete bash 2 mwx query cmtitle='a\tb\n"
    bashRun("mwx query cmtitle=\"a b", "x").call shouldBe
      "call:__complete bash 2 mwx query cmtitle=\"a b\n"
    bashRun("mwx query cmtitle=it\\'s cm", "x").call shouldBe
      "call:__complete bash 3 mwx query cmtitle=it\\'s cm\n"
  }

  it should "not expand a candidate as a pattern" in {
    needBash()
    bashRun("mwx ", "*").replies shouldBe Vector("*")
  }

  "Complete.candidates after --then" should "complete an action, then its parameters" in {
    candidates(Vector("query", "list=recentchanges", "--then"), "qu") should contain("query")
    candidates(Vector("query", "list=recentchanges", "--then", "query", "prop=info"), "in") should
      contain("intestactions=")
  }

  it should "complete a step after --then that follows --" in {
    candidates(Vector("query", "--", "list=recentchanges", "--then"), "qu") should contain("query")
  }

  it should "offer only --then as an option after a --then" in {
    candidates(Vector("query", "list=recentchanges", "--then", "query", "prop=info"), "--") shouldBe
      Vector("--then")
  }

  it should "offer --then among the options" in {
    candidates(Vector("query", "list=recentchanges"), "--th") shouldBe Vector("--then")
  }
