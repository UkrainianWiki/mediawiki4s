package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.io.IOException
import java.nio.channels.ClosedByInterruptException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{FileSystems, Files, Path}
import java.time.{Duration, Instant}
import java.util.concurrent.{CyclicBarrier, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Call, FakeReads, InputFiles}
import ua.org.wikimedia.mediawiki4s.cache.KeptFile
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title as TitleOf, TitleText}
import upickle.default.{ReadWriter, read, write as json}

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
  private val byIp = PageFacts(PageId(103), Namespace.Main, PageTitle("By an address"), false)
  private val byTemporary =
    PageFacts(PageId(104), Namespace.Main, PageTitle("By a temporary account"), false)
  private val byNobody = PageFacts(PageId(105), Namespace.Main, PageTitle("By nobody"), false)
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
  private val ipFile = FileFacts(PageTitle("File:Ip.jpg"), Actor.Ip, Some(Start), None)
  private val temporaryFile =
    FileFacts(PageTitle("File:Temporary.jpg"), Actor.Temporary, Some(Start), None)
  private val account = AccountFacts(UserId(1001), User, Some(Start), false)
  private val Tag = Hashtag.of("#ExampleWeek").get
  private val tagged =
    TaggedEdit(Some(page.id), PageRef(Namespace.Main, Title), RevisionId(7001), Start, false, true)
  private val undated = AccountFacts(UserId(1002), "ExampleBot", None, true)

  private val text = PageText(page.id, RevisionId(7001), Start, "{|\n| Total || 5\n|}")

  private def begunBy(page: PageFacts, by: Option[Actor]) =
    (Wiki, page.title) -> ArticleFacts(page, Start.plusSeconds(9), by)

  private def fake(broken: Option[String] = None): FakeReads = FakeReads(
    changes = Map(
      (Wiki, RevisionId(7001)) ->
        SourceChange(begins = false, added = 2, cites = true, links = false)
    ),
    categories = Map((Wiki, "Example category") -> category),
    templates = Map((Wiki, "Example template") -> category.pages),
    links = Map((Wiki, "Project:Example") -> Vector(User)),
    everyTagged = Some(
      AllTagged(
        Vector(
          Actor.Account(User) -> tagged,
          Actor.Ip -> tagged.copy(pageId = None),
          Actor.Temporary -> tagged,
          Actor.Hidden -> tagged
        ),
        Vector(
          GonePage(gone.id, Some(TitleOf(Namespace.Talk, TitleText("Gone")))),
          GonePage(PageId(110), None)
        )
      )
    ),
    texts = Map((Wiki, "Project:Example") -> text),
    works = Map((Wiki, Some("Project:Example")) -> WorksRead(Namespace(250), Set("Example.djvu"))),
    pages = Map(
      (Wiki, Title) -> facts,
      begunBy(second, Some(Actor.Hidden)),
      begunBy(byIp, Some(Actor.Ip)),
      begunBy(byTemporary, Some(Actor.Temporary)),
      begunBy(byNobody, None)
    ),
    history = Map((Wiki, Title) -> edits),
    uploads = Map(
      (Wiki, "Example files") -> Vector(file, undatedFile),
      (Wiki, "Files of others") -> Vector(ipFile, temporaryFile)
    ),
    users = Map((Wiki, User) -> account, (Wiki, "ExampleBot") -> undated),
    activity = Map((Wiki, User) -> Vector(Start)),
    registrations = Map(User -> Start),
    firstEdits = Map(User -> Some(Start)),
    userPrefixes = Map(Wiki -> Vector("Benutzer", "Benutzerin")),
    hashtagged = Map(
      (Wiki, User) -> Vector(tagged),
      (Wiki, "ExampleBot") -> Vector(tagged.copy(pageId = None))
    ),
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
      wiki.categorySizes(Vector("Example category")),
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

  it should "keep the size of each category, and ask only about the others" in {
    val in = folder()
    val under = fake()
    val clock = Clock()
    def sizes(titles: String*) = cached(under, in, clock)(Wiki).categorySizes(titles.toVector)
    val known = Map("Example category" -> CategorySize(3, 0))
    sizes("Example category", "Gone") shouldBe known
    sizes("Example category", "Gone", "Another") shouldBe known
    under.calls shouldBe Vector(
      Call.CategorySizes(Wiki, Vector("Example category", "Gone")),
      Call.CategorySizes(Wiki, Vector("Another"))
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
      def timed[A](read: => A): (A, Option[AnswerAge]) = under.timed(read)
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

  /** What is kept of one read: its `kind` with the `version` of that, the name of the file without
    * its ending, and the answer in it.
    */
  private final case class Form(
      kind: String,
      version: Int,
      read: Wikis => Any,
      file: String,
      answer: String
  ):
    /** The wikis `under`, read from where they tell this kind. */
    def of(under: FakeReads): Wikis = if kind == "allTagged" then replicated(under) else under
    def name: String = s"$file.json.gz"
    def json: String =
      s"""{"at":"2025-03-01T10:00:00Z","value":${answer.stripMargin.replace("\n", "")}}"""

  /** The same wikis, read from their replicas. */
  private def replicated(under: FakeReads): Wikis = new Wikis:
    export under.{apply, editedAnywhereBefore, hashtagTool, ready, registeredGlobally, timed}
    def source: ReadSource = ReadSource.Replicas

  "The answers kept of a list" should "be told, by their method, before the others are asked" in {
    val in = folder()
    val told = AtomicReference(Vector.empty[(String, Int)])
    val under = fake()
    def reads() = CachedReads(
      under,
      in,
      () => Start,
      false,
      (method, answers) => told.updateAndGet(_ :+ (method -> answers)): Unit,
      AnswerSizes()
    )
    reads()(Wiki).creators(Sixty.take(10)): Unit
    told.get shouldBe empty
    reads()(Wiki).creators(Sixty): Unit
    told.get shouldBe Vector("creators" -> 10)
  }

  "The sizes of the answers" should "tell those saved before from those asked now" in {
    val in = folder()
    val under = fake()
    def sizesOf(use: Wikis => Any): (Long, Long) =
      val sizes = AnswerSizes()
      use(CachedReads(under, in, () => Start, false, (_, _) => (), sizes)): Unit
      (sizes.saved, sizes.asked)
    def onDisk = in.toFile.listFiles.map(_.length).sum
    sizesOf(_(Wiki).creators(Sixty.take(10))) shouldBe (0L, onDisk)
    val before = onDisk
    before should be > 0L
    val (saved, asked) = sizesOf { reads =>
      reads(Wiki).creators(Sixty): Unit
      reads(Wiki).category("Example category")
    }
    withClue("ten of the pages were saved: ")((saved, asked) shouldBe (before, onDisk - before))
    sizesOf(_(Wiki).category("Example category")) match
      case (again, none) => (again > 0, none) shouldBe (true, 0L)
  }

  it should "tell an answer read from a wiki's saved one as saved, and as old as that" in {
    val under = fake()
    val before = Start.minus(Duration.ofHours(3))
    // The wikis' own answers were kept for the category alone.
    val saved = new Wikis:
      export under.{apply, editedAnywhereBefore, hashtagTool, ready, registeredGlobally, source}
      def timed[A](read: => A): (A, Option[AnswerAge]) =
        val calls = under.calls.size
        val answer = read
        val asked = under.calls.drop(calls)
        answer ->
          Option.when(asked.exists(_.isInstanceOf[Call.Category]))(AnswerAge(before, true))
    val in = folder()
    val sizes = AnswerSizes()
    val reads = CachedReads(saved, in, () => Start, false, (_, _) => (), sizes)
    reads(Wiki).creators(Sixty.take(10))
    val asked = sizes.asked
    (sizes.saved, asked > 0, reads.oldestRead) shouldBe (0L, true, Some(Start))
    reads(Wiki).category("Example category")
    (sizes.saved > 0, sizes.asked, reads.oldestRead) shouldBe (true, asked, Some(before))
  }

  /** A failure over these means that the name or the form of what is kept changed. For another form
    * give every kind that keeps the type a new number in `CachedReads.Versions`, one whose spec
    * still passes too, and write it here with the new name; else a run takes the answers of the
    * earlier program for its own. A name must not change without its number: every file kept so far
    * would be lost.
    */
  private val Forms = Vector(
    Form(
      "userPages",
      1,
      _(Wiki).userPages,
      "41ebe8b2dbe59951dd81a85c9818027100cc695b83b34c462aee1290fa27667c",
      """["User","Benutzer","Benutzerin"]"""
    ),
    Form(
      "temporaryNames",
      1,
      _(Wiki).temporaryNames,
      "d9296f9a59369201bb17e7592577a33fbdad48b8782c6c718e11e65c84884619",
      """["~2$1"]"""
    ),
    Form(
      "category",
      9,
      _(Wiki).category("Example category"),
      "53f80fb5b9f7f5a5b934a2612e9876d0b640bd346ad9001dfa45334e51f2141c",
      """{"pages":[{"ns":1,"title":"Talk:Example article"}],"subcategories":2}"""
    ),
    Form(
      "categorySizes",
      2,
      _(Wiki).categorySizes(Vector("Example category")),
      "723c59a46e7f272984a825d674adb45a56fef52e1ede3d830810a585da61cbf4",
      """{"members":3,"files":0}"""
    ),
    Form(
      "template",
      9,
      _(Wiki).template("Example template"),
      "4d771988a2b4f961ce931a9a0007db1478f1fb01884548e931a04315fe74b18e",
      """[{"ns":1,"title":"Talk:Example article"}]"""
    ),
    Form(
      "linkedUsers",
      8,
      _(Wiki).linkedUsers("Project:Example"),
      "2c75367713882a409ccec8ac8ee74cffdd9912ac74437d7c3e481cd126825402",
      """["ExampleUser"]"""
    ),
    Form(
      "pageText",
      8,
      _(Wiki).pageText("Project:Example"),
      "abdfc234ae44838ce219264048d1dbad22d0e9e31ef1b011de879dff7d63cf24",
      """{"id":101,"revision":7001,"at":"2025-03-01T10:00:00Z",
        |"text":"{|\n| Total || 5\n|}"}"""
    ),
    Form(
      "pageText",
      8,
      _(Wiki).pageText("Missing page"),
      "fc3f3d5b06da572a926b97d9b7d115fc05efaf730a1f735510f4f2c34795f57b",
      """null"""
    ),
    Form(
      "pages",
      8,
      _(Wiki).pages(Vector(Title, PageTitle("Missing page"))),
      "5d2a7e8c6660fa5595f6c351d8731d5bc1d8c17f840737103740f7f540f0739e",
      """{"found":[{"id":101,"ns":0,"title":"Example article","redirect":false}],
        |"missing":1}"""
    ),
    Form(
      "pagesById",
      8,
      _(Wiki).pagesById(Vector(page.id, gone.id)),
      "01a0f5942fc8c5b1e991d168df76d3eec756088ca53ba1e47cd6a34702121b27",
      """{"found":[{"id":101,"ns":0,"title":"Example article","redirect":false}],
        |"missing":1}"""
    ),
    Form(
      "begun",
      8,
      _(Wiki).begun(Vector(page), March),
      "8bd2b2a44f25539d163a8487e22d7b51a3a6e1028d36903a98b20e89cbbaaf48",
      """{"at":"2025-03-01T10:00:00Z","by":{"$type":"Account","name":"ExampleUser"}}"""
    ),
    Form(
      "begun",
      8,
      _(Wiki).begun(Vector(gone), March),
      "d5328c1e2a9b21f73bee52e2f372dd5aee6399cb8e6f6a85bc50be76edf0f4d7",
      """null"""
    ),
    Form(
      "begun",
      8,
      _(Wiki).begun(Vector(byIp), March),
      "d14ce73e46add36617be3aa8f59ab5989a63e6b5038b8668df84c89db597c2e1",
      """{"at":"2025-03-01T10:00:09Z","by":"Ip"}"""
    ),
    Form(
      "begun",
      8,
      _(Wiki).begun(Vector(byTemporary), March),
      "7bfea322f8f8e446d483a9f1d986929236126302d0d1d70d3530f3c4bc26a3e2",
      """{"at":"2025-03-01T10:00:09Z","by":"Temporary"}"""
    ),
    Form(
      "begun",
      8,
      _(Wiki).begun(Vector(second), March),
      "57505fa77b107d0a53be5371ad9e7188094771cee20b655eea6befffa7bd7dcc",
      """{"at":"2025-03-01T10:00:09Z","by":"Hidden"}"""
    ),
    Form(
      "begun",
      8,
      _(Wiki).begun(Vector(byNobody), March),
      "22c0d681510629577af882bae1ef44da75907a0463fb138579daf336cec580c8",
      """{"at":"2025-03-01T10:00:09Z","by":null}"""
    ),
    Form(
      "creators",
      8,
      _(Wiki).creators(Vector(page)),
      "f661ad89d87e07167bd09099b2b80119cc3f3e919b81b99ca9248ca7674cb26f",
      """{"$type":"Account","name":"ExampleUser"}"""
    ),
    Form(
      "creators",
      8,
      _(Wiki).creators(Vector(byIp)),
      "6da332761a821c48e1cc2f5d46272bf584c1d2e3db01299a7a28eca8655f7570",
      """"Ip""""
    ),
    Form(
      "creators",
      8,
      _(Wiki).creators(Vector(byTemporary)),
      "b2362ff995de8844c252a8510eee719901ac2449262958c5255f3416354187b4",
      """"Temporary""""
    ),
    Form(
      "creators",
      8,
      _(Wiki).creators(Vector(second)),
      "2d5ea2d056e56fcb8561860d07da10aea95e23f8fcb236c1073a0cb7e1c01a04",
      """"Hidden""""
    ),
    Form(
      "edits",
      8,
      _(Wiki).edits(Vector(page), March),
      "141be99c39225782d57867f480223c9ce6b1213c27c76125acd119fdef7b0001",
      """[{"actor":{"$type":"Account","name":"ExampleUser"},"at":"2025-03-01T10:00:00Z",
        |"delta":120,"reverted":false,"restores":false},{"actor":"Ip",
        |"at":"2025-03-01T10:00:01Z","delta":-40,"reverted":true,"restores":false},
        |{"actor":"Temporary","at":"2025-03-01T10:00:02Z","delta":0,"reverted":false,
        |"restores":true},{"actor":"Hidden","at":"2025-03-01T10:00:03Z",
        |"delta":5000000000,"reverted":false,"restores":false}]"""
    ),
    Form(
      "files",
      14,
      _(Wiki).files("Example files", true),
      "a1be940f768416605e8068b7bd320706e050ece947a30a926c67861d36ac238e",
      """[{"title":"File:Example.jpg","uploader":{"$type":"Account",
        |"name":"ExampleUploader"},"uploaded":"2025-03-01T10:00:00Z",
        |"author":"ExampleUser"},{"title":"File:Undated.jpg","uploader":"Hidden",
        |"uploaded":null,"author":null}]"""
    ),
    Form(
      "files",
      14,
      _(Wiki).files("Files of others", true),
      "885551f74c562d5c268545d26cf560c81e132f24365aaa646dc51f5ee3e20703",
      """[{"title":"File:Ip.jpg","uploader":"Ip","uploaded":"2025-03-01T10:00:00Z",
        |"author":null},{"title":"File:Temporary.jpg","uploader":"Temporary",
        |"uploaded":"2025-03-01T10:00:00Z","author":null}]"""
    ),
    Form(
      "accounts",
      8,
      _(Wiki).accounts(Vector("ExampleBot", User, "Nobody")),
      "e92a548a6907a3a618a26ae981dd5f91ee571aa58b575885b43ccd03a741ef40",
      """{"ExampleBot":{"id":1002,"name":"ExampleBot","registered":null,"bot":true},
        |"ExampleUser":{"id":1001,"name":"ExampleUser",
        |"registered":"2025-03-01T10:00:00Z","bot":false}}"""
    ),
    Form(
      "accountsById",
      8,
      _(Wiki).accountsById(Vector(account.id, UserId(1009))),
      "7c7e798032ef18111cfb1a0ee7b3c74561c136d90341d46683e79914e9d7792b",
      """[[1001,{"id":1001,"name":"ExampleUser","registered":"2025-03-01T10:00:00Z",
        |"bot":false}]]"""
    ),
    Form(
      "accountsById",
      8,
      _(Wiki).accountsById(Vector(undated.id)),
      "f6fe3cd92314cdf5f97ca1629f6ca56bc7752433f4583efa3d0b16c894a69746",
      """[[1002,{"id":1002,"name":"ExampleBot","registered":null,"bot":true}]]"""
    ),
    Form(
      "editedIn",
      8,
      _(Wiki).editedIn(Set(User), March),
      "1e2d66b874473233153ad8ede074dd119d4c68e259b4c29525d8ccf7ebe27e9b",
      """true"""
    ),
    Form(
      "tagged",
      9,
      _(Wiki).tagged(User, Tag, March),
      "b33e0c8ee6d3df5e7801c750957bea599ffa93212f6bd934eb5552dbc06cec6a",
      """[{"pageId":101,"page":{"ns":0,"title":"Example article"},
        |"revision":7001,"at":"2025-03-01T10:00:00Z","reverted":false,"restores":true}]"""
    ),
    Form(
      "tagged",
      9,
      _(Wiki).tagged("ExampleBot", Tag, March),
      "2cb3437ced8e49000ec418e05bf88c2e98b6b030915133bebdf8b0f0833b45e0",
      """[{"pageId":null,"page":{"ns":0,"title":"Example article"},
        |"revision":7001,"at":"2025-03-01T10:00:00Z","reverted":false,"restores":true}]"""
    ),
    Form(
      "works",
      12,
      _(Wiki).works(Some("Project:Example")),
      "e402c69e22d9832761a5f68ec3029d3d711b0101633995a6fcb94ea1caed039d",
      """{"pages":250,"titles":["Example.djvu"]}"""
    ),
    Form(
      "works",
      12,
      _(Wiki).works(None),
      "e0d79c11cce7cf95aa3fda077bbf2028e24cd41bc069540a1738fb671fbabf6a",
      """null"""
    ),
    Form(
      "allTagged",
      2,
      _(Wiki).allTagged(Tag, March),
      "01e63669279c4e203200f14c15b40d977fcf1944d0187b503a4fa013356c2835",
      """{"edits":[[{"$type":"Account","name":"ExampleUser"},{"pageId":101,"page":{"ns":0,"title":"Example article"},
        |"revision":7001,"at":"2025-03-01T10:00:00Z","reverted":false,"restores":true}],
        |["Ip",{"pageId":null,"page":{"ns":0,"title":"Example article"},
        |"revision":7001,"at":"2025-03-01T10:00:00Z","reverted":false,"restores":true}],
        |["Temporary",{"pageId":101,"page":{"ns":0,"title":"Example article"},
        |"revision":7001,"at":"2025-03-01T10:00:00Z","reverted":false,"restores":true}],
        |["Hidden",{"pageId":101,"page":{"ns":0,"title":"Example article"},
        |"revision":7001,"at":"2025-03-01T10:00:00Z","reverted":false,"restores":true}]],
        |"gone":[[109,[1,"Gone"]],[110,null]]}"""
    ),
    Form(
      "sourceChanges",
      1,
      _(Wiki).sourceChanges(Vector(RevisionId(7001))),
      "1419b996330546aa6bd6d57b510e0a108c39b030e0becdbe93b99a559a31ebd2",
      """{"begins":false,"added":2,"cites":true,"links":false}"""
    ),
    Form(
      "hashtagTool",
      8,
      _.hashtagTool(Wiki, Tag, March),
      "7e00745df94bf985b9f267d1d8aaf88230193254847f3183f91841f3b2f8b797",
      """{"edits":{"ExampleUser":3}}"""
    ),
    Form(
      "registeredGlobally",
      8,
      _.registeredGlobally(User),
      "0192f7fbd80c649c5298ce455f271d94bcdaa3121565beebc5d10cb3babb10e6",
      """"2025-03-01T10:00:00Z""""
    ),
    Form(
      "editedAnywhereBefore",
      8,
      _.editedAnywhereBefore(User, March.until),
      "73ac08cc90ec9209e0544ab54364a365520a032b849b6ce47c8d79d8ad6ddb5d",
      """true"""
    )
  )

  "What is kept" should "be found and read in the files of an earlier run" in {
    val in = folder()
    Forms.foreach(form => KeptFile.write(in.resolve(form.name))(_.write(form.json.getBytes(UTF_8))))
    val under = fake()
    Forms.foreach(form =>
      withClue(s"${form.kind}: ")(
        form.read(cached(form.of(under), in, Clock())) shouldBe form.read(fake())
      )
    )
    under.calls shouldBe empty
  }

  // A spec for each kind. The forms have every case of a type that several kinds keep, so that a
  // change of one fails for each of them; raise every kind that keeps the type all the same.
  Forms.map(_.kind).distinct.foreach { kind =>
    it should s"have the name and the form of its number for $kind" in {
      Forms.filter(_.kind == kind).foreach { form =>
        CachedReads.Versions.get(kind) shouldBe Some(form.version)
        val in = folder()
        form.read(cached(form.of(fake()), in, Clock())): Unit
        names(in) shouldBe Vector(form.name)
        KeptFile.read(in.resolve(form.name))(file => String(file.readAllBytes(), UTF_8)) shouldBe
          Some(form.json)
      }
    }
  }

  /** What [[CachedReads]] passes on or does not answer, so that nothing of it is kept. */
  private val NotKept =
    Set(
      "apply",
      "timed",
      "tellingTo",
      "source",
      "ready",
      "namesAtOnce",
      "editedPages",
      "proofread",
      "editedWorks"
    )

  it should "have a number and a form shown here for every kind of read" in {
    val methods = classOf[WikiReads].getMethods ++ classOf[Wikis].getMethods
    // Of a method with a body the compiler makes a second one, with a dollar sign.
    val kinds = methods.map(_.getName).filterNot(_.contains('$')).toSet -- NotKept
    CachedReads.Versions.keySet shouldBe kinds
    Forms.map(_.kind).toSet shouldBe kinds
  }

  it should "be nothing of what is only passed on" in {
    val in = folder()
    val reads = cached(fake(), in, Clock())(Wiki)
    val works = WorksRead(Namespace(250), Set("Example.djvu"))
    reads.allTagged(Tag, March) shouldBe None
    reads.editedPages(Set(account.id), March) shouldBe None
    reads.proofread(works, false, Set(account.id), March) shouldBe None
    reads.editedWorks(works, false, Set(account.id), March) shouldBe None
    reads.namesAtOnce shouldBe 50
    names(in) shouldBe empty
  }

  it should "need no other number for a new field that may be missing" in {
    val earlier = json(CachedReadsSpec.Earlier(User))
    read[CachedReadsSpec.Later](earlier) shouldBe CachedReadsSpec.Later(User, None)
    // An answer without the field is still written as before.
    json(CachedReadsSpec.Later(User, None)) shouldBe earlier
    // An option alone is not enough: without the default the old file does not read.
    Try(read[CachedReadsSpec.WithoutDefault](earlier)).isFailure shouldBe true
  }

object CachedReadsSpec:

  /** A stored type as it was, and as it is with one more field. */
  private final case class Earlier(name: String) derives ReadWriter
  private final case class Later(name: String, added: Option[String] = None) derives ReadWriter
  private final case class WithoutDefault(name: String, added: Option[String]) derives ReadWriter
