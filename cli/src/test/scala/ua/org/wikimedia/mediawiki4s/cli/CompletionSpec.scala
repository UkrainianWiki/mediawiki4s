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
  }

  "Completion.stub" should "call __complete with the shell name" in {
    for shell <- Shell.values do
      val stub = Completion.stub(shell, "mwx")
      stub should include("mwx __complete " + shell.toString.toLowerCase(Locale.ROOT))
  }

  it should "be valid bash" in {
    assume(Try(Seq("bash", "--version").!!).isSuccess, "bash is not on the PATH")
    val file = Files.createTempFile("mwx-stub", ".bash")
    try
      Files.writeString(file, Completion.stub(Shell.Bash, "mwx"))
      Seq("bash", "-n", file.toString).! shouldBe 0
    finally Files.delete(file)
  }

  "Completion.installPath" should "honour the XDG folders" in {
    Completion.installPath(Shell.Bash, Map("XDG_DATA_HOME" -> "data"), home) shouldBe
      Path.of("data/bash-completion/completions")
    Completion.installPath(Shell.Fish, Map("XDG_CONFIG_HOME" -> "conf"), home) shouldBe
      Path.of("conf/fish/completions")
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
