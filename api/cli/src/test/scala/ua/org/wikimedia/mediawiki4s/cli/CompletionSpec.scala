package ua.org.wikimedia.mediawiki4s.cli

import java.nio.file.{Files, Path}
import java.util.Locale
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.sys.process.*
import scala.util.Try

class CompletionSpec extends AnyFlatSpec with Matchers:

  private val home = Path.of("user-home")

  "Completion.words" should "split the typed words from the word being completed" in {
    Completion.words(Vector("mwx", "query", "list=cat"), 2) shouldBe
      ((Vector("mwx", "query"), "list=cat"))
    Completion.words(Vector("mwx", "query"), 2) shouldBe ((Vector("mwx", "query"), ""))
  }

  "Shell.of" should "know the three shells" in {
    Shell.of("bash") shouldBe Some(Shell.Bash)
    Shell.of("zsh") shouldBe Some(Shell.Zsh)
    Shell.of("fish") shouldBe Some(Shell.Fish)
    Shell.of("tcsh") shouldBe None
    Shell.of("Bash") shouldBe None
  }

  it should "read back every shell's name, the names those of the cases in lower case" in {
    Shell.names shouldBe Vector("bash", "zsh", "fish")
    Shell.values.foreach(shell => Shell.of(shell.name) shouldBe Some(shell))
  }

  "Completion.stub" should "call __complete with the shell name" in {
    for shell <- Shell.values do
      val stub = Completion.stub(shell, "mwx")
      stub should include("mwx __complete " + shell.toString.toLowerCase(Locale.ROOT))
  }

  private def available(shell: String, check: String*): Boolean =
    Try(Seq(shell, "--version").!!).isSuccess || Try((shell +: check).!!).isSuccess

  private def syntaxChecked(shell: Shell, command: Path => Seq[String]): Unit =
    val file = Files.createTempFile("mwx-stub", ".sh")
    try
      Files.writeString(file, Completion.stub(shell, "mwx"))
      command(file).! shouldBe 0
    finally Files.delete(file)

  it should "be valid bash" in {
    assume(available("bash"), "bash is not on the PATH")
    syntaxChecked(Shell.Bash, file => Seq("bash", "-n", file.toString))
  }

  it should "be valid zsh" in {
    assume(available("zsh"), "zsh is not on the PATH")
    syntaxChecked(Shell.Zsh, file => Seq("zsh", "-n", file.toString))
  }

  it should "be valid fish" in {
    assume(available("fish"), "fish is not on the PATH")
    syntaxChecked(Shell.Fish, file => Seq("fish", "--no-execute", file.toString))
  }

  it should "pass the index of the word being completed as each shell knows it" in {
    Completion.stub(Shell.Bash, "mwx") should include("""$((${#words[@]} - 1))""")
    Completion.stub(Shell.Zsh, "mwx") should include("$((CURRENT - 1))")
    Completion.stub(Shell.Fish, "mwx") should include(
      "__complete fish (count $before) $before $current"
    )
  }

  it should "give zsh the completion code directly in the file, not a function to call" in {
    val stub = Completion.stub(Shell.Zsh, "mwx")
    stub should startWith("#compdef mwx\n")
    stub should not include "\ncompdef"
    stub should not include "() {"
  }

  private val data = Path.of("data").toAbsolutePath
  private val conf = Path.of("conf").toAbsolutePath

  "Completion.installPath" should "honour the XDG folders" in {
    Completion.installPath(Shell.Bash, Map("XDG_DATA_HOME" -> data.toString), home) shouldBe
      data.resolve("bash-completion/completions")
    Completion.installPath(Shell.Fish, Map("XDG_CONFIG_HOME" -> conf.toString), home) shouldBe
      conf.resolve("fish/completions")
  }

  it should "ignore a relative XDG folder, as the XDG specification says" in {
    Completion.installPath(Shell.Bash, Map("XDG_DATA_HOME" -> "data"), home) shouldBe
      Path.of("user-home/.local/share/bash-completion/completions")
    Completion.installPath(Shell.Fish, Map("XDG_CONFIG_HOME" -> "conf"), home) shouldBe
      Path.of("user-home/.config/fish/completions")
  }

  it should "fall back to the home folder" in {
    Completion.installPath(Shell.Bash, Map.empty, home) shouldBe
      Path.of("user-home/.local/share/bash-completion/completions")
    Completion.installPath(Shell.Zsh, Map.empty, home) shouldBe Path.of("user-home/.zfunc")
    Completion.installPath(Shell.Fish, Map.empty, home) shouldBe
      Path.of("user-home/.config/fish/completions")
  }

  "Completion.fileName" should "name the file as the shell expects" in {
    Completion.fileName(Shell.Bash, "mwx") shouldBe "mwx"
    Completion.fileName(Shell.Zsh, "mwx") shouldBe "_mwx"
    Completion.fileName(Shell.Fish, "mwx") shouldBe "mwx.fish"
  }
