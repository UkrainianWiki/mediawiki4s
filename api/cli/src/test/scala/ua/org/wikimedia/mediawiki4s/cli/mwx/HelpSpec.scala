package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.EitherValues
import org.scalatest.OptionValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class HelpSpec extends AnyFlatSpec with Matchers with EitherValues with OptionValues:

  private val facts = Facts.default
  private val width = 100

  private def words(texts: String*): Vector[Word] = texts.toVector.map(Word.of)

  "Help.root" should "list --then among the options" in {
    Help.root(facts, width).exists(_.strip.startsWith("--then")) shouldBe true
  }

  it should "list the commands, the options and the actions of each set" in {
    val lines = Help.root(facts, width)
    lines.head should startWith("usage: mwx")
    val text = lines.mkString("\n")
    text should include("whoami")
    text should include("--trace")
    text should include("-o, --output jsonl|json|table|csv")
    text should include("--version")
    lines.exists(_.matches("\\s+query\\s+.*")) shouldBe true
    text should include("actions (core)")
    text should include("actions (wikibase)")
    text should include("wbgetentities")
    text should not include "trace-bodies"
  }

  it should "list an action a command shadows with the replay that reaches it" in {
    val lines = Help.root(facts, 200).filter(_.matches("\\s+help\\s+.*"))
    lines.exists(_.contains("through mwx request 'action=help&...'")) shouldBe true
  }

  it should "keep every line within the width but for a word longer than it" in {
    Help.root(facts, 60).filter(_.length > 60).filter(_.strip.contains(" ")) shouldBe empty
  }

  it should "keep the usage lines of every command" in {
    Help.root(facts, width).take(CommandLine.Commands.size + 1) shouldBe Vector(
      "usage: mwx {action} [name=value | name]... [--option]...",
      "       mwx request {'query string' | -}",
      "       mwx whoami",
      "       mwx help [{action} [name=value]...]",
      "       mwx examples {module path}",
      "       mwx completion install {bash|zsh|fish}"
    )
  }

  "Help.forCommand" should "give a command's usage and what it does, none for another word" in {
    Help.forCommand("whoami", facts, width).value shouldBe Vector(
      "usage: mwx whoami",
      "show the account the session is: groups, rights and limits"
    )
    CommandLine.Commands.foreach(command =>
      Help.forCommand(command, facts, width).value.head should startWith(s"usage: mwx $command")
    )
    Help.forCommand("query", facts, width) shouldBe None
    Help.forCommand("qurey", facts, width) shouldBe None
  }

  "Help.forLine" should "keep every line within the width but for a word longer than it" in {
    Help
      .forLine("query", words("list=categorymembers"), facts, 60, allowUnknown = false)
      .value
      .filter(_.length > 60)
      .filter(_.strip.contains(" ")) shouldBe empty
  }

  it should "list the parameters of the modules the words select" in {
    val lines =
      Help.forLine("query", words("list=categorymembers"), facts, width, allowUnknown = false).value
    val text = lines.mkString("\n")
    lines.head shouldBe "mwx query"
    text should include("cmtitle=")
    text should include("query+categorymembers (list=categorymembers)")
    text should include("main")
    text should not include "rvprop="
  }

  it should "show a generator's names with its prefix" in {
    val text = Help
      .forLine("query", words("generator=allpages"), facts, width, allowUnknown = false)
      .value
      .mkString("\n")
    text should include("gapfrom=")
    text should include("its names take the prefix g")
  }

  /** The help of a line, wide enough that no row wraps. */
  private def wide(action: String, texts: String*): Vector[String] =
    Help.forLine(action, words(texts*), facts, 1000, allowUnknown = false).value.map(_.strip)

  it should "list the answer fields of a module that feed other requests" in {
    val lines = wide("compare")
    lines should contain("answer fields that feed other requests")
    val row = lines.find(_.startsWith("fromrevid (RevisionId)")).value
    row should include("fromrev")
    row should include("edit undo")
    lines.find(_.startsWith("fromtitle (PageTitle)")).value should include("delete title")
  }

  it should "list no answer fields for a generator, whose answer is pages" in {
    wide("query", "list=allredirects") should contain("answer fields that feed other requests")
    wide("query", "generator=allredirects") should not contain
      "answer fields that feed other requests"
  }

  it should "say which answer fields feed a parameter" in {
    val line = wide("query").find(_.startsWith("revids=")).value
    line should include("fed by: lastrevid, parentid, revid")
  }

  it should "show a generator's parameter with its prefix, fed by the title keys and their condition" in {
    val line = wide("query", "generator=categorymembers").find(_.startsWith("gcmtitle=")).value
    line should include("fed by: query+categories title")
    line should include("fed by, when its namespace is Category: compare fromtitle")
  }

  it should "say which users feed a parameter, and the forms it takes" in {
    val users = wide("query", "list=users").find(_.startsWith("ususers=")).value
    users should include("fed by: query+allusers name")
    users should include("fed by, when it is a name or a temporary account: compare fromuser")
    val contribs = wide("query", "list=usercontribs").find(_.startsWith("ucuser=")).value
    contribs should include("fed by: compare fromuser")
    contribs should not include "fed by, when"
  }

  it should "name a user and a user's name among the answer fields" in {
    val changes = wide("query", "list=recentchanges")
    changes.find(_.startsWith("user (a user)")).value should include("feedcontributions user")
    wide("query", "list=users").exists(_.startsWith("name (a user's name)")) shouldBe true
  }

  it should "end with the fields of every answer, once" in {
    val lines = wide("query", "list=categorymembers")
    lines.count(_ == "fields of every answer") shouldBe 1
    lines.dropWhile(_ != "fields of every answer").exists(_.startsWith("pageid (PageId)")) shouldBe
      true
  }

  it should "cut a long list to six and a count, within the width" in {
    wide("query").find(_.startsWith("revid (RevisionId)")).value should include regex
      "and [0-9]+ more$"
    Help
      .forLine("query", words(), facts, 60, allowUnknown = false)
      .value
      .filter(_.length > 60)
      .filter(_.strip.contains(" ")) shouldBe empty
  }

  it should "show a parameter's facts" in {
    val text =
      Help
        .forLine("query", words("list=categorymembers"), facts, 200, allowUnknown = false)
        .value
        .mkString("\n")
    text should include("values: file, page, subcat")
    text should include("limit: a number or max")
    text should include("cmlimit=")
  }

  it should "name the variable of a secret and the session's token" in {
    val login =
      Help.forLine("login", Vector.empty, facts, 200, allowUnknown = false).value.mkString("\n")
    login should include("secret: set MWX_LGPASSWORD")
    val edit =
      Help.forLine("edit", Vector.empty, facts, 200, allowUnknown = false).value.mkString("\n")
    edit should include regex "token\\s+filled by the session"
  }

  it should "refuse an unknown action or selected value with the nearest names" in {
    val action = Help.forLine("qeury", Vector.empty, facts, width, allowUnknown = false).left.value
    action.suggestions should contain("query")
    val list = Help
      .forLine("query", words("list=categorymember"), facts, width, allowUnknown = false)
      .left
      .value
    list.suggestions should contain("categorymembers")
  }

  it should "let an unknown selected value through with allowUnknown" in {
    val text = Help
      .forLine("query", words("list=categorymember"), facts, width, allowUnknown = true)
      .value
      .mkString("\n")
    text should include("main")
    text should not include "cmtitle="
  }

  it should "name the replay that reaches an action a command shadows" in {
    Help
      .forLine("help", Vector.empty, facts, width, allowUnknown = false)
      .value
      .mkString(" ") should
      include("mwx request 'action=help&...'")
  }

  it should "wrap the replay line of a shadowed action to the width" in {
    val lines = Help.forLine("help", Vector.empty, facts, 40, allowUnknown = false).value
    val reach = lines.drop(1).takeWhile(line => !line.isEmpty).take(3)
    reach.mkString(" ") should include("mwx request 'action=help&...'")
    reach.foreach(line => line.length should be <= 40)
  }

  "Help.examples" should "show each example as a command line" in {
    val lines = Help.examples("query+allpages", facts, None, width).value
    lines.head should startWith("mwx query list=allpages")
    lines.head shouldBe "mwx query list=allpages apfrom=B"
    lines should contain("mwx query generator=allpages gaplimit=4 gapfrom=T prop=info")
    lines.exists(_.startsWith("  # ")) shouldBe true
  }

  it should "quote a value for a POSIX shell when it needs it" in {
    val lines = Help.examples("edit", facts, None, width).value
    lines.head shouldBe
      "mwx edit title=Test summary='test summary' text='article content' baserevid=1234567"
    lines should contain(
      "mwx edit title=Test summary=NOTOC minor prependtext=$'__NOTOC__\\n' " +
        "basetimestamp=2007-08-24T12:34:54Z"
    )
  }

  it should "leave out the token and name a secret's variable instead of its value" in {
    val lines = Help.examples("login", facts, Some(Help.CodeOptions), width).value
    lines.head shouldBe "mwx login lgname=user"
    lines should contain("  # lgpassword: set MWX_LGPASSWORD")
    lines should contain("  # lgtoken: set MWX_LGTOKEN")
    val text = lines.mkString("\n")
    text should include("<redacted>")
    text should not include "password\""
    text should not include "123ABC"
  }

  it should "show the raw code of each example with --print-code=raw" in {
    val lines = Help.examples("query+allpages", facts, Some(Help.RawCodeOptions), width).value
    lines.mkString("\n") should include("AllPagesParams")
    lines should contain(
      "      .from(TitleText(\"B\")) // The page title to start enumerating from."
    )
  }

  it should "show the typed code of an example with --print-code where a binding writes it" in {
    val text =
      Help.examples("query+categorymembers", facts, Some(Help.CodeOptions), width).value
    text.mkString("\n") should include("wiki.pager(CategoryMembers(")
    text.mkString("\n") should not include "QueryParams.meta.request("
    text.mkString("\n") should not include "mwx: stays raw"
  }

  it should "put the reason above the code of an example that stays raw with --print-code" in {
    val lines = Help.examples("expandtemplates", facts, Some(Help.CodeOptions), width).value
    val note = lines.indexOf(
      "  // mwx: stays raw: \"expandtemplates\" has no default selection that sends its " +
        "recorded default (Snippet.NotTyped.NoDefault)"
    )
    note should be >= 0
    lines(note + 1) should include("ExpandTemplatesParams")
    Help
      .examples("expandtemplates", facts, Some(Help.RawCodeOptions), width)
      .value
      .mkString(
        "\n"
      ) should not include "mwx: stays raw"
  }

  it should "refuse an unknown module with the nearest paths" in {
    Help.examples("query+allpage", facts, None, width).left.value.suggestions should
      contain("query+allpages")
  }

  it should "show an example of an action a command shadows as a replay" in {
    val commands = Help
      .examples("help", facts, None, width)
      .value
      .filter(_.startsWith("mwx "))
    commands should not be empty
    commands.foreach(_ should startWith regex "mwx request '?action=help")
    commands should contain("mwx request action=help")
    commands should contain("mwx request 'action=help&modules=query+info|query+categorymembers'")
    CommandLine
      .parse(Seq("request", "action=help&modules=query"), Map.empty, facts)
      .value
      .command shouldBe Command.Request(Some("action=help&modules=query"))
  }

  it should "say when a module has no recorded examples" in {
    Help.examples("wbgetentities", facts, None, width).value shouldBe
      Vector("no recorded examples for wbgetentities")
  }
