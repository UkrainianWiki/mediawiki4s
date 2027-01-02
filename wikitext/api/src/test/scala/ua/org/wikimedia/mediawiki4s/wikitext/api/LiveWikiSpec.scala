package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.{Duration, Instant}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.RetryPolicy
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle, SiteInfo, TitleText}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*

class LiveWikiSpec extends AnyFlatSpec with Matchers:

  import LiveWikiSpec.*

  "A live wiki" should "ask for the templates of a page in one request" in:
    val asked = Asked(
      templatesOf("Example")(page(101, 10, "Template:A", "a"), page(102, 10, "Template:B", "b")),
      NothingUsed
    )
    asked.live.expect(PageTitle("Example"), Vector(PageTitle("Template:A")))
    asked.live.source.pages(Vector(PageTitle("Template:A"))) shouldBe
      Map(PageTitle("Template:A") -> PageAnswer.Found("a", Some(RevisionId(7101))))
    asked.live.source.pages(Vector(PageTitle("Template:B"))).keySet shouldBe
      Set(PageTitle("Template:B"))
    asked.isWhole()

  it should "ask together for the calls that the saved page does not have, and what they need" in:
    val asked = Asked(
      templatesOf("Example")(page(101, 10, "Template:A", "a")),
      textsOf("Template:B")(page(102, 10, "Template:B", "{{C}}")),
      templatesOf("Template:B")(page(103, 10, "Template:C", "c")),
      NothingUsed
    )
    asked.live.expect(PageTitle("Example"), Vector("Template:A", "Template:B").map(PageTitle(_)))
    val names = Vector("Template:A", "Template:B", "Template:C").map(PageTitle(_))
    asked.live.source.pages(names).keySet shouldBe names.toSet
    asked.isWhole()

  it should "fail for no template that may not be needed" in:
    val asked = Asked(
      templatesOfNothing("Example"),
      NothingUsed
    )
    asked.live.expect(PageTitle("Example"), Vector(PageTitle("Template:A")))
    asked.isWhole()

  private def callsOf(called: String*) =
    Vector(PageTitle("Page:A/1") -> called.map(PageTitle(_)).toVector)

  it should "ask for what scans call, and by name for what it does not have among it" in:
    val asked = Asked(
      templatesOf("Page:A/1")(page(101, 10, "Template:A", "a")),
      textsOf("Template:B")(page(102, 10, "Template:B", "{{C}}")),
      templatesOf("Template:B")(page(103, 10, "Template:C", "c"))
    )
    asked.live.source.expectCalled(callsOf("Template:A", "Template:B"))
    asked.live.source.expectCalled(callsOf("Template:B", "Template:C"))
    asked.isWhole()

  it should "fail for no template of a scan that may not be needed" in:
    val asked = Asked(templatesOfNothing("Page:A/1"))
    asked.live.source.expectCalled(callsOf("Template:A"))
    asked.isWhole()

  it should "ask again after the time is over" in:
    val asked = Asked(
      textsOf("Template:A")(page(101, 10, "Template:A", "old")),
      textsOf("Template:A")(page(101, 10, "Template:A", "new"))
    )
    def text = asked.live.source.pages(Vector(PageTitle("Template:A"))).values.head
    text shouldBe PageAnswer.Found("old", Some(RevisionId(7101)))
    asked.now = Start.plus(LiveWiki.KeptFor).minusSeconds(1)
    text shouldBe PageAnswer.Found("old", Some(RevisionId(7101)))
    asked.now = Start.plus(LiveWiki.KeptFor)
    text shouldBe PageAnswer.Found("new", Some(RevisionId(7101)))
    asked.isWhole()

  it should "tell the model of a page with its text, for no request more" in:
    val asked = Asked(
      textsOf("Example data")(
        page(101, 0, "Example data", "a").replace("wikitext", "json")
      )
    )
    val title = PageTitle("Example data")
    asked.live.source.pages(Vector(title)).keySet shouldBe Set(title)
    asked.live.source.models(Vector(title)) shouldBe Map(title -> "json")
    asked.isWhole()

  it should "tell a missing page and one whose text it may not read apart" in:
    val asked = Asked(
      textsOf("Template:None", "Template:Hidden")(
        """{"ns":10,"title":"Template:None","missing":true}""",
        """{"pageid":102,"ns":10,"title":"Template:Hidden","revisions":[{"revid":7102,"parentid":0,
          |"timestamp":"2025-07-03T21:30:05Z","user":"ExampleUser","slots":{"main":{"texthidden":true}}}]}""".stripMargin
      )
    )
    asked.live.source.pages(Vector("Template:None", "Template:Hidden").map(PageTitle(_))) shouldBe
      Map(PageTitle("Template:None") -> PageAnswer.Missing)
    asked.isWhole()

  it should "tell from one answer what a page is, whether it is there, its number and its size" in:
    val asked = Asked(
      Step.api(
        "action" -> "query",
        "prop" -> "info",
        "inprop" -> "linkclasses",
        "titles" -> "A|B|File:C.jpg"
      )(
        pages(
          known(101, "A", """"redirect":true"""),
          """{"ns":0,"title":"B","missing":true}""",
          """{"ns":6,"title":"File:C.jpg","missing":true,"known":true}"""
        )
      )
    )
    val names = Vector("A", "B", "File:C.jpg").map(PageTitle(_))
    asked.live.source.linked(names) shouldBe
      names.zip(Vector(LinkedPage.Redirect, LinkedPage.Missing, LinkedPage.Page)).toMap
    asked.live.source.exist(names) shouldBe names.zip(Vector(true, false, false)).toMap
    asked.live.source.ids(names) shouldBe Map(PageTitle("A") -> PageId(101))
    asked.live.source.sizes(names) shouldBe names.zip(Vector(1L, 0L, 0L)).toMap
    asked.isWhole()

  it should "ask for no page whose text it has whether it is there or how large" in:
    val asked = Asked(
      textsOf("Template:A", "Template:None")(
        page(101, 10, "Template:A", "a"),
        """{"ns":10,"title":"Template:None","missing":true}"""
      )
    )
    val names = Vector("Template:A", "Template:None").map(PageTitle(_))
    asked.live.source.pages(names): Unit
    asked.live.source.exist(names) shouldBe names.zip(Vector(true, false)).toMap
    asked.live.source.sizes(names) shouldBe names.zip(Vector(1L, 0L)).toMap
    asked.isWhole()

  private val many = Vector.tabulate(101)(number => PageTitle(s"L$number"))

  private def askedOne(title: String)(reply: Reply) =
    Step.api("action" -> "query", "prop" -> "info", "inprop" -> "linkclasses", "titles" -> title)(
      reply
    )

  private def linksOf(title: String)(reply: Reply) =
    Step.api(
      "action" -> "query",
      "generator" -> "links",
      "gpllimit" -> "max",
      "titles" -> title,
      "prop" -> "info",
      "inprop" -> "linkclasses"
    )(reply)

  it should "ask for the many links of a page as the wiki has them, then for those left" in:
    val saved = many.init.zipWithIndex.map((title, at) => known(200 + at, title.value, "\"ns\":0"))
    val asked = Asked(
      linksOf("Example")(pages(saved*)),
      askedOne("L100")(pages("""{"ns":0,"title":"L100","missing":true}"""))
    )
    def found = asked.live.source.linkedFrom(PageTitle("Example"), many)
    found shouldBe many.map(_ -> LinkedPage.Page).toMap.updated(many.last, LinkedPage.Missing)
    found.size shouldBe many.size
    asked.isWhole()

  it should "ask for few links by their names" in:
    val asked = Asked(askedOne("L0")(pages(known(200, "L0", "\"ns\":0"))))
    asked.live.source.linkedFrom(PageTitle("Example"), many.take(1)) shouldBe
      Map(many.head -> LinkedPage.Page)
    asked.isWhole()

  it should "ask by the names when the wiki does not give the links of a page" in:
    val failure = Reply.json("""{"errors":[{"code":"internal_api_error_Example"}]}""")
    val asked = Asked(
      linksOf("Example")(failure) +: many
        .map(_.value)
        .grouped(50)
        .map(some =>
          askedOne(some.mkString("|"))(
            pages(some.map(title => s"""{"ns":0,"title":"$title","missing":true}""")*)
          )
        )
        .toVector*
    )
    asked.live.source.linkedFrom(PageTitle("Example"), many).values.toSet shouldBe
      Set(LinkedPage.Missing)
    asked.isWhole()

  it should "tell of files by the name asked, also when it leads to another" in:
    val asked = Asked(
      Step.api(
        "action" -> "query",
        "prop" -> "imageinfo",
        "titles" -> "File:Old.jpg|File:None.jpg",
        "iiprop" -> "canonicaltitle|mime|size"
      )(
        pages(
          """{"pageid":101,"ns":6,"title":"File:Old.jpg","imagerepository":"local","imageinfo":[
            |{"canonicaltitle":"File:New.jpg","width":172,"height":178,"size":9022,
            |"mime":"image/jpeg"}]}""".stripMargin,
          """{"ns":6,"title":"File:None.jpg","missing":true,"imagerepository":""}"""
        )
      )
    )
    val names = Vector(FileName("Old.jpg"), FileName("None.jpg"))
    val found = asked.live.source.files(names)
    found(FileName("None.jpg")) shouldBe FileAnswer.Missing
    found(FileName("Old.jpg")) match
      case FileAnswer.Found(facts) => facts.name shouldBe FileName("New.jpg")
      case other                   => fail(other.toString)
    asked.live.source.filesExist(names) shouldBe names.zip(Vector(true, false)).toMap
    asked.isWhole()

  it should "read the tables of Commons there" in:
    val commons = ScriptedBackend.sync(
      textsOf("Data:Example/A.tab")(page(101, 486, "Data:Example/A.tab", "{}"))
    )
    val asked = Asked.withCommons(commons)()
    val title = TitleText("Example/A.tab")
    asked.live.source.data(Vector(title)) shouldBe
      Map(title -> PageAnswer.Found("{}", Some(RevisionId(7101))))
    commons.assertExhausted()

  it should "find a table whose name Commons writes otherwise" in:
    val normalized = Reply.json(
      """{"batchcomplete":true,"query":{"normalized":[{"fromencoded":false,
        |"from":"Data:example.tab","to":"Data:Example.tab"}],"pages":[""".stripMargin +
        page(101, 486, "Data:Example.tab", "{}") + "]}}"
    )
    val step = Step.api(
      ("action" -> "query") +: ("titles" -> "Data:example.tab") +: Texts*
    )(normalized)
    val title = TitleText("example.tab")
    Asked.withCommons(ScriptedBackend.sync(step))().live.source.data(Vector(title)) shouldBe
      Map(title -> PageAnswer.Found("{}", Some(RevisionId(7101))))

  private def messagesOf(keys: String)(all: String*) =
    Step.api("action" -> "query", "meta" -> "allmessages", "ammessages" -> keys)(
      Reply.json(s"""{"batchcomplete":true,"query":{"allmessages":[${all.mkString(",")}]}}""")
    )

  it should "ask once for the messages that a page needs, also when they are not there" in:
    val found = """{"name":"zz-one","normalizedname":"zz-one","content":"a $1"}"""
    val missing = """{"name":"zz-two","normalizedname":"zz-two","missing":true}"""
    val asked = Asked(
      messagesOf("zz-one|zz-two|zz-three")(found, missing),
      messagesOf("zz-one")(found)
    )
    val keys = Vector("zz-one", "zz-two", "zz-three")
    val told = Map("zz-one" -> MessageAnswer.Found("a $1"), "zz-two" -> MessageAnswer.Missing)
    asked.live.source.messages(keys) shouldBe told
    asked.live.source.messages(keys) shouldBe told
    asked.now = Start.plus(LiveWiki.KeptFor)
    asked.live.source.messages(keys.take(1)).keySet shouldBe Set("zz-one")
    asked.isWhole()

  it should "ask for a message by any key that a page may name, and never for all" in:
    val asked = Asked(
      messagesOf("\u001fzz|a\u001f../zz\u001fzz\na\u001fzz&amtitle=b")(
        """{"name":"zz|a","missing":true}"""
      )
    )
    val long = "z" * 300
    val keys = Vector("*", "zz|a", long, "../zz", "zz\na", "zz&amtitle=b", "zz\u001f*")
    asked.live.source.messages(keys) shouldBe
      Map("zz|a" -> MessageAnswer.Missing, long -> MessageAnswer.Missing)
    asked.isWhole()

  it should "ask for no more messages at once than anybody may" in:
    val keys = Vector.tabulate(51)(number => s"zz-$number")
    val asked = Asked(
      keys
        .grouped(50)
        .toVector
        .map(some =>
          messagesOf(some.mkString("|"))(some.map(key => s"""{"name":"$key","missing":true}""")*)
        )*
    )
    asked.live.source.messages(keys).size shouldBe 51
    asked.isWhole()

  it should "take a usual message for missing only when the wiki said so" in:
    val missing = Vector("toc", "editsection")
    val usual = WikitextApi.MessageKeys.grouped(50).toVector
    val asked = Asked(
      (usual.map(some =>
        messagesOf(some.mkString("|"))(
          some.filter(_ == "toc").map(key => s"""{"name":"$key","missing":true}""")*
        )
      ) :+ messagesOf("editsection")("""{"name":"editsection","content":"edit"}"""))*
    )
    asked.live.source.messages(missing) shouldBe
      Map("toc" -> MessageAnswer.Missing, "editsection" -> MessageAnswer.Found("edit"))
    asked.isWhole()

  it should "tell of a message in another language as the wiki does" in:
    val asked = Asked(
      messagesOf("sunday/de|zz/de")(
        """{"name":"sunday/de","content":"Sonntag"}""",
        """{"name":"zz/de","missing":true}"""
      )
    )
    asked.live.source.messages(Vector("sunday/de", "zz/de")) shouldBe
      Map("sunday/de" -> MessageAnswer.Found("Sonntag"), "zz/de" -> MessageAnswer.Missing)
    asked.isWhole()

  it should "not know the messages for which the wiki gives an error, and ask again" in:
    val asked = Asked(
      Step.api("action" -> "query", "meta" -> "allmessages", "ammessages" -> "zz")(
        Reply.json("""{"errors":[{"code":"internal_api_error_Example"}]}""")
      ),
      messagesOf("zz")("""{"name":"zz","missing":true}""")
    )
    asked.live.source.messages(Vector("zz")) shouldBe empty
    asked.live.source.messages(Vector("zz")).keySet shouldBe Set("zz")
    asked.isWhole()

  it should "ask for a page itself anew each time" in:
    val step = textsOf("Example")(page(101, 0, "Example", "text"))
    val asked = Asked(step, step)
    val expected =
      SavedPage(
        PageId(101),
        RevisionId(7101),
        PageTitle("Example"),
        "wikitext",
        "text",
        made = Some(Made)
      )
    asked.live.saved(PageAsked.Title(PageTitle("Example"))) shouldBe Some(expected)
    asked.live.saved(PageAsked.Title(PageTitle("Example"))) shouldBe Some(expected)
    asked.isWhole()

  it should "tell of a revision whether it is the newest of its page" in:
    for (latest, isNewest) <- Vector(7101 -> true, 7102 -> false) do
      val about = known(101, "Example", "\"redirect\":false").replace("7001", s"$latest")
      val both = about.dropRight(1) + "," + "\"revisions\":" +
        page(101, 0, "Example", "text").dropWhile(_ != '[')
      val asked = Asked(
        Step.api(
          (("action" -> "query") +: ("revids" -> "7101") +: Texts.drop(1)) :+
            ("prop" -> "revisions|info")*
        )(pages(both))
      )
      asked.live.saved(PageAsked.Revision(RevisionId(7101))).map(_.isNewest) shouldBe
        Some(isNewest)
      asked.isWhole()

  it should "show a module the text of a page that a request named, not an older one" in:
    val asked = Asked(
      textsOf("Example")(page(101, 0, "Example", "old")),
      textsOf("Example")(page(101, 0, "Example", "new"))
    )
    val title = PageTitle("Example")
    asked.live.source.pages(Vector(title)): Unit
    asked.live.saved(PageAsked.Title(title)): Unit
    asked.live.source.pages(Vector(title)) shouldBe
      Map(title -> PageAnswer.Found("new", Some(RevisionId(7101))))
    asked.isWhole()

  it should "tell when a page was saved and by whom together with its text" in:
    val asked = Asked(
      textsOf("Example|None")(
        page(101, 0, "Example", "text").replace("\"user\":\"ExampleUser\"", "\"userhidden\":true"),
        """{"ns":0,"title":"None","missing":true}"""
      )
    )
    val names = Vector(PageTitle("Example"), PageTitle("None"))
    asked.live.source.pages(names).keySet shouldBe names.toSet
    asked.live.source.revisions(names) shouldBe Map(names.head -> Made.copy(user = None))
    asked.live.source.exist(names) shouldBe Map(names.head -> true, names.last -> false)
    asked.isWhole()

  it should "tell the protections of a page, but not those that it has from another" in:
    val asked = Asked(
      protectionOf("Example")(
        known(
          101,
          "Example",
          """"redirect":false,"protection":[{"type":"edit","level":"sysop","expiry":"infinity"},
            |{"type":"move","level":"autoconfirmed","expiry":"2099-01-02T03:04:05Z"},
            |{"type":"edit","level":"sysop","expiry":"infinity","source":"Other"}],
            |"restrictiontypes":["edit","move"]""".stripMargin
        )
      )
    )
    val name = PageTitle("Example")
    val expected = Vector(
      OwnProtection("edit", "sysop", None),
      OwnProtection("move", "autoconfirmed", Some(Instant.parse("2099-01-02T03:04:05Z")))
    )
    asked.live.source.protections(Vector(name)) shouldBe Map(name -> expected)
    asked.live.source.protections(Vector(name)) shouldBe Map(name -> expected)
    asked.live.source.exist(Vector(name)) shouldBe Map(name -> true)
    asked.isWhole()

  it should "tell the protection of a page that is not there" in:
    val gone = """{"ns":0,"title":"None","missing":true,"contentmodel":"wikitext",
      |"pagelanguage":"en","protection":[{"type":"create","level":"sysop","expiry":"infinity"}],
      |"restrictiontypes":["create"]}""".stripMargin
    val asked = Asked(
      protectionOf("None")(gone),
      protectionOfMissing("None")(gone)
    )
    val name = PageTitle("None")
    asked.live.source.protections(Vector(name)) shouldBe
      Map(name -> Vector(OwnProtection("create", "sysop", None)))
    asked.live.source.exist(Vector(name)) shouldBe Map(name -> false)
    asked.isWhole()

  it should "tell that a file of another repository is not protected here" in:
    val file = """{"ns":6,"title":"File:A.jpg","missing":true,"known":true,
      |"contentmodel":"wikitext","pagelanguage":"en","protection":[],
      |"restrictiontypes":["create","upload"]}""".stripMargin
    val asked = Asked(protectionOf("File:A.jpg")(file), protectionOfMissing("File:A.jpg")(file))
    val name = PageTitle("File:A.jpg")
    asked.live.source.protections(Vector(name)) shouldBe Map(name -> Vector.empty)
    asked.live.source.linked(Vector(name)) shouldBe Map(name -> LinkedPage.Page)
    asked.live.source.exist(Vector(name)) shouldBe Map(name -> false)
    asked.isWhole()

  private val classed = known(101, "A", "\"linkclasses\":[\"mw-disambig\"]")

  it should "tell pages of disambiguation from the answer about the links" in:
    val asked = Asked(
      askedOne("A|B|C|D|File:E.jpg")(
        pages(
          classed,
          known(102, "B", "\"linkclasses\":[]"),
          """{"ns":0,"title":"C","missing":true}""",
          known(103, "D", "\"redirect\":true,\"linkclasses\":[\"mw-redirect\",\"mw-disambig\"]"),
          """{"ns":6,"title":"File:E.jpg","missing":true,"known":true}"""
        )
      )
    )
    val names = Vector("A", "B", "C", "D", "File:E.jpg").map(PageTitle(_))
    asked.live.source.linkedFrom(PageTitle("Example"), names)(names(3)) shouldBe LinkedPage.Redirect
    asked.live.source.disambiguations(names) shouldBe
      names.zip(Vector(true, false, false, true, false)).toMap
    asked.isWhole()

  it should "tell them of a page whose protections were asked first" in:
    val name = PageTitle("A")
    val asked = Asked(
      protectionOf("A")(
        known(
          101,
          "A",
          """"linkclasses":["mw-disambig"],"protection":[],"restrictiontypes":["edit"]"""
        )
      )
    )
    asked.live.source.protections(Vector(name)) shouldBe Map(name -> Vector.empty)
    asked.live.source.disambiguations(Vector(name)) shouldBe Map(name -> true)
    asked.isWhole()

  it should "tell them of the many links of a page" in:
    val saved = many.zipWithIndex.map: (title, at) =>
      known(200 + at, title.value, "\"linkclasses\":[\"mw-disambig\"]")
    val asked = Asked(linksOf("Example")(pages(saved*)))
    asked.live.source.linkedFrom(PageTitle("Example"), many).size shouldBe many.size
    asked.live.source.disambiguations(many) shouldBe many.map(_ -> true).toMap
    asked.isWhole()

  it should "not know them when the wiki does not tell classes" in:
    val asked = Asked(askedOne("A")(pages(known(101, "A", "\"ns\":0"))))
    asked.live.source.disambiguations(Vector(PageTitle("A"))) shouldBe empty
    asked.isWhole()

  it should "ask what the wiki counts for a page that needs it, and again after an hour" in:
    def counted(articles: Int) = Step.api(
      "action" -> "query",
      "meta" -> "siteinfo",
      "siprop" -> "statistics|usergroups",
      "sinumberingroup" -> ""
    )(
      Reply.json(
        s"""{"query":{"statistics":{"pages":10,"articles":$articles,"edits":30,"images":4,
      |"users":5,"activeusers":6,"admins":7},"usergroups":[{"name":"*"},{"name":"user","number":5},
      |{"name":"autoconfirmed"},{"name":"named","number":0},{"name":"bot","number":8}]}}""".stripMargin
      )
    )
    val asked = Asked(counted(2), counted(3))
    val first =
      SiteInfo.Numbers(10, 2, 30, 4, 5, 6, 7, Map("user" -> 5L, "named" -> 0L, "bot" -> 8L))
    asked.live.source.numbers shouldBe Some(first)
    asked.now = Start.plus(Duration.ofMinutes(59))
    asked.live.source.numbers shouldBe Some(first)
    asked.now = Start.plus(Duration.ofMinutes(61))
    asked.live.source.numbers.map(_.articles) shouldBe Some(3)
    asked.isWhole()

  it should "ask how many pages categories have, those without a page too" in:
    def size(all: Int, pages: Int) =
      s""""categoryinfo":{"size":$all,"pages":$pages,"files":4,"subcats":3,"hidden":false}"""
    val asked = Asked(
      LiveEntitiesSpec.Site,
      sizesOf(
        "A" -> size(12, 5),
        "B" -> s""""missing":true,${size(8, 1)}""",
        "C" -> "\"missing\":true"
      ),
      sizesOf("A" -> size(13, 6))
    )
    val names = Vector("A", "B", "C").map(categoryOf)
    val sizes = Vector(CategorySize(12, 3, 4), CategorySize(8, 3, 4), CategorySize.Empty)
    val source = asked.live.source
    source.categorySizes(names) shouldBe names.zip(sizes).toMap
    asked.now = Start.plus(LiveWiki.KeptFor).minusSeconds(1)
    source.categorySizes(names) shouldBe names.zip(sizes).toMap
    asked.now = Start.plus(LiveWiki.KeptFor)
    source.categorySizes(names.take(1)) shouldBe Map(names.head -> CategorySize(13, 3, 4))
    source.categorySizes(Vector(PageTitle("A"))) shouldBe empty
    asked.isWhole()

  it should "raise what a wiki has miscounted in categories as MediaWiki does" in:
    def size(all: Int, subcategories: Int, files: Int) =
      s""""categoryinfo":{"size":$all,"pages":${all - subcategories - files},"files":$files,
         |"subcats":$subcategories,"hidden":false}""".stripMargin
    val asked = Asked(
      LiveEntitiesSpec.Site,
      sizesOf("A" -> size(3, -1, 0), "B" -> size(2, 3, 0), "C" -> size(-2, 1, -5))
    )
    asked.live.source.categorySizes(Vector("A", "B", "C").map(categoryOf)) shouldBe Map(
      categoryOf("A") -> CategorySize(3, 0, 0),
      categoryOf("B") -> CategorySize(3, 3, 0),
      categoryOf("C") -> CategorySize(1, 1, 0)
    )
    asked.isWhole()

  it should "ask for the sizes of 50 categories at a time" in:
    val names = Vector.tabulate(51)(number => s"A$number")
    val (first, second) = names.map(_ -> "\"missing\":true").splitAt(50)
    val asked = Asked(LiveEntitiesSpec.Site, sizesOf(first*), sizesOf(second*))
    val titles = names.map(categoryOf)
    asked.live.source.categorySizes(titles) shouldBe titles.map(_ -> CategorySize.Empty).toMap
    asked.isWhole()

  private val work = PageTitle("Index:Example.djvu")

  private def scansOf(answer: String) =
    Step.api(
      "action" -> "query",
      "list" -> "proofreadpagesinindex",
      "prppiititle" -> work.value,
      "prppiiprop" -> "formattedpagenumber|title"
    )(Reply.json(answer))

  private def scan(at: Int, title: String, number: String) =
    s"""{"pageoffset":$at,"title":"$title","formattedPageNumber":"$number"}"""

  it should "tell the scans of a work once, and whether they are the pages of a file" in:
    val asked = Asked(
      scansOf(
        s"""{"batchcomplete":true,"query":{"proofreadpagesinindex":[
           |${scan(1, "Page:Example.djvu/1", "Cover")},
           |${scan(2, "Page:Example.djvu/2", "1<sup>r</sup>")}]}}""".stripMargin
      )
    )
    val scans = ScansOf(
      Vector(
        Scan(PageTitle("Page:Example.djvu/1"), "Cover"),
        Scan(PageTitle("Page:Example.djvu/2"), "1<sup>r</sup>")
      ),
      isFile = true
    )
    asked.live.source.scans(work) shouldBe Some(scans)
    asked.live.source.scans(work) shouldBe Some(scans)
    asked.isWhole()

  it should "tell that a work has no scans, as the wiki does of one that is not there" in:
    val asked = Asked(scansOf("""{"batchcomplete":true,"query":{"proofreadpagesinindex":[]}}"""))
    asked.live.source.scans(work) shouldBe Some(ScansOf(Vector.empty, isFile = false))
    asked.isWhole()

  it should "not know the scans on a wiki without the extension" in:
    val asked = Asked(
      scansOf(
        """{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues","text":"x",
          |"data":{"values":["proofreadpagesinindex"]},"module":"query"}]}""".stripMargin
      )
    )
    asked.live.source.scans(work) shouldBe None
    asked.live.source.scans(work) shouldBe None
    asked.isWhole()

  it should "not know the scans of a work that are too many for one answer" in:
    val cut =
      s"""{"continue":{"prppiicontinue":2,"continue":"-||"},"query":{"proofreadpagesinindex":[
      |${scan(1, "Page:Example.djvu/1", "1")}]}}""".stripMargin
    val again = Step.api(
      "action" -> "query",
      "list" -> "proofreadpagesinindex",
      "prppiititle" -> work.value,
      "prppiiprop" -> "formattedpagenumber|title",
      "prppiicontinue" -> "2",
      "continue" -> "-||"
    )(Reply.json(cut))
    val asked = Asked(scansOf(cut), again)
    asked.live.source.scans(work) shouldBe None
    asked.isWhole()

  it should "tell how far linked scans are proofread, for no request more" in:
    val names = Vector("A", "B", "C").map(PageTitle(_))
    val asked = Asked(
      askedOne("A|B|C")(
        pages(
          known(101, "A", "\"linkclasses\":[\"prp-pagequality-3\"]"),
          known(102, "B", "\"linkclasses\":[\"mw-redirect\"]"),
          known(103, "C", "\"ns\":0")
        )
      )
    )
    asked.live.source.linked(names).size shouldBe names.size
    asked.live.source.scanLevels(names) shouldBe Map(names(0) -> Some(3), names(1) -> None)
    asked.isWhole()

private object LiveWikiSpec:

  def categoryOf(name: String): PageTitle = PageTitle(s"Категорія:$name")

  /** How many pages these categories have: their names and what the wiki tells of each. */
  def sizesOf(told: (String, String)*): Step =
    val names = told.map((name, _) => s"Category:$name").mkString("|")
    val normalized = told.map: (name, _) =>
      s"""{"fromencoded":false,"from":"Category:$name","to":"${categoryOf(name)}"}"""
    val all = told.map((name, more) => s"""{"ns":14,"title":"${categoryOf(name)}",$more}""")
    Step.api("action" -> "query", "titles" -> names, "prop" -> "categoryinfo")(
      Reply.json(
        s"""{"batchcomplete":true,"query":{"normalized":[${normalized.mkString(",")}],
           |"pages":[${all.mkString(",")}]}}""".stripMargin
      )
    )

  def protectionOf(title: String)(all: String*): Step =
    protectionBy("linkclasses|protection")(title)(all*)

  /** The second question, about pages that are not there, which have no classes. */
  def protectionOfMissing(title: String)(all: String*): Step =
    protectionBy("protection")(title)(all*)

  private def protectionBy(inprop: String)(title: String)(all: String*): Step =
    Step.api("action" -> "query", "titles" -> title, "prop" -> "info", "inprop" -> inprop)(
      pages(all*)
    )

  val Start: Instant = Instant.parse("2026-01-01T00:00:00Z")

  /** A live wiki that is asked for `steps`, at the time `now`. */
  final class Asked(
      own: ScriptedBackend[Identity],
      commons: ScriptedBackend[Identity],
      wikidata: ScriptedBackend[Identity]
  ):
    @volatile var now: Instant = Start // scalafix:ok DisableSyntax.var
    val live: LiveWiki = LiveWiki.at(
      Wiki(TestWiki.config, own),
      Wiki(TestWiki.config, commons),
      Wiki(TestWiki.config.copy(retry = RetryPolicy(maxAttempts = 1)), wikidata),
      None,
      () => now
    )
    def isWhole(): Unit =
      own.assertExhausted()
      wikidata.assertExhausted()

  object Asked:
    def apply(steps: Step*): Asked = withCommons(ScriptedBackend.sync())(steps*)
    def withCommons(commons: ScriptedBackend[Identity])(steps: Step*): Asked =
      new Asked(ScriptedBackend.sync(steps*), commons, ScriptedBackend.sync())
    def withWikidata(wikidata: Step*)(steps: Step*): Asked =
      new Asked(
        ScriptedBackend.sync(steps*),
        ScriptedBackend.sync(),
        ScriptedBackend.sync(wikidata*)
      )

  /** The page `Example` takes nothing from Wikidata. */
  val NothingUsed: Step = LiveEntitiesSpec.usageOf("Example")()

  def pages(all: String*): Reply =
    Reply.json(s"""{"batchcomplete":true,"query":{"pages":[${all.mkString(",")}]}}""")

  def page(id: Int, ns: Int, title: String, text: String): String =
    s"""{"pageid":$id,"ns":$ns,"title":"$title","revisions":[{"revid":${7000 + id},"parentid":0,
       |"timestamp":"2025-07-03T21:30:05Z","user":"ExampleUser","slots":{"main":{"contentmodel":"wikitext","contentformat":"text/x-wiki",
       |"content":"$text"}}}]}""".stripMargin

  def known(id: Int, title: String, more: String): String =
    s"""{"pageid":$id,"ns":0,"title":"$title","contentmodel":"wikitext","pagelanguage":"en",
       |"pagelanguagehtmlcode":"en","pagelanguagedir":"ltr","touched":"2026-01-01T00:00:00Z",
       |"lastrevid":7001,"length":1,$more}""".stripMargin

  /** When the revision of each [[page]] was made, and by whom. */
  val Made: LastRevision =
    LastRevision(
      Instant.parse("2025-07-03T21:30:05Z"),
      Some(UserTarget.Name(UserName("ExampleUser")))
    )

  val Texts: Vector[(String, String)] =
    Vector("prop" -> "revisions", "rvprop" -> "content|ids|timestamp|user", "rvslots" -> "main")

  def textsOf(titles: String*)(all: String*): Step =
    Step.api(("action" -> "query") +: ("titles" -> titles.mkString("|")) +: Texts*)(pages(all*))

  def templatesOf(titles: String*)(all: String*): Step = templatesBy(pages(all*))(titles*)

  /** The wiki fails to tell the templates of the page `title`. */
  def templatesOfNothing(title: String): Step =
    templatesBy(Reply.json("""{"errors":[{"code":"internal_api_error_Example"}]}"""))(title)

  private def templatesBy(reply: Reply)(titles: String*): Step =
    val generator =
      Vector("generator" -> "templates", "gtllimit" -> "max", "titles" -> titles.mkString("|"))
    Step.api(("action" -> "query") +: (generator ++ Texts)*)(reply)
