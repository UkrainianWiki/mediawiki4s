package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.IOException
import java.nio.channels.ClosedByInterruptException
import java.nio.file.{FileSystems, Files, Path}
import java.time.{Duration, Instant}
import java.util.concurrent.{CyclicBarrier, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

class CachedReadsSpec extends AnyFlatSpec with Matchers with InputFiles:

  private val Wiki = "en.wikipedia"
  private val Other = "uk.wikipedia"
  private val Start = Instant.parse("2025-03-01T10:00:00Z")
  private val Day = Duration.ofDays(1)
  private val March =
    Period(Instant.parse("2025-03-01T00:00:00Z"), Instant.parse("2025-04-01T00:00:00Z"))
  private val Title = PageTitle("Example article")
  private val User = "ExampleUser"

  private val category =
    CategoryRead(Vector(PageRef(Namespace.Talk, PageTitle("Talk:Example article"))), 2)
  private val page = PageFacts(PageId(101), Namespace.Main, Title, false)
  private val facts = ArticleFacts(page, Start, Some(Actor.Account(User)))
  private val second = PageFacts(PageId(102), Namespace.Main, PageTitle("Second article"), false)
  private val gone = PageFacts(PageId(109), Namespace.Main, PageTitle("Gone"), false)
  private val edits = Vector(
    Edit(Actor.Account(User), Start, 120, false, false),
    Edit(Actor.Ip, Start.plusSeconds(1), -40, true, false),
    Edit(Actor.Temporary, Start.plusSeconds(2), 0, false, true),
    Edit(Actor.Hidden, Start.plusSeconds(3), 5_000_000_000L, false, false)
  )
  private val file =
    FileFacts(
      PageTitle("File:Example.jpg"),
      Actor.Account("ExampleUploader"),
      Some(Start),
      Some(User)
    )
  private val undatedFile = FileFacts(PageTitle("File:Undated.jpg"), Actor.Hidden, None, None)
  private val account = AccountFacts(UserId(1001), User, Some(Start), false)
  private val Tag = Hashtag.of("#ExampleWeek").get
  private val tagged =
    TaggedEdit(Some(page.id), PageRef(Namespace.Main, Title), RevisionId(7001), Start, false, true)
  private val undated = AccountFacts(UserId(1002), "ExampleBot", None, true)

  private val text = PageText(page.id, RevisionId(7001), Start, "{|\n| Total || 5\n|}")

  private def fake(broken: Option[String] = None): FakeReads = FakeReads(
    categories = Map((Wiki, "Example category") -> category),
    templates = Map((Wiki, "Example template") -> category.pages),
    links = Map((Wiki, "Project:Example") -> Vector(User)),
    texts = Map((Wiki, "Project:Example") -> text),
    works = Map((Wiki, Some("Project:Example")) -> WorksRead(Namespace(250), Set("Example.djvu"))),
    pages = Map(
      (Wiki, Title) -> facts,
      (Wiki, second.title) -> ArticleFacts(second, Start.plusSeconds(9), Some(Actor.Hidden))
    ),
    history = Map((Wiki, Title) -> edits),
    uploads = Map((Wiki, "Example files") -> Vector(file, undatedFile)),
    users = Map((Wiki, User) -> account, (Wiki, "ExampleBot") -> undated),
    activity = Map((Wiki, User) -> Vector(Start)),
    registrations = Map(User -> Start),
    firstEdits = Map(User -> Some(Start)),
    hashtagged = Map((Wiki, User) -> Vector(tagged)),
    tool = Map(Wiki -> ToolRead(Map(User -> 3))),
    broken = broken
  )

  private final class Clock:
    val now: AtomicReference[Instant] = AtomicReference(Start)
    def read(): Instant = now.get
    def pass(time: Duration): Unit = now.updateAndGet(_.plus(time)): Unit

  private def cached(under: Wikis, in: Path, clock: Clock, keep: Boolean = false): CachedReads =
    CachedReads(under, in, () => clock.read(), keep)

  private def names(in: Path): Vector[String] =
    Using.resource(Files.list(in))(_.iterator.asScala.map(_.getFileName.toString).toVector)

  /** One read of every kind, as a list of answers. */
  private def everything(reads: Wikis): Vector[Any] =
    val wiki = reads(Wiki)
    Vector(
      wiki.temporaryNames,
      wiki.category("Example category"),
      wiki.template("Example template"),
      wiki.linkedUsers("Project:Example"),
      wiki.pageText("Project:Example"),
      wiki.pageText("Missing page"),
      wiki.pages(Vector(Title, PageTitle("Missing page"))),
      wiki.pagesById(Vector(page.id, gone.id)),
      wiki.begun(Vector(page), March),
      wiki.creators(Vector(page)),
      wiki.edits(Vector(page), March),
      wiki.files("Example files", true),
      wiki.files("Example files", false),
      wiki.accounts(Vector("ExampleBot", User, "Nobody")),
      wiki.accountsById(Vector(account.id, UserId(1009))),
      wiki.editedIn(Set(User, "Nobody"), March),
      wiki.tagged(User, Tag, March),
      wiki.works(Some("Project:Example")),
      wiki.works(None),
      reads.hashtagTool(Wiki, Tag, March),
      reads.registeredGlobally(User),
      reads.registeredGlobally("Nobody"),
      reads.editedAnywhereBefore(User, March.until),
      reads.editedAnywhereBefore(User, Start),
      reads.editedAnywhereBefore("Nobody", Start)
    )

  "FakeReads" should "count a missing title once" in {
    fake()(Wiki).pages(Vector(PageTitle("Missing page"), Title, PageTitle("Missing page"))) shouldBe
      PagesRead(Vector(page), 1)
  }

  "The names of temporary accounts" should "be kept, their age not noted" in {
    val in = folder()
    val clock = Clock()
    val first = cached(fake(), in, clock, keep = true)(Wiki).temporaryNames
    clock.pass(Duration.ofDays(40))
    val under = fake()
    val later = cached(under, in, clock, keep = true)
    later(Wiki).temporaryNames shouldBe first
    under.calls shouldBe empty
    later.oldestRead shouldBe None
    later(Wiki).category("Example category")
    later.oldestRead shouldBe Some(clock.read())
  }

  "CachedReads" should "ask once, and give the same answers from disk to a later run" in {
    val in = folder()
    val under = fake()
    val first = everything(cached(under, in, Clock()))
    first shouldBe everything(fake())
    first.takeRight(3) shouldBe Vector(Some(true), Some(false), None)
    under.calls should have size first.size.toLong
    val later = fake()
    everything(cached(later, in, Clock())) shouldBe first
    later.calls shouldBe empty
    // The one question about two accounts is kept as two answers.
    names(in) should have size first.size + 1L
  }

  it should "ask again for another wiki, period, instant or withAuthor" in {
    val under = fake()
    val reads = cached(under, folder(), Clock())
    val later = Period(March.from, March.until.plusSeconds(1))
    reads(Wiki).edits(Vector(page), March)
    reads(Other).edits(Vector(page), March)
    reads(Wiki).edits(Vector(page), later)
    reads(Wiki).files("Example files", false) shouldBe
      Vector(file.copy(author = None), undatedFile)
    reads(Wiki).files("Example files", true) shouldBe Vector(file, undatedFile)
    reads.editedAnywhereBefore(User, Start)
    reads.editedAnywhereBefore(User, March.until)
    under.calls should have size 7
  }

  it should "not take one method's answer for another's with the same arguments" in {
    val both = "Example"
    val under = FakeReads(
      templates = Map((Wiki, both) -> category.pages),
      links = Map((Wiki, both) -> Vector(User))
    )
    val reads = cached(under, folder(), Clock())(Wiki)
    reads.template(both) shouldBe category.pages
    reads.linkedUsers(both) shouldBe Vector(User)
    reads.category(both) shouldBe CategoryRead(Vector.empty, 0)
    under.calls should have size 3
  }

  it should "take the order and the repeats of titles and names as one read" in {
    val under = fake()
    val reads = cached(under, folder(), Clock())
    val pages = reads(Wiki).pages(Vector(PageTitle("Missing page"), Title, Title))
    pages shouldBe PagesRead(Vector(page), 1)
    reads(Wiki).pages(Vector(Title, PageTitle("Missing page"))) shouldBe pages
    reads(Wiki).pagesById(Vector(gone.id, page.id, page.id)) shouldBe pages
    reads(Wiki).pagesById(Vector(page.id, gone.id)) shouldBe pages
    reads(Wiki).accounts(Vector(User, "ExampleBot", User))
    reads(Wiki).accounts(Vector("ExampleBot", User))
    reads(Wiki).accountsById(Vector(undated.id, account.id, account.id)) should have size 2
    reads(Wiki).accountsById(Vector(account.id, undated.id)) should have size 2
    under.calls shouldBe Vector(
      Call.Pages(Wiki, Vector(Title, PageTitle("Missing page"))),
      Call.PagesById(Wiki, Vector(page.id, gone.id)),
      Call.Accounts(Wiki, Vector("ExampleBot", User)),
      Call.AccountsById(Wiki, Vector(account.id, undated.id))
    )
  }

  it should "keep one answer for each page, and ask in one call for the pages that lack one" in {
    val in = folder()
    val under = fake()
    val made = Map(page.id -> edits)
    val began = Map(page.id -> Begun(Start, facts.creator))
    val first = cached(under, in, Clock())(Wiki)
    first.edits(Vector(page), March) shouldBe made
    first.begun(Vector(page), March) shouldBe began
    names(in) should have size 2

    val later = fake()
    val reads = cached(later, in, Clock())(Wiki)
    val all = Vector(gone, page, second, page)
    // A page without edits has an answer, and so has one that is gone.
    val allMade = made ++ Map(gone.id -> Vector.empty, second.id -> Vector.empty)
    val allBegan = began + (second.id -> Begun(Start.plusSeconds(9), Some(Actor.Hidden)))
    for _ <- 1 to 2 do
      reads.edits(all, March) shouldBe allMade
      reads.begun(all, March) shouldBe allBegan
      reads.creators(all) shouldBe allBegan.map((id, begun) => id -> begun.by.get)
    val lacking = Vector(gone.id, second.id)
    later.calls shouldBe Vector(
      Call.Edits(Wiki, lacking, March),
      Call.Begun(Wiki, lacking, March),
      Call.Creators(Wiki, Vector(gone.id, page.id, second.id))
    )
    names(in) should have size 9
  }

  /** Fifty pages and ten more, none of which the wiki has. */
  private val Sixty = Vector.tabulate(60)(n => gone.copy(id = PageId(200 + n)))

  it should "keep each fifty pages' edits and creators as they come, also when the next fail" in {
    val in = folder()
    val (first, rest) = Sixty.map(_.id).splitAt(50)
    val under = FakeReads(unreadable = Set(rest.last))
    val failing = cached(under, in, Clock())(Wiki)
    an[IOException] should be thrownBy failing.edits(Sixty, March)
    an[IOException] should be thrownBy failing.creators(Sixty)
    under.calls shouldBe Vector(
      Call.Edits(Wiki, first, March),
      Call.Edits(Wiki, rest, March),
      Call.Creators(Wiki, first),
      Call.Creators(Wiki, rest)
    )
    names(in) should have size 100

    val later = fake()
    val reads = cached(later, in, Clock())(Wiki)
    reads.edits(Sixty, March).keySet shouldBe Sixty.map(_.id).toSet
    reads.creators(Sixty) shouldBe empty
    later.calls shouldBe Vector(Call.Edits(Wiki, rest, March), Call.Creators(Wiki, rest))
  }

  it should "ask when all the pages were begun in one call, however many" in {
    val under = fake()
    cached(under, folder(), Clock())(Wiki).begun(Sixty, March) shouldBe empty
    under.calls shouldBe Vector(Call.Begun(Wiki, Sixty.map(_.id), March))
  }

  it should "ask nothing about no pages" in {
    val under = fake()
    val reads = cached(under, folder(), Clock())(Wiki)
    reads.edits(Vector.empty, March) shouldBe empty
    reads.begun(Vector.empty, March) shouldBe empty
    reads.creators(Vector.empty) shouldBe empty
    under.calls shouldBe empty
  }

  it should "tell the oldest of several pages' answers" in {
    val in = folder()
    val clock = Clock()
    cached(fake(), in, clock)(Wiki).edits(Vector(page), March)
    clock.pass(Duration.ofHours(1))
    val reads = cached(fake(), in, clock)
    reads(Wiki).edits(Vector(second), March)
    reads.oldestRead shouldBe Some(Start.plus(Duration.ofHours(1)))
    reads(Wiki).edits(Vector(second, page), March)
    reads.oldestRead shouldBe Some(Start)
  }

  it should "ask again after a day, and never with keep" in {
    val in = folder()
    val under = fake()
    val clock = Clock()
    def read(keep: Boolean) = cached(under, in, clock, keep)(Wiki).edits(Vector(page), March)
    read(false)
    clock.pass(Day.minusSeconds(1))
    read(false)
    under.calls should have size 1
    clock.pass(Duration.ofSeconds(1))
    read(true)
    under.calls should have size 1
    read(false)
    under.calls should have size 2
    clock.pass(Day.multipliedBy(400))
    read(true)
    under.calls should have size 2
  }

  it should "not use, without keep, an answer read after now" in {
    val in = folder()
    val under = fake()
    val clock = Clock()
    cached(under, in, clock)(Wiki).edits(Vector(page), March)
    clock.pass(Duration.ofSeconds(-1))
    cached(under, in, clock, keep = true)(Wiki).edits(Vector(page), March)
    under.calls should have size 1
    cached(under, in, clock)(Wiki).edits(Vector(page), March)
    under.calls should have size 2
  }

  it should "read anew, and write anew, a file cut short or not of its form" in {
    val in = folder()
    val under = fake()
    val reads = cached(under, in, Clock(), keep = true)
    reads(Wiki).edits(Vector(page), March)
    val kept = in.resolve(names(in).head)
    val whole = Files.readAllBytes(kept)
    val damaged = Vector(
      Array.emptyByteArray,
      whole.take(whole.length / 2),
      whole.dropRight(1),
      "not gzip".getBytes
    )
    damaged.foreach { bytes =>
      Files.write(kept, bytes)
      reads(Wiki).edits(Vector(page), March) shouldBe Map(page.id -> edits)
      reads(Wiki).edits(Vector(page), March) shouldBe Map(page.id -> edits)
    }
    under.calls should have size (1 + damaged.size).toLong
  }

  it should "leave no file open that is not gzip" in {
    val open = Path.of("/proc/self/fd")
    assume(Files.isDirectory(open), "the system does not list the open files")
    val in = folder()
    val under = fake()
    cached(under, in, Clock())(Wiki).edits(Vector(page), March)
    val kept = in.resolve(names(in).head)
    // The file itself is replaced, but its folder's name stays in the link.
    Files.writeString(kept, "not gzip")
    cached(under, in, Clock())(Wiki).edits(Vector(page), March) shouldBe Map(page.id -> edits)
    val links = Using.resource(Files.list(open))(
      _.iterator.asScala.toVector.flatMap(link => Try(Files.readSymbolicLink(link)).toOption)
    )
    links.map(_.toString).filter(_.contains(in.toString)) shouldBe empty
  }

  it should "not take a cancelled read of its file for a missing one" in {
    // A zip file's file system reads through a channel that an interrupt closes.
    val zip = folder().resolve("kept.zip")
    def inZip[A](use: Path => A): A =
      Using.resource(FileSystems.newFileSystem(zip, Map("create" -> "true").asJava))(files =>
        use(files.getPath("/kept"))
      )
    inZip(in => cached(fake(), in, Clock())(Wiki).edits(Vector(page), March))
    val under = fake()
    inZip { in =>
      Thread.currentThread.interrupt()
      try
        a[ClosedByInterruptException] should be thrownBy
          cached(under, in, Clock())(Wiki).edits(Vector(page), March)
      finally Thread.interrupted()
    }
    under.calls shouldBe empty
  }

  it should "keep for each account whether it edited, and ask only about the others" in {
    val in = folder()
    val under = fake()
    val clock = Clock()
    cached(under, in, clock)(Wiki).editedIn(Set(User, "Nobody"), March) shouldBe Set(User)
    names(in) should have size 2
    val reads = cached(under, in, clock)
    reads(Wiki).editedIn(Set("Nobody", "Another"), March) shouldBe empty
    reads(Wiki).editedIn(Set(User), March) shouldBe Set(User)
    under.calls shouldBe Vector(
      Call.EditedIn(Wiki, Vector(User, "Nobody"), March),
      Call.EditedIn(Wiki, Vector("Another"), March)
    )
  }

  it should "keep who edited a group at a time, so that a run that stops loses one at most" in {
    val in = folder()
    val people = (1 to 5).map(n => s"ExampleUser$n").toSet
    def under(lost: String*) = FakeReads(
      activity = people.map(name => (Wiki, name) -> Vector(Start)).toMap,
      atOnce = 2,
      lost = lost.toSet
    )
    an[IOException] should be thrownBy
      cached(under("ExampleUser5"), in, Clock())(Wiki).editedIn(people, March)
    names(in) should have size 4
    val again = under()
    cached(again, in, Clock())(Wiki).editedIn(people, March) shouldBe people
    again.calls shouldBe Vector(Call.EditedIn(Wiki, Vector("ExampleUser5"), March))
  }

  it should "keep what an edit did to the sources, or that nobody can tell, for each edit" in {
    val in = folder()
    val (known, unread, later) = (RevisionId(7001), RevisionId(7002), RevisionId(7003))
    val change = SourceChange(begins = false, added = 2, cites = true, links = false)
    val under = FakeReads(changes = Map((Wiki, known) -> change))
    val clock = Clock()
    cached(under, in, clock)(Wiki).sourceChanges(Vector(unread, known)) shouldBe
      Map(known -> change)
    names(in) should have size 2
    cached(under, in, clock)(Wiki).sourceChanges(Vector(later, known, unread)) shouldBe
      Map(known -> change)
    under.calls shouldBe Vector(
      Call.SourceChanges(Wiki, Vector(known, unread)),
      Call.SourceChanges(Wiki, Vector(later))
    )
  }

  it should "keep nothing of a read that failed" in {
    val in = folder()
    val broken = cached(fake(broken = Some(Wiki)), in, Clock())
    an[IOException] should be thrownBy broken(Wiki).edits(Vector(page), March)
    broken.oldestRead shouldBe None
    val under = fake()
    cached(under, in, Clock(), keep = true)(Wiki).edits(Vector(page), March) shouldBe Map(
      page.id -> edits
    )
    under.calls should have size 1
  }

  it should "fail when the folder cannot be written" in {
    val notAFolder = write(folder().resolve("file"), Vector("x"))
    an[IOException] should be thrownBy cached(fake(), notAFolder, Clock())(Wiki)
      .edits(Vector(page), March)
  }

  it should "name no file after a wiki, a title or an account" in {
    val in = folder()
    everything(cached(fake(), in, Clock()))
    all(names(in)) should fullyMatch regex "[0-9a-f]{64}\\.json\\.gz"
  }

  it should "tell the oldest of the answers it gave, cached or fresh" in {
    val in = folder()
    val clock = Clock()
    cached(fake(), in, clock)(Wiki).edits(Vector(page), March)
    clock.pass(Duration.ofHours(1))
    val reads = cached(fake(), in, clock)
    reads.oldestRead shouldBe None
    reads(Wiki).category("Example category")
    reads.oldestRead shouldBe Some(Start.plus(Duration.ofHours(1)))
    reads(Wiki).edits(Vector(page), March)
    reads.oldestRead shouldBe Some(Start)
    clock.pass(Duration.ofHours(1))
    reads.registeredGlobally(User)
    reads.oldestRead shouldBe Some(Start)
  }

  it should "let two threads read and keep one answer at once" in {
    val in = folder()
    // Both are inside the wiki's read before either writes.
    val both = CyclicBarrier(2)
    val under = fake()
    val gated = new Wikis:
      export under.{ready, source}
      def apply(wiki: String): WikiReads = under(wiki)
      def registeredGlobally(name: String): Option[Instant] =
        both.await(10, TimeUnit.SECONDS)
        under.registeredGlobally(name)
      def editedAnywhereBefore(name: String, at: Instant): Option[Boolean] =
        under.editedAnywhereBefore(name, at)
      def hashtagTool(wiki: String, tag: Hashtag, period: Period): ToolRead =
        under.hashtagTool(wiki, tag, period)
      def timed[A](read: => A): (A, Option[Instant]) = under.timed(read)
    val ticks = AtomicReference(Start)
    val reads = CachedReads(gated, in, () => ticks.getAndUpdate(_.plusSeconds(1)), false)
    val answers = AtomicReference(Vector.empty[Option[Instant]])
    val threads = Vector.fill(2)(
      Thread(() => answers.updateAndGet(_ :+ reads.registeredGlobally(User)): Unit)
    )
    threads.foreach(_.start())
    threads.foreach(_.join())
    answers.get shouldBe Vector(Some(Start), Some(Start))
    reads.oldestRead shouldBe Some(Start)
    names(in) should have size 1
    val later = fake()
    cached(later, in, Clock(), keep = true).registeredGlobally(User) shouldBe Some(Start)
    later.calls shouldBe empty
  }
