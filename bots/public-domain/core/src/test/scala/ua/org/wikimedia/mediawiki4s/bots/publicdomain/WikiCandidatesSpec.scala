package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The authors of made-up pages, for the year 1956. */
class WikiCandidatesSpec extends AnyFlatSpec with Matchers:

  private val Year = 1956

  private def item(number: Int): EntityId = EntityId.parse(s"Q$number").get

  private def json(body: String): Reply = Reply.json(s"""{"batchcomplete":true,$body}""")

  private def members(titles: (Int, String)*) =
    val rows = titles.map((id, title) => s"""{"pageid":$id,"ns":0,"title":"$title"}""")
    json(s""""query":{"categorymembers":[${rows.mkString(",")}]}""")

  private def listed(category: String)(reply: Reply) = Step.api(
    "action" -> "query",
    "list" -> "categorymembers",
    "cmtitle" -> category,
    "cmnamespace" -> "0",
    "cmlimit" -> "max"
  )(reply)

  private def itemsOf(titles: String*)(rows: (Int, Int, String, String)*) =
    val pages = rows.map { (id, ns, title, item) =>
      val props = if item.isEmpty then "" else s""","pageprops":{"wikibase_item":"$item"}"""
      s"""{"pageid":$id,"ns":$ns,"title":"$title"$props}"""
    }
    Step.api(
      "action" -> "query",
      "titles" -> titles.mkString("|"),
      "prop" -> "pageprops",
      "ppprop" -> "wikibase_item"
    )(json(s""""query":{"pages":[${pages.mkString(",")}]}"""))

  private def textsOf(titles: String*)(rows: (Int, Int, String, String)*)(using
      missing: Set[String] = Set.empty
  ) =
    val pages = rows.map { (id, ns, title, text) =>
      val content = ujson.write(ujson.Str(text))
      if missing(title) then s"""{"ns":$ns,"title":"$title","missing":true}"""
      else s"""{"pageid":$id,"ns":$ns,"title":"$title","revisions":[{"revid":${id + 100},
         |"parentid":0,"timestamp":"2026-01-02T03:04:05Z",
         |"slots":{"main":{"contentmodel":"wikitext","content":$content}}}]}""".stripMargin
    }
    Step.api(
      "action" -> "query",
      "titles" -> titles.mkString("|"),
      "prop" -> "revisions",
      "rvprop" -> "content|ids|timestamp",
      "rvslots" -> "main"
    )(json(s""""query":{"pages":[${pages.mkString(",")}]}"""))

  private def searched(total: Int, truncated: Boolean = false)(titles: (Int, String)*) =
    val rows = titles.map((id, title) => s"""{"ns":102,"title":"$title","pageid":$id}""")
    val warnings =
      if truncated then
        ""","warnings":[{"code":"truncatedresult","text":"cut","module":"result"}]"""
      else ""
    Step.api(
      "action" -> "query",
      "list" -> "search",
      "srsearch" -> "insource:\"реабілітація 1956\"",
      "srnamespace" -> "102",
      "srinfo" -> "totalhits",
      "srprop" -> "",
      "srlimit" -> "max"
    )(
      json(
        s""""query":{"searchinfo":{"totalhits":$total},"search":[${rows.mkString(",")}]}$warnings"""
      )
    )

  private val codec = Step.api(
    "action" -> "query",
    "meta" -> "siteinfo",
    "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions"
  )(
    json(
      """"query":{"general":{"sitename":"Example","mainpage":"Main","base":"https://example.org/",
        |"generator":"MediaWiki","case":"first-letter","lang":"uk","server":"//example.org",
        |"articlepath":"/wiki/$1","scriptpath":"/w","wikiid":"example",
        |"minuploadchunksize":1024},
        |"namespaces":{"0":{"id":0,"case":"first-letter","name":""},
        |"10":{"id":10,"case":"first-letter","name":"Шаблон","canonical":"Template"},
        |"102":{"id":102,"case":"first-letter","name":"Автор"}}}""".stripMargin
    )
  )

  private val markupWords = Step.api(
    "action" -> "query",
    "meta" -> "siteinfo",
    "siprop" -> "extensiontags|functionhooks|variables|protocols|magicwords|doubleunderscores"
  )(json(""""query":{"extensiontags":["<ref>"]}"""))

  private def run[A](steps: Step*)(read: Wiki[Identity] => A): A =
    val backend = ScriptedBackend.sync(steps*)
    val result = read(Wiki(TestWiki.config, backend))
    backend.assertExhausted()
    result

  "candidates" should "read the died category with items" in {
    val found = run(
      listed("Category:Померли 1956")(members(1 -> "Приклад Перший", 2 -> "Приклад Другий")),
      itemsOf("Приклад Перший", "Приклад Другий")(
        (1, 0, "Приклад Перший", "Q101"),
        (2, 0, "Приклад Другий", "")
      )
    )(WikiCandidates.died(_, Year))

    found shouldBe Candidates(
      Vector(
        Found(
          item(101),
          Vector(Source.DiedCategory(Year)),
          Some(PageTitle("Приклад Перший")),
          None
        )
      ),
      Vector(PageTitle("Приклад Другий"))
    )
  }

  it should "take only the template's field" in {
    val first = "Автор:Приклад Перший"
    val second = "Автор:Приклад Другий"
    val third = "Автор:Приклад Третій"
    val found = run(
      searched(total = 3)(1 -> first, 2 -> second, 3 -> third),
      textsOf(first, second, third)(
        (1, 102, first, "{{автор|прізвище=Приклад|реабілітація=1956 <!-- ? -->}}"),
        (2, 102, second, "{{автор|реабілітація=1958}}\nРеабілітація 1956."),
        (3, 102, third, "{{Інший|реабілітація=1956}}")
      ),
      codec,
      markupWords,
      itemsOf(first)((1, 102, first, "Q101"))
    )(WikiCandidates.rehabilitated(_, Year))

    found shouldBe Candidates(
      Vector(
        Found(
          item(101),
          Vector(Source.WikisourceAuthor(PageTitle(first), Some(Year))),
          None,
          Some(PageTitle(first))
        )
      ),
      Vector.empty,
      Vector(PageTitle(third))
    )
  }

  it should "keep a hit the template does not confirm as unconfirmed" in {
    val plain = "Автор:Приклад Перший"
    val gone = "Автор:Приклад Другий"
    val other = "Автор:Приклад Третій"
    val undated = "Автор:Приклад Четвертий"
    val titles = Vector(plain, gone, other, undated)
    val found = run(
      searched(total = 4)(1 -> plain, 2 -> gone, 3 -> other, 4 -> undated),
      textsOf(titles*)(
        (1, 102, plain, "Реабілітація 1956."),
        (2, 102, gone, ""),
        (3, 102, other, "{{автор|реабілітація=1958}}\nРеабілітація 1956."),
        (4, 102, undated, "{{автор|реабілітація=так}}")
      )(using Set(gone)),
      codec,
      markupWords
    )(WikiCandidates.rehabilitated(_, Year))

    found shouldBe Candidates(
      Vector.empty,
      Vector.empty,
      Vector(PageTitle(plain), PageTitle(gone), PageTitle(undated))
    )
  }

  it should "read the field of author pages whatever year it gives" in {
    val later = "Автор:Приклад Перший"
    val undated = "Автор:Приклад Другий"
    val empty = "Автор:Приклад Третій"
    val gone = "Автор:Приклад Четвертий"
    val titles = Vector(later, undated, empty, gone)
    val fields = run(
      textsOf(titles*)(
        (1, 102, later, "{{автор|реабілітація=1958 <!-- 1956? -->}}"),
        (2, 102, undated, "{{автор|реабілітація=так}}"),
        (3, 102, empty, "{{автор|реабілітація= }}\nРеабілітація 1956."),
        (4, 102, gone, "")
      )(using Set(gone)),
      codec,
      markupWords
    )(WikiCandidates.authorFields(_, titles.map(PageTitle(_))))

    fields shouldBe Map(PageTitle(later) -> Vector(Some(1958)), PageTitle(undated) -> Vector(None))
  }

  it should "ask for nothing more when the search finds nothing" in {
    val found = run(searched(total = 0)())(WikiCandidates.rehabilitated(_, Year))
    found shouldBe Candidates(Vector.empty, Vector.empty)
  }

  it should "refuse a cut search answer" in {
    val hit = 1 -> "Автор:Приклад Перший"
    an[IncompleteSearch] should be thrownBy
      run(searched(total = 1, truncated = true)(hit))(WikiCandidates.rehabilitated(_, Year))
    an[IncompleteSearch] should be thrownBy
      run(searched(total = 2)(hit))(WikiCandidates.rehabilitated(_, Year))
  }

  it should "mark every member as posthumously rehabilitated and hint each year" in {
    val titles = Vector("Приклад Перший", "Приклад Другий", "Приклад Третій")
    val found = run(
      listed("Category:Посмертно реабілітовані")(
        members(1 -> titles(0), 2 -> titles(1), 3 -> titles(2))
      ),
      textsOf(titles*)(
        (1, 0, titles(0), "Реабілітований посмертно 1956 року."),
        (2, 0, titles(1), "Реабілітований 1989 року."),
        (3, 0, titles(2), "Реабілітований 1956 року.")
      ),
      itemsOf(titles*)(
        (1, 0, titles(0), "Q101"),
        (2, 0, titles(1), "Q102"),
        (3, 0, titles(2), "")
      )
    )(WikiCandidates.hinted)

    def article(n: Int) = PageTitle(titles(n))
    found shouldBe Candidates(
      Vector(
        Found(
          item(101),
          Vector(Source.PosthumouslyRehabilitated, Source.WikipediaHint(article(0), Year)),
          Some(article(0)),
          None
        ),
        Found(
          item(102),
          Vector(Source.PosthumouslyRehabilitated, Source.WikipediaHint(article(1), 1989)),
          Some(article(1)),
          None
        )
      ),
      Vector(article(2))
    )
  }

  it should "ask for texts and items in batches of fifty" in {
    val titles = Vector.tabulate(51)(n => s"Приклад $n")
    val (first, rest) = titles.splitAt(50)
    def texts(batch: Vector[String]) =
      textsOf(batch*)(batch.map(t => (titles.indexOf(t) + 1, 0, t, "Текст."))*)
    def items(batch: Vector[String]) =
      itemsOf(batch*)(batch.map(t => (titles.indexOf(t) + 1, 0, t, "Q101"))*)
    val found = run(
      listed("Category:Посмертно реабілітовані")(
        members(titles.map(t => (titles.indexOf(t) + 1) -> t)*)
      ),
      texts(first),
      texts(rest),
      items(first),
      items(rest)
    )(WikiCandidates.hinted)

    found.found should have size 51
  }
