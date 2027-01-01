package ua.org.wikimedia.mediawiki4s.query

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.Pager
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.testkit.*
import PageResult.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Category, Namespace, PageRef, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** A generator with info, revisions and imageinfo as one typed call, over responses shaped like
  * those of a live wiki (`flagship/`). The continuation structure was recorded from a generator
  * query whose revision content exceeded one response; the page data is replaced by synthetic
  * values.
  */
class FlagshipSpec extends AnyFlatSpec with Matchers:

  private val rev = Revisions.ids ++ Revisions.timestamp ++ Revisions.user ++ Revisions.content
  private val ii = ImageInfo.timestamp ++ ImageInfo.user ++ ImageInfo.url ++ ImageInfo.size

  private def files(wiki: Wiki[Identity]) = wiki.query
    .generator(
      CategoryMembers(
        CategoryMembersParams(PageRef.category(Category("Example files")))
          .namespace(Namespace.File)
          .limit(55)
      )
    )
    .prop(Info())
    .prop(Revisions(rev))
    .prop(ImageInfo(ii))

  private val base = Seq(
    "action" -> "query",
    "generator" -> "categorymembers",
    "gcmtitle" -> "Category:Example files",
    "gcmnamespace" -> "6",
    "gcmlimit" -> "55",
    "prop" -> "info|revisions|imageinfo",
    "rvprop" -> "content|ids|timestamp|user",
    "rvslots" -> "main",
    "iiprop" -> "size|timestamp|url|user"
  )

  private def fixture(name: String): Reply = Reply.fixture("/flagship", name)

  private def continueOf(name: String): Seq[(String, String)] =
    ujson.read(Fixtures.load("/flagship", name))("continue").obj.toSeq.map((k, v) => k -> v.str)

  private def script = Seq(
    Step.api(base*)(fixture("batch1_part1")),
    Step.api((base ++ continueOf("batch1_part1"))*)(fixture("batch1_part2")),
    Step.api((base ++ continueOf("batch1_part2"))*)(fixture("batch2"))
  )

  private def newWiki() =
    val backend = ScriptedBackend.sync(script*)
    (backend, Wiki(TestWiki.config, backend))

  "a generator with info, revisions and imageinfo" should
    "be one call whose row has exactly those three props" in {
      val (_, wiki) = newWiki()
      val call = files(wiki)
      summon[
        call.Row =:= (
            info: Info.default.Row,
            revisions: Vector[rev.Row],
            imageinfo: Vector[ii.Row]
        )
      ]
      val pager: Pager[
        Identity,
        PageResult[
          (info: Info.default.Row, revisions: Vector[rev.Row], imageinfo: Vector[ii.Row]),
          (info: Info.default.Slice, revisions: Vector[rev.Row], imageinfo: Vector[ii.Row])
        ]
      ] = call.pages
      pager shouldBe a[Pager[?, ?]]
    }

  it should "emit every page complete and once, across a continuation that repeats the pages" in {
    val (backend, wiki) = newWiki()
    val all = files(wiki).pages.all
    val found = all.collect { case Found(id, _, title, props, _) => (id, title, props) }
    all should have size 4
    found.map((_, title, _) => title) shouldBe Vector(
      "File:Example A.jpg",
      "File:Example B.jpg",
      "File:Example C.jpg",
      "File:Example D.jpg"
    )
    found
      .map((id, _, _) => id) shouldBe Vector(PageId(1001), PageId(1002), PageId(1003), PageId(1004))
    found.foreach((_, _, props) => props.revisions should have size 1)
    found.map((_, _, props) => props.info.touched).toSet shouldBe Set(
      "2026-01-01T12:00:00Z",
      "2026-01-02T12:00:00Z",
      "2026-01-03T12:00:00Z",
      "2026-01-04T12:00:00Z"
    ).map(Instant.parse)
    val byTitle = found.map((_, title, props) => title -> props).toMap
    val c = byTitle(PageTitle("File:Example C.jpg"))
    c.revisions.head.revid shouldBe RevisionId(2003)
    c.revisions.head.content shouldBe Some("Example description C")
    val a = byTitle(PageTitle("File:Example A.jpg"))
    a.imageinfo.head.url shouldBe Some("https://example.org/files/Example_A.jpg")
    (a.imageinfo.head.width, a.imageinfo.head.bytes) shouldBe (Some(640), Some(1001L))
    a.revisions.head.user shouldBe Some(UserTarget.Name(UserName("ExampleUser")))
    backend.assertExhausted()
  }

  it should "hold one generator batch at a time" in {
    val (backend, wiki) = newWiki()
    files(wiki).batches.all.map(_.pages.size) shouldBe Vector(3, 1)
    backend.assertExhausted()
    val (fresh, freshWiki) = newWiki()
    files(freshWiki).pages.take(3) should have size 3
    fresh.remaining shouldBe 1
  }

  it should "show the unmerged fragments on request" in {
    val (backend, wiki) = newWiki()
    val f = files(wiki).fragments.all
    f should have size 7
    f(2) match
      case PageFragment(Found(_, _, _, props, _)) => props.revisions shouldBe empty
      case other                                  => fail(s"not a found page: $other")
    backend.assertExhausted()
  }

  it should "not compile when a field or prop that was not requested is read" in {
    val (_, wiki) = newWiki()
    val comment = typeCheckErrors(
      "files(wiki).pages.all.collect { case Found(_, _, _, p, _) => p.revisions.head.comment }"
    )
    val sha1 = typeCheckErrors(
      "files(wiki).pages.all.collect { case Found(_, _, _, p, _) => p.imageinfo.head.sha1 }"
    )
    val category = typeCheckErrors(
      "files(wiki).pages.all.collect { case Found(_, _, _, p, _) => p.categoryinfo }"
    )
    comment.head.message should include("is not a member of")
    sha1.head.message should include("is not a member of")
    category.head.message should include("is not a member of")
    // positive control: the same shapes with requested fields compile
    typeCheckErrors(
      "files(wiki).pages.all.collect { case Found(_, _, _, p, _) => p.revisions.head.user }"
    ) shouldBe empty
    typeCheckErrors(
      "files(wiki).pages.all.collect { case Found(_, _, _, p, _) => p.imageinfo.head.url }"
    ) shouldBe empty
    typeCheckErrors(
      "files(wiki).pages.all.collect { case Found(_, _, _, p, _) => p.info }"
    ) shouldBe empty
  }
