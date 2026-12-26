package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.{Duration, Instant}
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.duration.DurationInt

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.record.Contributor
import ua.org.wikimedia.mediawiki4s.replicas.{Account, ReplicaError}
import ua.org.wikimedia.mediawiki4s.session.UserGroup
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.title.NamespaceInfo.Case.FirstLetter
import ua.org.wikimedia.mediawiki4s.user.UserName

class ReplicaReadsSpec extends AnyFlatSpec with Matchers with InputFiles:
  import FakeTables.{file, page}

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
    new ReplicaReads(under, tables.toMap, _ => codec, () => Now)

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
    val told = AtomicReference(Vector.empty[(ActivityStep, Int)])
    val listener = new ReadProgress:
      def more(step: ActivityStep, things: Int): Unit = told.updateAndGet(_ :+ (step, things)): Unit
      def saved(step: ActivityStep, things: Int): Unit = fail("nothing was kept")
    val wiki = reads(FakeReads(), Commons -> tables).tellingTo(listener)(Commons)
    wiki.category("Example")
    wiki.files("Example photos", false)
    wiki.accounts(Vector("ExampleUser", "Nobody"))
    withClue("the redirect and the page without a file are done with too: ")(
      told.get shouldBe
        Vector(ActivityStep.Lists -> 5, ActivityStep.Files -> 3, ActivityStep.Accounts -> 2)
    )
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
    val all = new ReplicaReads(under, _ => FakeTables(), _ => codec, () => Now)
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
    val all = new ReplicaReads(FakeReads(), _ => held, _ => codec, () => Now)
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
