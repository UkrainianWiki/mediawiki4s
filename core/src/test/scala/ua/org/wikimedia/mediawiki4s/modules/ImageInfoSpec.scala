package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.PagedCall
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.imageinfo.{ExtMetadataValue, MetadataItem}
import ua.org.wikimedia.mediawiki4s.query.{Fields, PropModule, QueryTestKit, RowOf}
import ua.org.wikimedia.mediawiki4s.query.PageResult.*
import ua.org.wikimedia.mediawiki4s.record.Contributor
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.{File, FileTitle, Namespace, PageTitle, Title, TitleText}
import upickle.default.read
import ua.org.wikimedia.mediawiki4s.id.{PageId, UserId}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class ImageInfoSpec extends AnyFlatSpec with Matchers:

  private def ii(titles: String, pairs: (String, String)*)(reply: Reply) =
    Step.api(Seq("action" -> "query", "prop" -> "imageinfo", "titles" -> titles) ++ pairs*)(reply)

  private val cont = Seq("iicontinue" -> "A.jpg|20240101000000", "continue" -> "||")

  private def fixture(name: String) = Reply.fixture("/imageinfo", name)

  private def wiki(backend: ScriptedBackend[Identity]) = Wiki(TestWiki.config, backend)

  private def at(s: String) = Some(Instant.parse(s))

  private def first[N <: Tuple, V <: Tuple](fields: Fields[N, V], iiprop: String): RowOf[N, V] =
    val title = "File:Albert Einstein Head.jpg"
    val backend = ScriptedBackend.sync(ii(title, "iiprop" -> iiprop)(fixture("basic")))
    val found = wiki(backend).query.titles(Seq(PageTitle(title))).prop(ImageInfo(fields)).pages.all
    backend.assertExhausted()
    found.collectFirst { case Found(_, _, _, p, _) => p.imageinfo.head }.get

  "ImageInfo" should "merge a file's versions across iicontinue and report a missing file" in {
    val titles = "File:A.jpg|File:Missing.jpg"
    val first = Seq("iiprop" -> "timestamp", "iilimit" -> "3")
    val backend = ScriptedBackend.sync(
      ii(titles, first*)(fixture("multi_page1")),
      ii(titles, first ++ cont*)(fixture("multi_page2"))
    )
    val module = ImageInfo(ImageInfo.timestamp, ImageInfoParams().limit(3))
    val result =
      wiki(backend).query
        .titles(Seq(PageTitle("File:A.jpg"), PageTitle("File:Missing.jpg")))
        .prop(module)
        .pages
        .all
    result should have size 2
    result(0) match
      case Found(PageId(1001L), Namespace.File, PageTitle("File:A.jpg"), p, _) =>
        p.imageinfo.map(_.timestamp) shouldBe Vector(
          at("2024-03-01T00:00:00Z"),
          at("2024-02-01T00:00:00Z"),
          at("2024-01-01T00:00:00Z")
        )
      case other => fail(s"not the found file: $other")
    result(1) shouldBe Missing(Some(PageTitle("File:Missing.jpg")), None)
    backend.assertExhausted()
  }

  it should "place a file first seen in a later response after earlier files" in {
    val titles = "File:A.jpg|File:Missing.jpg|File:B.jpg"
    val first = Seq("iiprop" -> "timestamp", "iilimit" -> "3")
    val backend = ScriptedBackend.sync(
      ii(titles, first*)(fixture("multi_page1")),
      ii(titles, first ++ cont*)(fixture("late_page2"))
    )
    val module = ImageInfo(ImageInfo.timestamp, ImageInfoParams().limit(3))
    val result = wiki(backend).query
      .titles(Seq(PageTitle("File:A.jpg"), PageTitle("File:Missing.jpg"), PageTitle("File:B.jpg")))
      .prop(module)
      .pages
      .all
    result.map {
      case Found(_, _, title, p, _) => title -> Some(p.imageinfo.size)
      case Missing(title, _)        => title.get -> None
      case other                    => fail(s"unexpected: $other")
    } shouldBe Vector("File:A.jpg" -> Some(3), "File:Missing.jpg" -> None, "File:B.jpg" -> Some(1))
    backend.assertExhausted()
  }

  it should "report a file from a shared repository as Known with its info" in {
    val backend = ScriptedBackend.sync(ii("File:Shared.jpg", "iiprop" -> "user")(fixture("shared")))
    wiki(backend).query
      .titles(Seq(PageTitle("File:Shared.jpg")))
      .prop(ImageInfo(ImageInfo.user))
      .pages
      .all
      .match
        case Vector(Known(Namespace.File, PageTitle("File:Shared.jpg"), p, _)) =>
          p.imageinfo.map(_.user) shouldBe Vector(
            Some(UserTarget.Name(UserName("ExampleUploader")))
          )
        case other => fail(s"not one known file: $other")
    backend.assertExhausted()
  }

  it should "send sorted iiprop and no iilimit by default" in {
    first(ImageInfo.url ++ ImageInfo.sha1, "sha1|url")
  }

  it should "send the params' own limit, limitMax, and iiprop from the fields only" in {
    ImageInfo(ImageInfo.sha1, ImageInfoParams().limit(3)).params shouldBe
      Vector("iiprop" -> Multi(Seq("sha1")), "iilimit" -> Single("3"))
    ImageInfo(ImageInfo.sha1, ImageInfoParams().limitMax()).params shouldBe
      Vector("iiprop" -> Multi(Seq("sha1")), "iilimit" -> Single("max"))
    ImageInfo(
      ImageInfo.url,
      ImageInfoParams().prop(ImageInfoParams.Prop.Sha1, ImageInfoParams.Prop.Mime)
    ).params shouldBe
      Vector("iiprop" -> Multi(Seq("url")))
    ImageInfo(ImageInfo.url ++ ImageInfo.size).params shouldBe
      Vector("iiprop" -> Multi(Seq("size", "url")))
    ImageInfo(ImageInfo.userhidden ++ ImageInfo.commenthidden).params shouldBe
      Vector("iiprop" -> Multi(Seq("comment", "user")))
  }

  "ImageInfoParams" should "yield prefixed wire names" in {
    ImageInfoParams()
      .prop(ImageInfoParams.Prop.Url, ImageInfoParams.Prop.Sha1)
      .limit(3)
      .toParams shouldBe Vector(
      "iiprop" -> Multi(Seq("url", "sha1")),
      "iilimit" -> Single("3")
    )
  }

  "ImageInfo" should "type the selected fields" in {
    val i = first(ImageInfo.url ++ ImageInfo.user ++ ImageInfo.timestamp, "timestamp|url|user")
    val u: Option[UserTarget.Actor] = i.user
    (u, i.timestamp) shouldBe
      (Some(UserTarget.Name(UserName("ExampleUploader"))), at("2014-06-17T00:42:23Z"))
    i.url.get should include("Albert_Einstein_Head.jpg")
    i.descriptionshorturl.get should endWith("curid=289")
    i.descriptionurl.get should startWith("https://")
  }

  it should "read numeric fields" in {
    val i = first(ImageInfo.userid ++ ImageInfo.bitdepth ++ ImageInfo.size, "bitdepth|size|userid")
    (i.userid, i.bitdepth, i.bytes, i.width, i.height) shouldBe
      (Some(UserId(54321)), Some(8), Some(46928L), Some(255), Some(320))
  }

  it should "still record a userid of 0 as an unregistered uploader" in {
    val row = ImageInfo.recordFields.decode(
      ujson.read("""{"user":"ImportedName","userid":0}""").obj
    )
    ImageInfo.toRecord(Title(Namespace.File, TitleText("Example.png")), row).contributor shouldBe
      Some(Contributor.Unregistered("ImportedName"))
  }

  it should "read an anonymous uploader's userid 0 as None" in {
    val backend = ScriptedBackend.sync(
      ii("File:Anon.jpg", "iiprop" -> "user|userid")(fixture("anonymous"))
    )
    val module = ImageInfo(ImageInfo.user ++ ImageInfo.userid)
    wiki(backend).query.titles(Seq(PageTitle("File:Anon.jpg"))).prop(module).pages.all match
      case Vector(Found(_, _, _, p, _)) =>
        p.imageinfo.map(i => (i.user, i.userid)) shouldBe
          Vector(
            (Some(UserTarget.Ip("192.0.2.1")), None),
            (Some(UserTarget.Name(UserName("ExampleUploader"))), Some(UserId(54321)))
          )
      case other => fail(s"not one found file: $other")
    backend.assertExhausted()
  }

  it should "read metadata with numeric and nested values" in {
    val md = first(ImageInfo.metadata, "metadata").metadata.get
    md should have size 3
    md.head.name shouldBe "Make"
    md.find(_.name == "MEDIAWIKI_EXIF_VERSION").get.value shouldBe ujson.Num(2)
    md.find(_.name == "Nested").get.value(0)("value") shouldBe ujson.Str("b")
  }

  it should "read extmetadata and its hidden flag" in {
    val em = first(ImageInfo.extmetadata, "extmetadata").extmetadata.get
    (em("Artist").hidden, em("DateTime").hidden) shouldBe (true, false)
    em("DateTime").value shouldBe Some("2014-06-17 00:42:23")
    em("DateTime").source shouldBe Some("mediawiki-metadata")
  }

  it should "read an extmetadata value that is not a string as its JSON text, and null as None" in {
    val read1 = read[ExtMetadataValue](ujson.read("""{"value": 3, "source": "s"}"""))
    read1 shouldBe ExtMetadataValue(Some("3"), Some("s"))
    read[ExtMetadataValue](ujson.read("""{"value": null, "hidden": ""}""")) shouldBe
      ExtMetadataValue(None, None, hidden = true)
    read[ExtMetadataValue](ujson.read("{}")) shouldBe ExtMetadataValue(None, None)
    read[MetadataItem](ujson.read("""{"name": "n"}""")) shouldBe MetadataItem("n", ujson.Null)
  }

  it should "read an empty extmetadata sent as [] (MediaWiki 1.31 and 1.35) as an empty map" in {
    val backend = ScriptedBackend.sync(
      ii("File:A.jpg", "iiprop" -> "extmetadata")(
        Reply.json(
          """{"batchcomplete":true,"query":{"pages":[{"pageid":1001,"ns":6,""" +
            """"title":"File:A.jpg","imageinfo":[{"extmetadata":[]}]}]}}"""
        )
      )
    )
    wiki(backend).query
      .titles(Seq(PageTitle("File:A.jpg")))
      .prop(ImageInfo(ImageInfo.extmetadata))
      .pages
      .all
      .match
        case Vector(Found(_, _, _, p, _)) =>
          p.imageinfo.map(_.extmetadata) shouldBe Vector(Some(Map.empty))
        case other => fail(s"not one found file: $other")
    backend.assertExhausted()
  }

  it should "give None, never a sentinel, for what the server leaves out" in {
    val i = first(ImageInfo.archivename ++ ImageInfo.uploadwarning, "archivename|uploadwarning")
    i.archivename shouldBe None
    i.uploadwarning shouldBe None
    val r = ImageInfo.all.decode(ujson.Obj("timestamp" -> "2024-03-01T00:00:00Z"))
    (r.sha1, r.bitdepth, r.metadata, r.bytes) shouldBe (None, None, None, None)
  }

  it should "read the upload warning from html, which the server sends for uploadwarning" in {
    val title = "File:Example.png"
    val backend = ScriptedBackend.sync(
      ii(title, "iiprop" -> "uploadwarning")(fixture("uploadwarning"))
    )
    val found =
      wiki(backend).query
        .titles(Seq(PageTitle(title)))
        .prop(ImageInfo(ImageInfo.uploadwarning))
        .pages
    found.all.collectFirst { case Found(_, _, _, p, _) => p.imageinfo.head.uploadwarning } match
      case Some(Some(html)) => html should include("A file with this name exists already")
      case other            => fail(s"no upload warning: $other")
    backend.assertExhausted()
    ImageInfo.uploadwarning.decode(ujson.Obj("html" -> "")).uploadwarning shouldBe None
    ImageInfo.uploadwarning.decode(ujson.Obj("uploadwarning" -> "x")).uploadwarning shouldBe None
  }

  it should "cover the eighteen props" in {
    ImageInfo.all.values should have size 18
    ImageInfo.all.labels should have size 22
  }

  it should "read pages that have no imageinfo as empty, one Missing per title" in {
    val generated = Seq("generator" -> "links", "gpllimit" -> "max")
    val base = Seq("action" -> "query", "prop" -> "imageinfo", "iiprop" -> "timestamp")
    val backend = ScriptedBackend.sync(
      Step.api(base ++ generated*)(Reply.fixture("/query", "all_missing1")),
      Step.api(
        base ++ generated ++ Seq("gplcontinue" -> "1|0|Example_C", "continue" -> "gplcontinue||")*
      )(Reply.fixture("/query", "all_missing2"))
    )
    wiki(backend).query
      .generator(QueryTestKit.links)
      .prop(ImageInfo(ImageInfo.timestamp))
      .pages
      .all shouldBe Vector(
      Missing(Some(PageTitle("Example A")), None),
      Missing(Some(PageTitle("Example B")), None),
      Missing(Some(PageTitle("Example C")), None)
    )
    backend.assertExhausted()
    ImageInfo(ImageInfo.timestamp).decode(ujson.Obj("title" -> "File:A.jpg")) shouldBe empty
  }

  it should "read a slice as it reads a found page" in {
    val module = ImageInfo(ImageInfo.timestamp)
    val page = ujson.read("""{"imageinfo": [{"timestamp": "2024-02-01T00:00:00Z"}]}""").obj
    module.decodeSlice(page) shouldBe module.decode(page)
  }

  it should "give each selection exactly its row type" in {
    val every = ImageInfo.all ++ ImageInfo.userhidden ++ ImageInfo.commenthidden
    summon[
      every.Row =:= (
          timestamp: Option[Instant],
          user: Option[UserTarget.Actor],
          userid: Option[UserId],
          comment: Option[String],
          parsedcomment: Option[String],
          canonicaltitle: Option[FileTitle],
          url: Option[String],
          descriptionurl: Option[String],
          descriptionshorturl: Option[String],
          bytes: Option[Long],
          width: Option[Int],
          height: Option[Int],
          sha1: Option[String],
          mime: Option[String],
          thumbmime: Option[String],
          mediatype: Option[String],
          metadata: Option[Vector[MetadataItem]],
          commonmetadata: Option[Vector[MetadataItem]],
          extmetadata: Option[Map[String, ExtMetadataValue]],
          archivename: Option[String],
          bitdepth: Option[Int],
          uploadwarning: Option[String],
          userhidden: Boolean,
          commenthidden: Boolean
      )
    ]
    val module: PropModule[
      "imageinfo",
      Vector[(timestamp: Option[Instant])],
      Vector[(timestamp: Option[Instant])]
    ] = ImageInfo(ImageInfo.timestamp)
    module.name shouldBe "imageinfo"
  }

  it should "not compile for a field that was not selected" in {
    val errors = typeCheckErrors("""first(ImageInfo.url, "url").user""")
    errors should not be empty
    errors.head.message should include("value user is not a member of")
    typeCheckErrors("""first(ImageInfo.url, "url").descriptionurl""") shouldBe empty
  }

  it should "not compile for a prop selected twice" in {
    typeCheckErrors("ImageInfo.url ++ ImageInfo.url").map(_.message) shouldBe
      List("selected twice: url. A field or prop may be selected once.")
  }

  /** A response for File:A.jpg with one version at `stamp`, after `head`. */
  private def versionOf(head: String, stamp: String): Reply =
    Reply.json(
      s"""{$head"query":{"pages":[{"pageid":1001,"ns":6,"title":"File:A.jpg",""" +
        s""""imageinfo":[{"timestamp":"$stamp"}]}]}}"""
    )

  private val olderHead = """"continue":{"iistart":"2024-02-01T00:00:00Z","continue":"||"},"""
  private val complete = """"batchcomplete":true,"""

  it should "return at most iilimit versions of a single file" in {
    val backend = ScriptedBackend.sync(
      ii("File:A.jpg", "iiprop" -> "timestamp")(versionOf(olderHead, "2024-03-01T00:00:00Z"))
    )
    wiki(backend).query
      .titles(Seq(PageTitle("File:A.jpg")))
      .prop(ImageInfo(ImageInfo.timestamp))
      .pages
      .all
      .match
        case Vector(Found(_, _, _, p, _)) =>
          p.imageinfo.map(_.timestamp) shouldBe Vector(at("2024-03-01T00:00:00Z"))
        case other => fail(s"not one found file: $other")
    backend.assertExhausted()
    ImageInfo(ImageInfo.timestamp).declinedContinuation shouldBe Set("iistart")
  }

  "ImageInfo.history" should "page through a file's versions" in {
    val first = Seq("iiprop" -> "timestamp", "iilimit" -> "max")
    val backend = ScriptedBackend.sync(
      ii("File:A.jpg", first*)(versionOf(olderHead, "2024-03-01T00:00:00Z")),
      ii("File:A.jpg", first ++ Seq("iistart" -> "2024-02-01T00:00:00Z", "continue" -> "||")*)(
        versionOf(complete, "2024-02-01T00:00:00Z")
      )
    )
    val history: PagedCall[(timestamp: Option[Instant])] =
      ImageInfo.history(File("A.jpg"), ImageInfo.timestamp)
    wiki(backend).pager(history).all.map(_.timestamp) shouldBe
      Vector(at("2024-03-01T00:00:00Z"), at("2024-02-01T00:00:00Z"))
    backend.assertExhausted()
  }

  it should "send the limit the params set" in {
    val backend = ScriptedBackend.sync(
      ii("File:A.jpg", "iiprop" -> "timestamp", "iilimit" -> "2")(
        versionOf(complete, "2024-03-01T00:00:00Z")
      )
    )
    val history = ImageInfo.history(File("A.jpg"), ImageInfo.timestamp, ImageInfoParams().limit(2))
    wiki(backend).pager(history).all should have size 1
    backend.assertExhausted()
  }

  it should "give no items for a missing file, a page without imageinfo or no query" in {
    val ask = ii("File:A.jpg", "iiprop" -> "timestamp", "iilimit" -> "max")
    val backend = ScriptedBackend.sync(
      ask(
        Reply.json(
          """{"batchcomplete":true,"query":{"pages":""" +
            """[{"ns":6,"title":"File:A.jpg","missing":true}]}}"""
        )
      ),
      ask(
        Reply.json(
          """{"batchcomplete":true,"query":{"pages":""" +
            """[{"pageid":1001,"ns":6,"title":"File:A.jpg"}]}}"""
        )
      ),
      ask(Reply.json("""{"batchcomplete":true}"""))
    )
    val history = ImageInfo.history(File("A.jpg"), ImageInfo.timestamp)
    for _ <- 1 to 3 do wiki(backend).pager(history).all shouldBe empty
    backend.assertExhausted()
  }

  "ImageInfo.thumb" should "ask for a width and read the thumbnail" in {
    val module = ImageInfo(ImageInfo.url ++ ImageInfo.thumb, ImageInfoParams().urlwidth(320))
    module.params should contain("iiurlwidth" -> Single("320"))
    module.params should contain("iiprop" -> Multi(Seq("url")))
    val row = (ImageInfo.url ++ ImageInfo.thumb).decode(
      ujson
        .read(
          """{"url":"https://example.org/Example.png",""" +
            """"thumburl":"https://example.org/thumb/Example.png/320px-Example.png",""" +
            """"thumbwidth":320,"thumbheight":240}"""
        )
        .obj
    )
    row.thumburl shouldBe Some("https://example.org/thumb/Example.png/320px-Example.png")
    row.thumbwidth shouldBe Some(320)
    row.thumbheight shouldBe Some(240)
    row.thumbattribs shouldBe None // the answer of MediaWiki 1.43 to 1.46
  }

  it should "leave the thumbnail empty when none was asked for" in {
    val row = (ImageInfo.url ++ ImageInfo.thumb).decode(
      ujson.read("""{"url":"https://example.org/Example.png"}""").obj
    )
    row.thumburl shouldBe None
    row.thumbwidth shouldBe None
    row.thumbheight shouldBe None
    row.thumbattribs shouldBe None
  }

  it should "read the thumbnail's HTML attributes of MediaWiki 1.47, an empty array as no attribute" in {
    // The second file's media handler gives an output that keeps the base `getAttribs`.
    val titles = Seq("File:Example.png", "File:Example.ogg")
    val backend = ScriptedBackend.sync(
      ii(titles.mkString("|"), "iiprop" -> "url", "iiurlwidth" -> "320")(fixture("thumb_1_47"))
    )
    val module = ImageInfo(ImageInfo.thumb, ImageInfoParams().urlwidth(320))
    val found = wiki(backend).query.titles(titles.map(PageTitle(_))).prop(module).pages.all
    val thumbs = found.collect { case Found(_, _, _, p, _) => p.imageinfo }.flatten
    val thumb = "https://example.org/images/thumb/7/70/Example.png/"
    thumbs.map(_.thumbattribs) shouldBe Vector(
      Some(
        ujson.Obj(
          "src" -> s"${thumb}320px-Example.png",
          "decoding" -> "async",
          "width" -> 320,
          "height" -> 200,
          "srcset" -> s"${thumb}480px-Example.png 1.5x, ${thumb}640px-Example.png 2x"
        )
      ),
      Some(ujson.Obj())
    )
    thumbs.map(_.thumbwidth) shouldBe Vector(Some(320), Some(320))
    backend.assertExhausted()
  }

  it should "run through a query with the width and height asked for" in {
    val title = "File:Example.png"
    val backend = ScriptedBackend.sync(
      ii(title, "iiprop" -> "url", "iiurlwidth" -> "320", "iiurlheight" -> "200")(
        Reply.json(
          """{"batchcomplete":true,"query":{"pages":[{"pageid":7,"ns":6,"title":"File:Example.png",""" +
            """"imageinfo":[{"url":"https://example.org/Example.png",""" +
            """"thumburl":"https://example.org/thumb/Example.png/320px-Example.png",""" +
            """"thumbwidth":320,"thumbheight":200}]}]}}"""
        )
      )
    )
    val module =
      ImageInfo(ImageInfo.thumb, ImageInfoParams().urlwidth(320).urlheight(200))
    val found = wiki(backend).query.titles(Seq(PageTitle(title))).prop(module).pages.all
    found.collectFirst { case Found(_, _, _, p, _) => p.imageinfo.map(_.thumburl) } shouldBe
      Some(Vector(Some("https://example.org/thumb/Example.png/320px-Example.png")))
    backend.assertExhausted()
  }

  it should "refuse a width or height below 1 inside F, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val query = wiki(backend).query
      .titles(Seq(PageTitle("File:A.jpg")))
      .prop(ImageInfo(ImageInfo.thumb, ImageInfoParams().urlwidth(0)))
      .pages
    the[IllegalArgumentException] thrownBy query.all should
      have message "iiurlwidth must be at least 1 pixel, not 0"
    val history =
      ImageInfo.history(
        File("A.jpg"),
        ImageInfo.thumb,
        ImageInfoParams().urlwidth(320).urlheight(-1)
      )
    the[IllegalArgumentException] thrownBy wiki(backend).pager(history).all should
      have message "iiurlheight must be at least 1 pixel, not -1"
    backend.sent shouldBe empty
    backend.assertExhausted()
  }

  it should "check a width or height set through param in any value form" in {
    val backend = ScriptedBackend.sync()
    def refused(params: ImageInfoParams): String =
      val query =
        wiki(backend).query
          .titles(Seq(PageTitle("File:A.jpg")))
          .prop(ImageInfo(ImageInfo.thumb, params))
          .pages
      (the[IllegalArgumentException] thrownBy query.all).getMessage
    refused(ImageInfoParams().param("iiurlwidth", Multi(Seq("0")))) shouldBe
      "iiurlwidth must be at least 1 pixel, not 0"
    refused(ImageInfoParams().param("iiurlheight", Multi(Seq("320", "200")))) shouldBe
      "iiurlheight must be one whole number of pixels, not 320|200"
    refused(ImageInfoParams().param("iiurlwidth", Flag)) shouldBe
      "iiurlwidth must be one whole number of pixels, not a flag"
    refused(ImageInfoParams().param("iiurlwidth", Single("wide"))) shouldBe
      "iiurlwidth must be one whole number of pixels, not wide"
    backend.sent shouldBe empty
    backend.assertExhausted()
    ImageInfo(ImageInfo.thumb, ImageInfoParams().param("iiurlwidth", Multi(Seq("320")))).params
      .map((name, _) => name) should contain("iiurlwidth")
  }

  it should "refuse a caller's iicontinue in the prop form inside F, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val module = ImageInfo(ImageInfo.url, ImageInfoParams().continue("Example.png|20260101000000"))
    val query = wiki(backend).query.titles(Seq(PageTitle("File:A.jpg"))).prop(module).pages
    (the[IllegalArgumentException] thrownBy query.all).getMessage shouldBe
      "iicontinue is set: the query engine continues prop=imageinfo itself; resume a query from " +
      "its pager's continuation instead"
    backend.sent shouldBe empty
    backend.assertExhausted()
  }
