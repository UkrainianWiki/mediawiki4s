package smoke

import java.nio.file.{Files, Path}
import java.time.{Instant, LocalDate, ZoneOffset}

import scala.concurrent.duration.*
import scala.util.{Failure, Try}

import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.apidocs.{ApiDocs, Explain, Snippet, SnippetOptions}
import ua.org.wikimedia.mediawiki4s.cache.AnswerCache
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.cli.mwx.Mwx
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime.given
import ua.org.wikimedia.mediawiki4s.modules.{Info, Move}
import ua.org.wikimedia.mediawiki4s.modules.generated.OpenSearchParams
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpError, DumpSource, Http, TableFile}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, ItemId}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryVersion
import ua.org.wikimedia.mediawiki4s.dumps.pages.{PageDumps, PageFile}
import ua.org.wikimedia.mediawiki4s.dumps.tables.PageTable
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{DumpRead, IndexedDump, ItemDump}
import ua.org.wikimedia.mediawiki4s.pageviews.{Agent, DumpFile, DumpSpan}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.record.Sha1
import ua.org.wikimedia.mediawiki4s.replicas.ToolsDb
import ua.org.wikimedia.mediawiki4s.testkit.{Reply, ScriptedBackend, Step, TestWiki}
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, FileRules, LinkRules, Namespace, NamespaceInfo, PageTitle, SiteInfo, TitleCodec}
import ua.org.wikimedia.mediawiki4s.user.UserName
import ua.org.wikimedia.mediawiki4s.wikibase.WbGetEntities
import ua.org.wikimedia.mediawiki4s.wikimedia.GlobalUserInfo
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.wikitext.{FieldNames, WikiSyntax, Wikitext}
import ua.org.wikimedia.mediawiki4s.wikitext.api.{PageAsked, SavedPage, ServedWiki, WikitextApi}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Expander, ExpansionSite, Limits, PageSource}
import ua.org.wikimedia.mediawiki4s.wikitext.html.{HtmlRenderer, PageRules, ReferenceRules, StyleRules}
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki as JavaWiki
import ua.org.wikimedia.mediawiki4s.wikitext.languagenames.AllLanguageNames
import ua.org.wikimedia.mediawiki4s.wikitext.lua.{LuaLimits, LuaModules}
import ua.org.wikimedia.mediawiki4s.wikitext.math.Formula

/** A class that parameters are read into. */
final case class SmokeSite(id: Int, name: Option[String])

/** A consumer's view of the published artifacts: public API only. */
@main def smoke(): Unit =
  val reply = Reply.json(
    """{"batchcomplete":true,"query":{"pages":[{"pageid":101,"ns":0,"title":"Example page","contentmodel":"wikitext","pagelanguage":"en","touched":"2026-01-01T00:00:00Z","lastrevid":5001,"length":10}]}}"""
  )
  val backend = ScriptedBackend.sync(
    Step.api("action" -> "query", "prop" -> "info", "titles" -> "Example page")(reply)
  )
  val wiki = Wiki(TestWiki.config, backend)
  val rows = wiki.query.titles(Seq(PageTitle("Example page"))).prop(Info()).pages.all
  val revisions = rows.collect { case PageResult.Found(_, _, _, props, _) => props.info.lastrevid }
  require(revisions == Vector(RevisionId(5001)), s"unexpected rows: $revisions")
  backend.assertExhausted()

  // requests built and not run
  val _ = (
    Move(PageTitle("A"), PageTitle("B"), "r"),
    GlobalUserInfo.byName(UserName("ExampleUser")),
    WbGetEntities.byIds(Seq("Q101"))
  )

  // mediawiki4s-model, through core
  require(Sha1.fromHex("0" * 40).map(_.hex) == Some("0" * 40), "Sha1")
  val normalized = TitleCodec(Vector.empty).normalize("example_page").toOption
  require(normalized == Some("Example page"), s"TitleCodec: $normalized")

  // mediawiki4s-apidocs: every set's docs resource is in the published jar
  val docs = ApiDocs()
  require(docs.modules.map(_.set).distinct == ApiDocs.Sets, "ApiDocs: a set without its resource")
  val members = docs.module("query+categorymembers").map(_.className)
  require(members == Some("CategoryMembersParams"), s"ApiDocs: $members")
  val search = OpenSearchParams("Example").toRequest
  require(Explain.refusals(search, docs).isEmpty, "Explain")
  require(Snippet.render(search, docs, SnippetOptions(comments = false)).nonEmpty, "Snippet")

  // mediawiki4s-cli: mwx's help and an offline check, from the published jar, with no wiki
  def mwx(args: String*): (ExitStatus, Vector[String]) =
    val lines = scala.collection.mutable.ArrayBuffer.empty[String]
    val record: String => Unit = line => lines += line: Unit
    val status = Mwx.run(args, Map("MWX_WIKI" -> "example.org"), ScriptedBackend.sync(), record, record)
    (status, lines.toVector)
  val (helpStatus, helpLines) = mwx("--help")
  require(helpStatus == ExitStatus.Ok && helpLines.exists(_.startsWith("usage: mwx")), "mwx --help")
  val (checkStatus, checkLines) = mwx("query", "list=allpages", "--check")
  require(checkStatus == ExitStatus.Ok, s"mwx --check: $checkStatus $checkLines")

  // mediawiki4s-pageviews: the dump files a period needs, offline
  val spans = DumpSpan.covering(java.time.LocalDate.of(2025, 12, 30), java.time.LocalDate.of(2026, 2, 1))
  val names = spans.map(DumpFile(_, Agent.User).name)
  require(names.size == 4 && names(2) == "pageviews-202601-user.bz2", s"pageviews: $names")

  // mediawiki4s-dumps: a table's rows by a chosen column and a wiki's database name, offline
  val dumped =
    """CREATE TABLE `page` (
      |  `page_id` int(8) unsigned NOT NULL AUTO_INCREMENT,
      |  `page_namespace` int(11) NOT NULL DEFAULT 0,
      |  `page_title` varbinary(255) NOT NULL DEFAULT '',
      |  `page_is_redirect` tinyint(1) unsigned NOT NULL DEFAULT 0,
      |  `page_is_new` tinyint(1) unsigned NOT NULL DEFAULT 0,
      |  `page_random` double unsigned NOT NULL DEFAULT 0,
      |  `page_touched` binary(14) NOT NULL,
      |  `page_links_updated` binary(14) DEFAULT NULL,
      |  `page_latest` int(8) unsigned NOT NULL DEFAULT 0,
      |  `page_len` int(8) unsigned NOT NULL DEFAULT 0,
      |  `page_content_model` varbinary(32) DEFAULT NULL,
      |  `page_lang` varbinary(35) DEFAULT NULL,
      |  PRIMARY KEY (`page_id`)
      |) ENGINE=InnoDB DEFAULT CHARSET=binary;
      |INSERT INTO `page` VALUES (101,0,'Example',0,1,0.5,'20261201000000',NULL,5001,20,NULL,NULL);
      |""".stripMargin.getBytes("UTF-8")
  val ids = Vector.newBuilder[PageId]
  val count = TableFile(() => java.io.ByteArrayInputStream(dumped))
    .foreach(PageTable)(PageTable.id)(page => ids += page.id)
  require(ids.result() == Vector(PageId(101)), "dumps: the page's id")
  require(count == 1 && DatabaseDumps.database("uk.wikipedia") == "ukwiki", s"dumps: $count")

  // mediawiki4s-dumps-categories: a graph of rows told by hand, offline
  val builder = CategoryGraph.Builder("uk.wikipedia", java.time.LocalDate.of(2026, 12, 1))
  builder.category(PageId(10), CategoryName("Science"))
  builder.article(PageId(101), PageTitle("Atom"))
  builder.member(PageId(101), CategoryName("Science"))
  builder.item(PageId(101), ItemId(101))
  val graph = builder.result()
  require(graph.categories == 1 && graph.articles == 1, "dumps-categories: the graph")
  require(ItemId.parse("Q101") == Some(ItemId(101)), "dumps-categories: an item's id")

  // mediawiki4s-dumps-history: a version of the edit history files by its name, offline
  val version = HistoryVersion.parse("2026-11")
  val end = Instant.parse("2026-12-01T00:00:00Z")
  require(version.map(_.until) == Some(end), s"dumps-history: $version")

  // mediawiki4s-dumps-pages: a page of a file that is not packed
  val exported = Files.writeString(
    Files.createTempFile("smoke", ".xml"),
    """<mediawiki>
      |  <siteinfo>
      |    <sitename>Example</sitename><dbname>examplewiki</dbname><generator>Example</generator>
      |    <case>first-letter</case><namespaces><namespace key="0" /></namespaces>
      |  </siteinfo>
      |  <page>
      |    <title>Example page</title><ns>0</ns><id>101</id>
      |    <revision>
      |      <id>5001</id><timestamp>2026-01-01T00:00:00Z</timestamp>
      |      <contributor><username>ExampleUser</username><id>1001</id></contributor>
      |      <model>wikitext</model><text>an example</text>
      |    </revision>
      |  </page>
      |</mediawiki>
      |""".stripMargin
  )
  val pageFile = PageFile(exported)
  val texts = pageFile.fold(2)(Vector.empty[String])((found, page) => found :+ page.text, _ ++ _)
  Files.delete(exported)
  require(texts == Vector("an example"), s"dumps-pages: $texts")

  // the same module: the runs of a folder, which has none
  val noDumps = PageDumps(Http(DefaultSyncBackend()), DumpSource.folder(Path.of("no-such-folder")))
  val noRuns = Try(noDumps.runs("uk.wikipedia"))
  require(noRuns == Failure(DumpError.NoFile("no-such-folder")), s"dumps-pages: $noRuns")

  // mediawiki4s-dumps-wikidata: an item of a dump that is not packed
  val itemsFile = Files.writeString(
    Files.createTempDirectory("smoke").resolve("wikidata-20260101-all.json"),
    "[\n{\"type\":\"item\",\"id\":\"Q101\",\"sitelinks\":{\"examplewiki\":{\"site\":\"examplewiki\",\"title\":\"Example page\"}}}\n]\n"
  )
  val itemDump = ItemDump(itemsFile, LocalDate.of(2026, 1, 1))
  val withPage = itemDump.fold(2)(Vector.empty[String])(
    (found, item) => if item.hasPageOn("examplewiki") then found :+ item.id.value else found,
    _ ++ _
  )
  require(withPage == DumpRead(Vector("Q101"), 1, isWhole = true), s"dumps-wikidata: $withPage")

  // the same module: the dump packed with an index, which needs the native code of zstd
  val packed = itemsFile.resolveSibling("wikidata-20260101-all.json.zst")
  val _ = IndexedDump.make(itemsFile, packed, None, 1, _ => ())
  val indexed = IndexedDump.open(packed)
  val withItem = indexed.of("examplewiki").itemsOf(Vector(PageTitle("Example page")))
  indexed.close()
  require(withItem.values.flatten.map(_.value).toVector == Vector("Q101"), s"dumps-wikidata: $withItem")

  // mediawiki4s-replicas: a tool's own database by its name, with nothing opened
  val toolEnv = Map("TOOL_TOOLSDB_USER" -> "s1", "TOOL_TOOLSDB_PASSWORD" -> "p1")
  val tools = ToolsDb.fromEnv(toolEnv, Path.of("no-such-folder"))
  require(tools.databaseName("wlx") == "s1__wlx", "replicas: a database's name")
  require(tools.dataSource("wlx").toString.endsWith("/wlx)"), "replicas: a data source")

  // mediawiki4s-cache: a second read that is not sent
  val answers = AnswerCache(Files.createTempDirectory("smoke"), 1.day)
  val once = ScriptedBackend.sync(
    Step.api("action" -> "query", "prop" -> "info", "titles" -> "Example page")(
      Reply.status(
        200,
        """{"batchcomplete":true,"query":{"pages":[]}}""",
        Seq("Content-Type" -> "application/json")
      )
    )
  )
  val cached = Wiki(TestWiki.config, answers.over(once))
  for _ <- 1 to 2 do
    require(cached.query.titles(Seq(PageTitle("Example page"))).prop(Info()).pages.all.isEmpty)
  once.assertExhausted()

  // mediawiki4s-wikitext: a template's parameter
  val calls = Wikitext
    .parse("{{Box|{{Example_name|a=1}}}}", WikiSyntax.wikimedia(TitleCodec(Vector.empty)))
    .templates("Example name")
  require(calls.flatMap(_.value("a")) == Vector("1"), s"wikitext: $calls")

  // the same module: its code that is compiled here, a parameter and a table's row as a class and a named tuple
  val siteNames = FieldNames("id" -> "a")
  require(calls.map(_.to[SmokeSite](siteNames)) == Vector(Right(SmokeSite(1, None))), "wikitext: to")
  require(calls.map(_.over(SmokeSite(0, Some("b")), siteNames)) == Vector(Right(SmokeSite(1, Some("b")))), "wikitext: over")
  val tableRows = Wikitext
    .parse("{|\n! id !! name\n|-\n| 5 || c\n|}", WikiSyntax.wikimedia(TitleCodec(Vector.empty)))
    .tables.flatMap(_.records).flatten
  require(tableRows.map(_.to[SmokeSite]) == Vector(Right(SmokeSite(5, Some("c")))), "wikitext: a row")
  require(tableRows.map(_.as[(name: String)].map(_.name)) == Vector(Right("c")), "wikitext: as")

  // mediawiki4s-wikitext-java: the same, by the parser for Java
  val forJava = JavaWiki.english().parse("{{Box|{{Example_name|a=1}}}}").templates("Example name")
  require(forJava.get(0).value("a").get == "1", s"wikitext-java: $forJava")

  // mediawiki4s-wikitext-expand: a template filled in
  val example = SiteInfo.General(
    sitename = "Example",
    mainpage = PageTitle("Main Page"),
    base = "https://example.org/wiki/Main_Page",
    generator = "MediaWiki 1.47.0",
    caseRule = NamespaceInfo.Case.FirstLetter,
    lang = "en",
    server = "https://example.org",
    articlepath = "/wiki/$1",
    scriptpath = "/w",
    wikiid = "example",
    maxuploadsize = None,
    minuploadchunksize = 1024,
    miserMode = false,
    timezone = "UTC"
  )
  val modulesOf = NamespaceInfo(Namespace(828), "Module", None, NamespaceInfo.Case.FirstLetter)
  val words = WikiSyntax.wikimedia(TitleCodec(Vector(modulesOf)))
  val site = ExpansionSite(example, words, Map.empty, ZoneOffset.UTC, None, None, ownDigits = true)
  val expanded = Expander(site, PageSource.of(Map.empty))
    .expand(PageTitle("Example page"), "{{#if:a|{{SITENAME}}}}", Instant.EPOCH)
  require(expanded.text == "Example", s"wikitext-expand: ${expanded.problems}")

  // mediawiki4s-wikitext-lua: a module run
  val module = "return { greet = function(frame) return 'Hello, ' .. frame.args[1] end }"
  val modules = PageSource.of(Map(PageTitle("Module:Example") -> module))
  val run = Expander(site, modules, Limits.Default, LuaModules(LuaLimits.Default))
    .expand(PageTitle("Example page"), "{{#invoke:Example|greet|world}}", Instant.EPOCH)
  require(run.text == "Hello, world", s"wikitext-lua: ${run.text}, ${run.problems}")

  // mediawiki4s-wikitext-language-names: a language named in another
  val named = Expander(site, modules, Limits.Default, LuaModules().naming(AllLanguageNames))
    .expand(PageTitle("Example page"), "{{#language:de|fr}}", Instant.EPOCH)
  require(named.text == "allemand", s"wikitext-language-names: ${named.text}, ${named.problems}")

  // mediawiki4s-wikitext-math: a formula written
  val formula = Formula.mathMl("x^2")
  require(formula.exists(_.contains("<msup>")), s"wikitext-math: $formula")

  // mediawiki4s-wikitext-html: a page made
  val files = FileRules(Map.empty, 250, FileRules.LargestDrawing, None)
  val made = HtmlRenderer(site, PageRules(LinkRules.English, ReferenceRules.Default, files, StyleRules.Default), PageSource.of(Map.empty))
    .render(PageTitle("Example page"), "'''a''' {{SITENAME}}", Instant.EPOCH)
  require(made.html.contains("<b>a</b> Example"), s"wikitext-html: ${made.html}")

  // mediawiki4s-wikitext-api: a request answered as MediaWiki's API does
  val known = site
  val served = new ServedWiki:
    def site: ExpansionSite = known
    def rules: PageRules = PageRules(LinkRules.English, ReferenceRules.Default, files, StyleRules.Default)
    def source: PageSource = PageSource.of(Map.empty)
    def saved(page: PageAsked): Option[SavedPage] = None
  val answered = WikitextApi(served, LuaModules(), Limits.Default, () => Instant.EPOCH)
    .answer(Vector("action" -> "expandtemplates", "text" -> "{{SITENAME}}", "prop" -> "wikitext", "formatversion" -> "2"))
  require(answered.json("expandtemplates")("wikitext").str == "Example", s"wikitext-api: ${answered.json}")

  // the effect adapters compile against the published artifacts
  locally:
    import ua.org.wikimedia.mediawiki4s.cats.syntax.{*, given}
  locally:
    import ua.org.wikimedia.mediawiki4s.zio.syntax.{*, given}
  locally:
    import ua.org.wikimedia.mediawiki4s.pekko.syntax.*
  locally:
    import ua.org.wikimedia.mediawiki4s.ox.syntax.*

  println("smoke ok")
