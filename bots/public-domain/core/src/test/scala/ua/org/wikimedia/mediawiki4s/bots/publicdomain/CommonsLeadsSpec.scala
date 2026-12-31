package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Made-up deletion requests and authors, for the list of 2027. */
class CommonsLeadsSpec extends AnyFlatSpec with Matchers:

  private val Year = 2027
  private val Undelete = "Category:Undelete in 2027"
  private val Fop = "Category:Ukrainian FOP cases/deleted"

  private def item(number: Int): EntityId = EntityId.parse(s"Q$number").get

  private def request(name: String): String = s"Commons:Deletion requests/$name"

  private def person(number: Int, name: String, occupations: String*): Person =
    Person(
      item = item(number),
      labels = Map("en" -> name),
      description = None,
      names = Vector(name),
      article = None,
      wikisource = None,
      born = None,
      died = Vector.empty,
      occupations = occupations.toVector.map(id => Named(EntityId.parse(id).get, None, None)),
      works = Vector.empty,
      commonsCategory = None,
      commonsCreator = None,
      esu = None,
      vue = None,
      sitelinks = 0,
      views = 0,
      sources = Vector.empty
    )

  private val Painter = person(101, "Example Painter", "Q1028181")
  private val Sculptor = person(102, "Example Sculptor", "Q1281618")
  private val Architect = person(103, "Example Architect", "Q42973")
  private val People = Vector(Painter, Sculptor, Architect)

  private def json(body: String): Reply = Reply.json(s"""{"batchcomplete":true,$body}""")

  private def members(category: String, namespaces: String)(titles: (Int, String)*) =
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

  private def listed(category: String)(titles: (Int, String)*) =
    members(category, "4|14")(titles*)

  /** `None` is a missing page. */
  private def texts(pages: (String, Option[String])*) =
    val rows = pages.zipWithIndex.map {
      case ((title, None), _)           => s"""{"ns":4,"title":"$title","missing":true}"""
      case ((title, Some(text)), index) =>
        val content = ujson.write(ujson.Str(text))
        s"""{"pageid":${index + 1},"ns":4,"title":"$title","revisions":[{"revid":${index + 100},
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

  private def leads(steps: Step*): Leads =
    val backend = ScriptedBackend.sync(steps*)
    val wiki: Wiki[Identity] = Wiki(TestWiki.config, backend)
    val result = CommonsLeads.leads(wiki, Year, People)
    backend.assertExhausted()
    result

  private def lead(name: String, kind: LeadKind, people: Int*) =
    Lead(PageTitle(request(name)), kind, people.toVector.map(item))

  "leads" should "list every undelete request" in {
    val sub = "Category:Undelete in 2027 (statues)"
    val found = leads(
      listed(Undelete)(4 -> request("A"), 4 -> request("B"), 4 -> request("C"), 14 -> sub),
      members(sub, "4")(4 -> request("D"), 4 -> request("A")),
      listed(Fop)(),
      texts(
        request("A") -> Some("Works by Example Painter and Example Sculptor."),
        request("B") -> Some("No author named."),
        request("C") -> None,
        request("D") -> Some("example architect")
      )
    )

    found shouldBe Leads(
      Vector(
        lead("A", LeadKind.Undelete, 101, 102),
        lead("B", LeadKind.Undelete),
        lead("C", LeadKind.Undelete),
        lead("D", LeadKind.Undelete, 103)
      ),
      Vector(PageTitle(request("C")))
    )
  }

  it should "keep an FOP request only for a sculptor or architect" in {
    val found = leads(
      listed(Undelete)(),
      listed(Fop)(4 -> request("A"), 4 -> request("B"), 4 -> request("C"), 4 -> request("D")),
      texts(
        request("A") -> Some("A painting by Example Painter."),
        request("B") -> Some("Example Painter and Example Sculptor"),
        request("C") -> Some("Building by Example Architect"),
        request("D") -> None
      )
    )

    found shouldBe Leads(
      Vector(
        lead("B", LeadKind.FreedomOfPanorama, 101, 102),
        lead("C", LeadKind.FreedomOfPanorama, 103)
      ),
      Vector(PageTitle(request("D")))
    )
  }

  it should "read a name in the request's title too" in {
    val titled = "Files of Example Sculptor"
    val found = leads(
      listed(Undelete)(),
      listed(Fop)(4 -> request(titled)),
      texts(request(titled) -> Some("The monument in the square."))
    )

    found shouldBe Leads(Vector(lead(titled, LeadKind.FreedomOfPanorama, 102)), Vector.empty)
  }
