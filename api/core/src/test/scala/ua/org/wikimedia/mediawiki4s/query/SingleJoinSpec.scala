package ua.org.wikimedia.mediawiki4s.query

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.model
import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.testkit.*
import PageResult.Found
import ua.org.wikimedia.mediawiki4s.title.{File, Namespace, PageTitle}

/** The one join of a page's answers (`mergeRaw`, then one `decode`) is exact for every core prop
  * module: a page whose module data comes in two answers of one batch reads as one row, the rows of
  * both answers in order, or the object of the answer that carried it.
  */
class SingleJoinSpec extends AnyFlatSpec with Matchers:

  private val Title = "Example A"
  private val Next = "x"
  private val Finished = "||"

  private def obj(pairs: (String, ujson.Value)*): ujson.Obj = ujson.Obj.from(pairs)

  private def page(pairs: (String, ujson.Value)*): ujson.Obj =
    obj((Seq[(String, ujson.Value)]("pageid" -> 1, "ns" -> 0, "title" -> Title) ++ pairs)*)

  private def wire(params: Vector[(String, ParamValue)]): Vector[(String, String)] =
    params.map {
      case (name, ParamValue.Single(value)) => name -> value
      case (name, ParamValue.Multi(values)) => name -> values.mkString("|")
      case (name, ParamValue.Flag)          => name -> ""
    }

  /** The pages of a query of `module` for one title, answered in two parts: `first` with a
    * continuation on `continueKey`, then `second` with `batchcomplete`.
    */
  private def joined[Name <: String & Singleton, R, P](
      module: PropModule[Name, R, P],
      continueKey: String
  )(first: ujson.Obj, second: ujson.Obj) =
    val sent = Seq("action" -> "query", "prop" -> (module.name: String), "titles" -> Title) ++
      wire(module.params)
    val backend = ScriptedBackend.sync(
      Step.api(sent*)(
        Reply.json(
          ujson.write(
            obj(
              "continue" -> obj(continueKey -> Next, "continue" -> Finished),
              "query" -> obj("pages" -> Seq(first))
            )
          )
        )
      ),
      Step.api(sent ++ Seq(continueKey -> Next, "continue" -> Finished)*)(
        Reply.json(
          ujson.write(obj("batchcomplete" -> true, "query" -> obj("pages" -> Seq(second))))
        )
      )
    )
    val pages =
      Wiki(TestWiki.config, backend).query.titles(Seq(PageTitle(Title))).prop(module).pages.all
    backend.assertExhausted()
    pages

  private def link(ns: Int, title: String): ujson.Obj = obj("ns" -> ns, "title" -> title)

  "Revisions" should "join two answers of one page into one row" in {
    val pages = joined(Revisions(Revisions.ids), "rvcontinue")(
      page("revisions" -> Seq(obj("revid" -> 11, "parentid" -> 0))),
      page("revisions" -> Seq(obj("revid" -> 12, "parentid" -> 11)))
    )
    pages match
      case Vector(Found(PageId(1L), Namespace.Main, PageTitle(Title), p, _)) =>
        p.revisions shouldBe Vector(
          (revid = RevisionId(11), parentid = None),
          (revid = RevisionId(12), parentid = Some(RevisionId(11)))
        )
      case other => fail(s"not one found page: $other")
  }

  "Categories" should "join two answers of one page into one row" in {
    val pages = joined(Categories(), "clcontinue")(
      page("categories" -> Seq(link(14, "Category:A"))),
      page("categories" -> Seq(link(14, "Category:B")))
    )
    pages match
      case Vector(Found(PageId(1L), Namespace.Main, PageTitle(Title), p, _)) =>
        p.categories shouldBe Vector(
          (ns = Namespace.Category, title = "Category:A"),
          (ns = Namespace.Category, title = "Category:B")
        )
      case other => fail(s"not one found page: $other")
  }

  "Links" should "join two answers of one page into one row" in {
    val pages = joined(Links(), "plcontinue")(
      page("links" -> Seq(link(0, "B"))),
      page("links" -> Seq(link(0, "C"), link(0, "D")))
    )
    pages match
      case Vector(Found(PageId(1L), Namespace.Main, PageTitle(Title), p, _)) =>
        p.links shouldBe Vector(
          PageLink(Namespace.Main, PageTitle("B")),
          PageLink(Namespace.Main, PageTitle("C")),
          PageLink(Namespace.Main, PageTitle("D"))
        )
      case other => fail(s"not one found page: $other")
  }

  "Templates" should "join two answers of one page into one row" in {
    val pages = joined(Templates(), "tlcontinue")(
      page("templates" -> Seq(link(10, "Template:A"))),
      page("templates" -> Seq(link(10, "Template:B")))
    )
    pages match
      case Vector(Found(PageId(1L), Namespace.Main, PageTitle(Title), p, _)) =>
        p.templates shouldBe Vector(
          PageLink(Namespace.Template, PageTitle("Template:A")),
          PageLink(Namespace.Template, PageTitle("Template:B"))
        )
      case other => fail(s"not one found page: $other")
  }

  "Images" should "join two answers of one page into one row" in {
    val pages = joined(Images(), "imcontinue")(
      page("images" -> Seq(link(6, "File:A.png"))),
      page("images" -> Seq(link(6, "File:B.png")))
    )
    pages match
      case Vector(Found(PageId(1L), Namespace.Main, PageTitle(Title), p, _)) =>
        p.images shouldBe Vector(File("A.png"), File("B.png"))
      case other => fail(s"not one found page: $other")
  }

  "LangLinks" should "join two answers of one page into one row" in {
    val pages = joined(LangLinks(), "llcontinue")(
      page("langlinks" -> Seq(obj("lang" -> "de", "title" -> "Beispiel"))),
      page("langlinks" -> Seq(obj("lang" -> "fr", "title" -> "Exemple")))
    )
    pages match
      case Vector(Found(PageId(1L), Namespace.Main, PageTitle(Title), p, _)) =>
        p.langlinks shouldBe Vector(
          (lang = "de", title = "Beispiel"),
          (lang = "fr", title = "Exemple")
        )
      case other => fail(s"not one found page: $other")
  }

  "Redirects" should "join two answers of one page into one row" in {
    val pages = joined(Redirects(), "rdcontinue")(
      page("redirects" -> Seq(obj("pageid" -> 2, "ns" -> 0, "title" -> "Example B"))),
      page("redirects" -> Seq(obj("pageid" -> 3, "ns" -> 0, "title" -> "Example C")))
    )
    pages match
      case Vector(Found(PageId(1L), Namespace.Main, PageTitle(Title), p, _)) =>
        p.redirects shouldBe Vector(
          (pageid = PageId(2), ns = Namespace.Main, title = "Example B"),
          (pageid = PageId(3), ns = Namespace.Main, title = "Example C")
        )
      case other => fail(s"not one found page: $other")
  }

  "ImageInfo" should "join two answers of one page into one row" in {
    val older = "2026-01-01T00:00:00Z"
    val newer = "2026-02-01T00:00:00Z"
    val pages = joined(ImageInfo(ImageInfo.timestamp), "iicontinue")(
      page("imageinfo" -> Seq(obj("timestamp" -> newer))),
      page("imageinfo" -> Seq(obj("timestamp" -> older)))
    )
    pages match
      case Vector(Found(PageId(1L), Namespace.Main, PageTitle(Title), p, _)) =>
        p.imageinfo shouldBe Vector(
          Tuple1(Some(Instant.parse(newer))),
          Tuple1(Some(Instant.parse(older)))
        )
      case other => fail(s"not one found page: $other")
  }

  "CategoryInfo" should "join two answers of one page into one row" in {
    val counts = obj("size" -> 3, "pages" -> 1, "files" -> 1, "subcats" -> 1)
    val pages = joined(CategoryInfo(), "cicontinue")(page("categoryinfo" -> counts), page())
    pages match
      case Vector(Found(PageId(1L), Namespace.Main, PageTitle(Title), p, _)) =>
        p.categoryinfo shouldBe Some(model.CategoryInfo(3, 1, 1, 1))
      case other => fail(s"not one found page: $other")
  }

  "Info" should "join two answers of one page into one row" in {
    val touched = "2026-01-01T00:00:00Z"
    val pages = joined(Info(), "incontinue")(
      page(
        "contentmodel" -> "wikitext",
        "pagelanguage" -> "en",
        "touched" -> touched,
        "lastrevid" -> 201,
        "length" -> 1234
      ),
      page()
    )
    pages match
      case Vector(Found(PageId(1L), Namespace.Main, PageTitle(Title), p, _)) =>
        val expected: Info.default.Row = (
          contentmodel = "wikitext",
          pagelanguage = "en",
          touched = Instant.parse(touched),
          lastrevid = RevisionId(201),
          length = 1234,
          redirect = false,
          newpage = false
        )
        p.info shouldBe expected
      case other => fail(s"not one found page: $other")
  }

  /** A module whose data is an object by names, each with a list, as `prop=wbentityusage` has it.
    */
  private object Named extends PropModule["named", String, String]:
    def name: "named" = "named"
    def params: Vector[(String, ParamValue)] = Vector.empty
    def decode(page: ujson.Obj): String = ujson.write(page("named"))
    def decodeSlice(page: ujson.Obj): String = decode(page)

  "An object of names" should "have those of both answers, and all of a name cut in two" in {
    val pages = joined(Named, "nmcontinue")(
      page("named" -> obj("A" -> obj("all" -> Seq(1, 2)), "B" -> obj("all" -> Seq(3), "is" -> 1))),
      page("named" -> obj("B" -> obj("all" -> Seq(4), "is" -> 1), "C" -> obj("all" -> Seq(5))))
    )
    pages match
      case Vector(Found(PageId(1L), Namespace.Main, PageTitle(Title), p, _)) =>
        p.named shouldBe """{"A":{"all":[1,2]},"B":{"all":[3,4],"is":1},"C":{"all":[5]}}"""
      case other => fail(s"not one found page: $other")
  }
