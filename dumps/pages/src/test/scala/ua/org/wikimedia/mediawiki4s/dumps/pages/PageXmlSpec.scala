package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.lang.management.ManagementFactory
import java.net.{InetAddress, ServerSocket, SocketTimeoutException}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant
import java.util.concurrent.Executors
import javax.xml.stream.XMLInputFactory

import scala.annotation.tailrec
import scala.util.{Random, Try, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import com.sun.management.ThreadMXBean

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.record.*
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.user.UserName

class PageXmlSpec extends AnyFlatSpec with Matchers:

  private val Name = "examplewiki-2026-01-01-p1p9.xml.bz2"

  private val MainSha1 = "0123456789abcdefghijklmnopqrstu"
  private val OtherSha1 = "1123456789abcdefghijklmnopqrstu"
  private val SecretTitle = "Example secret"

  private val Ordinary = """<contributor>
    <username>ExampleUser</username>
    <id>1001</id>
  </contributor>"""

  private val Text = s"""<text bytes="4" sha1="$MainSha1" xml:space="preserve">main</text>"""

  private val MediaInfo = s"""<content>
    <role>mediainfo</role>
    <origin>7001</origin>
    <model>wikibase-mediainfo</model>
    <format>application/json</format>
    <text bytes="2" sha1="$OtherSha1" xml:space="preserve">{}</text>
  </content>"""

  private def revision(
      contributor: String,
      afterIt: String,
      body: String
  ): String = s"""<revision>
    <id>7001</id>
    <parentid>7000</parentid>
    <timestamp>2026-01-02T03:04:05Z</timestamp>
    $contributor
    $afterIt
    <origin>7001</origin>
    <model>wikitext</model>
    <format>text/x-wiki</format>
    $body
    <sha1>$OtherSha1</sha1>
  </revision>"""

  private def page(afterId: String, title: String): String = s"""  <page>
    <title>$title</title>
    <ns>0</ns>
    <id>101</id>
    $afterId
  </page>
"""

  private def page(afterId: String): String = page(afterId, SecretTitle)

  private def withText(body: String): String = page(revision(Ordinary, "", body))

  private def withContributor(contributor: String): String =
    page(revision(contributor, "", Text))

  private def bytesOf(xml: String): Array[Byte] = xml.getBytes(UTF_8)

  private def all(xml: String): Vector[PageText] =
    PageXml.pages(bytesOf(xml), Name, _ => true).toVector

  private def only(xml: String): PageText =
    val found = all(xml)
    found should have size 1
    found.head

  /** What is wrong with `xml`, whose title no message may tell. */
  private def damage(xml: String): String =
    val what = intercept[DumpError.Damaged](all(xml)).what
    what should startWith(s"$Name: ")
    (what should not).include(SecretTitle)
    what

  /** The pages given before the end, and what ended them if it was not the end of the piece. */
  private def drained(pages: Iterator[PageText]): (Vector[PageText], Option[Throwable]) =
    @tailrec
    def go(found: Vector[PageText]): (Vector[PageText], Option[Throwable]) =
      Try(pages.nextOption()).fold(e => Left(e), Right(_)) match
        case Left(error)       => (found, Some(error))
        case Right(None)       => (found, None)
        case Right(Some(page)) => go(found :+ page)
    go(Vector.empty)

  "A page" should "have every field of the file" in {
    val xml = """  <page>
      |    <title>Користувач:Example user/Приклад</title>
      |    <ns>2</ns>
      |    <id>101</id>
      |    <redirect title="Example &amp; target" />
      |    <revision>
      |      <id>7001</id>
      |      <parentid>7000</parentid>
      |      <timestamp>2026-01-02T03:04:05Z</timestamp>
      |      <contributor>
      |        <username>Example user</username>
      |        <id>1001</id>
      |      </contributor>
      |      <minor />
      |      <comment>an &quot;example&quot;</comment>
      |      <origin>7001</origin>
      |      <model>wikitext</model>
      |      <format>text/x-wiki</format>
      |      <text bytes="4" sha1="0123456789abcdefghijklmnopqrstu" xml:space="preserve">main</text>
      |      <sha1>0123456789abcdefghijklmnopqrstu</sha1>
      |    </revision>
      |  </page>
      |""".stripMargin
    only(xml) shouldBe PageText(
      id = PageId(101),
      namespace = Namespace.User,
      title = PageTitle("Користувач:Example user/Приклад"),
      redirect = Some(PageTitle("Example & target")),
      revision = RevisionId(7001),
      parent = Some(RevisionId(7000)),
      time = Instant.parse("2026-01-02T03:04:05Z"),
      contributor = Contributor.Named(UserId(1001), UserName("Example user")),
      comment = Some("""an "example""""),
      minor = true,
      model = "wikitext",
      text = "main",
      bytes = 4,
      sha1 = Sha1.fromBase36(MainSha1),
      slots = Vector.empty,
      visibility = Visibility()
    )
  }

  it should "have no parent, comment, redirect or minor mark that the file lacks" in {
    val found = only(withText(Text).replace("<parentid>7000</parentid>", ""))
    found.parent shouldBe None
    found.comment shouldBe None
    found.redirect shouldBe None
    found.minor shouldBe false
    only(withText(Text).replace("<parentid>7000<", "<parentid>0<")).parent shouldBe None
  }

  it should "have its text unescaped, with the last line break" in {
    val body = "<text bytes=\"24\" xml:space=\"preserve\">a &lt;b&gt; &amp;amp; ]]&gt; 😀\n</text>"
    only(withText(body)).text shouldBe "a <b> &amp; ]]> 😀\n"
  }

  it should "have an empty text without a SHA-1" in {
    val found = only(withText("""<text bytes="0" />"""))
    found.text shouldBe ""
    found.bytes shouldBe 0
    found.sha1 shouldBe None
    found.visibility shouldBe Visibility()
    only(withText("""<text bytes="0" sha1="" />""")).sha1 shouldBe None
    found.toRecords(codec).map((_, r) => r.content) shouldBe Right(Some(""))
  }

  it should "count the bytes of a text whose length an older file does not give" in {
    only(withText("""<text xml:space="preserve">Приклад</text>""")).bytes shouldBe 14
  }

  it should "tell its hidden parts" in {
    val text = only(withText("""<text bytes="12" deleted="deleted" />"""))
    text.text shouldBe ""
    text.bytes shouldBe 12
    text.visibility shouldBe Visibility(contentHidden = true)

    val comment = only(page(revision(Ordinary, """<comment deleted="deleted" />""", Text)))
    comment.comment shouldBe None
    comment.visibility shouldBe Visibility(commentHidden = true)

    val contributor = only(withContributor("""<contributor deleted="deleted" />"""))
    contributor.contributor shouldBe Contributor.Hidden
    contributor.visibility shouldBe Visibility(contributorHidden = true)
  }

  it should "tell who made it" in {
    def of(fields: String): Contributor =
      only(withContributor(s"<contributor>$fields</contributor>")).contributor
    of("<ip>192.0.2.1</ip>") shouldBe Contributor.Ip("192.0.2.1")
    of("<username>ExampleUser</username><id>0</id>") shouldBe
      Contributor.Unregistered("ExampleUser")
    of("<username>imported&gt;ExampleUser</username><id>0</id>") shouldBe
      Contributor.Unregistered("imported>ExampleUser")
    of("<username>192.0.2.1</username><id>0</id>") shouldBe Contributor.Ip("192.0.2.1")
    of("<username>Example user</username><id>1001</id>") shouldBe
      Contributor.Named(UserId(1001), UserName("Example user"))
  }

  it should "have the main text, and the other slots apart" in {
    val slot = SlotText(
      "mediainfo",
      "wikibase-mediainfo",
      "{}",
      2,
      Sha1.fromBase36(OtherSha1),
      hidden = false
    )
    val empty = """<text bytes="0" />"""
    Vector(Text + MediaInfo -> "main", empty + MediaInfo -> "", MediaInfo + Text -> "main")
      .foreach { (body, text) =>
        val found = only(withText(body))
        found.text shouldBe text
        found.model shouldBe "wikitext"
        found.slots shouldBe Vector(slot)
      }
  }

  it should "not be mistaken in elements that nobody knows" in {
    val unknown =
      "<new><id>9</id><title>x</title><ns>5</ns><text bytes=\"1\">x</text><model>x</model>" +
        "<revision><id>9</id></revision><page><id>9</id></page></new>"
    val plain = withText(Text + MediaInfo)
    val starts =
      Vector("page", "revision", "contributor", "content").map(name => s"<$name>")
    val ends = Vector("page", "revision", "contributor", "content").map(name => s"</$name>")
    val before = starts.foldLeft(plain)((xml, tag) => xml.replace(tag, tag + unknown))
    val both = ends.foldLeft(before)((xml, tag) => xml.replace(tag, unknown + tag))
    only(both) shouldBe only(plain)
    only(unknown + plain + unknown) shouldBe only(plain)
  }

  it should "be refused with a second revision" in {
    val one = revision(Ordinary, "", Text)
    damage(page(one + one)) should (include("page 101") and include("older revisions"))
    // Also where nobody asked for the page: the whole file is of the wrong kind.
    a[DumpError.Damaged] should be thrownBy
      PageXml.pages(bytesOf(page(one + one)), Name, _ => false).toVector
  }

  it should "be refused when a text is only told where to find" in {
    Vector(
      """<text bytes="12" id="7" />""",
      """<text bytes="12" sha1="x" location="tt:7" id="7" />""",
      """<text bytes="12" location="tt:7" />""",
      """<text bytes="0" location="tt:7" />""",
      """<text id="7" />""",
      Text + MediaInfo.replace("bytes=\"2\"", "location=\"tt:7\"").replace(">{}</text>", "></text>")
    ).foreach { body =>
      damage(withText(body)) should (include("page 101") and include("holds no texts"))
    }
    only(withText("""<text bytes="1" id="7">x</text>""")).text shouldBe "x"
  }

  it should "be given with a text that the wiki could not give, and tell so" in {
    val attributes = s"""bytes="12" sha1="$MainSha1""""
    Vector(s"<text $attributes />", s"""<text $attributes xml:space="preserve"></text>""").foreach {
      body =>
        val found = only(withText(body + MediaInfo))
        found.textMissing shouldBe true
        found.text shouldBe ""
        found.bytes shouldBe 12
        found.sha1 shouldBe Sha1.fromBase36(MainSha1)
        found.visibility shouldBe Visibility()
        found.slots.map(_.textMissing) shouldBe Vector(false)
        only(withText(body))
          .toRecords(codec)
          .map((page, r) => (page.length, r.bytes, r.sha1, r.content)) shouldBe
          Right((Some(12L), Some(12L), Sha1.fromBase36(MainSha1), None))
        found.toRecords(codec).map((_, r) => r.content) shouldBe Right(None)
    }
    val slot = only(withText(Text + MediaInfo.replace(">{}</text>", "></text>")))
    slot.textMissing shouldBe false
    slot.slots.map(s => (s.textMissing, s.text, s.bytes)) shouldBe Vector((true, "", 2L))
  }

  it should "tell a hidden main text and a hidden other one apart" in {
    val hidden = """<text bytes="12" deleted="deleted" />"""
    val hiddenSlot = MediaInfo.replaceAll("<text.*</text>", hidden)

    val other = only(withText(Text + hiddenSlot))
    other.visibility shouldBe Visibility()
    other.slots.map(_.hidden) shouldBe Vector(true)
    other.toRecords(codec).map((_, r) => (r.content, r.visibility)) shouldBe
      Right((Some("main"), Visibility()))
    only(withText("""<text bytes="12" />""" + hiddenSlot)).textMissing shouldBe true

    val main = only(withText(hidden + MediaInfo))
    main.visibility shouldBe Visibility(contentHidden = true)
    main.slots.map(s => s.hidden -> s.text) shouldBe Vector(false -> "{}")
    main.toRecords(codec).map((_, r) => (r.content, r.visibility)) shouldBe
      Right((None, Visibility(contentHidden = true)))
  }

  it should "not take another text for one that the wiki could not give" in {
    val empty = """<text bytes="0" />"""
    val hidden = """<text bytes="12" deleted="deleted" />"""
    // A size that is not the text's length, as some content models have.
    val odd = """<text bytes="99">main</text>"""
    Vector(empty, hidden, odd, Text, """<text />""").foreach { body =>
      val found = only(withText(body + MediaInfo.replaceAll("<text.*</text>", body)))
      withClue(body)(
        (found.textMissing, found.slots.map(_.textMissing)) shouldBe (false, Vector(false))
      )
    }
    only(withText(hidden + MediaInfo.replaceAll("<text.*</text>", hidden))).slots
      .map(_.hidden) shouldBe Vector(true)
  }

  it should "be refused when a part is missing or does not read" in {
    val good = withText(Text)
    Vector(
      "<id>101</id>" -> "",
      "<id>101</id>" -> s"<id>$SecretTitle</id>",
      "<ns>0</ns>" -> "<ns>99999999999</ns>",
      s"<title>$SecretTitle</title>" -> ""
    ).foreach((from, to) => damage(good.replace(from, to)): Unit)
    Vector(
      "<id>7001</id>" -> "",
      "<parentid>7000<" -> s"<parentid>$SecretTitle<",
      "2026-01-02T03:04:05Z" -> SecretTitle,
      "<id>1001</id>" -> s"<id>$SecretTitle</id>",
      Ordinary -> "",
      Ordinary -> "<contributor />",
      "<model>wikitext</model>" -> "",
      Text -> "",
      "bytes=\"4\"" -> s"bytes=\"$SecretTitle\"",
      MainSha1 -> SecretTitle,
      ">main<" -> s"><b>$SecretTitle</b><",
      ">main<" -> s">&$SecretTitle;<",
      ">main<" -> ">&nosuch;<"
    ).foreach { (from, to) =>
      good should include(from)
      withClue(s"$from -> $to: ")(damage(good.replace(from, to)) should include("page 101"))
    }
    damage(page("")) should include("page 101")
  }

  "A piece" should "give its pages in order, one by one" in {
    val xml = (1 to 5).map(i => MadeExport.page(i, s"Example $i", s"text $i")).mkString
    all(xml).map(p => p.id.value -> p.text) shouldBe (1 to 5).map(i => i.toLong -> s"text $i")
    PageXml.pages(bytesOf(xml), Name, _ => true).take(2).map(_.id.value).toVector shouldBe
      Vector(1L, 2L)
    val pages = PageXml.pages(bytesOf(xml), Name, _ => true)
    pages.size shouldBe 5
    a[NoSuchElementException] should be thrownBy pages.next()
  }

  it should "have no page when it holds the end of the export alone" in {
    all(MadeExport.End) shouldBe Vector.empty
    all("") shouldBe Vector.empty
    all(withText(Text) + MadeExport.End) should have size 1
  }

  it should "be damaged when something follows the end of the export" in {
    val (pages, error) = drained(
      PageXml.pages(bytesOf(withText(Text) + MadeExport.End + withText(Text)), Name, _ => true)
    )
    pages should have size 1
    error.map(_.getClass) shouldBe Some(classOf[DumpError.Damaged])
  }

  it should "give the pages before a damaged one, and then the same failure" in {
    val good = MadeExport.page(1, "Example", "text")
    val xml = good + withText(Text).replace("7001", "x") + good
    val pages = PageXml.pages(bytesOf(xml), Name, _ => true)
    val (found, error) = drained(pages)
    found.map(_.id.value) shouldBe Vector(1L)
    error.map(_.getMessage).getOrElse("") should include("page 101")
    drained(pages) shouldBe (Vector.empty, error)

    val cut = good + withText(Text).dropRight(20)
    drained(PageXml.pages(bytesOf(cut), Name, _ => true)) match
      case (found, Some(error: DumpError.Damaged)) =>
        found should have size 1
        error.what should include("page 101")
      case other => fail(s"not damaged: $other")
    val between = good + "<page><title>"
    damage(between) should include("after page 1")
  }

  it should "never fail otherwise than as damaged" in {
    val random = Random(7)
    val good = bytesOf(MadeExport.page(1, SecretTitle, "a <b> 😀") + withText(Text + MediaInfo))
    (1 to 5000).foreach { round =>
      val bytes = good.clone
      (0 to random.nextInt(3)).foreach { _ =>
        bytes(random.nextInt(bytes.length)) = random.nextInt(256).toByte
      }
      drained(PageXml.pages(bytes, Name, _ => true)) match
        case (_, Some(error: DumpError.Damaged)) =>
          error.what should startWith(s"$Name: ")
          (error.what should not).include(SecretTitle)
        case (_, Some(other)) => fail(s"round $round", other)
        case (_, None)        => succeed
    }
  }

  it should "leave out the pages not wanted, told by their heads" in {
    val redirect =
      withText(Text).replace("<id>101</id>", "<id>102</id><redirect title=\"Example 3\" />")
    val seen = Vector.newBuilder[PageHead]
    val found = PageXml.pages(
      bytesOf(withText(Text) + redirect + MadeExport.page(3, "Example 3", "x")),
      Name,
      head =>
        seen += head
        head.redirect.isDefined
    )
    found.map(_.id).toVector shouldBe Vector(PageId(102))
    seen.result() shouldBe Vector(
      PageHead(PageId(101), Namespace.Main, PageTitle(SecretTitle), None),
      PageHead(PageId(102), Namespace.Main, PageTitle(SecretTitle), Some(PageTitle("Example 3"))),
      PageHead(PageId(3), Namespace.Main, PageTitle("Example 3"), None)
    )
  }

  it should "pass on a failure of the caller's" in {
    val failure = IllegalStateException("example")
    val pages = PageXml.pages(bytesOf(withText(Text)), Name, _ => throw failure)
    the[IllegalStateException] thrownBy pages.hasNext should be theSameInstanceAs failure
  }

  it should "not make the text of a page not wanted into a string" in {
    // Little markup: the JDK's parser itself allocates 16 bytes for each `&lt;`, which it counts.
    val text = ("Приклад example ".repeat(50) + "<b>\n").repeat(18_000)
    val piece = bytesOf(MadeExport.page(1, "Example", text))
    piece.length should be > 20_000_000
    val threads = ManagementFactory.getThreadMXBean match
      case bean: ThreadMXBean => bean
      case _                  => cancel("this JVM does not count what a thread allocates")
    def allocated(wanted: Boolean): Long =
      val id = Thread.currentThread.threadId
      val before = threads.getThreadAllocatedBytes(id)
      PageXml.pages(piece, Name, _ => wanted).size shouldBe (if wanted then 1 else 0)
      threads.getThreadAllocatedBytes(id) - before
    allocated(false) should be < 5_000_000L
    allocated(true) should be > 20_000_000L
  }

  it should "be read whole whatever the JVM's limits for entities are" in {
    val text = "<".repeat(1_000_000)
    val piece = bytesOf(MadeExport.page(1, "Example", text))
    PageXml.pages(piece, Name, _ => true).next().text == text shouldBe true

    // A factory reads the limits when it is made, so the properties are set for that moment only:
    // they are the whole JVM's, and a factory made elsewhere just then would have them too.
    def limited(make: () => XMLInputFactory): XMLInputFactory =
      val limits = Vector(
        "jdk.xml.totalEntitySizeLimit",
        "jdk.xml.maxGeneralEntitySizeLimit",
        "jdk.xml.entityExpansionLimit",
        "jdk.xml.entityReplacementLimit"
      )
      val before = limits.map(name => name -> Option(System.getProperty(name)))
      limits.foreach(System.setProperty(_, "1000"))
      try make()
      finally
        before.foreach((name, value) =>
          value.fold(System.clearProperty(name))(System.setProperty(name, _))
        )
    def read(factory: XMLInputFactory): String =
      PageXml.pages(piece, Name, _ => true, factory).next().text
    read(limited(() => PageXml.newFactory())) == text shouldBe true
    a[DumpError.Damaged] should be thrownBy
      read(limited(() => XMLInputFactory.newDefaultFactory()))
  }

  it should "be read on several threads at once" in {
    val pieces = Vector.tabulate(200)(i => bytesOf(MadeExport.page(i + 1L, "Example", s"text $i")))
    Using.resource(Executors.newFixedThreadPool(8)) { pool =>
      val read = pieces.map(p => pool.submit(() => PageXml.pages(p, Name, _ => true).next().text))
      read.map(_.get) shouldBe pieces.indices.map(i => s"text $i")
    }
  }

  "A document type" should "be refused, and nothing fetched" in {
    Using.resource(ServerSocket(0, 1, InetAddress.getLoopbackAddress)) { server =>
      server.setSoTimeout(200)
      val address = s"http://127.0.0.1:${server.getLocalPort}/example.dtd"
      Vector(
        s"""<!DOCTYPE mediawiki SYSTEM "$address">""",
        s"""<!DOCTYPE mediawiki [<!ENTITY % e SYSTEM "$address"> %e;]>""",
        s"""<!DOCTYPE mediawiki [<!ENTITY e SYSTEM "$address">]>"""
      ).foreach { declaration =>
        a[DumpError.Damaged] should be thrownBy
          PageXml.head(bytesOf(s"<?xml version=\"1.0\"?>\n$declaration\n${MadeExport.Head}"), Name)
        a[DumpError.Damaged] should be thrownBy all(declaration + withText(Text))
      }
      a[SocketTimeoutException] should be thrownBy server.accept()
    }
  }

  private val codec = PageXml.head(bytesOf(MadeExport.Head), Name).titleCodec

  "The records of a page" should "have what the page has" in {
    val xml = withText(Text)
      .replace("<ns>0</ns>", "<ns>4</ns>")
      .replace(SecretTitle, "Приклад:Example")
      .replace("<id>101</id>", "<id>101</id><redirect title=\"Обговорення:Target\" />")
      .replace("<origin>", "<minor /><comment>example</comment><origin>")
    only(xml).toRecords(codec) shouldBe Right(
      (
        PageRecord(
          pageId = PageId(101),
          title = Title(Namespace.Project, TitleText("Example")),
          redirect = Some(true),
          redirectTarget = Some(Title(Namespace.Talk, TitleText("Target"))),
          latestRevId = Some(RevisionId(7001)),
          length = Some(4),
          contentModel = Some("wikitext"),
          touched = None
        ),
        RevisionRecord(
          revId = RevisionId(7001),
          pageId = Some(PageId(101)),
          parentId = Some(RevisionId(7000)),
          timestamp = Instant.parse("2026-01-02T03:04:05Z"),
          contributor = Some(Contributor.Named(UserId(1001), UserName("ExampleUser"))),
          comment = Some("example"),
          minor = Some(true),
          bytes = Some(4),
          sha1 = Sha1.fromBase36(MainSha1),
          content = Some("main"),
          contentModel = Some("wikitext"),
          visibility = Visibility()
        )
      )
    )
    only(withText(Text))
      .toRecords(codec)
      .map((page, _) => page.redirect -> page.redirectTarget) shouldBe
      Right(Some(false) -> None)
  }

  it should "not take a hidden text for an empty one" in {
    val hidden = only(withText("""<text bytes="12" deleted="deleted" />"""))
    hidden.toRecords(codec).map((_, r) => (r.content, r.bytes, r.visibility)) shouldBe
      Right((None, Some(12L), Visibility(contentHidden = true)))
  }

  it should "have the size of all slots in the revision, and no SHA-1 of one of them" in {
    only(withText(Text + MediaInfo))
      .toRecords(codec)
      .map((page, r) => (page.length, r.bytes, r.sha1, r.content)) shouldBe
      Right((Some(4L), Some(6L), None, Some("main")))
  }

  it should "be refused with a title that is none" in {
    only(page(revision(Ordinary, "", Text), "Example [x]")).toRecords(codec) shouldBe
      Left(TitleError.IllegalCharacter('['))
    val target = withText(Text).replace("<ns>", "<redirect title=\"a|b\" /><ns>")
    only(target).toRecords(codec) shouldBe Left(TitleError.IllegalCharacter('|'))
  }

  "The head of a file" should "have the site's names and namespaces" in {
    val xml = MadeExport.Head
      .replace(
        "<namespace key=\"4\" case=\"first-letter\"",
        "<namespace key=\"4\" case=\"case-sensitive\""
      )
      .replace("<siteinfo>", "<new><sitename>x</sitename></new><siteinfo><new><case>x</case></new>")
    val head = PageXml.head(bytesOf(xml), Name)
    head.siteName shouldBe "Приклад"
    head.database shouldBe "examplewiki"
    head.generator shouldBe "MediaWiki Content File Export 0.0.0"
    head.caseRule shouldBe NamespaceInfo.Case.FirstLetter
    head.namespaces.map(n => (n.id.value, n.name, n.caseRule)) shouldBe Vector(
      (-1, "Спеціальна", NamespaceInfo.Case.FirstLetter),
      (0, "", NamespaceInfo.Case.FirstLetter),
      (1, "Обговорення", NamespaceInfo.Case.FirstLetter),
      (4, "Приклад", NamespaceInfo.Case.CaseSensitive)
    )
  }

  it should "give a namespace without a case rule the site's" in {
    val xml = MadeExport.Head
      .replace("<case>first-letter</case>", "<case>case-sensitive</case>")
      .replace("key=\"1\" case=\"first-letter\"", "key=\"1\"")
    val head = PageXml.head(bytesOf(xml), Name)
    head.caseRule shouldBe NamespaceInfo.Case.CaseSensitive
    head.namespaces.map(_.caseRule).count(_ == NamespaceInfo.Case.CaseSensitive) shouldBe 1
  }

  it should "read titles by the file's own names, and by the canonical ones" in {
    codec.read("Приклад:A") shouldBe Right(Title(Namespace.Project, TitleText("A")))
    codec.read("Project:A") shouldBe Right(Title(Namespace.Project, TitleText("A")))
  }

  it should "be refused when a part is missing" in {
    Vector("sitename", "dbname", "generator", "case", "namespaces", "siteinfo").foreach { element =>
      val what = intercept[DumpError.Damaged] {
        PageXml.head(bytesOf(MadeExport.Head.replace(element, "x")), Name)
      }.what
      what should startWith(s"$Name: ")
    }
    Vector("key=\"1\"" -> "key=\"x\"", "key=\"1\"" -> "k=\"1\"").foreach { (from, to) =>
      a[DumpError.Damaged] should be thrownBy
        PageXml.head(bytesOf(MadeExport.Head.replace(from, to)), Name)
    }
  }
