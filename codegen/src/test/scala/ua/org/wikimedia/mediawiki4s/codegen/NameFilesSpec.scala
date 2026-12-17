package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.file.{Files, Paths}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import scala.jdk.CollectionConverters.*

class NameFilesSpec extends AnyFlatSpec with Matchers:

  "TsvFile.read" should "refuse a missing resource as a failed requirement naming it" in {
    val missing = the[IllegalArgumentException] thrownBy TsvFile.read("/no-such-file.tsv")
    missing.getMessage shouldBe "requirement failed: resource /no-such-file.tsv is missing"
  }

  "ModuleNames" should "use the file's name and fall back to the default" in {
    val names = ModuleNames.load()
    names.classNameOf("query+categorymembers", "categorymembers") shouldBe "CategoryMembers"
    names.classNameOf("query+siteinfo", "siteinfo") shouldBe "SiteInfo"
    names.classNameOf("edit", "edit") shouldBe "Edit"
  }

  it should "reject a name that is not its module's name, a duplicate and an unsorted file" in {
    val wrong = the[IllegalArgumentException] thrownBy ModuleNames.parse("query+users\tPeople")
    wrong.getMessage should include("line 1")
    an[IllegalArgumentException] should be thrownBy ModuleNames.parse("edit\tEdit\nedit\tEdit")
    an[IllegalArgumentException] should be thrownBy ModuleNames.parse("rsd\tRsd\nedit\tEdit")
  }

  it should "accept the path's segments joined, to tell two modules apart" in {
    ModuleNames.parse("query+tokens\tQueryTokens").classNameOf("query+tokens", "tokens") shouldBe
      "QueryTokens"
    an[IllegalArgumentException] should be thrownBy ModuleNames.parse("query+tokens\tTokenz")
  }

  it should "refuse a name that is not an identifier starting with a capital" in {
    val e = the[IllegalArgumentException] thrownBy ModuleNames.parse("\n2fa\t2fa")
    e.getMessage should include("line 2")
    an[IllegalArgumentException] should be thrownBy ModuleNames.parse("edit\tedit")
  }

  it should "skip comments and blank lines but count them in line numbers" in {
    val e = the[IllegalArgumentException] thrownBy
      ModuleNames.parse("# c\n\nedit\tEdit\nrsd")
    e.getMessage should include("line 4")
  }

  "OpenEnums" should "match by module and parameter glob" in {
    val open = OpenEnums.load()
    open.matches("edit", "contentmodel") shouldBe true
    open.matches("compare", "fromcontentmodel-{slot}") shouldBe true
    open.matches("move", "tags") shouldBe true
    open.matches("query+search", "sort") shouldBe true
    open.matches("compare", "fromslots") shouldBe true
    open.matches("query+categorymembers", "type") shouldBe false
    open.matches("query+tags", "prop") shouldBe false
    open.matches("query+search", "prop") shouldBe false
  }

  it should "match globs as the file says, anchored, with `?` one character and the rest literal" in {
    val brief =
      OpenEnums.parse("searchprofiles\t*\tprofile\nsearchprofiles\tquery+search\tq?profile")
    brief.matches("query+search", "qiprofile") shouldBe true
    brief.matches("query+search", "qprofile") shouldBe false
    brief.matches("query+search", "qiiprofile") shouldBe false
    brief.matches("query+search", "xqiprofile") shouldBe false
    brief.matches("query+search", "qiprofilex") shouldBe false

    val star = OpenEnums.parse("f\ta*\tp*q")
    star.matches("a", "pq") shouldBe true
    star.matches("abc", "pxxq") shouldBe true
    star.matches("xa", "pq") shouldBe false

    val literal = OpenEnums.parse("f\tquery+a.c\tp")
    literal.matches("query+a.c", "p") shouldBe true
    literal.matches("queryyabc", "p") shouldBe false
    literal.matches("query+abc", "p") shouldBe false
    for meta <- Seq("(", "[", "\\", "$", "^", "|", "{") do
      val rule = OpenEnums.parse(s"f\tm$meta\tp")
      rule.matches(s"m$meta", "p") shouldBe true
      rule.matches("m", "p") shouldBe false
  }

  it should "ignore comments when it checks order and duplicates" in {
    OpenEnums.parse("a\tb\tc\n# z\td\te\nb\tb\tc").matches("b", "c") shouldBe true
  }

  it should "reject a line without three fields" in {
    val e = the[IllegalArgumentException] thrownBy OpenEnums.parse("tags\t*")
    e.getMessage should include("line 1")
  }

  it should "have no line that matches nothing in any snapshot set" in {
    val root = Paths.get(getClass.getResource("/core/set.json").toURI).getParent.getParent
    val directories =
      val stream = Files.list(root)
      try stream.iterator().asScala.toVector
      finally stream.close()
    val allSets = directories
      .filter(dir => Files.isRegularFile(dir.resolve("manifest.json")))
      .sortBy(_.getFileName.toString)
      .map(Snapshot.read)
    allSets.map(_.config.name) should contain("core")
    OpenEnums.load().unmatched(allSets) shouldBe empty
  }
