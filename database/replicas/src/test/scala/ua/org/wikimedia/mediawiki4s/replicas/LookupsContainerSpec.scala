package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.Container
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.record.*
import ua.org.wikimedia.mediawiki4s.session.UserGroup
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** The lookups on the two servers of `scripts/replica-container.sh`, whose rows are in
  * `docker/replicas/rows.sql`.
  */
class LookupsContainerSpec extends AnyFlatSpec with Matchers with NeedsReplicaContainer:

  private def uk: WikiReplica = ReplicaContainer.replicas.wiki("uk.wikipedia")

  /** Its links tables are on the server of their own. */
  private def commons: WikiReplica = ReplicaContainer.replicas.wiki("commons.wikimedia")

  private val quoted =
    Page(
      PageId(104),
      Title(Namespace.Main, TitleText("Приклад з 'лапками' і \\ 50%")),
      redirect = false,
      40,
      RevisionId(7004)
    )

  "pages" should "be found by their ids, a redirect among them, and a missing one not" taggedAs
    Container in:
      val found = uk.pages(Seq(103L, 104L, 999L).map(PageId(_)))

      found.keySet shouldBe Set(PageId(103), PageId(104))
      found(PageId(104)) shouldBe quoted
      found(PageId(103)).redirect shouldBe true
      found(PageId(103)).title shouldBe Title(Namespace.Talk, TitleText("Приклад сторінки"))

  it should "be found by their titles, whatever is in one" taggedAs Container in:
    val talk = Title(Namespace.Talk, TitleText("Приклад_сторінки"), Some("Example"))
    // The pattern signs of a title are plain characters, and its case counts.
    val others = Vector("Приклад з 'лапками' і \\ 50x", "приклад сторінки", "%")
      .map(text => Title(Namespace.Main, TitleText(text)))

    val found = uk.pagesByTitle(Vector(quoted.title, talk) ++ others)

    found.keySet shouldBe Set(quoted.title, talk)
    found(quoted.title) shouldBe quoted
    found(talk).id shouldBe PageId(103)

  it should "be found in a list longer than one query takes" taggedAs Container in:
    uk.pages((1L to 1101L).map(PageId(_))).keySet shouldBe
      Set(101L, 102L, 103L, 104L).map(PageId(_))

  "accounts" should "have the groups whose time is not over" taggedAs Container in:
    val name = UserName("ExampleUser")
    val account = Account(
      UserId(1001),
      name,
      Some(Instant.parse("2025-01-02T03:04:05Z")),
      Some(12),
      temporary = false,
      Set(UserGroup.Sysop, UserGroup.of("example"))
    )

    uk.accounts(Seq(name, UserName("exampleUser"), UserName("Missing user"))) shouldBe
      Map(name -> account)
    uk.accountsById(Seq(UserId(1001))) shouldBe Map(UserId(1001) -> account)

  it should "be temporary, with neither groups nor an edit count" taggedAs
    Container in:
      uk.accountsById(Seq(UserId(1002))) shouldBe Map(
        UserId(1002) -> Account(
          UserId(1002),
          UserName("~2026-1"),
          Some(Instant.parse("2026-01-02T03:04:05Z")),
          None,
          temporary = true,
          Set.empty
        )
      )

  it should "not be found when a block hides them" taggedAs Container in:
    uk.accounts(Seq(UserName("ExampleHidden"))) shouldBe Map.empty
    uk.accountsById(Seq(UserId(1003))) shouldBe Map.empty

  private val Start = Instant.parse("2000-01-01T00:00:00Z")
  private val End = Instant.parse("2027-01-01T00:00:00Z")

  private val user = Contributor.Named(UserId(1001), UserName("ExampleUser"))
  private val temporary = Contributor.Temporary(UserId(1002), UserName("~2026-1"))
  private val blocked = Contributor.Named(UserId(1003), UserName("ExampleHidden"))

  private def ids(revisions: Iterable[Revision]): Vector[Long] =
    revisions.map(_.record.revId.value).toVector.sorted

  private def byId(revisions: Iterable[Revision]): Map[Long, Revision] =
    revisions.map(revision => revision.record.revId.value -> revision).toMap

  "first revisions" should "be the earliest by time, also of a merged history" taggedAs
    Container in:
      val first = uk.firstRevisions(Seq(101L, 102L, 103L, 104L, 999L).map(PageId(_)))

      // Page 103 has no revision here, and there is no page 999. Page 104 has two in its first second.
      first.view.mapValues(_.record.revId.value).toMap shouldBe
        Map(PageId(101) -> 7010L, PageId(102) -> 7005L, PageId(104) -> 7003L)
      first(PageId(101)) shouldBe Revision(
        RevisionRecord(
          RevisionId(7010),
          Some(PageId(101)),
          parentId = None,
          Instant.parse("2020-01-02T03:04:05Z"),
          Some(user),
          Some("50% готово"),
          minor = Some(false),
          bytes = Some(50),
          sha1 = None,
          content = None,
          contentModel = None
        ),
        Revision.Parent.First
      )

  it should "be found for a list longer than one query takes" taggedAs Container in:
    val many = PageId(101) +: (1000L to 1500L).map(PageId(_)) :+ PageId(104)

    uk.firstRevisions(many).keySet shouldBe Set(PageId(101), PageId(104))

  "revisions of pages" should "be without what is hidden in each" taggedAs Container in:
    val found = byId(uk.revisionsOf(Seq(PageId(102)), Start, End).toVector)

    found.keySet shouldBe Set(7002L, 7005L, 7006L, 7007L)
    found.view.mapValues(_.record.visibility).toMap shouldBe Map(
      7005L -> Visibility(contentHidden = true),
      7006L -> Visibility(commentHidden = true),
      7007L -> Visibility(contributorHidden = true),
      7002L -> Visibility()
    )
    found.view.mapValues(_.record.bytes).toMap shouldBe
      Map(7005L -> None, 7006L -> Some(11L), 7007L -> Some(12L), 7002L -> Some(10L))
    found.view.mapValues(_.record.comment).toMap shouldBe Map(
      7005L -> Some("500 готово"),
      7006L -> None,
      7007L -> Some("йод"),
      7002L -> Some("")
    )
    found.view.mapValues(_.record.contributor).toMap shouldBe Map(
      7005L -> Some(user),
      7006L -> Some(temporary),
      7007L -> Some(Contributor.Hidden),
      7002L -> Some(blocked)
    )
    found.view.mapValues(_.parent).toMap shouldBe Map(
      7005L -> Revision.Parent.First,
      7006L -> Revision.Parent.Unreadable,
      7007L -> Revision.Parent.Known(RevisionId(7006), 11),
      7002L -> Revision.Parent.Known(RevisionId(7007), 12)
    )

  it should "have no readable parent when it is deleted or was not noted" taggedAs Container in:
    val found = byId(uk.revisionsOf(Seq(PageId(104)), Start, End).toVector)

    found.view.mapValues(_.parent).toMap shouldBe
      Vector(7003L, 7004L, 7008L).map(_ -> Revision.Parent.Unreadable).toMap
    found.view.mapValues(_.record.parentId).toMap shouldBe
      Map(7003L -> None, 7004L -> Some(RevisionId(6999)), 7008L -> Some(RevisionId(7003)))
    found(7003).record.bytes shouldBe None

  it should "be from the first instant on and before the last" taggedAs Container in:
    val pages = Seq(PageId(101))
    val at = Instant.parse("2026-01-02T03:04:05Z")

    ids(uk.revisionsOf(pages, at, End).toVector) shouldBe Vector(7001)
    ids(uk.revisionsOf(pages, at.plusMillis(1), End).toVector) shouldBe Vector.empty
    ids(uk.revisionsOf(pages, Start, at).toVector) shouldBe Vector(7000, 7010)
    ids(uk.revisionsOf(pages, Start, at.plusMillis(1)).toVector) shouldBe Vector(7000, 7001, 7010)

  it should "be found for a list longer than one query takes, and only as many as taken" taggedAs
    Container in:
      val many = PageId(101) +: (1000L to 1500L).map(PageId(_)) :+ PageId(104)
      val rows = uk.revisionsOf(many, Start, End)

      ids(rows.toVector) shouldBe Vector(7000, 7001, 7003, 7004, 7008, 7010)
      rows.take(2).map(_.record.pageId).distinct shouldBe Vector(Some(PageId(101)))
      rows.take(4).size shouldBe 4

  "revisions by users" should "be those of two accounts and an address" taggedAs Container in:
    val users = Seq[UserName | UserTarget.Actor](
      UserName("ExampleUser"),
      UserTarget.Name(UserName("ExampleUser")),
      UserTarget.Temp(UserName("~2026-1")),
      UserTarget.Ip("192.0.2.1")
    )
    val found = uk.revisionsBy(users, Start, End).toVector

    ids(found) shouldBe Vector(7001, 7003, 7004, 7005, 7006, 7008, 7010)
    byId(found)(7001).record.contributor shouldBe Some(Contributor.Ip("192.0.2.1"))
    byId(found)(7001).delta shouldBe Some(20)
    ids(uk.revisionsBy(users, Instant.parse("2026-01-04T00:00:00Z"), End).toVector) shouldBe
      Vector(7004)

  it should "be found for an account that a block hides, and not where the user is hidden" taggedAs
    Container in:
      val users = Seq(UserName("ExampleHidden"), UserName("ExampleSuppressed"))

      ids(uk.revisionsBy(users, Start, End).toVector) shouldBe Vector(7002)

  it should "be found for an imported author" taggedAs Container in:
    val found = uk.revisionsBy(Seq(UserTarget.Interwiki("w>Example")), Start, End).toVector

    found.map(_.record.contributor) shouldBe Vector(Some(Contributor.Unregistered("w>Example")))

  "revisions mentioning a text" should "have it in their summaries, in any case" taggedAs
    Container in:
      def mentioning(text: String): Vector[Long] =
        ids(uk.revisionsMentioning(text, Start, End).toVector)

      mentioning("50%") shouldBe Vector(7010)
      mentioning("50") shouldBe Vector(7005, 7010)
      mentioning("5_") shouldBe Vector.empty
      mentioning("#ПРИКЛАД") shouldBe Vector(7001)
      mentioning("Й") shouldBe Vector(7007)
      mentioning("и") shouldBe Vector(7001)
      // The summary that holds it is hidden.
      mentioning("прихований") shouldBe Vector.empty
      mentioning("'") shouldBe Vector.empty
      mentioning("\\") shouldBe Vector(7008)
      mentioning("А\\б") shouldBe Vector(7008)
      mentioning("\\\\") shouldBe Vector.empty

  it should "have its case folded sign by sign, and be found composed or not" taggedAs Container in:
    def mentioning(text: String): Vector[Long] =
      ids(uk.revisionsMentioning(text, Start, End).toVector)

    mentioning("\u0438\u0306од") shouldBe Vector(7007)
    mentioning("straße") shouldBe Vector(7000)
    mentioning("STRASSE") shouldBe Vector.empty
    mentioning("οδος") shouldBe Vector(7000)
    mentioning("ΟΔΟ") shouldBe Vector(7000)
    mentioning("ΟΔΟΣ") shouldBe Vector.empty

  "tags" should "be found by their revisions, but for those the wiki keeps private" taggedAs
    Container in:
      uk.tagsOf(Seq(7001L, 7002L, 7003L).map(RevisionId(_))) shouldBe Map(
        RevisionId(7001) -> Set("mw-reverted", "приклад"),
        RevisionId(7002) -> Set("mw-reverted")
      )

  it should "be given of a deleted revision, which no other lookup finds" taggedAs Container in:
    uk.tagsOf(Seq(RevisionId(6999))) shouldBe Map(RevisionId(6999) -> Set("mw-reverted"))
    val all = uk.revisionsOf(Seq(PageId(104)), Instant.EPOCH, Instant.parse("2027-01-01T00:00:00Z"))
    all.toVector.map(_.record.revId.value).sorted shouldBe Vector(7003L, 7004L, 7008L)

  private def pageIds(pages: Rows[Page]): Vector[Long] = pages.toVector.map(_.id.value).sorted

  "a category's members" should "be its files and subcategories, from Commons' links host" taggedAs
    Container in:
      val category = CategoryName("Example files")
      val file = Page(
        PageId(201),
        Title(Namespace.File, TitleText("Приклад.jpg")),
        redirect = false,
        30,
        RevisionId(7101)
      )

      pageIds(commons.categoryMembers(category)) shouldBe Vector(201, 202)
      commons.categoryMembers(category, Namespace.File).toVector shouldBe Vector(file)
      pageIds(commons.categoryMembers(category, Namespace.Category)) shouldBe Vector(202)
      commons.categoryMembers(category, Namespace.Main).toVector shouldBe Vector.empty
      commons.categoryMembers(category).take(1).size shouldBe 1

  it should "be its pages on a wiki of one host, a redirect among them, a deleted one not" taggedAs
    Container in:
      val category = Category("Приклад з 'лапками'")

      pageIds(uk.categoryMembers(category)) shouldBe Vector(101, 103)
      uk.categoryMembers(category, Namespace.Talk).toVector.map(_.redirect) shouldBe Vector(true)

  it should "be none for a category that no page is in" taggedAs Container in:
    // The pattern signs of a name are plain characters, and its case counts.
    for name <- Vector("Missing", "Unused example", "example files", "Example%") do
      commons.categoryMembers(CategoryName(name)).toVector shouldBe Vector.empty
    uk.categoryMembers(CategoryName("Missing")).toVector shouldBe Vector.empty

  "the pages with a template" should "be found on a wiki of one host" taggedAs Container in:
    val template = Title(Namespace.Template, TitleText("Приклад з 'лапками'"))

    pageIds(uk.embeddedIn(template)) shouldBe Vector(102, 103, 104)
    pageIds(uk.embeddedIn(template, Namespace.Main)) shouldBe Vector(102, 104)
    uk.embeddedIn(template.copy(ns = Namespace.Main)).toVector shouldBe Vector.empty

  it should "leave out of both namespaces a page whose move the links do not know yet" taggedAs
    Container in:
      val template = Title(Namespace.Template, TitleText("Moved example"))

      pageIds(uk.embeddedIn(template)) shouldBe Vector(101)
      uk.embeddedIn(template, Namespace.Main).toVector shouldBe Vector.empty
      uk.embeddedIn(template, Namespace.Talk).toVector shouldBe Vector.empty

  it should "be found on Commons' links host" taggedAs Container in:
    val template = Title(Namespace.Template, TitleText("Example box"))

    pageIds(commons.embeddedIn(template)) shouldBe Vector(201)
    pageIds(commons.embeddedIn(template, Namespace.File)) shouldBe Vector(201)
    commons.embeddedIn(template, Namespace.Main).toVector shouldBe Vector.empty

  "uploads" should "have the first and the latest of three versions by three people" taggedAs
    Container in:
      val name = FileName("Приклад з 'лапками'.jpg")
      val file = Title(Namespace.File, TitleText("Приклад з 'лапками'.jpg"))
      val first = FileVersionRecord(
        file,
        Some(Instant.parse("2025-01-02T03:04:05Z")),
        Some(Contributor.Named(UserId(1101), UserName("ExampleUploader"))),
        Some("перша версія"),
        bytes = Some(1000),
        width = Some(640),
        height = Some(480),
        sha1 = Sha1.fromHex("a9993e364706816aba3e25717850c26c9cd0d89d"),
        mime = Some("image/jpeg"),
        url = None,
        archiveName = Some("20260102030405!Приклад_з_'лапками'.jpg")
      )
      val latest = first.copy(
        timestamp = Some(Instant.parse("2026-01-02T03:04:06Z")),
        contributor = Some(Contributor.Temporary(UserId(1102), UserName("~2026-2"))),
        comment = Some("остання версія"),
        bytes = Some(3000),
        sha1 = Sha1.fromHex("da39a3ee5e6b4b0d3255bfef95601890afd80709"),
        archiveName = None
      )

      commons.uploads(Seq(name)) shouldBe Map(
        name -> FileSummary(
          file,
          Some(PageId(203)),
          Some(402),
          Some(first),
          Some(latest),
          versions = Some(3)
        )
      )

  they should "count a hidden version, and leave out what is hidden in one" taggedAs Container in:
    val name = FileName("Hidden versions.png")
    val found = commons.uploads(Seq(name))(name)

    found.versions shouldBe Some(3)
    found.pageId shouldBe None
    found.first.map(_.visibility) shouldBe Some(Visibility(contentHidden = true))
    found.first.flatMap(_.bytes) shouldBe None
    found.first.flatMap(_.width) shouldBe None
    found.first.flatMap(_.height) shouldBe None
    found.first.flatMap(_.sha1) shouldBe None
    found.first.flatMap(_.comment) shouldBe Some("перша версія")
    found.latest.map(_.visibility) shouldBe
      Some(Visibility(commentHidden = true, contributorHidden = true))
    found.latest.flatMap(_.contributor) shouldBe Some(Contributor.Hidden)
    found.latest.flatMap(_.comment) shouldBe None
    found.latest.flatMap(_.bytes) shouldBe Some(30)

  they should "have two versions of one second in the order of their ids" taggedAs Container in:
    val name = FileName("One second.oga")
    val found = commons.uploads(Seq(name))(name)

    found.first.flatMap(_.bytes) shouldBe Some(10)
    found.latest shouldBe Some(
      FileVersionRecord(
        Title(Namespace.File, TitleText("One second.oga")),
        Some(Instant.parse("2026-01-02T03:04:05Z")),
        Some(Contributor.Named(UserId(1101), UserName("ExampleUploader"))),
        Some("перша версія"),
        bytes = Some(20),
        width = Some(0),
        height = Some(0),
        sha1 = None,
        mime = None,
        url = None,
        archiveName = None
      )
    )

  they should "have an old version whose archive name was lost before the current one" taggedAs
    Container in:
      val name = FileName("Lost version.jpg")
      val found = commons.uploads(Seq(name))(name)

      found.versions shouldBe Some(2)
      found.first.flatMap(_.bytes) shouldBe Some(10)
      found.first.flatMap(_.archiveName) shouldBe Some("")
      found.first.flatMap(_.sha1) shouldBe None
      found.latest.flatMap(_.bytes) shouldBe Some(20)
      found.latest.flatMap(_.archiveName) shouldBe None

  they should "be found in a list longer than one query takes, but for a deleted file" taggedAs
    Container in:
      // A name is looked for as it is: its case counts, and its pattern signs are plain characters.
      val absent = Vector("Deleted example.jpg", "приклад.jpg", "%", "Missing.jpg")
      val names = FileName("Приклад.jpg") +: (1 to 500).map(n => FileName(s"$n.jpg")) :+
        FileName("One second.oga")

      commons.uploads(absent.map(FileName(_)) ++ names).keySet shouldBe
        Set(FileName("Приклад.jpg"), FileName("One second.oga"))
      uk.uploads(names) shouldBe Map.empty

  "a project's pages" should "come from every namespace, each with its item" taggedAs Container in:
    val found = uk.pagesOfProject("Приклади").toVector.map(one => one.page.id.value -> one).toMap

    found.view.mapValues(one => (one.quality, one.importance, one.item)).toMap shouldBe Map(
      101L -> (Some("B"), Some("High"), Some("Q101")),
      102L -> (Some("Stub"), Some(""), None),
      103L -> (Some("NA"), Some("NA"), None),
      104L -> (None, Some("Top"), Some("Q104"))
    )
    found(103).page.title.ns shouldBe Namespace.Talk
    found(104).page shouldBe quoted

  they should "be found by the project's whole name alone" taggedAs Container in:
    uk.pagesOfProject("Example & Co/One's").toVector.map(_.quality) shouldBe Vector(Some("FA"))
    for name <- Vector("приклади", "Example & Co", "%", "Порожній", "Missing", "") do
      withClue(name)(uk.pagesOfProject(name).toVector shouldBe Vector.empty)

  they should "fail on a wiki without PageAssessments" taggedAs Container in:
    val error = the[ReplicaError.NoTable] thrownBy commons.pagesOfProject("Приклади").toVector
    error.getMessage shouldBe "no table for the ratings of the project's pages"
