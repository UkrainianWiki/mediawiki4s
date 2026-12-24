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
import ua.org.wikimedia.mediawiki4s.id.PageId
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
  private val facts =
    ArticleFacts(PageId(101), Title, false, Actor.Account(User), Start)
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
  private val account = AccountFacts(User, Some(Start), false)
  private val Tag = Hashtag.of("#ExampleWeek").get
  private val tagged = TaggedEdit(PageRef(Namespace.Main, Title), Start, false, true)
  private val undated = AccountFacts("ExampleBot", None, true)

  private def fake(broken: Option[String] = None): FakeReads = FakeReads(
    categories = Map((Wiki, "Example category") -> category),
    templates = Map((Wiki, "Example template") -> category.pages),
    links = Map((Wiki, "Project:Example") -> Vector(User)),
    pages = Map((Wiki, Title) -> facts),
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
      wiki.category("Example category"),
      wiki.template("Example template"),
      wiki.linkedUsers("Project:Example"),
      wiki.articles(Vector(Title, PageTitle("Missing page")), March),
      wiki.edits(Title, March),
      wiki.files("Example files", true),
      wiki.files("Example files", false),
      wiki.accounts(Vector("ExampleBot", User, "Nobody")),
      wiki.editedIn(User, March),
      wiki.editedIn("Nobody", March),
      wiki.tagged(User, Tag, March),
      reads.hashtagTool(Wiki, Tag, March),
      reads.registeredGlobally(User),
      reads.registeredGlobally("Nobody"),
      reads.editedAnywhereBefore(User, March.until),
      reads.editedAnywhereBefore(User, Start),
      reads.editedAnywhereBefore("Nobody", Start)
    )

  "FakeReads" should "count a missing title once" in {
    fake()(Wiki)
      .articles(Vector(PageTitle("Missing page"), Title, PageTitle("Missing page")), March) shouldBe
      ArticlesRead(Vector(facts), 1)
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
    names(in) should have size first.size.toLong
  }

  it should "ask again for another wiki, period, instant or withAuthor" in {
    val under = fake()
    val reads = cached(under, folder(), Clock())
    val later = Period(March.from, March.until.plusSeconds(1))
    reads(Wiki).edits(Title, March)
    reads(Other).edits(Title, March)
    reads(Wiki).edits(Title, later)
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
    val articles = reads(Wiki).articles(Vector(PageTitle("Missing page"), Title, Title), March)
    articles shouldBe ArticlesRead(Vector(facts), 1)
    reads(Wiki).articles(Vector(Title, PageTitle("Missing page")), March) shouldBe articles
    reads(Wiki).accounts(Vector(User, "ExampleBot", User))
    reads(Wiki).accounts(Vector("ExampleBot", User))
    under.calls shouldBe Vector(
      Call.Articles(Wiki, Vector(Title, PageTitle("Missing page")), March),
      Call.Accounts(Wiki, Vector("ExampleBot", User))
    )
  }

  it should "ask again after a day, and never with keep" in {
    val in = folder()
    val under = fake()
    val clock = Clock()
    def read(keep: Boolean) = cached(under, in, clock, keep)(Wiki).edits(Title, March)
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
    cached(under, in, clock)(Wiki).edits(Title, March)
    clock.pass(Duration.ofSeconds(-1))
    cached(under, in, clock, keep = true)(Wiki).edits(Title, March)
    under.calls should have size 1
    cached(under, in, clock)(Wiki).edits(Title, March)
    under.calls should have size 2
  }

  it should "read anew, and write anew, a file cut short or not of its form" in {
    val in = folder()
    val under = fake()
    val reads = cached(under, in, Clock(), keep = true)
    reads(Wiki).edits(Title, March)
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
      reads(Wiki).edits(Title, March) shouldBe edits
      reads(Wiki).edits(Title, March) shouldBe edits
    }
    under.calls should have size (1 + damaged.size).toLong
  }

  it should "leave no file open that is not gzip" in {
    val open = Path.of("/proc/self/fd")
    assume(Files.isDirectory(open), "the system does not list the open files")
    val in = folder()
    val under = fake()
    cached(under, in, Clock())(Wiki).edits(Title, March)
    val kept = in.resolve(names(in).head)
    // The file itself is replaced, but its folder's name stays in the link.
    Files.writeString(kept, "not gzip")
    cached(under, in, Clock())(Wiki).edits(Title, March) shouldBe edits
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
    inZip(in => cached(fake(), in, Clock())(Wiki).edits(Title, March))
    val under = fake()
    inZip { in =>
      Thread.currentThread.interrupt()
      try
        a[ClosedByInterruptException] should be thrownBy
          cached(under, in, Clock())(Wiki).edits(Title, March)
      finally Thread.interrupted()
    }
    under.calls shouldBe empty
  }

  it should "keep nothing of a read that failed" in {
    val in = folder()
    val broken = cached(fake(broken = Some(Wiki)), in, Clock())
    an[IOException] should be thrownBy broken(Wiki).edits(Title, March)
    broken.oldestRead shouldBe None
    val under = fake()
    cached(under, in, Clock(), keep = true)(Wiki).edits(Title, March) shouldBe edits
    under.calls should have size 1
  }

  it should "fail when the folder cannot be written" in {
    val notAFolder = write(folder().resolve("file"), Vector("x"))
    an[IOException] should be thrownBy cached(fake(), notAFolder, Clock())(Wiki).edits(Title, March)
  }

  it should "name no file after a wiki, a title or an account" in {
    val in = folder()
    everything(cached(fake(), in, Clock()))
    all(names(in)) should fullyMatch regex "[0-9a-f]{64}\\.json\\.gz"
  }

  it should "tell the oldest of the answers it gave, cached or fresh" in {
    val in = folder()
    val clock = Clock()
    cached(fake(), in, clock)(Wiki).edits(Title, March)
    clock.pass(Duration.ofHours(1))
    val reads = cached(fake(), in, clock)
    reads.oldestRead shouldBe None
    reads(Wiki).category("Example category")
    reads.oldestRead shouldBe Some(Start.plus(Duration.ofHours(1)))
    reads(Wiki).edits(Title, March)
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
      def apply(wiki: String): WikiReads = under(wiki)
      def registeredGlobally(name: String): Option[Instant] =
        both.await(10, TimeUnit.SECONDS)
        under.registeredGlobally(name)
      def editedAnywhereBefore(name: String, at: Instant): Option[Boolean] =
        under.editedAnywhereBefore(name, at)
      def hashtagTool(wiki: String, tag: Hashtag, period: Period): ToolRead =
        under.hashtagTool(wiki, tag, period)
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
