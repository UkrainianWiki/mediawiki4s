package ua.org.wikimedia.mediawiki4s.record

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.id.{GlobalUserId, PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.modules.{ImageInfo, Info, Revisions}
import ua.org.wikimedia.mediawiki4s.query.PageResult.Found
import ua.org.wikimedia.mediawiki4s.record.Contributor.from
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class RecordsSpec extends AnyFlatSpec with Matchers:

  private val ts = Instant.parse("2026-01-02T03:04:05Z")
  private val hex = "da39a3ee5e6b4b0d3255bfef95601890afd80709"

  private def revision(json: String) = Revisions.recordFields.decode(ujson.read(json).obj)
  private def withContent(json: String) =
    Revisions.recordFieldsWithContent.decode(ujson.read(json).obj)
  private def fileVersion(json: String) = ImageInfo.recordFields.decode(ujson.read(json).obj)

  private val metadata =
    s"""{"revid":501,"parentid":500,"timestamp":"2026-01-02T03:04:05Z","user":"ExampleUser","userid":1001,"comment":"fix","size":42,"sha1":"$hex","minor":true"""

  "Contributor.from" should "tell the five kinds apart" in {
    val named = UserTarget.Name(UserName("ExampleUser"))
    from(Some(named), Some(UserId(1001)), unregistered = false, hidden = false) shouldBe
      Some(Contributor.Named(UserId(1001), UserName("ExampleUser")))
    from(
      Some(UserTarget.Temp(UserName("~2026-12345-6"))),
      Some(UserId(2002)),
      unregistered = false,
      hidden = false
    ) shouldBe Some(Contributor.Temporary(UserId(2002), UserName("~2026-12345-6")))
    from(Some(UserTarget.Ip("192.0.2.1")), None, unregistered = true, hidden = false) shouldBe
      Some(Contributor.Ip("192.0.2.1"))
    from(Some(named), None, unregistered = true, hidden = false) shouldBe
      Some(Contributor.Unregistered("ExampleUser"))
    from(Some(named), Some(UserId(1001)), unregistered = false, hidden = true) shouldBe
      Some(Contributor.Hidden)
    from(None, None, unregistered = false, hidden = true) shouldBe Some(Contributor.Hidden)
    from(Some(named), None, unregistered = false, hidden = false) shouldBe None
    from(None, None, unregistered = false, hidden = false) shouldBe None
  }

  it should "read an imported author as unregistered, not as an address" in {
    from(
      Some(UserTarget.Interwiki("imported>Example")),
      None,
      unregistered = true,
      hidden = false
    ) shouldBe Some(Contributor.Unregistered("imported>Example"))
  }

  it should "keep the name of a temporary account the source reports as unregistered" in {
    from(
      Some(UserTarget.Temp(UserName("~2025-1"))),
      None,
      unregistered = true,
      hidden = false
    ) shouldBe
      Some(Contributor.Unregistered("~2025-1"))
  }

  "AccountRecord" should "not take a global id as the local one" in {
    typeCheckErrors(
      "AccountRecord(\"ExampleUser\", localId = Some(GlobalUserId(1)))"
    ) should not be empty
  }

  "Revisions.toRecord" should "convert a metadata row" in {
    val row = revision(metadata + "}")
    Revisions.toRecord(row) shouldBe RevisionRecord(
      RevisionId(501),
      None,
      Some(RevisionId(500)),
      ts,
      Some(Contributor.Named(UserId(1001), UserName("ExampleUser"))),
      Some("fix"),
      Some(true),
      Some(42L),
      Sha1.fromHex(hex),
      None,
      None,
      Visibility()
    )
    Revisions.toRecord(row).bytes shouldBe Some(42L)
    Revisions.toRecord(row, pageId = Some(PageId(7))).pageId shouldBe Some(PageId(7))
  }

  it should "report what is hidden" in {
    val record = Revisions.toRecord(
      revision(
        """{"revid":502,"timestamp":"2026-01-02T03:04:05Z","size":42,"userhidden":true,"commenthidden":true,"sha1hidden":true}"""
      )
    )
    record.contributor shouldBe Some(Contributor.Hidden)
    record.comment shouldBe None
    record.sha1 shouldBe None
    record.minor shouldBe Some(false)
    record.visibility shouldBe
      Visibility(contentHidden = true, commentHidden = true, contributorHidden = true)
  }

  it should "tell an IP edit, a temporary account and an unregistered name apart" in {
    def contributor(json: String) = Revisions.toRecord(revision(json)).contributor
    contributor(
      """{"revid":503,"timestamp":"2026-01-02T03:04:05Z","size":42,"user":"192.0.2.1","userid":0,"anon":true}"""
    ) shouldBe Some(Contributor.Ip("192.0.2.1"))
    contributor(
      """{"revid":504,"timestamp":"2026-01-02T03:04:05Z","size":42,"user":"~2026-12345-6","userid":2002,"temp":true}"""
    ) shouldBe Some(Contributor.Temporary(UserId(2002), UserName("~2026-12345-6")))
    contributor(
      """{"revid":505,"timestamp":"2026-01-02T03:04:05Z","size":42,"user":"ImportedName","userid":0}"""
    ) shouldBe Some(Contributor.Unregistered("ImportedName"))
    contributor(
      """{"revid":507,"timestamp":"2026-01-02T03:04:05Z","size":42,"user":"imported>Example","userid":0,"anon":true}"""
    ) shouldBe Some(Contributor.Unregistered("imported>Example"))
  }

  it should "read a first revision's parent id 0 as no parent" in {
    Revisions
      .toRecord(
        revision("""{"revid":506,"parentid":0,"timestamp":"2026-01-02T03:04:05Z","size":42}""")
      )
      .parentId shouldBe None
  }

  "Revisions.toRecordWithContent" should "carry the main slot's text and content model" in {
    val record = Revisions.toRecordWithContent(
      withContent(
        metadata +
          ""","slots":{"main":{"contentmodel":"wikitext","contentformat":"text/x-wiki","content":"Hello"}}}"""
      )
    )
    record.content shouldBe Some("Hello")
    record.contentModel shouldBe Some("wikitext")
    record.bytes shouldBe Some(42L)

    val hidden = Revisions.toRecordWithContent(
      withContent(metadata + ""","slots":{"main":{"contentmodel":"wikitext","texthidden":true}}}""")
    )
    hidden.content shouldBe None
    hidden.visibility.contentHidden shouldBe true
  }

  "Info.toRecord" should "convert an info row" in {
    Info.toRecord(
      PageId(7),
      Namespace.Project,
      PageTitle("Project:Example page"),
      Info.default.decode(
        ujson
          .read(
            """{"contentmodel":"wikitext","pagelanguage":"en","touched":"2026-01-02T03:04:05Z",""" +
              """"lastrevid":501,"length":42}"""
          )
          .obj
      )
    ) shouldBe PageRecord(
      PageId(7),
      Title(Namespace.Project, TitleText("Example page")),
      Some(false),
      None,
      Some(RevisionId(501)),
      Some(42L),
      Some("wikitext"),
      Some(ts)
    )
  }

  "ImageInfo.toRecord" should "convert a file version" in {
    val row = fileVersion(
      s"""{"timestamp":"2026-01-02T03:04:05Z","user":"ExampleUploader","userid":1002,"comment":"upload","size":2048,"width":640,"height":480,"sha1":"$hex","mime":"image/png","url":"https://example.org/Example.png"}"""
    )
    ImageInfo.toRecord(
      Title(Namespace.File, TitleText("Example.png")),
      row
    ) shouldBe FileVersionRecord(
      Title(Namespace.File, TitleText("Example.png")),
      Some(ts),
      Some(Contributor.Named(UserId(1002), UserName("ExampleUploader"))),
      Some("upload"),
      Some(2048L),
      Some(640),
      Some(480),
      Sha1.fromHex(hex),
      Some("image/png"),
      Some("https://example.org/Example.png"),
      None,
      Visibility()
    )
  }

  it should "report a hidden file version" in {
    val record = ImageInfo.toRecord(
      Title(Namespace.File, TitleText("Example.png")),
      fileVersion(
        """{"timestamp":"2026-01-02T03:04:05Z","user":"ExampleUploader","userid":1002,"size":2048,"width":640,"height":480,"filehidden":true}"""
      )
    )
    record.url shouldBe None
    record.sha1 shouldBe None
    record.visibility.contentHidden shouldBe true
  }

  it should "tell an IP upload and an unregistered uploader apart" in {
    def contributor(json: String) =
      ImageInfo
        .toRecord(Title(Namespace.File, TitleText("Example.png")), fileVersion(json))
        .contributor
    contributor("""{"user":"192.0.2.1","userid":0,"anon":true}""") shouldBe
      Some(Contributor.Ip("192.0.2.1"))
    contributor("""{"user":"ImportedName","userid":0}""") shouldBe
      Some(Contributor.Unregistered("ImportedName"))
    contributor("""{"user":"ExampleUploader"}""") shouldBe None
  }

  "PageRecord" should "hold a page id, not a number" in {
    typeCheckErrors(
      "PageRecord(5L, Title(Namespace.Main, TitleText(\"Example\")))"
    ) should not be empty
    typeCheckErrors(
      "PageRecord(PageId(5), Title(Namespace.Main, TitleText(\"Example\")))"
    ) shouldBe empty
  }

  "RevisionRecord" should "hold revision ids, not numbers" in {
    typeCheckErrors(
      "RevisionRecord(501L, None, None, Instant.EPOCH, None, None, None, None, None, None, None)"
    ) should not be empty
    typeCheckErrors(
      "RevisionRecord(RevisionId(501), None, Some(PageId(500)), Instant.EPOCH, None, None, None, None, None, None, None)"
    ) should not be empty
  }

  "FileSummary.fromVersions" should "find the first and the latest upload" in {
    val file = Title(Namespace.File, TitleText("Example.png"))
    def v(t: String, archive: Option[String]) =
      FileVersionRecord(
        file,
        Some(Instant.parse(t)),
        None,
        None,
        None,
        None,
        None,
        None,
        None,
        None,
        archive
      )
    val summary = FileSummary.fromVersions(
      file,
      Seq(
        v("2026-03-01T00:00:00Z", None),
        v("2026-01-01T00:00:00Z", Some("20260201000000!Example.png")),
        v("2026-02-01T00:00:00Z", Some("20260301000000!Example.png"))
      ),
      pageId = Some(PageId(9))
    )
    summary should not be empty
    summary.get.first.get.timestamp shouldBe Some(Instant.parse("2026-01-01T00:00:00Z"))
    summary.get.latest.get.timestamp shouldBe Some(Instant.parse("2026-03-01T00:00:00Z"))
    summary.get.versions shouldBe Some(3)
    summary.get.pageId shouldBe Some(PageId(9))
    summary.get.fileId shouldBe None

    val only = v("2026-01-01T00:00:00Z", None)
    val single = FileSummary.fromVersions(file, Seq(only))
    single.flatMap(_.first) shouldBe Some(only)
    single.flatMap(_.latest) shouldBe Some(only)

    FileSummary.fromVersions(Title(Namespace.File, TitleText("Example.png")), Nil) shouldBe None
  }

  it should "leave first and latest empty when no version has a timestamp" in {
    val file = Title(Namespace.File, TitleText("Example.png"))
    val undated =
      FileVersionRecord(file, None, None, None, None, None, None, None, None, None, None)
    val summary = FileSummary.fromVersions(file, Seq(undated, undated))
    summary.map(s => (s.first, s.latest, s.versions)) shouldBe Some((None, None, Some(2)))
  }

  it should "break a timestamp tie by the archive name, then by the API's latest-first order" in {
    val file = Title(Namespace.File, TitleText("Example.png"))
    def at(comment: String, archive: Option[String]) =
      FileVersionRecord(
        file,
        Some(ts),
        None,
        Some(comment),
        None,
        None,
        None,
        None,
        None,
        None,
        archive
      )
    val current = at("current", None)
    val archived = at("archived", Some("20260102030405!Example.png"))
    for versions <- Seq(Seq(current, archived), Seq(archived, current)) do
      val summary = FileSummary.fromVersions(file, versions)
      summary.flatMap(_.latest) shouldBe Some(current)
      summary.flatMap(_.first) shouldBe Some(archived)

    val newer = at("listed first", None)
    val older = at("listed second", None)
    val summary = FileSummary.fromVersions(file, Seq(newer, older))
    summary.flatMap(_.latest) shouldBe Some(newer)
    summary.flatMap(_.first) shouldBe Some(older)
  }

  "A record selection" should "request exactly what its record needs" in {
    Revisions.recordFields.values shouldBe
      Set("ids", "timestamp", "user", "userid", "comment", "size", "sha1", "flags")
    Revisions.recordFieldsWithContent.values shouldBe Revisions.recordFields.values + "content"
    ImageInfo.recordFields.values shouldBe
      Set("timestamp", "user", "userid", "comment", "size", "sha1", "mime", "url", "archivename")
  }

  "Revisions.recordFields" should "run through the query engine and convert the found row" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "prop" -> "revisions",
        "rvprop" -> "comment|flags|ids|sha1|size|timestamp|user|userid",
        "titles" -> "Example"
      )(
        Reply.json(
          s"""{"batchcomplete":true,"query":{"pages":[{"pageid":7,"ns":0,"title":"Example","revisions":[${metadata}}]}]}}"""
        )
      )
    )
    val wiki = Wiki(TestWiki.config, backend)
    wiki.query
      .titles(Seq(PageTitle("Example")))
      .prop(Revisions(Revisions.recordFields))
      .pages
      .all match
      case Vector(Found(pageId, Namespace.Main, PageTitle("Example"), page, _)) =>
        Revisions.toRecord(
          page.revisions.head,
          pageId = Some(pageId)
        ) shouldBe RevisionRecord(
          RevisionId(501),
          Some(PageId(7)),
          Some(RevisionId(500)),
          ts,
          Some(Contributor.Named(UserId(1001), UserName("ExampleUser"))),
          Some("fix"),
          Some(true),
          Some(42L),
          Sha1.fromHex(hex),
          None,
          None,
          Visibility()
        )
      case other => fail(s"not one found page: $other")
    backend.assertExhausted()
  }

  "unregistered" should "be true exactly when the server reports user id 0" in {
    def revisionFlag(json: String) =
      Revisions.unregistered.decode(ujson.read(json).obj).unregistered
    revisionFlag("""{"userid":0}""") shouldBe true
    revisionFlag("""{"userid":1001}""") shouldBe false
    revisionFlag("""{}""") shouldBe false
    def imageFlag(json: String) = ImageInfo.unregistered.decode(ujson.read(json).obj).unregistered
    imageFlag("""{"userid":0}""") shouldBe true
    imageFlag("""{"userid":1002}""") shouldBe false
    imageFlag("""{}""") shouldBe false
  }
