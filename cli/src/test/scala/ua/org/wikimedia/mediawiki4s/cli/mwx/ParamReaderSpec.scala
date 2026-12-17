package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

import org.scalactic.Prettifier
import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.cli.UsageError

class ParamReaderSpec extends AnyFlatSpec with Matchers with EitherValues:

  private val noFiles: Path => Array[Byte] = path => fail(s"read $path")

  private def read(
      action: String,
      words: Seq[String],
      env: Map[String, String] = Map.empty,
      readFile: Path => Array[Byte] = noFiles,
      allowUnknown: Boolean = false
  ): Either[UsageError, Built] =
    ParamReader.read(
      action,
      words.toVector.map(Word.of),
      Facts.default,
      env,
      readFile,
      allowUnknown
    )

  private def params(action: String, words: String*): Vector[(String, ParamValue)] =
    read(action, words).value.params

  private def error(action: String, words: String*): UsageError =
    read(action, words).left.value

  "Word.of" should "split at the first =" in {
    Word.of("cmtitle=a = b") shouldBe Word.Param("cmtitle", Some("a = b"))
    Word.of("cmtitle=") shouldBe Word.Param("cmtitle", Some(""))
    Word.of("redirects") shouldBe Word.Param("redirects", None)
  }

  "Facts.default" should "know the actions of every set and merge the registries" in {
    val facts = Facts.default
    facts.actions should contain allOf ("query", "wbgetentities", "sitematrix")
    facts.modules.get("query+categorymembers") shouldBe defined
    facts.modules.get("wbgetentities") shouldBe defined
    facts.modules.get("query+globaluserinfo") shouldBe defined
  }

  "ParamReader.read" should "keep a value with spaces, =, | and non-ASCII as one value" in {
    params("query", "list=categorymembers", "cmtitle=a = b|c ü") shouldBe Vector(
      "list" -> ParamValue.Multi(Seq("categorymembers")),
      "cmtitle" -> ParamValue.Single("a = b|c ü")
    )
  }

  it should "join a multi-valued parameter's values from | and from repeated words" in {
    params("query", "prop=revisions", "rvprop=ids|content", "rvprop=user") shouldBe Vector(
      "prop" -> ParamValue.Multi(Seq("revisions")),
      "rvprop" -> ParamValue.Multi(Seq("ids", "content", "user"))
    )
  }

  it should "read a bare boolean as a flag" in {
    params("query", "redirects") shouldBe Vector("redirects" -> ParamValue.Flag)
  }

  it should "read a boolean's on values as a flag and refuse another value" in {
    params("query", "redirects=1") shouldBe Vector("redirects" -> ParamValue.Flag)
    params("query", "redirects=") shouldBe Vector("redirects" -> ParamValue.Flag)
    error("query", "redirects=0").message shouldBe
      "redirects is a flag: give it bare, or leave it out"
  }

  it should "refuse a bare parameter that is not a boolean" in {
    error("query", "list=categorymembers", "cmtitle").message shouldBe
      "parameter cmtitle needs a value"
  }

  it should "refuse a single-valued parameter given twice" in {
    error("query", "list=categorymembers", "cmtitle=A", "cmtitle=B").message shouldBe
      "cmtitle given twice"
  }

  it should "suggest the nearest names for an unknown parameter" in {
    val e = error("query", "list=categorymembers", "cmtitel=X")
    e.message shouldBe "unknown parameter cmtitel"
    e.suggestions should contain("cmtitle")
  }

  it should "send an unknown parameter as it is with allowUnknown, and list it" in {
    val built =
      read("query", Seq("list=categorymembers", "cmtitel=X"), allowUnknown = true).value
    built.params shouldBe Vector(
      "list" -> ParamValue.Multi(Seq("categorymembers")),
      "cmtitel" -> ParamValue.Single("X")
    )
    built.unknown shouldBe Vector("cmtitel")
  }

  it should "suggest the module for an unknown selector value" in {
    val e = error("query", "list=categorymember")
    e.message shouldBe "unknown value categorymember of list"
    e.suggestions should contain("categorymembers")
  }

  it should "send an unknown selector value with allowUnknown, and list it" in {
    val built = read("query", Seq("list=examplemodule"), allowUnknown = true).value
    built.params shouldBe Vector("list" -> ParamValue.Multi(Seq("examplemodule")))
    built.unknown shouldBe Vector("list=examplemodule")
  }

  it should "read the parameters of every selected module and of the generator" in {
    params(
      "query",
      "list=categorymembers",
      "prop=revisions",
      "generator=allpages",
      "cmtitle=Category:A",
      "rvprop=ids",
      "gapfrom=B"
    ).map((name, _) => name) shouldBe
      Vector("list", "prop", "generator", "cmtitle", "rvprop", "gapfrom")
  }

  it should "read a generator's parameter" in {
    params("query", "generator=allpages", "gapfrom=B") shouldBe Vector(
      "generator" -> ParamValue.Single("allpages"),
      "gapfrom" -> ParamValue.Single("B")
    )
  }

  it should "match a templated parameter" in {
    params("compare", "fromtext-main=x") shouldBe Vector("fromtext-main" -> ParamValue.Single("x"))
  }

  it should "refuse a secret's value on the line without showing it" in {
    val e = error("login", "lgname=ExampleBot", "lgpassword=v4lue-on-the-line")
    e.message shouldBe "lgpassword is secret: set MWX_LGPASSWORD instead"
    e.render should not include "v4lue"
  }

  it should "read a secret from its variable" in {
    read("login", Seq("lgname=ExampleBot"), env = Map("MWX_LGPASSWORD" -> "s")).value.params should
      contain("lgpassword" -> ParamValue.Single("s"))
  }

  it should "never show a secret from the environment in its text" in {
    val built =
      read("login", Seq("lgname=ExampleBot"), env = Map("MWX_LGPASSWORD" -> "v4lue-from-env")).value
    built.secrets shouldBe Set("lgpassword")
    built.toString should not include "v4lue"
    built.toString should include("(lgpassword,<redacted>)")
    built.toString should include("(lgname,Single(ExampleBot))")
  }

  it should "never show a secret from the environment in a test failure's text" in {
    val built =
      read("login", Seq("lgname=ExampleBot"), env = Map("MWX_LGPASSWORD" -> "v4lue-from-env")).value
    Prettifier.default(built) should not include "v4lue"
    Prettifier.default(Right(built)) should not include "v4lue"
    Prettifier.default(Vector(built)) should not include "v4lue"
  }

  it should "show a file without its bytes" in {
    val built = read(
      "upload",
      Seq("filename=Example.txt", "file=@example.txt"),
      readFile = _ => "v4lue-in-file".getBytes(StandardCharsets.UTF_8)
    ).value
    built.toString should not include "v4lue"
    built.toString should include("13 bytes")
  }

  it should "not send a secret whose variable is empty" in {
    read("login", Seq("lgname=ExampleBot"), env = Map("MWX_LGPASSWORD" -> "")).value.params shouldBe
      Vector("lgname" -> ParamValue.Single("ExampleBot"))
  }

  it should "not read the variable of a parameter that is not secret" in {
    read("login", Seq.empty, env = Map("MWX_LGNAME" -> "ExampleBot")).value.params shouldBe
      Vector.empty
  }

  it should "not read a secret's variable when the request has no such parameter" in {
    read("query", Seq("list=allpages"), env = Map("MWX_LGPASSWORD" -> "s")).value.params shouldBe
      Vector("list" -> ParamValue.Multi(Seq("allpages")))
  }

  it should "refuse a secret-looking unknown name even with allowUnknown" in {
    val e = read("query", Seq("examplepassword=v4lue"), allowUnknown = true).left.value
    e.message shouldBe "examplepassword is secret: set MWX_EXAMPLEPASSWORD instead"
    e.render should not include "v4lue"
  }

  it should "read a file for an upload parameter" in {
    val file = Files.createTempFile("mwx-", ".txt")
    try
      Files.write(file, "contents".getBytes(StandardCharsets.UTF_8))
      val built =
        read(
          "upload",
          Seq("filename=Example.txt", s"file=@$file"),
          readFile = Files.readAllBytes
        ).value
      built.params shouldBe Vector("filename" -> ParamValue.Single("Example.txt"))
      built.files.map(f => (f.name, f.fileName, f.contentType)) shouldBe
        Vector(("file", file.getFileName.toString, "application/octet-stream"))
      String(built.files.head.bytes, StandardCharsets.UTF_8) shouldBe "contents"
    finally Files.delete(file)
  }

  it should "read @@ as a literal @" in {
    params("upload", "filename=Example.txt", "file=@@x") should
      contain("file" -> ParamValue.Single("@x"))
  }

  it should "refuse a file that cannot be read" in {
    val missing: Path => Array[Byte] = path => throw IOException(s"no $path")
    read("upload", Seq("file=@missing.txt"), readFile = missing).left.value.message shouldBe
      "cannot read missing.txt for file: no missing.txt"
  }

  it should "refuse a token" in {
    error("edit", "token=abc").message shouldBe "token is filled by the session"
  }

  it should "refuse the parameters the pipeline sets, also with allowUnknown" in {
    error("query", "format=xml").message shouldBe "format is set by mwx: use -o for the output"
    error("query", "formatversion=1").message shouldBe "formatversion is set by mwx"
    read("query", Seq("errorformat=html"), allowUnknown = true).left.value.message shouldBe
      "errorformat is set by mwx"
  }

  it should "refuse the session's assertion, as the parameters the pipeline sets" in {
    error("query", "assert=bot").message shouldBe "assert is set by mwx"
    read("query", Seq("assertuser=ExampleBot"), allowUnknown = true).left.value.message shouldBe
      "assertuser is set by mwx"
  }

  it should "refuse as words exactly what a replay leaves out" in {
    Replay.Dropped shouldBe ParamReader.SetByTool.keySet + ParamReader.TokenName
    Replay.Dropped should contain allOf ("assert", "assertuser", "token", "format")
  }

  it should "read maxlag" in {
    params("query", "maxlag=5") shouldBe Vector("maxlag" -> ParamValue.Single("5"))
  }

  it should "refuse a word without a name, also with allowUnknown" in {
    error("query", "=x").message shouldBe "a parameter word needs a name before its ="
    read("query", Seq("=x"), allowUnknown = true).left.value.message shouldBe
      "a parameter word needs a name before its ="
  }

  it should "refuse the action as a word" in {
    error("query", "action=parse").message shouldBe "the action is the command: mwx parse"
  }
