package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.nio.file.Path
import java.time.Instant
import java.time.temporal.ChronoUnit.{DAYS, HOURS, SECONDS}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import java.util.concurrent.{CountDownLatch, CyclicBarrier, TimeUnit}

import scala.concurrent.duration.*

import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{ActivityStep, ReadProgress}
import ua.org.wikimedia.mediawiki4s.bots.{ReadingSite, Site, Sites}
import ua.org.wikimedia.mediawiki4s.cache.{AnswerCache, JsonAnswers}
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary as temporaryFolder
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.session.UserRight
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.TemporaryNames
import ua.org.wikimedia.mediawiki4s.{ApiError, UserAgent}

/** The port over the library, scripted with the exact parameters it sends. */
class LiveReadsSpec extends AnyFlatSpec with Matchers with Eventually:

  private given ApiRuntime[Identity] = VirtualTime[Identity]

  private val Wiki = "en.wikipedia"
  private val From = Instant.parse("2025-03-01T00:00:00Z")
  private val March = Period(From, Instant.parse("2025-04-01T00:00:00Z"))
  private val MarchStart = "2025-03-01T00:00:00Z"
  private val MarchEnd = "2025-03-31T23:59:59Z"
  private val Created = Instant.parse("2025-03-05T10:00:00Z")
  private val User = Actor.Account("ExampleUser")

  private def anonymous(backend: ScriptedBackend[Identity])(site: Site): ReadingSite =
    Sites.reader(None, TestWiki.config.copy(endpoint = site.endpoint), backend)

  private def tool(backend: ScriptedBackend[Identity]): HashtagTool =
    HashtagTool(Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ()))

  /** What `use` reads over the script, and the host each request went to. */
  private def over[A](steps: Step*)(use: LiveReads => A): (A, Vector[String]) =
    val backend = ScriptedBackend.sync(steps*)
    val result = use(LiveReads(anonymous(backend), tool(backend)))
    backend.assertExhausted()
    (result, backend.sent.map(_.uri.stripPrefix("https://").takeWhile(_ != '/')))

  private def wikis[A](steps: Step*)(use: LiveReads => A): A =
    val (result, _) = over(steps*)(use)
    result

  private def wiki[A](steps: Step*)(use: WikiReads => A): A =
    wikis(steps*)(reads => use(reads(Wiki)))

  private def query(params: (String, String)*)(answer: String): Step =
    Step.api(("action" -> "query") +: params*)(Reply.json(answer.stripMargin))

  private def pages(params: (String, String)*)(all: String*): Step =
    query(params*)(s"""{"batchcomplete":true,"query":{"pages":[${all.mkString(",")}]}}""")

  // The fixture's local name of the template namespace is "Шаблон", of the category's "Категорія".
  private val siteinfo = Step.api(
    "action" -> "query",
    "meta" -> "siteinfo",
    "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions"
  )(Reply.fixture("/siteinfo", "site"))

  /** A wiki that calls its user pages `user`, and `{user}in` too, with these interwiki prefixes. */
  private def siteOf(user: String, interwiki: (String, String)*): Step =
    val site = ujson.read(Fixtures.load("/siteinfo", "site"))
    val query = site("query")
    query("namespaces")("2") = ujson.Obj(
      "id" -> 2,
      "case" -> "first-letter",
      "name" -> user,
      "canonical" -> "User",
      "subpages" -> true,
      "content" -> false
    )
    query("namespacealiases") = ujson.Arr(ujson.Obj("id" -> 2, "alias" -> s"${user}in"))
    query("interwikimap") =
      interwiki.map((prefix, url) => ujson.Obj("prefix" -> prefix, "url" -> url))
    Step.api(
      "action" -> "query",
      "meta" -> "siteinfo",
      "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions"
    )(Reply.json(ujson.write(site)))

  "userPages" should "give every name of the namespace, those for a gender too" in {
    wiki(siteOf("Benutzer"))(_.userPages) shouldBe Vector("Benutzer", "User", "Benutzerin")
  }

  "temporaryNames" should "be the wiki's own patterns" in {
    wiki(
      query("meta" -> "siteinfo", "siprop" -> "autocreatetempuser")(
        """{"query":{"autocreatetempuser":{"enabled":true,"matchPatterns":["~2$1"]}}}"""
      )
    )(_.temporaryNames) shouldBe TemporaryNames(Vector("~2$1"))
  }

  // category

  private val categoryRequest =
    Seq("list" -> "categorymembers", "cmtitle" -> "Category:Example", "cmlimit" -> "max")

  "category" should "list every page of every answer, and count the subcategories" in {
    wiki(
      siteinfo,
      query(categoryRequest*)(
        """{"continue":{"cmcontinue":"page|1","continue":"-||"},"query":{"categorymembers":[
          |{"pageid":1,"ns":0,"title":"One"},{"pageid":2,"ns":14,"title":"Category:Two"}]}}"""
      ),
      query((categoryRequest ++ Seq("cmcontinue" -> "page|1", "continue" -> "-||"))*)(
        """{"batchcomplete":true,"query":{"categorymembers":[
          |{"pageid":3,"ns":1,"title":"Talk:Three"},{"pageid":4,"ns":14,"title":"Category:Four"}]}}"""
      )
    )(_.category("Example")) shouldBe CategoryRead(
      Vector(
        PageRef(Namespace.Main, PageTitle("One")),
        PageRef(Namespace.Talk, PageTitle("Talk:Three"))
      ),
      2
    )
  }

  it should "be empty for a category the wiki does not have" in {
    wiki(
      siteinfo,
      query(categoryRequest*)("""{"batchcomplete":true,"query":{"categorymembers":[]}}""")
    )(_.category("Категорія:Example")) shouldBe CategoryRead(Vector.empty, 0)
  }

  it should "pass on an error of the wiki" in {
    an[ApiError] should be thrownBy wiki(
      siteinfo,
      query(categoryRequest*)(
        """{"errors":[{"code":"readapidenied","text":"x","module":"query"}]}"""
      )
    )(_.category("Example"))
  }

  // template

  private val embedded = query(
    "list" -> "embeddedin",
    "eititle" -> "Template:Example",
    "einamespace" -> "0|1",
    "eilimit" -> "max"
  )(
    """{"batchcomplete":true,"query":{"embeddedin":[
      |{"pageid":1,"ns":0,"title":"One"},{"pageid":2,"ns":1,"title":"Talk:Two"},
      |{"pageid":3,"ns":0,"title":"Old","redirect":true}]}}"""
  )

  "template" should "take the title with any prefix of the namespace or none" in {
    wiki(siteinfo, embedded, embedded, embedded) { reads =>
      Vector("Example", "Template:Example", "Шаблон:Example").map(reads.template)
    } shouldBe Vector.fill(3)(
      Vector(
        PageRef(Namespace.Main, PageTitle("One")),
        PageRef(Namespace.Talk, PageTitle("Talk:Two")),
        PageRef(Namespace.Main, PageTitle("Old"))
      )
    )
  }

  it should "keep a prefix of another namespace as part of the name" in {
    wiki(
      siteinfo,
      query(
        "list" -> "embeddedin",
        "eititle" -> "Template:User:Example",
        "einamespace" -> "0|1",
        "eilimit" -> "max"
      )("""{"batchcomplete":true,"query":{"embeddedin":[]}}""")
    )(_.template("User:Example")) shouldBe empty
  }

  // linkedUsers

  private val linksRequest = Seq(
    "prop" -> "links",
    "titles" -> "Project:Example",
    "redirects" -> "",
    "plnamespace" -> "2|3",
    "pllimit" -> "max"
  )

  "linkedUsers" should "give each account linked by its user or talk page once" in {
    wiki(
      query(linksRequest*)(
        """{"continue":{"plcontinue":"1|2|B","continue":"||"},"query":{"pages":[
          |{"pageid":1,"ns":4,"title":"Project:Example","links":[
          |{"ns":2,"title":"User:ExampleUser"},{"ns":2,"title":"User:ExampleUser/Drafts/One"}]}]}}"""
      ),
      query((linksRequest ++ Seq("plcontinue" -> "1|2|B", "continue" -> "||"))*)(
        """{"batchcomplete":true,"query":{"pages":[
          |{"pageid":1,"ns":4,"title":"Project:Example","links":[
          |{"ns":3,"title":"User talk:ExampleUser"},{"ns":3,"title":"User talk:Other User"}]}]}}"""
      )
    )(_.linkedUsers("Project:Example")) shouldBe Vector("ExampleUser", "Other User")
  }

  it should "read the page a redirect leads to" in {
    wiki(
      query(linksRequest*)(
        """{"batchcomplete":true,"query":{
          |"redirects":[{"from":"Project:Example","to":"Project:Moved"}],"pages":[
          |{"pageid":2,"ns":4,"title":"Project:Moved","links":[{"ns":2,"title":"User:ExampleUser"}]}]}}"""
      )
    )(_.linkedUsers("Project:Example")) shouldBe Vector("ExampleUser")
  }

  it should "be empty for a missing page" in {
    wiki(pages(linksRequest*)("""{"ns":4,"title":"Project:Example","missing":true}"""))(
      _.linkedUsers("Project:Example")
    ) shouldBe empty
  }

  // pageText

  private val textRequest = Seq(
    "prop" -> "revisions",
    "titles" -> "Project:Example",
    "redirects" -> "",
    "rvprop" -> "content|ids|timestamp",
    "rvslots" -> "main"
  )

  "pageText" should "give the latest text, its revision and when that was saved" in {
    wiki(
      query(textRequest*)(
        """{"batchcomplete":true,"query":{
          |"redirects":[{"from":"Project:Example","to":"Project:Moved"}],"pages":[
          |{"pageid":2,"ns":4,"title":"Project:Moved","revisions":[
          |{"revid":7001,"parentid":7000,"timestamp":"2025-03-05T10:00:00Z","slots":{"main":
          |{"contentmodel":"wikitext","contentformat":"text/x-wiki","content":"Some text"}}}]}]}}"""
      )
    )(_.pageText("Project:Example")) shouldBe
      Some(PageText(PageId(2), RevisionId(7001), Created, "Some text"))
  }

  it should "give nothing for a missing page" in {
    wiki(pages(textRequest*)("""{"ns":4,"title":"Project:Example","missing":true}"""))(
      _.pageText("Project:Example")
    ) shouldBe None
  }

  it should "give nothing for a page whose text is hidden" in {
    wiki(
      pages(textRequest*)(
        """{"pageid":2,"ns":4,"title":"Project:Example","revisions":[
          |{"revid":7001,"parentid":7000,"timestamp":"2025-03-05T10:00:00Z","slots":{"main":
          |{"texthidden":true}}}]}"""
      )
    )(_.pageText("Project:Example")) shouldBe None
  }

  // works

  private def namespaces(more: String): Step =
    Step.api(
      "action" -> "query",
      "meta" -> "siteinfo",
      "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions"
    )(Reply.json(ujson.write(withNamespaces(more))))

  /** The fixture's answer with the namespaces of ProofreadPage under the wiki's own names. */
  private def withNamespaces(more: String): ujson.Value =
    val answer = ujson.read(Fixtures.load("/siteinfo", "site"))
    ujson.read(s"{$more}").obj.foreach((id, of) => answer("query")("namespaces")(id) = of)
    answer

  private def namespace(id: Int, name: String, canonical: String): String =
    s""""$id":{"id":$id,"case":"first-letter","name":"$name","subpages":true,
       |"canonical":"$canonical","content":false,"nonincludable":false}""".stripMargin

  private val scans =
    namespaces(s"${namespace(250, "Сторінка", "Page")},${namespace(252, "Покажчик", "Index")}")

  /** How the wiki has ProofreadPage set up, which is asked before its page of works. */
  private def proofreadInfo(answer: String): Step =
    query("meta" -> "proofreadinfo", "prpiprop" -> "namespaces|qualitylevels")(answer)

  private val setup = proofreadInfo(
    """{"batchcomplete":true,"query":{
      |"proofreadnamespaces":{"index":{"id":252},"page":{"id":250}},
      |"proofreadqualitylevels":[{"id":0,"category":"Без тексту"}]}}"""
  )

  private val indexLinks = Seq(
    "prop" -> "links",
    "titles" -> "Project:Example",
    "redirects" -> "",
    "plnamespace" -> "252",
    "pllimit" -> "max"
  )

  "works" should "be the index pages linked, by their old and new titles without a prefix" in {
    val linked = "Покажчик:One.djvu|Покажчик:Old.djvu"
    wiki(
      setup,
      pages(indexLinks*)(
        """{"pageid":1,"ns":4,"title":"Project:Example","links":[
          |{"ns":252,"title":"Покажчик:One.djvu"},{"ns":252,"title":"Покажчик:Old.djvu"}]}"""
      ),
      query("titles" -> linked, "redirects" -> "")(
        """{"batchcomplete":true,"query":{
          |"redirects":[{"from":"Покажчик:Old.djvu","to":"Покажчик:New.djvu"}],"pages":[
          |{"pageid":2,"ns":252,"title":"Покажчик:One.djvu"},
          |{"pageid":3,"ns":252,"title":"Покажчик:New.djvu"}]}}"""
      ),
      scans
    )(_.works(Some("Project:Example"))) shouldBe
      Some(WorksRead(Namespace(250), Set("One.djvu", "Old.djvu", "New.djvu")))
  }

  it should "be none for a page without such links, and ask for no page without one" in {
    wiki(setup, pages(indexLinks*)("""{"ns":4,"title":"Project:Example","missing":true}"""))(
      _.works(Some("Project:Example"))
    ) shouldBe Some(WorksRead(Namespace(250), Set.empty))
    wiki(setup)(_.works(None)) shouldBe Some(WorksRead(Namespace(250), Set.empty))
  }

  it should "fail, not read as a wiki without them, when the wiki refuses the question" in {
    val refused = proofreadInfo("""{"errors":[{"code":"readapidenied","text":"x"}]}""")
    an[ApiError] should be thrownBy wiki(refused)(_.works(Some("Project:Example")))
  }

  it should "not be known on a wiki without ProofreadPage, nor the levels from any wiki" in {
    val lacking = proofreadInfo(
      """{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues","text":"x",
        |"data":{"values":["proofreadinfo"]},"module":"query"}]}"""
    )
    wiki(lacking)(_.works(Some("Project:Example"))) shouldBe None
    wiki()(on =>
      on.proofread(WorksRead(Namespace(250), Set.empty), all = true, Set(UserId(1)), March)
    ) shouldBe None
  }

  // pages, begun and creators

  private def info(id: Int, title: String, more: String = ""): String =
    s"""{"pageid":$id,"ns":0,"title":"$title","contentmodel":"wikitext","pagelanguage":"en",
       |"touched":"2026-01-01T00:00:00Z","lastrevid":1,"length":1$more}""".stripMargin

  private def missing(title: String): String = s"""{"ns":0,"title":"$title","missing":true}"""

  private def creationLog(entries: String*): Step = query(
    "list" -> "logevents",
    "letype" -> "create",
    "lenamespace" -> "0",
    "lestart" -> MarchStart,
    "leend" -> MarchEnd,
    "ledir" -> "newer",
    "lelimit" -> "max",
    "leprop" -> "ids|timestamp|user"
  )(s"""{"batchcomplete":true,"query":{"logevents":[${entries.mkString(",")}]}}""")

  private def entry(page: Int, by: String, at: String): String =
    s"""{"logid":${900 + page},"pageid":$page,"logpage":$page,"timestamp":"$at",$by}"""

  private def firstRevision(id: Int)(revision: String): Step = pages(
    "prop" -> "revisions",
    "pageids" -> id.toString,
    "rvprop" -> "timestamp|user",
    "rvdir" -> "newer",
    "rvlimit" -> "1"
  )(s"""{"pageid":$id,"ns":0,"title":"Page $id","revisions":[$revision]}""")

  private def page(id: Int, title: String, redirect: Boolean = false): PageFacts =
    PageFacts(PageId(id), Namespace.Main, PageTitle(title), redirect)

  "pages" should "give the pages that exist, redirects as they are, and count the others" in {
    wiki(
      pages("prop" -> "info", "titles" -> "New|Old|Gone")(
        info(1, "New"),
        info(2, "Old", ""","redirect":true"""),
        missing("Gone")
      )
    )(_.pages(Vector("New", "Old", "Gone").map(PageTitle(_)))) shouldBe
      PagesRead(Vector(page(1, "New"), page(2, "Old", redirect = true)), 1)
  }

  it should "count one page asked by two titles once, found or missing" in {
    wiki(
      query("prop" -> "info", "titles" -> "New|new|Gone|gone|Bad[")(
        s"""{"batchcomplete":true,"query":{
           |"normalized":[{"from":"new","to":"New"},{"from":"gone","to":"Gone"}],
           |"pages":[${missing("Gone")},{"title":"Bad[","invalid":true,"invalidreason":"x"},
           |${info(1, "New")}]}}"""
      )
    )(_.pages(Vector("New", "new", "Gone", "gone", "Bad[").map(PageTitle(_)))) shouldBe
      PagesRead(Vector(page(1, "New")), 2)
  }

  it should "ask nothing for no titles" in {
    wiki()(_.pages(Vector.empty)) shouldBe PagesRead(Vector.empty, 0)
  }

  "pagesById" should "give each page by its title now, and count those that are gone" in {
    wiki(
      pages("prop" -> "info", "pageids" -> "1|2|9")(
        info(1, "Moved"),
        info(2, "User:Example").replace(""""ns":0""", """"ns":2"""),
        """{"pageid":9,"missing":true}"""
      )
    )(_.pagesById(Vector(1, 2, 9, 1).map(PageId(_)))) shouldBe
      PagesRead(Vector(page(1, "Moved"), page(2, "User:Example").copy(ns = Namespace.User)), 1)
  }

  it should "ask for fifty ids at a time, and nothing for none" in {
    val (first, rest) = (1 to 51).toVector.splitAt(50)
    val steps = Vector(first, rest).map(ids =>
      pages("prop" -> "info", "pageids" -> ids.mkString("|"))(ids.map(id => info(id, s"P$id"))*)
    )
    wiki(steps*)(_.pagesById((first ++ rest).map(PageId(_)))).found should have size 51
    wiki()(_.pagesById(Vector.empty)) shouldBe PagesRead(Vector.empty, 0)
  }

  private val New = page(1, "New")

  "begun" should "join the creation log by the page's id, and read the others' first revision" in {
    wiki(
      // The log names the page as it was called when it was made; the join does not need the name.
      creationLog(
        entry(1, """"user":"ExampleUser"""", "2025-03-05T10:00:00Z"),
        entry(7, """"user":"OtherUser"""", "2025-03-06T10:00:00Z"),
        // A page whose entry is hidden from the reader has no id in it.
        """{"logid":950,"actionhidden":true,"timestamp":"2025-03-07T10:00:00Z","user":"OtherUser"}"""
      ),
      firstRevision(2)("""{"timestamp":"2010-01-01T00:00:00Z","user":"192.0.2.1","anon":true}"""),
      firstRevision(3)("""{"timestamp":"2025-03-07T10:00:00Z","userhidden":true}""")
    )(_.begun(Vector(New, page(2, "Old"), page(3, "Bare")), March)) shouldBe Map(
      PageId(1) -> Begun(Created, Some(User)),
      PageId(2) -> Begun(Instant.parse("2010-01-01T00:00:00Z"), Some(Actor.Ip)),
      PageId(3) -> Begun(Instant.parse("2025-03-07T10:00:00Z"), Some(Actor.Hidden))
    )
  }

  it should "read no first revision when the log has every page" in {
    wiki(creationLog(entry(1, """"userhidden":true""", "2025-03-05T10:00:00Z")))(
      _.begun(Vector(New), March)
    ) shouldBe Map(New.id -> Begun(Created, Some(Actor.Hidden)))
  }

  private val ByFirst =
    firstRevision(1)("""{"timestamp":"2025-03-05T10:00:00Z","user":"ExampleUser"}""")

  it should "read the first revisions alone for a period longer than a month" in {
    val long = Period(From, From.plus(32, DAYS))
    wiki(ByFirst)(_.begun(Vector(New), long)) shouldBe Map(New.id -> Begun(Created, Some(User)))
  }

  it should "take 31 days with the hour of a clock change as a month" in {
    val october = Period(From, March.until.plus(1, HOURS))
    val log = creationLog(entry(1, """"user":"ExampleUser"""", "2025-03-05T10:00:00Z"))
    wiki(log.copy(expected = log.expected + ("leend" -> "2025-04-01T00:59:59Z")))(
      _.begun(Vector(New), october)
    ) should have size 1
  }

  private val Deleted = pages(
    "prop" -> "revisions",
    "pageids" -> "1",
    "rvprop" -> "timestamp|user",
    "rvdir" -> "newer",
    "rvlimit" -> "1"
  )("""{"pageid":1,"missing":true}""")

  it should "leave out a page deleted since it was found, and ask nothing for none" in {
    val long = Period(From, From.plus(32, DAYS))
    wiki(Deleted)(_.begun(Vector(New), long)) shouldBe empty
    wiki()(_.begun(Vector.empty, March)) shouldBe empty
  }

  "creators" should "give who made each page's first revision, but of a page that is gone" in {
    wiki(ByFirst)(_.creators(Vector(New))) shouldBe Map(New.id -> User)
    wiki(Deleted)(_.creators(Vector(New))) shouldBe empty
  }

  // edits

  private val historyRequest = Seq(
    "prop" -> "revisions",
    "pageids" -> "1",
    "rvprop" -> "ids|size|tags|timestamp|user",
    "rvstart" -> MarchStart,
    "rvend" -> MarchEnd,
    "rvdir" -> "newer",
    "rvlimit" -> "max"
  )

  private def revision(id: Int, parent: Int, size: Int, by: String, tags: String = ""): String =
    s"""{"revid":$id,"parentid":$parent,"timestamp":"2025-03-05T10:00:0${id % 10}Z",
       |"size":$size,"tags":[$tags],$by}""".stripMargin

  private def history(revisions: String*): String =
    s"""{"pageid":1,"ns":0,"title":"Example article","revisions":[${revisions.mkString(",")}]}"""

  private val ByUser = """"user":"ExampleUser""""

  private def parents(ids: Int*)(revisions: String*): Step =
    query("prop" -> "revisions", "revids" -> ids.mkString("|"), "rvprop" -> "ids|size")(
      s"""{"batchcomplete":true,"query":{"pages":[${history(revisions*)}]}}"""
    )

  private def size(id: Int, bytes: Int): String =
    s"""{"revid":$id,"parentid":1,"size":$bytes}"""

  private def editsOf(reads: WikiReads): Vector[Edit] =
    val article = page(1, "Example article")
    val edits = reads.edits(Vector(article), March)
    edits.keySet shouldBe Set(article.id)
    edits(article.id)

  "edits" should "give each edit's change of size, the first one's against its parent" in {
    wiki(
      query(historyRequest*)(
        s"""{"continue":{"rvcontinue":"x|103","continue":"||"},"query":{"pages":[${history(
            revision(101, 100, 1500, ByUser),
            revision(102, 101, 1400, """"user":"192.0.2.1","anon":true""", """"mw-reverted"""")
          )}]}}"""
      ),
      query((historyRequest ++ Seq("rvcontinue" -> "x|103", "continue" -> "||"))*)(
        s"""{"batchcomplete":true,"query":{"pages":[${history(
            revision(103, 102, 1450, """"user":"~2025-1","temp":true""", """"mw-undo""""),
            revision(104, 103, 1450, """"userhidden":true""")
          )}]}}"""
      ),
      parents(100)(size(100, 1000))
    )(editsOf(_)) shouldBe Vector(
      Edit(User, Created.plusSeconds(1), 500, false, false),
      Edit(Actor.Ip, Created.plusSeconds(2), -100, true, false),
      Edit(Actor.Temporary, Created.plusSeconds(3), 50, false, true),
      Edit(Actor.Hidden, Created.plusSeconds(4), 0, false, false)
    )
  }

  it should "read each page's own history, and nothing for no pages" in {
    val other = historyRequest.map {
      case ("pageids", _) => "pageids" -> "2"
      case param          => param
    }
    wiki(
      pages(historyRequest*)(history(revision(101, 0, 1500, ByUser))),
      pages(other*)("""{"pageid":2,"ns":0,"title":"Other article"}""")
    )(_.edits(Vector(page(1, "Example article"), page(2, "Other article")), March)) shouldBe Map(
      PageId(1) -> Vector(Edit(User, Created.plusSeconds(1), 1500, false, false)),
      PageId(2) -> Vector.empty
    )
    wiki()(_.edits(Vector.empty, March)) shouldBe empty
  }

  it should "tell the edits that restore an earlier text, by each of the wiki's tags" in {
    val tags = Vector("mw-undo", "mw-rollback", "mw-manual-revert", "mw-reverted", "mobile edit")
    val rows = tags.zipWithIndex.map { (tag, at) =>
      revision(102 + at, 101 + at, 1000, ByUser, s""""visualeditor","$tag"""")
    }
    val edits = wiki(
      pages(historyRequest*)(history(revision(101, 0, 1000, ByUser) +: rows*))
    )(editsOf(_))
    edits.map(_.restores) shouldBe Vector(false, true, true, true, false, false)
    edits.map(_.reverted) shouldBe Vector(false, false, false, false, true, false)
  }

  it should "give the edit that made the page its whole size" in {
    wiki(pages(historyRequest*)(history(revision(101, 0, 1500, ByUser))))(
      editsOf(_)
    ).map(_.delta) shouldBe Vector(1500)
  }

  it should "take each change against the edit's own parent, where two histories were merged" in {
    // 102 and 104 are the other page's; by time each stands between edits of this one.
    wiki(
      pages(historyRequest*)(
        history(
          revision(101, 100, 1500, ByUser),
          revision(102, 90, 9000, ByUser),
          revision(103, 101, 1600, ByUser),
          revision(104, 102, 9050, ByUser),
          revision(105, 0, 70, ByUser)
        )
      ),
      parents(100, 90)(size(90, 8000), size(100, 1000))
    )(editsOf(_)).map(_.delta) shouldBe Vector(500, 1000, 100, 50, 70)
  }

  it should "leave a change 0 when its parent is deleted, also in the middle" in {
    wiki(
      pages(historyRequest*)(
        history(
          revision(101, 100, 1500, ByUser),
          revision(102, 101, 1600, ByUser),
          revision(104, 103, 5000, ByUser),
          revision(105, 104, 5010, ByUser)
        )
      ),
      query("prop" -> "revisions", "revids" -> "100|103", "rvprop" -> "ids|size")(
        """{"batchcomplete":true,"query":{"badrevids":{"100":{"revid":100,"missing":true},
          |"103":{"revid":103,"missing":true}}}}"""
      )
    )(editsOf(_)).map(_.delta) shouldBe Vector(0, 100, 0, 10)
  }

  it should "be empty for no edits in the period, and for a missing page" in {
    wiki(pages(historyRequest*)("""{"pageid":1,"ns":0,"title":"Example article"}"""))(
      editsOf(_)
    ) shouldBe empty
    wiki(pages(historyRequest*)("""{"pageid":1,"missing":true}"""))(
      editsOf(_)
    ) shouldBe empty
  }

  it should "take an imported name for an account and an address for none, and hide a hidden one" in {
    val anon = Vector(
      "en>ExampleUser" -> Actor.Account("en>ExampleUser"),
      "Example script" -> Actor.Account("Example script"),
      "192.0.2.xxx" -> Actor.Ip,
      "2001:DB8:0:0:0:0:0:1" -> Actor.Ip
    )
    for (name, actor) <- anon do
      wiki(
        pages(historyRequest*)(history(revision(101, 0, 1, s""""user":"$name","anon":true""")))
      )(editsOf(_)).map(_.actor) shouldBe Vector(actor)
    // A reader with the right to see a hidden name is sent it beside the flag.
    wiki(
      pages(historyRequest*)(history(revision(101, 0, 1, s"""$ByUser,"userhidden":true""")))
    )(editsOf(_)).map(_.actor) shouldBe Vector(Actor.Hidden)
  }

  // the sizes of categories

  "The sizes of categories" should "be asked in one question, each under the title asked" in {
    val answer = query(
      "prop" -> "categoryinfo",
      "titles" -> "Category:Example|Category:example two|Category:Gone"
    )(
      """{"batchcomplete":true,"query":{
        |"normalized":[{"fromencoded":false,"from":"Category:Example","to":"Категорія:Example"},
        |{"fromencoded":false,"from":"Category:example two","to":"Категорія:Example two"},
        |{"fromencoded":false,"from":"Category:Gone","to":"Категорія:Gone"}],
        |"pages":[{"pageid":9,"ns":14,"title":"Категорія:Example two",
        |"categoryinfo":{"size":7,"pages":0,"files":7,"subcats":0,"hidden":false}},
        |{"pageid":8,"ns":14,"title":"Категорія:Example",
        |"categoryinfo":{"size":3,"pages":1,"files":1,"subcats":1,"hidden":false}},
        |{"ns":14,"title":"Категорія:Gone","missing":true}]}}"""
    )
    wiki(siteinfo, answer)(
      _.categorySizes(Vector("Example", "Категорія:example two", "Category:Example", "Gone"))
    ) shouldBe Map(
      "Example" -> CategorySize(3, 1),
      "Category:Example" -> CategorySize(3, 1),
      "Категорія:example two" -> CategorySize(7, 7)
    )
    withClue("nothing is asked for none: ")(wiki()(_.categorySizes(Vector.empty)) shouldBe empty)
  }

  // progress

  /** What a reader that `use` calls told of how far it is, in order. */
  private def heard(steps: Step*)(use: WikiReads => Any): Vector[String] =
    val listener = Listener()
    wikis(steps*)(reads => use(reads.tellingTo(listener)(Wiki))): Unit
    listener.told

  /** Keeps what it is told, in order. */
  private final class Listener extends ReadProgress:
    private val heard = AtomicReference(Vector.empty[String])
    def told: Vector[String] = heard.get
    def more(step: ActivityStep, things: Int): Unit =
      heard.updateAndGet(_ :+ s"${step.id} ${things.toString}"): Unit
    def saved(step: ActivityStep, things: Int): Unit =
      heard.updateAndGet(_ :+ s"${step.id} ${things.toString} saved"): Unit

  "A listener" should "be told each member of a category as it comes" in {
    heard(
      siteinfo,
      query(categoryRequest*)(
        """{"batchcomplete":true,"query":{"categorymembers":[
          |{"pageid":1,"ns":0,"title":"One"},{"pageid":2,"ns":14,"title":"Category:Two"},
          |{"pageid":3,"ns":6,"title":"File:Three.jpg"}]}}"""
      )
    )(_.category("Example")) shouldBe Vector("lists 1", "lists 1", "lists 1")
  }

  it should "be told of a file once all that is asked of it has come" in {
    heard(
      siteinfo,
      pages((("prop" -> "info|imageinfo") +: filesRequest)*)(
        file(1, First),
        file(2, s"$Third,$Second"),
        file(3, First, ""","redirect":true""")
      ),
      fileHistory(2)(s"$Third,$Second,$First")
    )(_.files("Example", false)) shouldBe Vector.fill(3)("files 1")
  }

  it should "be told of each article whose edits or beginning were read" in {
    def begun(id: Int) = pages(
      "prop" -> "revisions",
      "pageids" -> id.toString,
      "rvprop" -> "timestamp|user",
      "rvdir" -> "newer",
      "rvlimit" -> "1"
    )(s"""{"pageid":$id,"ns":0,"title":"One","revisions":[
         |{"timestamp":"2024-03-05T10:00:00Z","user":"ExampleUser"}]}""")
    val year = Period(From, From.plus(365, DAYS))
    val articles =
      Vector(1, 2).map(id => PageFacts(PageId(id), Namespace.Main, PageTitle("One"), false))
    heard(begun(1), begun(2))(_.begun(articles, year)) shouldBe
      Vector.fill(2)("beginnings 1")
    heard(pages(historyRequest*)(history()))(_.edits(articles.take(1), March)) shouldBe
      Vector("edits 1")
  }

  it should "be told of the accounts of each answer" in {
    val names = Vector.tabulate(51)(n => s"ExampleUser$n")
    val (first, rest) = names.splitAt(50)
    heard(users(first.mkString("|"))(), users(rest.mkString("|"))())(_.accounts(names)) shouldBe
      Vector("accounts 50", "accounts 1")
  }

  // files

  private val filesRequest = Seq(
    "generator" -> "categorymembers",
    "gcmtitle" -> "Category:Example",
    "gcmtype" -> "file",
    "gcmlimit" -> "max",
    "iiprop" -> "timestamp|user",
    "iilimit" -> "2"
  )

  private def filePage(id: Int, more: String): String =
    info(id, s"File:Example $id.jpg", more).replace(""""ns":0""", """"ns":6""")

  private def file(id: Int, versions: String, more: String = ""): String =
    filePage(id, s""","imageinfo":[$versions]$more""")

  private def fileHistory(id: Int)(versions: String): Step = pages(
    "prop" -> "imageinfo",
    "titles" -> s"File:Example $id.jpg",
    "iiprop" -> "timestamp|user",
    "iilimit" -> "max"
  )(s"""{"pageid":$id,"ns":6,"title":"File:Example $id.jpg","imageinfo":[$versions]}""")

  private val First = """{"timestamp":"2025-03-05T10:00:00Z","user":"ExampleUser"}"""
  private val Second = """{"timestamp":"2025-03-08T10:00:00Z","user":"OtherUser"}"""
  private val Third = """{"timestamp":"2025-03-09T10:00:00Z","user":"OtherUser"}"""

  "files" should "give the uploader and the time of the first version" in {
    wiki(
      siteinfo,
      query((("prop" -> "info|imageinfo") +: filesRequest)*)(
        s"""{"continue":{"gcmcontinue":"file|2","continue":"gcmcontinue||"},"batchcomplete":true,
           |"query":{"pages":[${file(1, First)},${file(2, s"$Third,$Second")}]}}"""
      ),
      query(
        ("prop" -> "info|imageinfo") +: filesRequest ++:
          Seq("gcmcontinue" -> "file|2", "continue" -> "gcmcontinue||")*
      )(
        // A page in the namespace without a file is none.
        s"""{"batchcomplete":true,"query":{"pages":[
           |${file(3, """{"timestamp":"2025-03-05T10:00:00Z","userhidden":true}""")},
           |${filePage(4, "")}]}}"""
      ),
      fileHistory(2)(s"$Third,$Second,$First")
    )(_.files("Example", false)) shouldBe Vector(
      FileFacts(PageTitle("File:Example 1.jpg"), User, Some(Created), None),
      FileFacts(PageTitle("File:Example 2.jpg"), User, Some(Created), None),
      FileFacts(PageTitle("File:Example 3.jpg"), Actor.Hidden, Some(Created), None)
    )
  }

  it should "keep a file without a date, and date one from its oldest version with a date" in {
    val undated = """{"user":"ExampleUser"}"""
    val hidden = """{"userhidden":true}"""
    wiki(
      siteinfo,
      pages((("prop" -> "info|imageinfo") +: filesRequest)*)(
        file(1, undated),
        file(2, s"$Third,$Second"),
        file(3, s"$hidden,$undated")
      ),
      fileHistory(2)(s"$Third,$Second,$undated"),
      fileHistory(3)(s"$hidden,$undated")
    )(_.files("Example", false)) shouldBe Vector(
      FileFacts(PageTitle("File:Example 1.jpg"), User, None, None),
      FileFacts(
        PageTitle("File:Example 2.jpg"),
        Actor.Account("OtherUser"),
        Some(Instant.parse("2025-03-08T10:00:00Z")),
        None
      ),
      FileFacts(PageTitle("File:Example 3.jpg"), User, None, None)
    )
  }

  it should "leave out a redirect to a file, which shows its target's versions" in {
    wiki(
      siteinfo,
      pages((("prop" -> "info|imageinfo") +: filesRequest)*)(
        file(1, First),
        file(2, s"$Second,$First", ""","redirect":true""")
      )
    )(_.files("Example", false)).map(_.title) shouldBe Vector(PageTitle("File:Example 1.jpg"))
  }

  it should "tell an author on another wiki by what that wiki calls its user pages" in {
    def content(link: String) =
      s""","revisions":[{"slots":{"main":{"contentmodel":"wikitext","contentformat":"text/x-wiki",
         |"content":"{{Information|author=$link}}"}}}]""".stripMargin
    val toGerman = Seq("de" -> "https://de.wikipedia.org/wiki/$1")
    val others = Seq(
      "w" -> "https://en.wikipedia.org/wiki/$1",
      "phab" -> "https://phabricator.wikimedia.org/$1",
      "other" -> "https://example.org/wiki/$1"
    )
    val (files, hosts) = over(
      siteOf("User", others*),
      pages(
        (("prop" -> "info|imageinfo|revisions") +: filesRequest) ++
          Seq("rvprop" -> "content", "rvslots" -> "main")*
      )(
        file(1, First, content("[[:w:de:Benutzerin:exampleUser/Photos|Example]]")),
        file(2, First, content("[[W:User:Author]]")),
        file(3, First, content("[[Benutzer:Author]]")),
        file(4, First, content("[[w:Example Author]] [[phab:User:Author]] [[other:User:Author]]"))
      ),
      siteOf("User", toGerman*),
      siteOf("Benutzer")
    )(_("commons.wikimedia").files("Example", true))
    files.map(_.author) shouldBe Vector(Some("ExampleUser"), Some("Author"), None, None)
    hosts shouldBe Vector(
      "commons.wikimedia.org",
      "commons.wikimedia.org",
      "en.wikipedia.org",
      "de.wikipedia.org"
    )
  }

  it should "give no author for a link to a wiki that only its members read" in {
    val text = """{{Information|author=[[closed:User:Author]] [[User:ExampleUser]]}}"""
    wiki(
      siteOf("User", "closed" -> "https://closed.wikimedia.org/wiki/$1"),
      pages(
        (("prop" -> "info|imageinfo|revisions") +: filesRequest) ++
          Seq("rvprop" -> "content", "rvslots" -> "main")*
      )(
        file(
          1,
          First,
          s""","revisions":[{"slots":{"main":{"contentmodel":"wikitext",
             |"contentformat":"text/x-wiki","content":"$text"}}}]""".stripMargin
        )
      ),
      Step.api(
        "action" -> "query",
        "meta" -> "siteinfo",
        "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions"
      )(Reply.json("""{"errors":[{"code":"readapidenied","text":"No"}]}"""))
    )(_.files("Example", true)).map(_.author) shouldBe Vector(Some("ExampleUser"))
  }

  it should "read the authors only when asked" in {
    def content(text: String) =
      s""","revisions":[{"slots":{"main":{"contentmodel":"wikitext","contentformat":"text/x-wiki",
         |"content":"$text"}}}]""".stripMargin
    wiki(
      siteinfo,
      pages(
        (("prop" -> "info|imageinfo|revisions") +: filesRequest) ++
          Seq("rvprop" -> "content", "rvslots" -> "main")*
      )(
        file(1, First, content("{{Information|author=[[User:Author]]}}")),
        file(2, First, content("{{Information|author=Someone}}")),
        file(3, First, ""","revisions":[{"slots":{"main":{"texthidden":true}}}]""")
      )
    )(_.files("Category:Example", true)).map(_.author) shouldBe Vector(Some("Author"), None, None)
  }

  it should "be empty for a category the wiki does not have" in {
    wiki(
      siteinfo,
      query((("prop" -> "info|imageinfo") +: filesRequest)*)("""{"batchcomplete":true}""")
    )(
      _.files("Example", false)
    ) shouldBe empty
  }

  // accounts

  private def users(names: String)(rows: String*): Step = usersBy("ususers" -> names)(rows*)

  private def usersBy(asked: (String, String))(rows: String*): Step = query(
    "list" -> "users",
    asked,
    "usprop" -> "groups|registration"
  )(s"""{"batchcomplete":true,"query":{"users":[${rows.mkString(",")}]}}""")

  "accounts" should "give the accounts the wiki has, by the names they were asked by" in {
    wiki(
      users("example User|ExampleBot|Nobody|Bad#")(
        """{"name":"Bad#","invalid":true}""",
        """{"userid":1,"name":"Example User","registration":"2025-03-05T10:00:00Z",
          |"groups":["*","user"]}""".stripMargin,
        """{"userid":2,"name":"ExampleBot","registration":null,"groups":["bot","*","user"]}""",
        """{"name":"Nobody","missing":true}"""
      )
    )(_.accounts(Vector("example_User", "ExampleBot", "Nobody", "Bad#"))) shouldBe Map(
      "example_User" -> AccountFacts(UserId(1), "Example User", Some(Created), false),
      "ExampleBot" -> AccountFacts(UserId(2), "ExampleBot", None, true)
    )
  }

  it should "ask for fifty names at a time, and nothing for none" in {
    val names = Vector.tabulate(51)(n => s"ExampleUser$n")
    def row(name: String) = s"""{"userid":1,"name":"$name","registration":null,"groups":[]}"""
    val (first, rest) = names.splitAt(50)
    wiki(
      users(first.mkString("|"))(first.map(row)*),
      users(rest.mkString("|"))(rest.map(row)*)
    )(_.accounts(names)).keySet shouldBe names.toSet
    wiki()(_.accounts(Vector.empty)) shouldBe empty
  }

  "accountsById" should "give the accounts the wiki has, by their ids" in {
    wiki(
      usersBy("ususerids" -> "1|2|9")(
        """{"userid":1,"name":"Example User","registration":"2025-03-05T10:00:00Z",
          |"groups":["*","user"]}""".stripMargin,
        """{"userid":2,"name":"ExampleBot","registration":null,"groups":["bot","*","user"]}""",
        """{"userid":9,"missing":true}"""
      )
    )(_.accountsById(Vector(1, 2, 9, 1).map(UserId(_)))) shouldBe Map(
      UserId(1) -> AccountFacts(UserId(1), "Example User", Some(Created), false),
      UserId(2) -> AccountFacts(UserId(2), "ExampleBot", None, true)
    )
  }

  private def bareUser(id: Int) =
    s"""{"userid":$id,"name":"ExampleUser$id","registration":null,"groups":[]}"""

  it should "ask for fifty ids at a time, and nothing for none" in {
    val (first, rest) = (1 to 51).toVector.splitAt(50)
    val steps =
      Vector(first, rest).map(ids => usersBy("ususerids" -> ids.mkString("|"))(ids.map(bareUser)*))
    wiki(steps*)(_.accountsById((first ++ rest).map(UserId(_)))) should have size 51
    wiki()(_.accountsById(Vector.empty)) shouldBe empty
  }

  /** `use` with the reads of an account with high limits, whose one question names the `asked`; the
    * answer has the accounts 1 to 51.
    */
  private def withHighLimits[A](asked: (String, String))(use: WikiReads => A): A =
    val user = TestSession.user.copy(rights = Set(UserRight.Apihighlimits.wire))
    val step = Step.user(
      "action" -> "query",
      "list" -> "users",
      asked,
      "usprop" -> "groups|registration"
    )(
      Reply.json(
        s"""{"batchcomplete":true,"query":{"users":[${(1 to 51).map(bareUser).mkString(",")}]}}"""
      )
    )
    val backend = ScriptedBackend.sync(TestSession.login(user) :+ step*)
    def open(site: Site) = Sites.reader(
      Some(TestSession.credentials),
      TestWiki.config.copy(endpoint = site.endpoint),
      backend
    )
    val result = use(LiveReads(open, tool(backend))(Wiki))
    backend.assertExhausted()
    result

  it should "ask for as many as the wiki takes from an account with high limits" in {
    val ids = (1 to 51).toVector
    withHighLimits("ususerids" -> ids.mkString("|"))(
      _.accountsById(ids.map(UserId(_)))
    ) should have size 51
  }

  "accounts" should "ask for as many names as an account with high limits may" in {
    val names = Vector.tabulate(51)(n => s"ExampleUser${n + 1}")
    withHighLimits("ususers" -> names.mkString("|"))(_.accounts(names)).keySet shouldBe names.toSet
  }

  // editedIn

  /** The question who of `names` edited in March, and an answer with an edit of each of `by`. */
  private def editors(names: String*)(by: String*)(more: Option[String] = None): Step =
    editorsBy(Step.api, names)(by, more)

  private def editorsBy(
      step: Seq[(String, String)] => Reply => Step,
      names: Seq[String],
      from: Seq[(String, String)] = Seq.empty
  )(by: Seq[String], more: Option[String]): Step =
    val rows = by.map(name => s"""{"userid":1,"user":"$name","timestamp":"2025-03-05T10:00:00Z"}""")
    val next = more.fold("")(at => s""""continue":{"uccontinue":"$at","continue":"-||"},""")
    val asked = Seq(
      "action" -> "query",
      "list" -> "usercontribs",
      "ucuser" -> names.mkString("|"),
      "ucstart" -> MarchStart,
      "ucend" -> MarchEnd,
      "ucdir" -> "newer",
      "uclimit" -> "max",
      "ucprop" -> "timestamp"
    )
    step(asked ++ from)(
      Reply.json(s"""{$next"query":{"usercontribs":[${rows.mkString(",")}]}}""")
    )

  "editedIn" should "settle a group by one answer, between the period's bounds" in {
    wiki(editors("A", "B", "C")("A", "C", "C")())(_.editedIn(Set("A", "B", "C"), March)) shouldBe
      Set("A", "C")
  }

  it should "be nobody when nobody edited, and ask nothing about nobody" in {
    wiki(editors("A", "B")()())(_.editedIn(Set("A", "B"), March)) shouldBe empty
    wiki()(_.editedIn(Set.empty, March)) shouldBe empty
  }

  it should "ask again about those not seen when a heavy editor fills the answer" in {
    wiki(
      editors("A", "B", "C")("A", "A", "A")(Some("x")),
      editors("B", "C")("B", "B", "B")(Some("y")),
      editors("C")("C")()
    )(_.editedIn(Set("A", "B", "C"), March)) shouldBe Set("A", "B", "C")
  }

  it should "ask no more about one alone who fills the answer" in {
    wiki(editors("A")("A", "A")(Some("x")))(_.editedIn(Set("A"), March)) shouldBe Set("A")
  }

  it should "follow an answer that is cut and tells of nobody asked about" in {
    wiki(
      editors("A", "B")()(Some("x")),
      editorsBy(Step.api, Seq("A", "B"), Seq("uccontinue" -> "x", "continue" -> "-||"))(
        Seq("B"),
        None
      )
    )(_.editedIn(Set("A", "B"), March)) shouldBe Set("B")
  }

  it should "ask about fifty at a time" in {
    val (first, rest) = (101 to 151).map(n => s"User $n").splitAt(50)
    wiki(editors(first*)(first.head)(), editors(rest*)(rest*)())(
      _.editedIn((first ++ rest).toSet, March)
    ) shouldBe Set("User 101", "User 151")
  }

  it should "ask about as many as the wiki takes from an account with high limits" in {
    val user = TestSession.user.copy(rights = Set(UserRight.Apihighlimits.wire))
    val names = (101 to 151).map(n => s"User $n")
    val step = editorsBy(Step.user, names)(Seq(names.last), None)
    val backend = ScriptedBackend.sync(TestSession.login(user) :+ step*)
    def open(site: Site) = Sites.reader(
      Some(TestSession.credentials),
      TestWiki.config.copy(endpoint = site.endpoint),
      backend
    )
    LiveReads(open, tool(backend))(Wiki).editedIn(names.toSet, March) shouldBe Set("User 151")
    backend.assertExhausted()
  }

  it should "give a name as it was asked, however the wiki writes it" in {
    wiki(editors("Example user", "Other")("Example user")())(
      _.editedIn(Set("example_user", "Other"), March)
    ) shouldBe Set("example_user")
  }

  it should "not lose the others of a group for a name that the wiki refuses" in {
    def refused(names: String*) = editors(names*)()().copy(reply =
      Reply.json(
        """{"errors":[{"code":"baduser","text":"x","module":"query+usercontribs"}]}"""
      )
    )
    wiki(
      refused("A", "B", "C#D"),
      editors("A")("A")(),
      refused("B", "C#D"),
      editors("B")("B")(),
      refused("C#D")
    )(_.editedIn(Set("A", "B", "C#D"), March)) shouldBe Set("A", "B")
  }

  it should "pass on any other error" in {
    val denied = editors("A", "B")()().copy(reply =
      Reply.json("""{"errors":[{"code":"readapidenied","text":"x","module":"query"}]}""")
    )
    an[ApiError] should be thrownBy wiki(denied)(_.editedIn(Set("A", "B"), March))
  }

  // tagged

  "tagged" should "give the edits whose shown summary has the whole tag, of every answer" in {
    val request = Seq(
      "list" -> "usercontribs",
      "ucuser" -> "ExampleUser",
      "ucstart" -> MarchStart,
      "ucend" -> MarchEnd,
      "ucdir" -> "newer",
      "uclimit" -> "max",
      "ucprop" -> "comment|ids|tags|timestamp|title"
    )
    def row(ns: Int, title: String, summary: String, tags: String*) =
      s"""{"userid":1,"user":"ExampleUser","pageid":${500 + ns},"revid":7,"parentid":6,
         |"ns":$ns,"title":"$title",
         |"timestamp":"2025-03-05T10:00:00Z",$summary,
         |"tags":[${tags.map(tag => s""""$tag"""").mkString(",")}]}"""
    def comment(text: String) = s""""comment":"$text""""
    val first = Vector(
      row(0, "One", comment("#exampleweek")),
      row(0, "Longer", comment("#ExampleWeek2026")),
      row(0, "Hidden", """"commenthidden":true"""),
      row(0, "Shown to few", s"""${comment("#ExampleWeek")},"commenthidden":true""")
    )
    val second = Vector(
      row(1, "Talk:Two", comment("a, #ExampleWeek"), "mw-reverted"),
      row(0, "Three", comment("#ExampleWeek"), "mw-undo")
    )
    wiki(
      query(request*)(
        s"""{"continue":{"uccontinue":"x","continue":"-||"},
           |"query":{"usercontribs":[${first.mkString(",")}]}}"""
      ),
      query((request ++ Seq("uccontinue" -> "x", "continue" -> "-||"))*)(
        s"""{"batchcomplete":true,"query":{"usercontribs":[${second.mkString(",")}]}}"""
      )
    )(_.tagged("ExampleUser", Hashtag.of("#ExampleWeek").get, March)) shouldBe Vector(
      TaggedEdit(
        Some(PageId(500)),
        PageRef(Namespace.Main, PageTitle("One")),
        RevisionId(7),
        Created,
        false,
        false
      ),
      TaggedEdit(
        Some(PageId(501)),
        PageRef(Namespace.Talk, PageTitle("Talk:Two")),
        RevisionId(7),
        Created,
        true,
        false
      ),
      TaggedEdit(
        Some(PageId(500)),
        PageRef(Namespace.Main, PageTitle("Three")),
        RevisionId(7),
        Created,
        false,
        true
      )
    )
  }

  // registeredGlobally

  private def global(answer: String, prop: (String, String)*): Step =
    query(Seq("meta" -> "globaluserinfo", "guiuser" -> "ExampleUser") ++ prop*)(
      s"""{"batchcomplete":true,"query":{"globaluserinfo":{$answer}}}"""
    )

  private def registered(at: Instant): Step =
    global(s""""id":5001,"name":"ExampleUser","home":"enwiki","registration":"${at.toString}"""")

  "registeredGlobally" should "ask Commons for the unified account" in {
    over(registered(Created))(_.registeredGlobally("ExampleUser")) shouldBe
      (Some(Created), Vector("commons.wikimedia.org"))
  }

  it should "give none for no account, and for the time of the read in place of a date" in {
    wikis(global(""""missing":true"""))(_.registeredGlobally("ExampleUser")) shouldBe None
    // CentralAuth writes whole seconds, so its stand-in may be before the read began.
    val now = Instant.now().truncatedTo(SECONDS)
    for standIn <- Vector(now, now.minusSeconds(5), now.plusSeconds(60)) do
      wikis(registered(standIn))(_.registeredGlobally("ExampleUser")) shouldBe None
  }

  it should "keep a date just before the margin of the read's time" in {
    val outside = Instant.now().truncatedTo(SECONDS).minusSeconds(301)
    wikis(registered(outside))(_.registeredGlobally("ExampleUser")) shouldBe Some(outside)
  }

  // editedAnywhereBefore

  private def attached(wiki: String, host: String, edits: Int): String =
    s"""{"wiki":"$wiki","url":"https://$host","id":7,"timestamp":"2020-01-02T03:04:05Z",
       |"method":"login","editcount":$edits,"registration":"2020-01-02T03:04:05Z"}""".stripMargin

  private def merged(accounts: String*): Step =
    global(
      s""""id":5001,"name":"ExampleUser","merged":[${accounts.mkString(",")}]""",
      "guiprop" -> "merged"
    )

  private def olderEdit(rows: String): Step = query(
    "list" -> "usercontribs",
    "ucuser" -> "ExampleUser",
    "ucstart" -> "2025-02-28T23:59:59Z",
    "uclimit" -> "1",
    "ucprop" -> "timestamp"
  )(s"""{"batchcomplete":true,"query":{"usercontribs":[$rows]}}""")

  private val OldEdit = """{"userid":7,"user":"ExampleUser","timestamp":"2021-01-01T00:00:00Z"}"""

  "editedAnywhereBefore" should "ask the wikis the account edited, the busiest first, to the first edit" in {
    over(
      merged(
        attached("dewiki", "de.wikipedia.org", 3),
        attached("frwiki", "fr.wikipedia.org", 0),
        attached("wikidatawiki", "www.wikidata.org", 9),
        attached("commonswiki", "commons.wikimedia.org", 5)
      ),
      olderEdit(""),
      olderEdit(OldEdit)
    )(_.editedAnywhereBefore("ExampleUser", From)) shouldBe
      (Some(true), Vector("commons.wikimedia.org", "www.wikidata.org", "commons.wikimedia.org"))
  }

  it should "be false when no wiki has an earlier edit" in {
    wikis(merged(attached("dewiki", "de.wikipedia.org", 3)), olderEdit(""))(
      _.editedAnywhereBefore("ExampleUser", From)
    ) shouldBe Some(false)
  }

  it should "not be known without a unified account, which a hidden one seems too" in {
    wikis(global(""""missing":true""", "guiprop" -> "merged"))(
      _.editedAnywhereBefore("ExampleUser", From)
    ) shouldBe None
  }

  it should "ask for the last whole second before an instant inside one" in {
    val step = olderEdit("")
    wikis(
      merged(attached("dewiki", "de.wikipedia.org", 3)),
      step.copy(expected = step.expected + ("ucstart" -> "2025-03-01T00:00:00Z"))
    )(_.editedAnywhereBefore("ExampleUser", From.plusMillis(500))) shouldBe Some(false)
  }

  // the wikis' sessions

  "LiveReads" should "open each wiki once, on its first read, also with several threads" in {
    val threads = 8
    val opened = AtomicReference(Vector.empty[String])
    val backend = ScriptedBackend.sync(
      Vector.fill(threads)(
        pages(linksRequest*)("""{"ns":4,"title":"Project:Example","missing":true}""")
      )*
    )
    def open(site: Site) =
      opened.updateAndGet(_ :+ site.id)
      anonymous(backend)(site)
    val reads = LiveReads(open, tool(backend))
    reads(Wiki)
    opened.get shouldBe empty
    val together = CyclicBarrier(threads)
    val running = Vector.fill(threads)(Thread { () =>
      together.await(10, TimeUnit.SECONDS)
      reads(Wiki).linkedUsers("Project:Example"): Unit
    })
    running.foreach(_.start())
    running.foreach(_.join())
    backend.assertExhausted()
    opened.get shouldBe Vector(Wiki)
  }

  it should "use one session for a wiki of the register and of a unified account" in {
    val opened = AtomicReference(Vector.empty[String])
    val backend = ScriptedBackend.sync(
      pages(linksRequest*)("""{"ns":4,"title":"Project:Example","missing":true}"""),
      merged(attached("enwiki", "en.wikipedia.org", 3)),
      olderEdit("")
    )
    def open(site: Site) =
      opened.updateAndGet(_ :+ site.endpoint.toString)
      anonymous(backend)(site)
    val reads = LiveReads(open, tool(backend))
    reads(Wiki).linkedUsers("Project:Example")
    reads.editedAnywhereBefore("ExampleUser", From)
    backend.assertExhausted()
    opened.get shouldBe
      Vector("https://en.wikipedia.org/w/api.php", "https://commons.wikimedia.org/w/api.php")
  }

  it should "try again to open a wiki that failed to open" in {
    val attempts = AtomicReference(0)
    val backend =
      ScriptedBackend.sync(
        pages(linksRequest*)("""{"ns":4,"title":"Project:Example","missing":true}""")
      )
    def open(site: Site) =
      if attempts.updateAndGet(_ + 1) == 1 then throw IllegalStateException("no login")
      anonymous(backend)(site)
    val reads = LiveReads(open, tool(backend))
    an[IllegalStateException] should be thrownBy reads(Wiki).linkedUsers("Project:Example")
    reads(Wiki).linkedUsers("Project:Example") shouldBe empty
    backend.assertExhausted()
  }

  it should "be opened by the other thread that waits when an interrupt ends its opening" in {
    val backend = ScriptedBackend.sync(
      pages(linksRequest*)("""{"ns":4,"title":"Project:Example","missing":true}""")
    )
    val (opening, held) = (CountDownLatch(1), CountDownLatch(1))
    val opened = AtomicInteger()
    def open(site: Site) =
      if opened.incrementAndGet() == 1 then
        opening.countDown()
        held.await()
      anonymous(backend)(site)
    val reads = LiveReads(open, tool(backend))
    val ended = AtomicReference(Map.empty[String, Either[Throwable, Int]])
    def asking(as: String) = Thread.ofVirtual.start { () =>
      val result =
        try Right(reads(Wiki).linkedUsers("Project:Example").size)
        catch case error: Throwable => Left(error)
      ended.updateAndGet(_.updated(as, result)): Unit
    }
    val first = asking("first")
    opening.await(10, TimeUnit.SECONDS) shouldBe true
    val second = asking("second")
    eventually(second.getState shouldBe Thread.State.WAITING)
    first.interrupt()
    first.join()
    second.join()
    opened.get shouldBe 2
    ended.get.view.mapValues(_.left.map(_.getClass)).toMap shouldBe
      Map("first" -> Left(classOf[InterruptedException]), "second" -> Right(0))
  }

  it should "log out of every wiki it opened when closed, once" in {
    val logout = Vector(
      TestSession.csrf(),
      Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}"))
    )
    def read = Step.user(linksRequest :+ ("action" -> "query")*)(
      Reply.json("""{"batchcomplete":true,"query":{"pages":[]}}""")
    )
    val backend = ScriptedBackend.sync(
      (TestSession.login() :+ read) ++ (TestSession.login() :+ read) ++ logout ++ logout*
    )
    def open(site: Site) = Sites.reader(
      Some(TestSession.credentials),
      TestWiki.config.copy(endpoint = site.endpoint),
      backend
    )
    val reads = LiveReads(open, tool(backend))
    reads(Wiki).linkedUsers("Project:Example")
    reads("de.wikipedia").linkedUsers("Project:Example")
    reads.close()
    reads.close()
    backend.assertExhausted()
    backend.sent.takeRight(4).map(_.uri.drop("https://".length).take(2)) shouldBe
      Vector("en", "en", "de", "de")
  }

  // The wikis' answers kept by AnswerCache

  private val DayStart = Instant.parse("2025-04-02T00:00:00Z")

  /** What a run at `now` reads, which sends exactly `steps`; the run keeps the wikis' answers in
    * `raw` and what it read from them in a folder of its own, as one with other
    * [[CachedReads.Versions]] does.
    */
  private def runAt[A](raw: Path, now: Instant)(steps: Step*)(use: CachedReads => A): A =
    liveAt(raw, now)(steps*) { live =>
      temporaryFolder(own => use(CachedReads(live, own, () => now, false)))
    }

  /** As [[runAt]], without what the run reads from the wikis' answers. */
  private def liveAt[A](raw: Path, now: Instant)(steps: Step*)(use: LiveReads => A): A =
    val backend = ScriptedBackend.sync(steps*)
    val answers = AnswerCache(raw, Some(1.day), () => now)
    val json = JsonAnswers(backend)
    def open(site: Site) =
      Sites.reader(
        None,
        TestWiki.config.copy(endpoint = site.endpoint),
        answers.over(json)
      )
    val result = use(LiveReads(open, tool(backend), Some(answers)))
    backend.assertExhausted()
    result

  private val emptyCategory =
    query(categoryRequest*)("""{"batchcomplete":true,"query":{"categorymembers":[]}}""")

  "A kept answer of a wiki" should "be read anew into another form without a request, at its age" in
    temporaryFolder { raw =>
      def read(reads: CachedReads) = (reads(Wiki).category("Example"), reads.oldestRead)
      val first = runAt(raw, DayStart)(siteinfo, emptyCategory)(read)
      first shouldBe (CategoryRead(Vector.empty, 0), Some(DayStart))
      runAt(raw, DayStart.plus(23, HOURS))()(read) shouldBe first
      val later = DayStart.plus(24, HOURS)
      runAt(raw, later)(siteinfo, emptyCategory)(read) shouldBe (first(0), Some(later))
    }

  it should "not make what is read with it older when it tells only of the site" in temporaryFolder {
    raw =>
      runAt(raw, DayStart)(siteinfo, emptyCategory)(_(Wiki).category("Example"))
      val later = DayStart.plus(1, HOURS)
      val other =
        Seq("list" -> "categorymembers", "cmtitle" -> "Category:Other", "cmlimit" -> "max")
      runAt(raw, later)(
        query(other*)("""{"batchcomplete":true,"query":{"categorymembers":[]}}""")
      ) { reads =>
        reads(Wiki).category("Other")
        reads.oldestRead
      } shouldBe Some(later)
  }

  it should "not make an answer older when it tells how the wiki names its accounts" in
    temporaryFolder { raw =>
      val asked = query("meta" -> "siteinfo", "siprop" -> "autocreatetempuser")(
        """{"query":{"autocreatetempuser":{"enabled":true,"matchPatterns":["~2$1"]}}}"""
      )
      runAt(raw, DayStart)(asked)(_(Wiki).temporaryNames)
      runAt(raw, DayStart.plus(1, HOURS))() { reads =>
        reads(Wiki).temporaryNames
        reads.oldestRead
      } shouldBe None
    }

  it should "be told to a listener as saved, whatever it is an answer about" in temporaryFolder {
    raw =>
      val year = Period(From, From.plus(365, DAYS))
      def told(steps: Step*)(use: WikiReads => Any): Vector[String] =
        val listener = Listener()
        liveAt(raw, DayStart)(steps*)(reads => use(reads.tellingTo(listener)(Wiki))): Unit
        listener.told
      def everyKind(steps: Step*)(kinds: (WikiReads => Any)*): Unit =
        val first = told(steps*)(reads => kinds.foreach(_(reads)))
        first should not be empty
        told()(reads => kinds.foreach(_(reads))) shouldBe first.map(line => s"$line saved")
      everyKind(
        siteinfo,
        query(categoryRequest*)(
          """{"batchcomplete":true,"query":{"categorymembers":[
            |{"pageid":1,"ns":0,"title":"One"},{"pageid":2,"ns":0,"title":"Two"}]}}"""
        ),
        pages((("prop" -> "info|imageinfo") +: filesRequest)*)(
          file(1, First),
          file(2, s"$Third,$Second"),
          file(3, First, ""","redirect":true""")
        ),
        fileHistory(2)(s"$Third,$Second,$First"),
        ByFirst,
        pages(historyRequest*)(history()),
        users("ExampleUser")()
      )(
        _.category("Example"),
        _.files("Example", false),
        _.begun(Vector(New), year),
        _.edits(Vector(New), March),
        _.accounts(Vector("ExampleUser"))
      )
  }

  it should "be told as saved only where it is one, when others are asked anew" in
    temporaryFolder { raw =>
      val more = """{"continue":{"cmcontinue":"page|2","continue":"-||"},"""
      val first = query(categoryRequest*)(
        more + """"query":{"categorymembers":[{"pageid":1,"ns":0,"title":"One"}]}}"""
      )
      val next = query((categoryRequest ++ Seq("cmcontinue" -> "page|2", "continue" -> "-||"))*)
      val failed = next("""{"errors":[{"code":"internal_api_error","text":"No"}]}""")
      an[ApiError] should be thrownBy
        runAt(raw, DayStart)(siteinfo, first, failed)(_(Wiki).category("Example"))
      val listener = Listener()
      liveAt(raw, DayStart)(
        next("""{"batchcomplete":true,"query":{"categorymembers":[
               |{"pageid":2,"ns":0,"title":"Two"}]}}""")
      )(_.tellingTo(listener)(Wiki).category("Example"))
      listener.told shouldBe Vector("lists 1 saved", "lists 1")
    }

  it should "tell of an article begun in the log when the log was saved" in temporaryFolder { raw =>
    val log = creationLog(entry(1, """"user":"ExampleUser"""", "2025-03-05T10:00:00Z"))
    def told(steps: Step*) =
      val listener = Listener()
      liveAt(raw, DayStart)(steps*)(_.tellingTo(listener)(Wiki).begun(Vector(New), March)): Unit
      listener.told
    told(log) shouldBe Vector("beginnings 1")
    told() shouldBe Vector("beginnings 1 saved")
  }

  it should "not give the time of its request in place of a date" in temporaryFolder { raw =>
    def read(reads: CachedReads) = reads.registeredGlobally("ExampleUser")
    runAt(raw, DayStart)(registered(DayStart.plusSeconds(1)))(read)
    runAt(raw, DayStart.plus(5, HOURS))()(read) shouldBe None
  }

  // sourceChanges

  private def texts(ids: String)(pages: String*): Step =
    query(
      "prop" -> "revisions",
      "revids" -> ids,
      "rvprop" -> "content|ids|timestamp",
      "rvslots" -> "main"
    )(s"""{"batchcomplete":true,"query":{"pages":[${pages.mkString(",")}]}}""")

  private def withTexts(id: Int)(revisions: String*): String =
    s"""{"pageid":$id,"ns":0,"title":"Page $id","revisions":[${revisions.mkString(",")}]}"""

  private def text(id: Int, parent: Int, slot: String): String =
    s"""{"revid":$id,"parentid":$parent,"timestamp":"2025-03-05T10:00:00Z",
       |"slots":{"main":{$slot}}}""".stripMargin

  private def content(of: String): String =
    s""""contentmodel":"wikitext","contentformat":"text/x-wiki","content":"$of""""

  "sourceChanges" should "compare the text of each edit with that before it" in {
    val book = "Text.<ref>Example, A. A book. 2020.</ref>"
    wiki(
      texts("11|21|31|41")(
        withTexts(1)(text(11, 10, content(book))),
        withTexts(2)(text(21, 0, content(book))),
        withTexts(3)(text(31, 30, content(book))),
        withTexts(4)(text(41, 40, """"texthidden":true"""))
      ),
      texts("10|30|40")(
        withTexts(1)(text(10, 9, content("Text."))),
        withTexts(3)(text(30, 29, """"texthidden":true""")),
        withTexts(4)(text(40, 39, content("Text.")))
      )
    )(_.sourceChanges(Vector(11, 21, 31, 41).map(RevisionId(_)))) shouldBe Map(
      RevisionId(11) -> SourceChange(begins = false, added = 1, cites = true, links = false),
      RevisionId(21) -> SourceChange(begins = true, added = 1, cites = true, links = false)
    )
  }

  it should "compare several edits of one page, over two answers, and leave out a deleted one" in {
    val first = "Text.<ref>Example, A. A book. 2020.</ref>"
    val second = s"$first<ref>Example, B. Another. 2021.</ref>"
    val asked = Vector(
      "prop" -> "revisions",
      "revids" -> "11|12|99",
      "rvprop" -> "content|ids|timestamp",
      "rvslots" -> "main"
    )
    wiki(
      query(asked*)(s"""{"continue":{"rvcontinue":"12","continue":"||"},
        |"query":{"badrevids":{"99":{"revid":99,"missing":true}},
        |"pages":[${withTexts(1)(text(11, 10, content(first)))}]}}"""),
      query((asked ++ Vector("rvcontinue" -> "12", "continue" -> "||"))*)(
        s"""{"batchcomplete":true,"query":{"badrevids":{"99":{"revid":99,"missing":true}},
        |"pages":[${withTexts(1)(text(12, 11, content(second)))}]}}"""
      ),
      texts("10|11")(
        withTexts(1)(text(10, 9, content("Text.")), text(11, 10, content(first)))
      )
    )(_.sourceChanges(Vector(11, 12, 99).map(RevisionId(_)))) shouldBe Map(
      RevisionId(11) -> SourceChange(begins = false, added = 1, cites = true, links = false),
      RevisionId(12) -> SourceChange(begins = false, added = 1, cites = true, links = false)
    )
  }

  it should "ask nothing for no edit" in {
    wiki()(_.sourceChanges(Vector.empty)) shouldBe empty
  }
