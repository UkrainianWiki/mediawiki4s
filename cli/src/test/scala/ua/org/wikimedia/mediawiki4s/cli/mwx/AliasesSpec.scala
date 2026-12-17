package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class AliasesSpec extends AnyFlatSpec with Matchers with EitherValues:

  "Aliases.read" should "read alias = endpoint lines, skipping comments and blank lines" in {
    val text =
      """# the wikis
        |
        |local = http://localhost:8080/api.php
        |  example=example.org
        |""".stripMargin
    Aliases.read(text).value shouldBe Map(
      "local" -> "http://localhost:8080/api.php",
      "example" -> "example.org"
    )
  }

  it should "refuse a value with a user name and password, naming only the line" in {
    val refused = Aliases.read("x = https://u:p@example.org/w/api.php").left.value
    refused.message should include("line 1")
    refused.message should not include "u:p"
    refused.message should not include "p@"
    refused.message should not include "example.org"
  }

  it should "refuse a line that mentions a token, a password or a secret, in any case" in {
    Aliases.read("# fine\nx = https://example.org/w/api.php?Token=abc").left.value.message should
      include("line 2")
    Aliases.read("PassWord = example.org").left.value.message should include("line 1")
    Aliases.read("x = example.org # SECRET").left.value.message should include("line 1")
    Aliases.read("x = https://example.org/w/api.php?Token=abc").left.value.message should
      not include "abc"
  }

  it should "refuse a line without =, and an alias given twice" in {
    Aliases.read("example.org").left.value.message should include("line 1")
    Aliases.read("a = example.org\na = example.net").left.value.message should include("line 2")
  }

  "Aliases.load" should "read $XDG_CONFIG_HOME/mwx/wikis" in {
    val config = Files.createTempDirectory("mwx-config")
    write(config.resolve("mwx").resolve("wikis"), "x = example.org\n")
    val home = Files.createTempDirectory("mwx-home")
    Aliases.load(Map("XDG_CONFIG_HOME" -> config.toString), home).value shouldBe
      Map("x" -> "example.org")
  }

  it should "read ~/.config/mwx/wikis without XDG_CONFIG_HOME" in {
    val home = Files.createTempDirectory("mwx-home")
    write(home.resolve(".config").resolve("mwx").resolve("wikis"), "y = example.net\n")
    Aliases.load(Map.empty, home).value shouldBe Map("y" -> "example.net")
  }

  it should "give no aliases when there is no file" in {
    Aliases.load(Map.empty, Files.createTempDirectory("mwx-home")).value shouldBe empty
  }

  private def write(file: Path, text: String): Unit =
    Files.createDirectories(file.getParent)
    Files.writeString(file, text, StandardCharsets.UTF_8): Unit
