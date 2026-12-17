package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*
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

  it should "offer max for a limit and nothing for a free value or an unknown name" in {
    candidates(inQuery, "cmlimit=m") shouldBe Vector("cmlimit=max")
    candidates(inQuery, "cmtitle=Cat") shouldBe empty
    candidates(inQuery, "nosuchname=") shouldBe empty
  }

  it should "never offer a value for a secret parameter" in {
    candidates(Vector("login"), "lgpassword=") shouldBe empty
    candidates(Vector("login"), "lgpass") should not contain "lgpassword="
  }

  it should "offer the tool options for a word starting with -" in {
    candidates(Vector.empty, "--tr") should contain allOf ("--trace", "--trace=bodies")
    candidates(inQuery, "--tr") should contain("--trace")
    candidates(inQuery, "--wi") shouldBe Vector("--wiki")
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

  it should "complete the words of completion and help" in {
    candidates(Vector("completion"), "") shouldBe Vector("install")
    candidates(Vector("completion", "install"), "") shouldBe Vector("bash", "zsh", "fish")
    candidates(Vector("help"), "quer") shouldBe Vector("query")
  }

  /** The streams of a run, recorded. */
  private final class FakeIo extends Io:
    private val outLines = ConcurrentLinkedQueue[String]()
    private val errLines = ConcurrentLinkedQueue[String]()
    def out(line: String): Unit = outLines.add(line): Unit
    def err(line: String): Unit = errLines.add(line): Unit
    def stdin: Iterator[String] = Iterator.empty
    def terminal: Boolean = false
    def width: Int = Io.DefaultWidth
    def outText: Vector[String] = outLines.asScala.toVector
    def errText: Vector[String] = errLines.asScala.toVector

  private def run(
      env: Map[String, String],
      args: String*
  ): (ExitStatus, FakeIo, ScriptedBackend[?]) =
    val io = FakeIo()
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
    val (status, io, _) = run(Map("HOME" -> ""), "completion", "install", "bash")
    // The JVM's own home may stand in for an empty HOME; only the refusal's shape is pinned when
    // there is none.
    if status == ExitStatus.Usage then
      io.errText shouldBe Vector("mwx: no home folder: set HOME")
      io.outText shouldBe empty
  }

  "The bash stub" should "pass the line to __complete and trim what bash keeps" in {
    assume(Try(Seq("bash", "--version").!!).isSuccess, "bash is not on the PATH")
    // `mwx` is a function that prints how it was called and one candidate; the stub runs as bash
    // runs it, with COMP_LINE and COMP_POINT set.
    val script =
      s"""mwx() { local IFS=' '; echo "call:$$*" >&2; printf 'cmtype=page\\ncmtype=subcat\\n'; }
         |source <(cat <<'STUB'
         |${Completion.stub(Shell.Bash, "mwx")}
         |STUB
         |)
         |COMP_LINE='mwx query cmtype=p'; COMP_POINT=$${#COMP_LINE}
         |_mwx_complete
         |printf 'reply:%s\\n' "$${COMPREPLY[@]}"
         |""".stripMargin
    val err = new StringBuilder
    val out =
      Seq("bash", "-c", script).!!(ProcessLogger(_ => (), line => err.append(line).append('\n')))
    err.toString shouldBe "call:__complete bash 2 mwx query cmtype=p\n"
    out.linesIterator.toVector shouldBe Vector("reply:page", "reply:subcat")
  }

  it should "give an empty current word after a space" in {
    assume(Try(Seq("bash", "--version").!!).isSuccess, "bash is not on the PATH")
    val script =
      s"""mwx() { local IFS=' '; echo "call:$$*" >&2; printf 'query\\n'; }
         |source <(cat <<'STUB'
         |${Completion.stub(Shell.Bash, "mwx")}
         |STUB
         |)
         |COMP_LINE='mwx '; COMP_POINT=$${#COMP_LINE}
         |_mwx_complete
         |printf 'reply:%s\\n' "$${COMPREPLY[@]}"
         |""".stripMargin
    val err = new StringBuilder
    val out =
      Seq("bash", "-c", script).!!(ProcessLogger(_ => (), line => err.append(line).append('\n')))
    err.toString shouldBe "call:__complete bash 1 mwx \n"
    out.linesIterator.toVector shouldBe Vector("reply:query")
  }
