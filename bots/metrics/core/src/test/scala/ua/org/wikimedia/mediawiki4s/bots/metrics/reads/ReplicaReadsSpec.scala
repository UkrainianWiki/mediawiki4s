package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.time.{Duration, Instant}
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.duration.DurationInt

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{ActivityStep, ReadProgress, StepCounter}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{
  Call,
  FakeReads,
  FakeTables,
  HeldTables,
  InputFiles
}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.record.Contributor
import ua.org.wikimedia.mediawiki4s.replicas.{Account, ReplicaError, Revision}
import ua.org.wikimedia.mediawiki4s.session.UserGroup
import ua.org.wikimedia.mediawiki4s.title.{PageRef as _, *}
import ua.org.wikimedia.mediawiki4s.title.NamespaceInfo.Case.FirstLetter
import ua.org.wikimedia.mediawiki4s.user.UserName
import upickle.default.{read as fromJson, write as toJson}

class ReplicaReadsSpec extends AnyFlatSpec with Matchers with InputFiles:
  import FakeTables.{file, page, revision}

  private val Wiki = "uk.wikipedia"
  private val Commons = "commons.wikimedia"
  private val Now = Instant.parse("2025-03-01T10:00:00Z")
  private val Uploaded = Instant.parse("2025-02-01T10:00:00Z")

  private val codec = TitleCodec(
    Vector(
      NamespaceInfo(Namespace.Main, "", None, FirstLetter),
      NamespaceInfo(Namespace.Talk, "Обговорення", Some("Talk"), FirstLetter),
      NamespaceInfo(Namespace.File, "Файл", Some("File"), FirstLetter),
      NamespaceInfo(Namespace.Template, "Шаблон", Some("Template"), FirstLetter),
      NamespaceInfo(Namespace.Category, "Категорія", Some("Category"), FirstLetter)
    ),
    interwiki = Vector(SiteInfo.Interwiki("w", "https://w.example.org/$1", false, None))
  )

  private def reads(under: FakeReads, tables: (String, FakeTables)*): ReplicaReads =
    logged(under, Map.empty, tables*)

  /** With what the wikis' logs have of created pages. */
  private def logged(
      under: FakeReads,
      creations: Map[PageId, Begun],
      tables: (String, FakeTables)*
  ): ReplicaReads =
    new ReplicaReads(
      under,
      tables.toMap,
      _ => codec,
      (_, pages, _) => creations.filter((id, _) => pages(id)),
      () => Now
    )

  /** Hears how much was asked for, and how much was kept from before. */
  private final class Listener extends ReadProgress:
    private val ofAsked = AtomicReference(Vector.empty[(ActivityStep, Int)])
    private val ofKept = AtomicReference(Vector.empty[(ActivityStep, Int)])
    def asked: Vector[(ActivityStep, Int)] = ofAsked.get
    def kept: Vector[(ActivityStep, Int)] = ofKept.get
    def more(step: ActivityStep, things: Int): Unit = add(ofAsked, step, things)
    def saved(step: ActivityStep, things: Int): Unit = add(ofKept, step, things)
    private def add(
        to: AtomicReference[Vector[(ActivityStep, Int)]],
        step: ActivityStep,
        things: Int
    ): Unit = if things > 0 then to.updateAndGet(_ :+ (step, things)): Unit

  /** The replica `tables` over a wiki whose answers were all saved an hour ago. */
  private def overSaved(creations: Map[PageId, Begun], tables: FakeTables): ReplicaReads =
    val inner = FakeReads()
    val under = new Wikis:
      export inner.{apply, editedAnywhereBefore, hashtagTool, ready, registeredGlobally, source}
      def timed[A](read: => A): (A, Option[AnswerAge]) =
        (read, Some(AnswerAge(Now.minus(Duration.ofHours(1)), wasSaved = true)))
    new ReplicaReads(under, _ => tables, _ => codec, (_, _, _) => creations, () => Now)

  private def account(id: Long, name: String, groups: UserGroup*) =
    Account(UserId(id), UserName(name), Some(Uploaded), Some(5), false, groups.toSet)

  private val example = account(1001, "ExampleUser")
  private val bot = account(1002, "ExampleBot", UserGroup.Bot)
  private val named = Contributor.Named(UserId(1001), UserName("ExampleUser"))

  private val articles = Vector(
    page(3, Namespace.Talk, "Second"),
    page(2, Namespace.Main, "Second"),
    page(1, Namespace.Main, "First"),
    page(4, Namespace.Category, "Deeper"),
    page(5, Namespace(100), "Portal page")
  )

  private def refused(read: => Any): String = intercept[ReplicaRefused](read).line

  "Accounts" should "be found by their names in any form, and given by the name asked" in {
    val tables = FakeTables(people = Vector(example, bot))
    val under = FakeReads()
    val found =
      reads(under, Wiki -> tables)(Wiki).accounts(Vector("exampleUser", "ExampleBot", "Nobody"))
    found shouldBe Map(
      "exampleUser" -> AccountFacts(UserId(1001), "ExampleUser", Some(Uploaded), false),
      "ExampleBot" -> AccountFacts(UserId(1002), "ExampleBot", Some(Uploaded), true)
    )
    under.calls shouldBe empty
  }

  they should "be found by their ids" in {
    val wiki = reads(FakeReads(), Wiki -> FakeTables(people = Vector(example)))(Wiki)
    wiki.accountsById(Vector(UserId(1001), UserId(1009))).keySet shouldBe Set(UserId(1001))
  }

  they should "ask nothing when there is nobody to ask about" in {
    val tables = FakeTables()
    val wiki = reads(FakeReads(), Wiki -> tables)(Wiki)
    wiki.accounts(Vector.empty) shouldBe empty
    wiki.accounts(Vector(" ")) shouldBe empty
    wiki.accountsById(Vector.empty) shouldBe empty
    tables.calls shouldBe empty
  }

  "A category" should "have its pages in order, with the wiki's prefixes, and count the rest" in {
    val tables = FakeTables(categories = Map(CategoryName("Приклад") -> articles))
    val wiki = reads(FakeReads(), Wiki -> tables)(Wiki)
    val read = CategoryRead(
      Vector(
        PageRef(Namespace.Main, PageTitle("First")),
        PageRef(Namespace.Main, PageTitle("Second")),
        PageRef(Namespace.Talk, PageTitle("Обговорення:Second")),
        PageRef(Namespace(100), PageTitle("Portal page"))
      ),
      1
    )
    for name <- Vector("Приклад", "приклад", "Category:Приклад", "категорія:приклад") do
      wiki.category(name) shouldBe read
  }

  it should "be asked with a colon in its name that is no prefix of its namespace" in {
    val name = "Talk:Example"
    val tables = FakeTables(categories = Map(CategoryName(name) -> articles))
    reads(FakeReads(), Wiki -> tables)(Wiki).category(name).pages should have size 4
  }

  it should "be left to the wiki when it is no title there" in {
    val tables = FakeTables()
    val under = FakeReads()
    val wiki = reads(under, Wiki -> tables)(Wiki)
    for name <- Vector("A[b", "") do wiki.category(name)
    under.calls shouldBe Vector(Call.Category(Wiki, "A[b"), Call.Category(Wiki, ""))
    tables.calls shouldBe empty
  }

  it should "be found by a title copied with marks that nobody sees" in {
    val composed = "\u0419\u043e\u0434"
    val tables = FakeTables(categories = Map(CategoryName(composed) -> articles))
    val wiki = reads(FakeReads(), Wiki -> tables)(Wiki)
    wiki.category("\u0418\u0306\u043e\u0434").pages should have size 4
    wiki.category(s"\u200e$composed\u200e").pages should have size 4
    wiki.category("Example").pages shouldBe empty
  }

  it should "be left to the wiki when only it can read the title" in {
    val tables = FakeTables()
    val under = FakeReads()
    val wiki = reads(under, Wiki -> tables)(Wiki)
    val names =
      Vector("Category:%D0%9F", "A &amp; B", "A&#39;s", "A ~~~", "./A", "Category:../A", "A/..") ++
        Vector("Category: ./A", "A/..#x", "A&\u0440\u043e\u043b;")
    names.foreach(wiki.category)
    under.calls shouldBe names.map(Call.Category(Wiki, _))
    for name <- Vector("100% A", "A & B; C", "A...", "St. A/B", "~A") do wiki.category(name)
    under.calls should have size names.size.toLong
    tables.calls should have size 5
  }

  "The pages with a template" should "be articles and their talk pages" in {
    val tables = FakeTables(templates = Map(TitleText("Приклад") -> articles))
    val wiki = reads(FakeReads(), Wiki -> tables)(Wiki)
    wiki.template("шаблон:приклад").map(_.title.value) shouldBe
      Vector("First", "Second", "Обговорення:Second")
  }

  "Files" should "have who uploaded them first, a redirect and a page without a file left out" in {
    val members = Vector(
      page(12, Namespace.File, "B.jpg"),
      page(11, Namespace.File, "A.jpg"),
      page(13, Namespace.File, "Moved.jpg", redirect = true),
      page(14, Namespace.File, "Missing.jpg"),
      page(15, Namespace.Main, "Gallery")
    )
    val tables = FakeTables(
      categories = Map(CategoryName("Example photos") -> members),
      files = Map(
        file("A.jpg", Uploaded, named),
        file("B.jpg", Uploaded, Contributor.Hidden),
        file("Moved.jpg", Uploaded, named)
      )
    )
    reads(FakeReads(), Commons -> tables)(Commons).files("Example photos", false) shouldBe Vector(
      FileFacts(PageTitle("File:A.jpg"), Actor.Account("ExampleUser"), Some(Uploaded), None),
      FileFacts(PageTitle("File:B.jpg"), Actor.Hidden, Some(Uploaded), None)
    )
    tables.calls.count(_ == "uploads") shouldBe 1
  }

  they should "be asked of Commons when the wiki only shows them" in {
    val local = FakeTables(
      categories = Map(
        CategoryName("Example photos") ->
          Vector(page(11, Namespace.File, "A.jpg"), page(12, Namespace.File, "B.jpg"))
      ),
      files = Map(file("A.jpg", Uploaded, named))
    )
    val shared = FakeTables(files = Map(file("B.jpg", Uploaded, Contributor.Unregistered("Old"))))
    val found = reads(FakeReads(), Wiki -> local, Commons -> shared)(Wiki)
      .files("Example photos", false)
    found.map(_.uploader) shouldBe Vector(Actor.Account("ExampleUser"), Actor.Account("Old"))
  }

  they should "be read from the wiki when their author is asked, who is in the page's text" in {
    val under = FakeReads()
    val tables = FakeTables()
    reads(under, Wiki -> tables)(Wiki).files("Example photos", true)
    under.calls shouldBe Vector(Call.Files(Wiki, "Example photos", true))
    tables.calls shouldBe empty
  }

  private val Dates = Period(Uploaded, Uploaded.plus(Duration.ofDays(20)))
  private val Tag = Hashtag.of("#ExampleWeek").get
  private def inDays(n: Int) = Uploaded.plus(Duration.ofDays(n))
  private def facts(id: Long) =
    PageFacts(PageId(id), Namespace.Main, PageTitle("Example"), redirect = false)

  "Who began a page" should "be told by the wiki's log, and else by its first revision" in {
    val older = Uploaded.minus(Duration.ofDays(900))
    val tables = FakeTables(revisions =
      Vector(
        revision(7001, 1, older, named),
        revision(7002, 2, inDays(1), Contributor.Ip("192.0.2.1")),
        revision(7003, 2, inDays(2), named)
      )
    )
    val byLog = Begun(inDays(3), Some(Actor.Account("ExampleBot")))
    val wiki = logged(FakeReads(), Map(PageId(1) -> byLog), Wiki -> tables)(Wiki)
    val pages = Vector(facts(1), facts(2), facts(9))
    wiki.begun(pages, Dates) shouldBe
      Map(PageId(1) -> byLog, PageId(2) -> Begun(inDays(1), Some(Actor.Ip)))
    wiki.creators(pages) shouldBe
      Map(PageId(1) -> Actor.Account("ExampleUser"), PageId(2) -> Actor.Ip)
  }

  it should "be asked of the wiki for a page that the replica does not have yet" in {
    val under = FakeReads()
    val wiki = reads(under, Wiki -> FakeTables())(Wiki)
    wiki.begun(Vector(facts(9)), Dates) shouldBe empty
    wiki.creators(Vector(facts(9))) shouldBe empty
    under.calls shouldBe
      Vector(Call.Begun(Wiki, Vector(PageId(9)), Dates), Call.Creators(Wiki, Vector(PageId(9))))
  }

  it should "be an address also when its end is hidden" in {
    val tables = FakeTables(revisions =
      Vector(revision(1, 1, inDays(1), Contributor.Unregistered("192.0.2.xxx")))
    )
    reads(FakeReads(), Wiki -> tables)(Wiki).creators(Vector(facts(1))) shouldBe
      Map(PageId(1) -> Actor.Ip)
  }

  "Edits" should "be those of the period in order, with their sizes and marks" in {
    val tables = FakeTables(
      revisions = Vector(
        revision(
          7005,
          1,
          inDays(2),
          Contributor.Hidden,
          Some(80),
          Revision.Parent.Known(RevisionId(7004), 80)
        ),
        revision(7004, 1, inDays(2), named, Some(80), Revision.Parent.Known(RevisionId(7003), 100)),
        revision(7003, 1, inDays(0), named),
        revision(7006, 1, inDays(3), Contributor.Unregistered("w>Old"), Some(90)),
        revision(7007, 1, inDays(20), named)
      ),
      tags = Map(
        RevisionId(7003) -> Set("mw-reverted", "visualeditor"),
        RevisionId(7004) -> Set("mw-undo")
      )
    )
    val user = Actor.Account("ExampleUser")
    reads(FakeReads(), Wiki -> tables)(Wiki).edits(Vector(facts(1), facts(2)), Dates) shouldBe Map(
      PageId(1) -> Vector(
        Edit(user, inDays(0), 100, reverted = true, restores = false),
        Edit(user, inDays(2), -20, reverted = false, restores = true),
        Edit(Actor.Hidden, inDays(2), 0, reverted = false, restores = false),
        Edit(Actor.Account("w>Old"), inDays(3), 90, reverted = false, restores = false)
      ),
      PageId(2) -> Vector.empty
    )
  }

  it should "be asked of the wiki for a page with a change of unknown size" in {
    val tables = FakeTables(revisions =
      Vector(
        revision(7001, 1, inDays(1), named, None),
        revision(7002, 1, inDays(2), named, Some(90), Revision.Parent.Unreadable),
        revision(7003, 2, inDays(2), named)
      )
    )
    val title = PageTitle("Example")
    val exact = Vector(Edit(Actor.Account("ExampleUser"), inDays(1), 70, false, false))
    val under = FakeReads(
      pages = Map((Wiki, title) -> ArticleFacts(facts(1), inDays(0), None)),
      history = Map((Wiki, title) -> exact)
    )
    val edits = reads(under, Wiki -> tables)(Wiki).edits(Vector(facts(1), facts(2)), Dates)
    edits(PageId(1)) shouldBe exact
    edits(PageId(2)) should have size 1
    under.calls shouldBe Vector(Call.Edits(Wiki, Vector(PageId(1)), Dates))
  }

  "Every edit with a hashtag" should "be found by its summary, with its page of today" in {
    val tables = FakeTables(
      revisions = Vector(
        revision(7002, 3, inDays(2), Contributor.Ip("192.0.2.1"), summary = "#exampleweek"),
        revision(7001, 1, inDays(1), named, summary = "more #ExampleWeek"),
        revision(7003, 1, inDays(3), named, summary = "#ExampleWeek2"),
        revision(7004, 1, inDays(3), Contributor.Unregistered("w>Old"), summary = "#ExampleWeek"),
        revision(7005, 8, inDays(4), named, summary = "#ExampleWeek")
      ),
      tags = Map(RevisionId(7001) -> Set("mw-reverted")),
      standing = articles
    )
    val under = FakeReads()
    val user = Actor.Account("ExampleUser")
    reads(under, Wiki -> tables)(Wiki).allTagged(Tag, Dates) shouldBe Some(
      AllTagged(
        Vector(
          user -> TaggedEdit(
            Some(PageId(1)),
            PageRef(Namespace.Main, PageTitle("First")),
            RevisionId(7001),
            inDays(1),
            reverted = true,
            restores = false
          ),
          Actor.Ip -> TaggedEdit(
            Some(PageId(3)),
            PageRef(Namespace.Talk, PageTitle("Обговорення:Second")),
            RevisionId(7002),
            inDays(2),
            reverted = false,
            restores = false
          )
        ),
        Vector(GonePage(PageId(8), None))
      )
    )
    under.calls shouldBe empty
    tables.calls.count(_ == "mentioning #") shouldBe 3
  }

  it should "be found once on the border of two weeks, and not at the end" in {
    val at = Vector(0, 7, 14, 20).map(inDays)
    val standing = FakeTables(
      revisions =
        at.zipWithIndex.map((time, i) => revision(i + 1L, 1, time, named, summary = Tag.text)),
      standing = articles
    )
    val edits = reads(FakeReads(), Wiki -> standing)(Wiki).allTagged(Tag, Dates)
    edits.map(_.edits.map((_, edit) => edit.at)) shouldBe Some(at.init)
  }

  it should "be kept, a page that is gone among them" in {
    val in = folder()
    val tables =
      FakeTables(revisions = Vector(revision(1, 8, inDays(4), named, summary = Tag.text)))
    def read() =
      CachedReads(reads(FakeReads(), Wiki -> tables), in, () => Now, keep = false)(Wiki)
        .allTagged(Tag, Dates)
    read() shouldBe Some(AllTagged(Vector.empty, Vector(GonePage(PageId(8), None))))
    read() shouldBe read()
    tables.calls.count(_ == "pages") shouldBe 1
  }

  "A page that is gone" should "be kept with its title" in {
    val page = GonePage(PageId(8), Some(Title(Namespace.Talk, TitleText("Приклад"))))
    fromJson[GonePage](toJson(page)) shouldBe page
  }

  "Who edited in a period" should "be found among the names, each as it was asked" in {
    val tables = FakeTables(revisions =
      Vector(revision(7001, 1, inDays(1), named), revision(7002, 1, inDays(30), Contributor.Hidden))
    )
    val wiki = reads(FakeReads(), Wiki -> tables)(Wiki)
    wiki.editedIn(Set("exampleUser", "ExampleBot", " "), Dates) shouldBe Set("exampleUser")
    wiki.editedIn(Set.empty, Dates) shouldBe empty
    wiki.namesAtOnce shouldBe 500
    tables.calls shouldBe Vector("editorsAmong")
  }

  "What a replica does not tell" should "be asked of the wiki" in {
    val under = FakeReads()
    reads(under, Wiki -> FakeTables())(Wiki).linkedUsers("Project:Example")
    under.calls shouldBe Vector(Call.LinkedUsers(Wiki, "Project:Example"))
  }

  "An answer" should "be as old as its replica was behind" in {
    val tables = FakeTables(behind = 30.seconds, linksBehind = 2.hours)
    val all = reads(FakeReads(), Wiki -> tables)
    def age(read: => Any) = all.timed(read) match
      case (_, at) => at.map(age => Duration.between(age.at, Now))
    age(all(Wiki).accounts(Vector("ExampleUser"))) shouldBe Some(Duration.ofSeconds(30))
    age(all(Wiki).template("Example")) shouldBe Some(Duration.ofHours(2))
    age {
      all.timed(all(Wiki).category("Example"))
      all(Wiki).accounts(Vector("ExampleUser"))
    } shouldBe Some(Duration.ofHours(2))
    age(all(Wiki).linkedUsers("Project:Example")) shouldBe None
  }

  it should "be as old as a saved one of the wiki beside it, but count as asked for now" in {
    val log = Map(PageId(1) -> Begun(inDays(1), None))
    val all = overSaved(log, FakeTables(revisions = Vector(revision(2, 2, inDays(1), named))))
    val saved = Now.minus(Duration.ofHours(1))
    def ageOf(pages: PageFacts*) = all.timed(all(Wiki).begun(pages.toVector, Dates)) match
      case (_, age) => age
    ageOf(facts(1)) shouldBe Some(AnswerAge(saved, wasSaved = true))
    ageOf(facts(1), facts(2)) shouldBe Some(AnswerAge(saved, wasSaved = false))
  }

  "A replica" should "be refused when it is over a day behind, and used when a day" in {
    val accounts = (of: ReplicaReads) => of(Wiki).accounts(Vector("ExampleUser"))
    accounts(reads(FakeReads(), Wiki -> FakeTables(behind = 24.hours))) shouldBe empty
    refused(accounts(reads(FakeReads(), Wiki -> FakeTables(behind = 25.hours)))) shouldBe
      "the replica of uk.wikipedia cannot be read: it is 25 hours behind the wiki: " +
      "run again later, or with --no-replicas to ask the wikis' API instead"
  }

  it should "stop every read after it, of any wiki, when it does not answer" in {
    val under = FakeReads()
    val tables = FakeTables()
    val down = FakeTables(broken = Some(ReplicaError.Unreachable("ukwiki")))
    val all = reads(under, Wiki -> down, Commons -> tables)
    val before = all(Commons)
    val why = refused(all(Wiki).template("Example"))
    why should startWith("the replica of uk.wikipedia cannot be read: cannot reach ukwiki: ")
    refused(before.accounts(Vector("ExampleUser"))) shouldBe why
    refused(all(Commons)) shouldBe why
    refused(all.registeredGlobally("ExampleUser")) shouldBe why
    under.calls shouldBe empty
    tables.calls shouldBe empty
  }

  "The reads of a replica" should "tell how many things of a step they have done" in {
    val photos = Vector(
      page(11, Namespace.File, "A.jpg"),
      page(12, Namespace.File, "Missing.jpg"),
      page(13, Namespace.File, "Moved.jpg", redirect = true)
    )
    val tables = FakeTables(
      people = Vector(example),
      categories =
        Map(CategoryName("Example") -> articles, CategoryName("Example photos") -> photos),
      files = Map(file("A.jpg", Uploaded, named))
    )
    val told = Listener()
    val wiki = reads(FakeReads(), Commons -> tables).tellingTo(told)(Commons)
    wiki.category("Example")
    wiki.files("Example photos", false)
    wiki.accounts(Vector("ExampleUser", "Nobody"))
    withClue("the redirect and the page without a file are done with too: ")(
      told.asked shouldBe
        Vector(ActivityStep.Lists -> 5, ActivityStep.Files -> 3, ActivityStep.Accounts -> 2)
    )
    told.kept shouldBe empty
  }

  they should "tell each page once whose beginning or edits they have, and leave the rest to the wiki" in {
    val tables = FakeTables(revisions =
      Vector(
        revision(7001, 1, inDays(1), named),
        revision(7002, 2, inDays(1), named),
        revision(7003, 3, inDays(2), named, None)
      )
    )
    val byLog = Map(PageId(1) -> Begun(inDays(1), None))
    val told = Listener()
    val under = FakeReads()
    val wiki = logged(under, byLog, Wiki -> tables).tellingTo(told)(Wiki)
    val pages = Vector(1L, 2L, 3L, 9L).map(facts)
    wiki.begun(pages, Dates)
    told.asked shouldBe Vector(ActivityStep.Beginnings -> 1, ActivityStep.Beginnings -> 2)
    wiki.edits(pages, Dates)
    told.asked.drop(2) shouldBe Vector(ActivityStep.Edits -> 3)
    withClue("what the wiki is asked for it tells itself: ")(
      under.calls shouldBe Vector(
        Call.Begun(Wiki, Vector(PageId(9)), Dates),
        Call.Edits(Wiki, Vector(PageId(3)), Dates)
      )
    )
    val before = told.asked
    wiki.creators(pages)
    wiki.allTagged(Tag, Dates)
    wiki.editedIn(Set("ExampleUser"), Dates)
    told.asked shouldBe before
    told.kept shouldBe empty
  }

  they should "tell pages of a log of the wiki that was saved before as kept" in {
    val told = Listener()
    val tables = FakeTables(revisions = Vector(revision(7002, 2, inDays(1), named)))
    val all = overSaved(Map(PageId(1) -> Begun(inDays(1), None)), tables)
    all.tellingTo(told)(Wiki).begun(Vector(facts(1), facts(2)), Dates) should have size 2
    told.kept shouldBe Vector(ActivityStep.Beginnings -> 1)
    told.asked shouldBe Vector(ActivityStep.Beginnings -> 1)
  }

  they should "be told of by the wiki when it answers in the replica's place" in {
    val heard = AtomicReference(false)
    val inner = FakeReads()
    val under = new Wikis:
      export inner.{
        apply,
        editedAnywhereBefore,
        hashtagTool,
        ready,
        registeredGlobally,
        source,
        timed
      }
      override def tellingTo(progress: ReadProgress): Wikis =
        heard.set(true)
        inner
    val all =
      new ReplicaReads(under, _ => FakeTables(), _ => codec, (_, _, _) => Map.empty, () => Now)
    all.tellingTo(StepCounter.silent)(Commons).files("Example photos", true)
    heard.get shouldBe true
    inner.calls shouldBe Vector(Call.Files(Commons, "Example photos", true))
  }

  they should "be stopped by a refusal, whomever they tell" in {
    val down = FakeTables(broken = Some(ReplicaError.Unreachable("ukwiki")))
    val all = reads(FakeReads(), Wiki -> down)
    val why = refused(all.tellingTo(StepCounter.silent)(Wiki).template("Example"))
    refused(all(Wiki)) shouldBe why
    refused(all.tellingTo(StepCounter.silent)(Wiki)) shouldBe why
  }

  "An interrupt" should "end one read and refuse no other" in {
    val tables = FakeTables(categories = Map(CategoryName("Example") -> articles))
    val held = HeldTables(tables, held = "Held")
    val all =
      new ReplicaReads(FakeReads(), _ => held, _ => codec, (_, _, _) => Map.empty, () => Now)
    val ended = AtomicReference(Option.empty[Throwable])
    val thread = Thread.ofVirtual.start { () =>
      try all(Wiki).category("Held"): Unit
      catch case error: Throwable => ended.set(Some(error))
    }
    held.isAsked shouldBe true
    thread.interrupt()
    thread.join()
    ended.get.map(_.getClass) shouldBe Some(classOf[InterruptedException])
    all(Wiki).category("Example").pages should have size 4
  }

  "All of a run's replicas" should "be asked whether they answer" in {
    val all = reads(
      FakeReads(),
      Commons -> FakeTables(),
      Wiki -> FakeTables(linksBehind = 48.hours)
    )
    all.ready(Vector(Commons))
    refused(all.ready(Vector(Commons, Wiki))) should include("48 hours behind")
  }

  "Kept answers" should "not be mixed with those of the wikis' API" in {
    val in = folder()
    def kept(under: Wikis) = CachedReads(under, in, () => Now, keep = false)(Wiki)
    val name = Vector("ExampleUser")
    val under = FakeReads()
    kept(under).accounts(name) shouldBe empty
    val tables = FakeTables(people = Vector(example))
    kept(reads(under, Wiki -> tables)).accounts(name) should have size 1
    kept(reads(under, Wiki -> tables)).accounts(name) should have size 1
    kept(under).accounts(name) shouldBe empty
    tables.calls shouldBe Vector("accounts")
    under.calls should have size 1
  }

  they should "be of answers asked for now, however far the replica is behind" in {
    val sizes = AnswerSizes()
    val tables = FakeTables(people = Vector(example), behind = 30.seconds)
    def kept =
      CachedReads(reads(FakeReads(), Wiki -> tables), in, () => Now, false, (_, _) => (), sizes)
    lazy val in = folder()
    val first = kept
    first(Wiki).accounts(Vector("ExampleUser"))
    val asked = sizes.asked
    (sizes.saved, asked > 0, first.oldestRead) shouldBe (0L, true, Some(Now.minusSeconds(30)))
    kept(Wiki).accounts(Vector("ExampleUser"))
    (sizes.saved, sizes.asked) shouldBe (asked, asked)
  }
