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
    allSets.map(_.config.name) should contain("core")
    OpenEnums.load().unmatched(allSets) shouldBe empty
  }

  "IdParams" should "name the later id kinds in the repository's id-params.tsv" in {
    val ids = IdParams.load()
    ids.kindOf("query+blocks", "ids") shouldBe Some(IdKind.Block)
    ids.kindOf("patrol", "rcid") shouldBe Some(IdKind.RecentChange)
    ids.kindOf("query+abuselog", "logid") shouldBe Some(IdKind.AbuseLog)
    ids.kindOf("query+abusefilters", "startid") shouldBe Some(IdKind.AbuseFilter)
    ids.kindOf("undelete", "fileids") shouldBe Some(IdKind.FileArchive)
  }

  "TitleParams" should "read the forms and refuse an unknown one, a pattern and a short line" in {
    val titles = TitleParams.parse("*\treturnto\tpage\nquery+allimages\tfrom\tfile-name\n")
    titles.formOf("edit", "returnto") shouldBe Some(TitleForm.Page)
    titles.formOf("query+allimages", "from") shouldBe Some(TitleForm.FileName)
    titles.formOf("query+allpages", "from") shouldBe None
    def refused(text: String): String =
      (the[IllegalArgumentException] thrownBy TitleParams.parse(text)).getMessage
    refused("*\ttitle\tpages") should (include("line 1") and include("pages"))
    refused("query+*\ttitle\tpage") should (include("line 1") and include("pattern"))
    refused("*\ttitle") should include("line 1")
  }

  it should "find a line that matches nothing, a match that is not a string, and a conflict" in {
    val set = TestModules.sample.copy(
      modules = Vector(
        TestModules.action(
          "query",
          TestModules.param(1, "titles"),
          TestModules.param(2, "pageids", "integer")
        ),
        TestModules.action("move", TestModules.param(1, "to", "title"))
      )
    )
    val nothing = TitleParams.parse("*\tnothing\tpage").problems(Seq(set))
    nothing.size shouldBe 1
    nothing.head should include("*\tnothing\tpage")
    val number = TitleParams.parse("query\tpageids\tpage").problems(Seq(set))
    number.size shouldBe 1
    number.head should (include("query") and include("integer"))
    val both = TitleParams.parse("*\tto\tpage\nmove\tto\ttext").problems(Seq(set))
    both.size shouldBe 1
    both.head should (include("move") and include("to"))
    TitleParams.parse("move\tto\tpage\nquery\ttitles\tpage").problems(Seq(set)) shouldBe empty
  }

  it should "have no problem against every snapshot set" in {
    TitleParams.load().problems(allSets) shouldBe empty
  }

  it should "give the repository's forms" in {
    val titles = TitleParams.load()
    titles.formOf("query+categorymembers", "title") shouldBe Some(TitleForm.CategoryTitle)
    titles.formOf("query+imageusage", "title") shouldBe Some(TitleForm.FileTitle)
    titles.formOf("upload", "filename") shouldBe Some(TitleForm.FileName)
    titles.formOf("query+allcategories", "to") shouldBe Some(TitleForm.CategoryName)
    titles.formOf("query+allpages", "from") shouldBe Some(TitleForm.Text)
    titles.formOf("wbsetlabel", "returnto") shouldBe Some(TitleForm.Page)
  }

  it should "name every title-like string parameter, or leave it out with a reason" in {
    val titles = TitleParams.load()
    val strings = for
      set <- allSets
      module <- set.modules
      param <- module.parameters ++ module.templated
      if param.typeName == "string" || param.typeName == "title"
    yield (module.path, param.name)
    val titleLike = for
      set <- allSets
      module <- set.modules
      param <- module.parameters ++ module.templated
      if param.typeName == "title" || param.typeName == "string" && TitleLike.matches(param.name)
    yield (module.path, param.name)
    val leftOut = TitleLeftOut.map((path, name, _) => (path, name)).toSet
    titleLike.filterNot((path, name) =>
      titles.formOf(path, name).isDefined || leftOut((path, name)) ||
        leftOut(("*", name))
    ) shouldBe empty
    val stale = TitleLeftOut.filterNot((path, name, _) =>
      strings.exists((p, n) =>
        (path == "*" || p == path) && n == name && titles.formOf(p, n).isEmpty
      )
    )
    stale shouldBe empty
  }

  /** A name that reads as a title: the design's rule (`title`, `titles`, `from`, `to`, `target`,
    * `page`, `filename` or `prefix`, or a name ending in `title`, `titles`, `from` or `to`), and a
    * name that holds `title`, `filename`, `target` or `returnto`.
    */
  private val TitleLike =
    ("(title|titles|from|to|target|page|filename|prefix)|.*(title|titles|from|to)" +
      "|.*(title|filename|target|returnto).*").r

  /** The title-like string parameters `title-params.tsv` leaves out: (module path or `*`, name,
    * reason).
    */
  private val TitleLeftOut: Vector[(String, String, String)] = Vector(
    ("*", "diffto", "a revision: its id, prev, next or cur"),
    ("*", "prefix", "a part of a title, or an interwiki or log prefix, not a whole title"),
    ("*", "sectiontitle", "a section's heading, not a page"),
    ("*", "returntoquery", "a query string for the page returned to"),
    ("*", "returntoanchor", "a fragment of the page returned to"),
    ("emailuser", "target", "a user to e-mail"),
    ("query+allusers", "from", "a user name"),
    ("query+allusers", "to", "a user name"),
    ("query+globalallusers", "from", "a user name"),
    ("query+globalallusers", "to", "a user name"),
    ("query+iwbacklinks", "title", "compared as written with iwl_title, which keeps underscores"),
    ("query+iwlinks", "title", "compared as written with iwl_title, which keeps underscores"),
    ("query+allmessages", "from", "a message name"),
    ("query+allmessages", "to", "a message name"),
    ("wbcreateredirect", "from", "an entity id"),
    ("wbcreateredirect", "to", "an entity id"),
    ("wblmergelexemes", "target", "a lexeme id"),
    ("query+wikisets", "from", "a wiki set's name")
  )

  "IdKeys" should "read the repository's id-keys.tsv" in {
    val keys = IdKeys.load()
    keys.rules should contain(IdKeys.Rule("*", "pageid", "PageId"))
    keys.rules should contain(IdKeys.Rule("query+globaluserinfo", "merged[].id", "UserId"))
    keys.rules.map(_.kind).filterNot(IdKeys.Kinds) shouldBe empty
    keys.rules should contain(IdKeys.Rule("query+categories", "title", "CategoryTitle"))
  }

  it should "take the title kinds" in {
    IdKeys
      .parse("compare\tfromtitle\tPageTitle\nquery+categories\ttitle\tCategoryTitle\n")
      .rules
      .map(_.kind) shouldBe Vector("PageTitle", "CategoryTitle")
    Vector("FileTitle", "FileName", "CategoryName", "TitleText").foreach(
      IdKeys.Kinds should contain(_)
    )
  }

  it should "take the user kinds" in {
    IdKeys
      .parse("query+recentchanges\tuser\tActor\nquery+users\tname\tUserName\n")
      .rules
      .map(_.kind) shouldBe Vector("Actor", "UserName")
  }

  it should "refuse an unknown kind, a pattern, a short line and an overlap, naming the line" in {
    def refused(text: String): String =
      (the[IllegalArgumentException] thrownBy IdKeys.parse(text)).getMessage
    refused("*\tpageid\tPageID") should (include("line 1") and include("PageID"))
    refused("query+*\tpageid\tPageId") should (include("line 1") and include("pattern"))
    refused("*\tpageid") should include("line 1")
    refused("*\tm ns\tNamespace") should include("line 1")
    refused("*\tns\tNamespace\nquery+info\tns\tNamespace") should
      (include("line 1") and include("line 2"))
    refused("compare\tprev\tRevisionId\ncompare\tprev\tUserId") should
      (include("line 1") and include("line 2"))
  }

  it should "skip comments and blank lines" in {
    IdKeys.parse("# header\n\n*\tns\tNamespace\n").rules shouldBe
      Vector(IdKeys.Rule("*", "ns", "Namespace"))
  }

  it should "name a line whose module no set generates" in {
    IdKeys
      .parse("*\tns\tNamespace\nnosuch\tid\tPageId\n")
      .moduleProblems(Vector(TestModules.sample)) shouldBe
      Vector("nosuch\tid\tPageId: no set generates nosuch")
  }

  it should "name only modules that the repository's sets generate" in {
    IdKeys.load().moduleProblems(allSets) shouldBe empty
  }

  "IdParams" should "read a module line and a `*` line" in {
    val ids = IdParams.parse("*\tpageids\tPageId\nquery+revisions\tstartid\tRevisionId\n")
    ids.kindOf("query", "pageids") shouldBe Some(IdKind.Page)
    ids.kindOf("query+revisions", "startid") shouldBe Some(IdKind.Revision)
    ids.kindOf("query+revisions", "endid") shouldBe None
  }

  it should "refuse an unknown type, a glob in the module, and an unsorted or short line" in {
    val unknown = the[IllegalArgumentException] thrownBy IdParams.parse("*\tpageids\tPageID")
    unknown.getMessage should include("line 1")
    unknown.getMessage should include("PageID")
    val glob = the[IllegalArgumentException] thrownBy IdParams.parse("query+*\tpageid\tPageId")
    glob.getMessage should include("line 1")
    val unsorted = the[IllegalArgumentException] thrownBy
      IdParams.parse("query\tpageids\tPageId\n*\tpageid\tPageId")
    unsorted.getMessage should include("line 2")
    val short = the[IllegalArgumentException] thrownBy IdParams.parse("*\tpageids")
    short.getMessage should include("line 1")
  }

  it should "find a line that matches nothing, a non-integer match and a conflict" in {
    val set = TestModules.sample.copy(
      modules = Vector(
        TestModules.action(
          "query",
          TestModules.param(1, "pageids", "integer"),
          TestModules.param(2, "ids")
        ),
        TestModules.action("move", TestModules.param(1, "fromid", "integer"))
      )
    )
    val nothing = IdParams.parse("*\tnothing\tPageId").problems(Seq(set))
    nothing.size shouldBe 1
    nothing.head should include("*\tnothing\tPageId")
    val text = IdParams.parse("query\tids\tLogId").problems(Seq(set))
    text.size shouldBe 1
    text.head should (include("query") and include("string"))
    val both = IdParams.parse("*\tfromid\tPageId\nmove\tfromid\tPageId").problems(Seq(set))
    both.size shouldBe 1
    both.head should (include("move") and include("fromid"))
    IdParams.parse("*\tpageids\tPageId").problems(Seq(set)) shouldBe empty
  }

  it should "have no problem against every snapshot set" in {
    IdParams.load().problems(allSets) shouldBe empty
  }

  it should "name every id-like integer parameter, or leave it out with a reason" in {
    val ids = IdParams.load()
    val integers = for
      set <- allSets
      module <- set.modules
      param <- module.parameters ++ module.templated
      if param.typeName == "integer"
    yield (module.path, param.name)
    val idLike = integers.filter((_, name) => name.endsWith("id") || name.endsWith("ids"))
    val leftOut = LeftOut.map((path, name, _) => (path, name)).toSet
    idLike.filterNot((path, name) =>
      ids.kindOf(path, name).isDefined || leftOut((path, name))
    ) shouldBe
      empty
    val stale = LeftOut.filterNot((path, name, _) =>
      integers.contains((path, name)) && ids.kindOf(path, name).isEmpty
    )
    stale shouldBe empty
  }

  /** The id-like integer parameters `id-params.tsv` leaves out: (module path, name, reason). Empty
    * since every id-like integer parameter of the sets has its type; a new one gets a line of the
    * file or an entry here with its reason.
    */
  private val LeftOut: Vector[(String, String, String)] = Vector.empty

  /** Every snapshot set of the repository, read from the test classpath. */
  private lazy val allSets: Vector[SnapshotSet] =
    val root = Paths.get(getClass.getResource("/core/set.json").toURI).getParent.getParent
    val directories =
      val stream = Files.list(root)
      try stream.iterator().asScala.toVector
      finally stream.close()
    directories
      .filter(dir => Files.isRegularFile(dir.resolve("manifest.json")))
      .sortBy(_.getFileName.toString)
      .map(Snapshot.read)
