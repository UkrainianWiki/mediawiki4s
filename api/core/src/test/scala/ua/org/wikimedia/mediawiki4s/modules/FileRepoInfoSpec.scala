package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.model.FileRepositoryInfo
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.record.{FileFacts, FileKind}
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.{File, FileName, FileRepository, FileRules}
import ua.org.wikimedia.mediawiki4s.{DecodeError, Wiki}

class FileRepoInfoSpec extends AnyFlatSpec with Matchers:

  private val Repositories =
    """[{"name":"shared","displayname":"Shared files","local":false,
      |"rootUrl":"//upload.wikimedia.org/wikipedia/commons",
      |"url":"//upload.wikimedia.org/wikipedia/commons",
      |"thumbUrl":"//thumb.wikimedia.org/wikipedia/commons/thumb"},
      |{"name":"local","displayname":"ExampleWiki","local":true,"rootUrl":"/images"}]""".stripMargin

  "FileRepoInfo" should "read the repositories in the wiki's order" in {
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "meta" -> "filerepoinfo")(
        Reply.json(s"""{"batchcomplete":true,"query":{"repos":$Repositories}}""")
      )
    )
    Wiki(TestWiki.config, backend).call(FileRepoInfo()) shouldBe Vector(
      FileRepositoryInfo(
        name = "shared",
        displayName = "Shared files",
        isLocal = false,
        url = "//upload.wikimedia.org/wikipedia/commons",
        thumbUrl = "//thumb.wikimedia.org/wikipedia/commons/thumb"
      ),
      FileRepositoryInfo("local", "ExampleWiki", isLocal = true, "/images", "/images/thumb")
    )
    backend.assertExhausted()
  }

  private def rules(query: String): FileRules =
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "meta" -> "filerepoinfo|siteinfo",
        "siprop" -> "general|defaultoptions"
      )(Reply.json(s"""{"batchcomplete":true,"query":$query}"""))
    )
    val read = Wiki(TestWiki.config, backend).call(FileRepoInfo.rules())
    backend.assertExhausted()
    read

  private val Commons = FileRepository(
    "//upload.wikimedia.org/wikipedia/commons",
    "//thumb.wikimedia.org/wikipedia/commons/thumb",
    FileRules.WikimediaWidths,
    FileRules.WikimediaLongestName
  )

  "FileRepoInfo.rules" should "be Wikimedia's where the pictures are on its servers" in {
    val own = "//upload.wikimedia.org/wikipedia/uk"
    val repositories = Repositories.replace("\"/images\"", s"\"$own\"")
    rules(
      s"""{"repos":$repositories,"general":{"thumblimits":{"0":180,"1":250,"2":400}},
         |"defaultoptions":{"thumbsize":1}}""".stripMargin
    ) shouldBe FileRules(
      repositories =
        Map("shared" -> Commons, "local" -> FileRepository.ofWikimedia(own, s"$own/thumb")),
      defaultWidth = 250,
      largestDrawing = FileRules.WikimediaLargestDrawing,
      uploadPage = None
    )
  }

  it should "be MediaWiki's own elsewhere, but for the files of Commons" in {
    val read = rules(
      s"""{"repos":$Repositories,
         |"general":{"thumblimits":[120,150,300]},"defaultoptions":{"thumbsize":"2"}}""".stripMargin
    )
    read shouldBe FileRules(
      repositories = Map(
        "shared" -> Commons,
        "local" ->
          FileRepository("/images", "/images/thumb", Vector.empty, FileRules.LongestName)
      ),
      defaultWidth = 300,
      largestDrawing = FileRules.LargestDrawing,
      uploadPage = None
    )
  }

  it should "take 250 for a wiki that does not tell its width" in {
    rules("""{"repos":[],"general":{}}""").defaultWidth shouldBe 250
  }

  "ImageInfo.facts" should "tell what a picture needs of a file, of a shared one too" in {
    val page = """"imageinfo":[{"canonicaltitle":"File:Example.jpg","width":172,"height":178,
      |"size":9022,"mime":"image/jpeg"}]""".stripMargin
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "titles" -> "File:Old name.jpg|File:Example.jpg|File:None.jpg",
        "prop" -> "imageinfo",
        "iiprop" -> "canonicaltitle|mime|size"
      )(
        Reply.json(
          s"""{"batchcomplete":true,"query":{"pages":[
             |{"pageid":101,"ns":6,"title":"File:Old name.jpg","imagerepository":"local",$page},
             |{"ns":6,"title":"File:Example.jpg","missing":true,"known":true,
             |"imagerepository":"shared",$page},
             |{"ns":6,"title":"File:None.jpg","missing":true,"imagerepository":""}]}}""".stripMargin
        )
      )
    )
    val names = Seq("Old name.jpg", "Example.jpg", "None.jpg").map(File(_))
    val found =
      Wiki(TestWiki.config, backend).query.titles(names).prop(ImageInfo.facts()).pages.all
    val example =
      FileFacts(
        FileName("Example.jpg"),
        "local",
        172,
        178,
        "image/jpeg",
        bytes = 9022,
        seconds = 0,
        pageCount = None,
        languages = Set.empty
      )
    example.kind shouldBe FileKind.Jpeg
    found.map {
      case PageResult.Found(props = row) => row.imageinfo
      case PageResult.Known(props = row) => row.imageinfo
      case _                             => None
    } shouldBe Vector(Some(example), Some(example.copy(repository = "shared")), None)
    backend.assertExhausted()
  }

  it should "tell how long a sound is and how many pages a book has" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "titles" -> "File:Example.ogg|File:Example.pdf",
        "prop" -> "imageinfo",
        "iiprop" -> "canonicaltitle|mime|size"
      )(
        Reply.json(
          """{"batchcomplete":true,"query":{"pages":[
            |{"pageid":101,"ns":6,"title":"File:Example.ogg","imagerepository":"local",
            |"imageinfo":[{"canonicaltitle":"File:Example.ogg","size":5000,"width":0,"height":0,
            |"duration":12.5,"mime":"application/ogg"}]},
            |{"pageid":102,"ns":6,"title":"File:Example.pdf","imagerepository":"local",
            |"imageinfo":[{"canonicaltitle":"File:Example.pdf","size":9000,"width":600,
            |"height":800,"pagecount":3,"mime":"application/pdf"}]}]}}""".stripMargin
        )
      )
    )
    val names = Seq("Example.ogg", "Example.pdf").map(File(_))
    Wiki(TestWiki.config, backend).query
      .titles(names)
      .prop(ImageInfo.facts())
      .pages
      .all
      .collect { case PageResult.Found(props = row) => row.imageinfo }
      .flatten
      .map(one => (one.mime, one.bytes, one.seconds, one.pageCount)) shouldBe
      Vector(("application/ogg", 5000L, 12.5, None), ("application/pdf", 9000L, 0.0, Some(3)))
  }

  it should "fail for a file without its size" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "titles" -> "File:Example.jpg",
        "prop" -> "imageinfo",
        "iiprop" -> "canonicaltitle|mime|size"
      )(
        Reply.json(
          """{"batchcomplete":true,"query":{"pages":[{"pageid":101,"ns":6,
            |"title":"File:Example.jpg","imagerepository":"local",
            |"imageinfo":[{"canonicaltitle":"File:Example.jpg","mime":"image/jpeg"}]}]}}""".stripMargin
        )
      )
    )
    val wiki = Wiki(TestWiki.config, backend)
    a[DecodeError] should be thrownBy
      wiki.query.titles(Seq(File("Example.jpg"))).prop(ImageInfo.facts()).pages.all
  }
