package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Instant, LocalDate}

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.{BackendStub, ResponseStub}
import sttp.client4.{Backend, GenericRequest, UriContext}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{UserAgent, Wiki}
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.ItemLinks
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.pageviews.PageviewsApi
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The made-up sources of the list of 2027, which counts from 1956. */
class PrepareSpec extends AnyFlatSpec with Matchers:

  private val Year = 2027
  private val Made = Instant.parse("2027-01-02T03:04:05Z")

  private val Died = "Приклад Перший"
  private val Author = "Автор:Приклад Другий"
  private val Doubtful = "Автор:Приклад Непевний"
  private val DiedAuthor = "Автор:Приклад Перший"
  private val Hinted = "Приклад Третій"
  private val NoItem = "Приклад Без Елемента"
  private val Request = "Commons:Deletion requests/A"
  private val Gone = "Commons:Deletion requests/B"

  private def item(number: Int): EntityId = EntityId.parse(s"Q$number").get

  private def json(body: String): Reply = Reply.json(s"""{"batchcomplete":true,$body}""")

  private def members(category: String, namespaces: String)(titles: (Int, String)*): Step =
    val rows = titles.zipWithIndex.map { case ((ns, title), index) =>
      s"""{"pageid":${index + 1},"ns":$ns,"title":"$title"}"""
    }
    Step.api(
      "action" -> "query",
      "list" -> "categorymembers",
      "cmtitle" -> category,
      "cmnamespace" -> namespaces,
      "cmlimit" -> "max"
    )(json(s""""query":{"categorymembers":[${rows.mkString(",")}]}"""))

  /** An item of `""` is none. */
  private def itemsOf(ns: Int)(pages: (String, String)*): Step =
    val rows = pages.zipWithIndex.map { case ((title, item), index) =>
      val props = if item.isEmpty then "" else s""","pageprops":{"wikibase_item":"$item"}"""
      s"""{"pageid":${index + 1},"ns":$ns,"title":"$title"$props}"""
    }
    val titles = pages.map { case (title, _) => title }
    Step.api(
      "action" -> "query",
      "titles" -> titles.mkString("|"),
      "prop" -> "pageprops",
      "ppprop" -> "wikibase_item"
    )(json(s""""query":{"pages":[${rows.mkString(",")}]}"""))

  /** `None` is a missing page. */
  private def texts(ns: Int)(pages: (String, Option[String])*): Step =
    val rows = pages.zipWithIndex.map {
      case ((title, None), _)           => s"""{"ns":$ns,"title":"$title","missing":true}"""
      case ((title, Some(text)), index) =>
        val content = ujson.write(ujson.Str(text))
        s"""{"pageid":${index + 1},"ns":$ns,"title":"$title","revisions":[{"revid":${index + 100},
           |"parentid":0,"timestamp":"2026-01-02T03:04:05Z",
           |"slots":{"main":{"contentmodel":"wikitext","content":$content}}}]}""".stripMargin
    }
    val titles = pages.map { case (title, _) => title }
    Step.api(
      "action" -> "query",
      "titles" -> titles.mkString("|"),
      "prop" -> "revisions",
      "rvprop" -> "content|ids|timestamp",
      "rvslots" -> "main"
    )(json(s""""query":{"pages":[${rows.mkString(",")}]}"""))

  private val Wikipedia = Vector(
    members("Category:Померли 1956", "0")(0 -> Died, 0 -> NoItem),
    itemsOf(0)(Died -> "Q101", NoItem -> ""),
    members("Category:Посмертно реабілітовані", "0")(0 -> Hinted, 0 -> NoItem),
    texts(0)(Hinted -> Some("Реабілітований 1956 року (вдруге 1958)."), NoItem -> Some("Текст.")),
    itemsOf(0)(Hinted -> "Q103", NoItem -> "")
  )

  private val Wikisource = Vector(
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
        s""""query":{"searchinfo":{"totalhits":2},"search":[
           |{"ns":102,"title":"$Author","pageid":1},
           |{"ns":102,"title":"$Doubtful","pageid":2}]}""".stripMargin
      )
    ),
    texts(102)(
      Author -> Some("{{автор|реабілітація=1956}}"),
      Doubtful -> Some("Реабілітація 1956.")
    ),
    Step.api(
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
          |"102":{"id":102,"case":"first-letter","name":"Автор"}}}""".stripMargin
      )
    ),
    Step.api(
      "action" -> "query",
      "meta" -> "siteinfo",
      "siprop" -> "extensiontags|functionhooks|variables|protocols|magicwords|doubleunderscores"
    )(json(""""query":{"extensiontags":["<ref>"]}""")),
    itemsOf(102)(Author -> "Q102"),
    // After Wikidata: the page of one who died in 1956, which the search did not name.
    texts(102)(DiedAuthor -> Some("{{автор|реабілітація=1958}}"))
  )

  private def entity(id: String, name: String, sitelinks: String = "{}"): String =
    s""""$id":{"type":"item","id":"$id","labels":{"uk":{"language":"uk","value":"$name"}},
       |"descriptions":{},"aliases":{},"claims":{},"sitelinks":$sitelinks}""".stripMargin

  private val DiedSitelinks =
    s"""{"ukwikisource":{"site":"ukwikisource","title":"$DiedAuthor","badges":[]}}"""

  private def wikidata(ids: String*)(more: String*): Vector[Step] = Vector(
    Step.api(
      "action" -> "wbgetentities",
      "ids" -> ids.mkString("|"),
      "languages" -> "uk|en|ru",
      "props" -> "aliases|claims|descriptions|labels|sitelinks"
    )(
      Reply.json(
        Vector(
          entity("Q101", "Приклад Перший", DiedSitelinks),
          entity("Q102", "Приклад Другий"),
          entity("Q103", "Приклад Третій"),
          entity("Q104", "Приклад Четвертий"),
          """"Q105":{"id":"Q105","missing":""}"""
        ).appendedAll(more).mkString("""{"entities":{""", ",", """},"success":1}""")
      )
    )
  )

  private val Commons = Vector(
    members("Category:Undelete in 2027", "4|14")(4 -> Request, 4 -> Gone),
    members("Category:Ukrainian FOP cases/deleted", "4|14")(),
    texts(4)(Request -> Some("Works by Приклад Перший."), Gone -> None)
  )

  /** Five views of every article asked for. */
  private def views: PageviewsApi =
    val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
      .thenRespondF { (_: GenericRequest[?, ?]) =>
        ResponseStub.adjust("""{"items":[{"views":5}]}""".getBytes(UTF_8))
      }
    val agent = UserAgent("Example/1.0 (https://example.org)")
    PageviewsApi(Http(backend, agent, _ => ()), uri"https://example.org/pageviews")

  private val decisions = Vector(
    Decision.Include(item(104), "https://example.org/104"),
    Decision.Include(item(105), "https://example.org/105"),
    Decision.Exclude(item(106), "made up")
  )

  private def reading(
      dump: Option[ItemLinks],
      answers: Vector[Step],
      tell: String => Unit
  ): Prepared =
    val scripts = Vector(Wikipedia, Wikisource, answers, Commons)
    val backends = scripts.map(steps => ScriptedBackend.sync(steps*))
    val opened = backends.map(backend => Wiki(TestWiki.config, backend))
    val wikis = new Wikis:
      val wikipedia: Wiki[Identity] = opened(0)
      val wikisource: Wiki[Identity] = opened(1)
      val wikidata: Wiki[Identity] = opened(2)
      val commons: Wiki[Identity] = opened(3)
      val views: PageviewsApi = PrepareSpec.this.views
    val prepared = Prepare.run(wikis, dump, Year, decisions, () => Made, tell)
    backends.foreach(_.assertExhausted())
    prepared

  "Prepare.run" should "join the four sources and keep what gives no person" in {
    val told = mutable.Buffer.empty[String]
    val prepared = reading(None, wikidata("Q101", "Q102", "Q103", "Q104", "Q105")(), told += _)

    prepared.year shouldBe Year
    prepared.made shouldBe Made
    prepared.people.map(p => (p.item, p.sources, p.views)) shouldBe Vector(
      (
        item(101),
        Vector(
          Source.DiedCategory(1956),
          Source.WikisourceAuthor(PageTitle(DiedAuthor), Some(1958))
        ),
        5L
      ),
      (item(102), Vector(Source.WikisourceAuthor(PageTitle(Author), Some(1956))), 0L),
      (
        item(103),
        Vector(
          Source.PosthumouslyRehabilitated,
          Source.WikipediaHint(PageTitle(Hinted), 1956),
          Source.WikipediaHint(PageTitle(Hinted), 1958)
        ),
        5L
      ),
      (item(104), Vector(Source.Decided), 0L)
    )
    // Died in 1956, rehabilitated in 1958 by uk.wikisource only: not in the list of 2027.
    Term.verdict(prepared.people.head, Vector.empty, Year).status shouldBe Status.OtherYear(2029)
    prepared.withoutItem shouldBe Vector(PageTitle(NoItem))
    prepared.unconfirmed shouldBe Vector(PageTitle(Doubtful))
    prepared.missing shouldBe Vector(item(105))
    prepared.leads shouldBe Vector(
      Lead(PageTitle(Request), LeadKind.Undelete, Vector(item(101))),
      Lead(PageTitle(Gone), LeadKind.Undelete, Vector.empty)
    )
    prepared.unread shouldBe Vector(PageTitle(Gone))
    told.toVector shouldBe Vector(
      "uk.wikipedia, died in 1956: 1 items, 1 pages without an item",
      "Wikidata's dump, died in 1956: not read, give its folder with --wikidata",
      "uk.wikisource, rehabilitated in 1956: 1 items, 0 pages without an item, 1 unconfirmed",
      "uk.wikipedia, posthumously rehabilitated: 1 items, 1 pages without an item",
      "decisions, include: 2 items",
      "Wikidata: 4 people, 1 items missing",
      "uk.wikisource, author pages: 1 read, 1 with the field",
      "Commons: 2 leads, 1 requests unread"
    )
  }

  it should "add the year's dead of Wikidata's dump, and judge them by the item of today" in
    temporary { root =>
      val dump = ItemLinks.open(MadeDump.in(root))
      val added = Vector("Q110", "Q111", "Q112", "Q113", "Q114")
      val asked = "Q101" +: added :++ Vector("Q102", "Q103", "Q104", "Q105")
      val told = mutable.Buffer.empty[String]
      val prepared =
        reading(
          Some(dump),
          wikidata(asked*)(added.map(id => entity(id, s"Приклад $id"))*),
          told += _
        )
      told should contain(
        "Wikidata's dump of 2026-12-21, died in 1956: 1 with a uk.wikipedia article, " +
          "5 without one and tied to Ukraine"
      )
      def source(ties: Tie*) =
        Source.WikidataDump(LocalDate.of(2026, 12, 21), 1956, ties.toVector)
      prepared.people.map(_.item) shouldBe
        Vector(101, 110, 111, 112, 113, 114, 102, 103, 104).map(item)
      prepared.people.head.sources.take(2) shouldBe
        Vector(Source.DiedCategory(1956), source(Tie.Article, Tie.Born))
      val born = prepared.people(1)
      born.sources shouldBe Vector(source(Tie.Born, Tie.Died))
      // Today's item has no date of death: the dump's word alone lists nobody.
      Term.verdict(born, Vector.empty, Year).status shouldBe
        Status.Review(Vector(Reason.NoDeathDate))
    }
