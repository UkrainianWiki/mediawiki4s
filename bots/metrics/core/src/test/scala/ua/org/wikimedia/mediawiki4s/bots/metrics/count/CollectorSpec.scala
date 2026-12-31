package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.Collected as Facts
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{
  ActivityStep,
  CategorySizes,
  StepAt,
  StepCounter,
  StepState
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Call, Example, FakeReads, InputFiles}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.TemporaryNames

class CollectorSpec extends AnyFlatSpec with Matchers with InputFiles:

  import Example.*

  private val Articles = "Example articles"
  private val Marked = "Example contest"
  private val Photos = "Example photos"
  private val SignUp = "Example sign-up"
  private val Guests = Path.of("guests.txt")

  private def article(title: String): PageRef = PageRef(Namespace.Main, PageTitle(title))
  private def talk(title: String): PageRef = PageRef(Namespace.Talk, PageTitle(s"Talk:$title"))

  private def category(name: String, pages: PageRef*) =
    Map((Wikipedia, name) -> CategoryRead(pages.toVector, 0))

  private def existing(all: ArticleFacts*) =
    all.map(facts => (Wikipedia, facts.page.title) -> facts).toMap

  private def redirect(facts: ArticleFacts) =
    facts.copy(page = facts.page.copy(redirect = true))

  private def account(wiki: String, name: String, at: Option[Instant] = Some(Before)) =
    (wiki, name) -> Example.account(name, at)

  private def bot(wiki: String, name: String) =
    (wiki, name) -> Example.account(name, Some(Before), bot = true)

  /** The photo category of Commons, whose files are `files`. */
  private def photos(files: FileFacts*) =
    val members = files.toVector.map(file => PageRef(Namespace.File, file.title))
    (
      Map((Commons, Photos) -> CategoryRead(members, 0)),
      Map((Commons, Photos) -> files.toVector)
    )

  private def withPhotos(
      files: FileFacts*
  )(users: ((String, String), AccountFacts)*): FakeReads =
    val (categories, uploads) = photos(files*)
    FakeReads(categories = categories, uploads = uploads, users = users.toMap)

  private def rules(rows: String*): RuleBook =
    val file = write(folder().resolve("rules.tsv"), "rule\tvalue\tcompare" +: rows)
    RuleBook.read(file, Set("contest"), Set("contests"), Map.empty).toOption.get

  private def collect(
      wikis: Wikis,
      readings: Seq[(String, Reading)],
      rules: RuleBook = RuleBook.BuiltIn,
      decisions: Vector[Decision] = Vector.empty,
      notPeople: Set[String] = Set.empty
  ): Facts =
    Collector(wikis, rules, decisions, notPeople, None, Zone).collect(activity(readings*))

  private def pages(listed: Listed) = Wikipedia -> Reading.Category(Articles, listed)
  private val PhotoRow = Commons -> Reading.Category(Photos, Listed.Auto)

  private def titles(of: Facts): Vector[(String, Boolean)] =
    of.articles.map(article => article.facts.page.title.value -> article.created)

  "A collector" should "take a talk page for its article, once" in {
    val wikis = FakeReads(
      categories = category(Articles, talk("Example"), article("Example"), talk("Foo: bar")),
      pages = existing(
        facts(1, "Example", "ExampleUser", Inside),
        facts(2, "Foo: bar", "ExampleUser", Inside)
      ),
      users = Map(account(Wikipedia, "ExampleUser"))
    )
    val found = collect(wikis, Seq(pages(Listed.Auto)))
    titles(found) shouldBe Vector("Example" -> true, "Foo: bar" -> true)
    found.notes shouldBe empty
    found.period shouldBe Dates
  }

  /** An article begun before, in and after the period. */
  private val Three = threeOn(Wikipedia)

  /** The same three on each of `wikis`. */
  private def threeOn(wikis: String*): FakeReads =
    def each[A](of: (String, A)*): Seq[((String, String), A)] =
      wikis.flatMap(wiki => of.map((name, one) => (wiki, name) -> one))
    val listed = CategoryRead(Vector(article("Old"), article("New"), article("Late")), 0)
    FakeReads(
      categories = each(Articles -> listed).toMap,
      pages = each(
        "Old" -> facts(1, "Old", "Founder", First.minusSeconds(1)),
        "New" -> facts(2, "New", "ExampleUser", First),
        "Late" -> facts(3, "Late", "ThirdUser", After)
      ).map { case ((wiki, title), of) => (wiki, PageTitle(title)) -> of }.toMap,
      history = each(
        "Old" -> Vector(edit("OtherUser", 5000), edit("OtherUser", 9000, After)),
        "Late" -> Vector(edit("ThirdUser", 5000, After))
      ).map { case ((wiki, title), of) => (wiki, PageTitle(title)) -> of }.toMap,
      users = (for
        wiki <- wikis
        name <- Vector("Founder", "ExampleUser", "OtherUser", "ThirdUser")
      yield account(wiki, name)).toMap
    )

  it should "tell a created article from an improved one by its beginning" in {
    val found = collect(Three, Seq(pages(Listed.Auto)))
    titles(found).toMap shouldBe Map("Old" -> false, "New" -> true)
    found.articles.find(!_.created).map(_.edits) shouldBe Some(Vector(edit("OtherUser", 5000)))
    found.notes shouldBe Vector(Note.CreatedAfter(1))
    Rules.count(found, RuleSet.BuiltIn, Vector.empty).editors shouldBe
      Set("ExampleUser", "OtherUser")
  }

  it should "tell the steps of its work, each with how much it has to do" in {
    val told = AtomicReference(Vector.empty[Vector[StepAt]])
    def steps(of: Activity) =
      StepCounter(of, CategorySizes.Unknown, () => Inside, all => told.updateAndGet(_ :+ all): Unit)
    def begun(wikis: Wikis, readings: (String, Reading)*): Vector[(ActivityStep, Option[Int])] =
      told.set(Vector.empty)
      val of = activity(readings*)
      Collector(wikis, RuleBook.BuiltIn, Vector.empty, Set.empty, None, Zone, steps(of))
        .collect(of): Unit
      told.get.flatMap(_.find(_.state == StepState.Doing)).map(at => at.step -> at.of)

    begun(Three, pages(Listed.Auto)) shouldBe Vector(
      ActivityStep.Lists -> None,
      ActivityStep.Beginnings -> Some(3),
      ActivityStep.Edits -> Some(1),
      ActivityStep.Accounts -> Some(2)
    )
    val files = Vector.tabulate(4)(n => file(n.toString, "ExampleUser"))
    begun(withPhotos(files*)(account(Commons, "ExampleUser")), PhotoRow) shouldBe Vector(
      ActivityStep.Lists -> None,
      ActivityStep.Files -> Some(4),
      ActivityStep.Accounts -> Some(1)
    )
    val tagging = changing(1L -> AddsTwo)(
      "ExampleUser" -> Vector(tagged(article("Old"), revision = 1))
    )(ToolRead(Map("ExampleUser" -> 1)))
    val other = "en.wikipedia" -> Reading.Hashtag(Tag, sources = true)
    begun(tagging, SourcesRow, other).filter((step, _) =>
      Set(ActivityStep.Tagged, ActivityStep.Sources)(step)
    ) shouldBe Vector(
      ActivityStep.Tagged -> None,
      ActivityStep.Tagged -> None,
      // One wiki's edits are known before the other's.
      ActivityStep.Sources -> None,
      ActivityStep.Sources -> Some(1)
    )
  }

  /** What `steps` tell of the first of several rows of photos, then of all of them. */
  private def toldOf(wikis: Wikis, readings: (String, Reading)*): Vector[Vector[StepAt]] =
    val told = AtomicReference(Vector.empty[Vector[StepAt]])
    val of = activity(readings*)
    val steps =
      StepCounter(of, CategorySizes.Unknown, () => Inside, all => told.updateAndGet(_ :+ all): Unit)
    Collector(wikis, RuleBook.BuiltIn, Vector.empty, Set.empty, None, Zone, steps)
      .collect(of): Unit
    told.get

  private def of(step: ActivityStep, told: Vector[Vector[StepAt]]) =
    told.flatMap(_.find(_.step == step)).map(at => (at.done, at.of, at.state)).distinct

  it should "have found the photos only after the last of its categories" in {
    val files = Vector.tabulate(4)(n => file(n.toString, "ExampleUser"))
    val (one, more) = files.splitAt(1)
    def listed(name: String, all: Vector[FileFacts]) =
      (Commons, name) -> CategoryRead(all.map(file => PageRef(Namespace.File, file.title)), 0)
    val wikis = FakeReads(
      categories = Map(listed("One", one), listed("More", more), listed("None", Vector.empty)),
      uploads = Map((Commons, "One") -> one, (Commons, "More") -> more),
      users = Map(account(Commons, "ExampleUser"))
    )
    def row(name: String) = Commons -> Reading.Category(name, Listed.Auto)
    val told = toldOf(wikis, row("One"), row("More"))
    of(ActivityStep.Files, told) shouldBe Vector(
      (0, None, StepState.Waiting),
      (0, None, StepState.Doing),
      (1, None, StepState.Waiting),
      (1, Some(4), StepState.Doing),
      (4, Some(4), StepState.Done)
    )
    withClue("a category without files is a row too: ")(
      of(ActivityStep.Files, toldOf(wikis, row("One"), row("None"))).last shouldBe
        (1, Some(1), StepState.Done)
    )
  }

  it should "have read the articles only after those of its last wiki" in {
    val other = "en.wikipedia"
    val told = toldOf(
      threeOn(Wikipedia, other),
      pages(Listed.Auto),
      other -> Reading.Category(Articles, Listed.Auto)
    )
    of(ActivityStep.Beginnings, told) shouldBe Vector(
      (0, None, StepState.Waiting),
      (0, Some(6), StepState.Doing),
      (3, Some(6), StepState.Waiting),
      (3, Some(6), StepState.Doing),
      (6, Some(6), StepState.Done)
    )
    of(ActivityStep.Edits, told).map((_, _, state) => state).distinct shouldBe
      Vector(StepState.Waiting, StepState.Doing, StepState.Done)
  }

  it should "take the organisers' word where they give it" in {
    val created = collect(Three, Seq(pages(Listed.Created)))
    titles(created).toMap shouldBe Map("Old" -> true, "New" -> true, "Late" -> true)
    created.notes shouldBe Vector(Note.CreatedOutsidePeriod(2))
    Rules.count(created, RuleSet.BuiltIn, Vector.empty).editors shouldBe Set("ExampleUser")

    titles(collect(Three, Seq(pages(Listed.Improved)))).toMap shouldBe
      Map("Old" -> false, "New" -> false, "Late" -> false)
  }

  it should "read the edits of a created article only when it began outside the period" in {
    val wikis = FakeReads(
      categories = category(Articles, article("Old"), article("New")),
      pages = existing(facts(1, "Old", "Founder", Before), facts(2, "New", "ExampleUser", Inside)),
      history = Map((Wikipedia, PageTitle("Old")) -> Vector(edit("Founder", 5))),
      users = Map(account(Wikipedia, "Founder"), account(Wikipedia, "ExampleUser"))
    )
    val found = collect(wikis, Seq(pages(Listed.Created)))
    wikis.calls.collect { case Call.Edits(_, pages, _) => pages } shouldBe Vector(Vector(PageId(1)))
    Rules.count(found, RuleSet.BuiltIn, Vector.empty).editors shouldBe
      Set("Founder", "ExampleUser")
  }

  it should "ask for the edits of all the articles of a wiki in one call, however listed" in {
    val old = Vector("One", "Two", "Three")
    val wikis = FakeReads(
      categories = category(Articles, article("One"), article("Two"), article("New")),
      templates = Map((Wikipedia, Marked) -> Vector(talk("Three"))),
      pages = existing(
        old.zipWithIndex.map((title, at) => facts(at + 1, title, "Founder", Before)) :+
          facts(4, "New", "ExampleUser", Inside)*
      ),
      history = old
        .map(title => (Wikipedia, PageTitle(title)) -> Vector(edit(s"Editor of $title", 5)))
        .toMap
    )
    val template = Wikipedia -> Reading.Template(Marked, Listed.Improved)
    val found = collect(wikis, Seq(pages(Listed.Auto), template))
    found.articles.map(article => article.facts.page.title.value -> article.edits).toMap shouldBe
      old.map(title => title -> Vector(edit(s"Editor of $title", 5))).toMap +
      ("New" -> Vector.empty)
    val ids = Vector(1, 2, 3).map(PageId(_))
    wikis.calls.collect { case Call.Edits(_, pages, _) => pages } shouldBe Vector(ids)
    wikis.calls.collect { case Call.Begun(_, pages, _) => pages.toSet } shouldBe
      Vector(ids.toSet + PageId(4))
    wikis.calls.collect { case creators: Call.Creators => creators } shouldBe empty
  }

  it should "ask who began an article only of those created, when it was not told" in {
    val wikis = FakeReads(
      categories = category(Articles, article("Old"), article("New"), article("Late")),
      pages = existing(
        facts(1, "Old", "Founder", Before),
        facts(2, "New", "ExampleUser", Inside),
        facts(3, "Late", "ThirdUser", After)
      ),
      users = Map(account(Wikipedia, "ExampleUser")),
      tellsCreators = false
    )
    val found = collect(wikis, Seq(pages(Listed.Auto)))
    wikis.calls.collect { case Call.Creators(_, pages) => pages } shouldBe
      Vector(Vector(PageId(2)))
    found.articles.map(_.facts).map(of => of.page.title.value -> of.creator).toMap shouldBe
      Map("Old" -> None, "New" -> Some(Actor.Account("ExampleUser")))
    counted(found).editors shouldBe Set("ExampleUser")
  }

  it should "take a page that is gone before its beginning is read as missing" in {
    val wikis = FakeReads(
      categories = category(Articles, article("New"), article("Gone")),
      pages = existing(
        facts(1, "New", "ExampleUser", Inside),
        facts(2, "Gone", "ExampleUser", Inside)
      ),
      users = Map(account(Wikipedia, "ExampleUser")),
      deleted = Set(PageId(2))
    )
    val found = collect(wikis, Seq(pages(Listed.Created)))
    titles(found) shouldBe Vector("New" -> true)
    found.notes shouldBe Vector(Note.Missing(1))
  }

  it should "join an article of a category and a template, created when either says so" in {
    val wikis = FakeReads(
      categories = category(Articles, article("Both"), article("Late")),
      templates = Map((Wikipedia, Marked) -> Vector(talk("Both"), talk("Late"))),
      pages = existing(
        facts(1, "Both", "ExampleUser", Before),
        facts(2, "Late", "ExampleUser", After)
      ),
      users = Map(account(Wikipedia, "ExampleUser"))
    )
    def of(inCategory: Listed, byTemplate: Listed) =
      collect(
        wikis,
        Seq(pages(inCategory), Wikipedia -> Reading.Template(Marked, byTemplate))
      )
    titles(of(Listed.Improved, Listed.Created)).toMap shouldBe Map("Both" -> true, "Late" -> true)
    titles(of(Listed.Created, Listed.Improved)).toMap shouldBe Map("Both" -> true, "Late" -> true)
    val word = of(Listed.Auto, Listed.Improved)
    titles(word).toMap shouldBe Map("Both" -> false, "Late" -> false)
    word.notes shouldBe Vector(Note.ImprovedUnedited(2))
  }

  it should "count a page moved between two reads once, as created when either says so" in {
    val moved = facts(1, "New title", "Founder", Before)
    val wikis = FakeReads(
      categories = category(Articles, article("Old title")),
      templates = Map((Wikipedia, Marked) -> Vector(article("New title"))),
      pages = Map(
        (Wikipedia, PageTitle("Old title")) -> moved,
        (Wikipedia, PageTitle("New title")) -> moved
      ),
      history = Map((Wikipedia, PageTitle("New title")) -> Vector(edit("ExampleUser", 5000))),
      users = Map(account(Wikipedia, "ExampleUser"))
    )
    def of(inCategory: Listed, byTemplate: Listed) =
      collect(wikis, Seq(pages(inCategory), Wikipedia -> Reading.Template(Marked, byTemplate)))
    for found <- Vector(of(Listed.Improved, Listed.Created), of(Listed.Created, Listed.Improved)) do
      titles(found) shouldBe Vector("New title" -> true)
      Rules.count(found, RuleSet.BuiltIn, Vector.empty).editors shouldBe empty
    titles(of(Listed.Auto, Listed.Improved)) shouldBe Vector("New title" -> false)
  }

  it should "tell the improved articles that nobody edited in the period, which count" in {
    val wikis = FakeReads(
      categories =
        category(Articles, Vector("Edited", "Late", "Undone", "Restored", "None").map(article)*),
      pages = existing(
        Vector("Edited", "Late", "Undone", "Restored", "None").zipWithIndex
          .map((title, at) => facts(at + 1, title, "Founder", Before))*
      ),
      history = Map(
        // One byte is an edit all the same, though it makes nobody an editor.
        (Wikipedia, PageTitle("Edited")) -> Vector(edit("ExampleUser", 1)),
        (Wikipedia, PageTitle("Late")) -> Vector(edit("ExampleUser", 5000, After)),
        (Wikipedia, PageTitle("Undone")) -> Vector(edit("ExampleUser", 5000, reverted = true)),
        (Wikipedia, PageTitle("Restored")) -> Vector(edit("ExampleUser", 5000, restores = true))
      )
    )
    val found = collect(wikis, Seq(pages(Listed.Improved)))
    found.notes shouldBe Vector(Note.ImprovedUnedited(4))
    Rules.count(found, RuleSet.BuiltIn, Vector.empty).improved should have size 5
  }

  it should "leave out redirects, missing articles and other pages, and tell them" in {
    val wikis = FakeReads(
      categories = category(
        Articles,
        article("Redirect"),
        talk("Deleted"),
        PageRef(Namespace.User, PageTitle("User:ExampleUser/Draft"))
      ),
      pages = existing(redirect(facts(1, "Redirect", "ExampleUser", Inside)))
    )
    val found = collect(wikis, Seq(pages(Listed.Created)))
    found.articles shouldBe empty
    found.notes shouldBe Vector(Note.Redirects(1), Note.Missing(1), Note.OtherPages(1))
  }

  it should "tell each row that gives nothing, and subcategories" in {
    val wikis = FakeReads(categories = Map((Wikipedia, Articles) -> CategoryRead(Vector.empty, 3)))
    val found = collect(
      wikis,
      Seq(
        pages(Listed.Auto),
        Wikipedia -> Reading.Template(Marked, Listed.Auto),
        Wikipedia -> Reading.PeopleCategory("People"),
        Wikipedia -> Reading.PeoplePage(SignUp),
        "" -> Reading.Accounts(Guests, Vector.empty),
        "" -> Reading.Typed(Metric.Organisers, 0)
      )
    )
    found.notes shouldBe Note.Subcategories(2, 3) +: Vector(2L, 3L, 4L, 5L, 6L).map(
      Note.NothingFound(_)
    )
  }

  private val Tag = Hashtag.of("#ExampleWeek").get
  private val TagRow = Wikipedia -> Reading.Hashtag(Tag)
  private def signUp(names: String*) = "" -> Reading.Accounts(Guests, names.toVector)

  private def tagged(
      page: PageRef,
      at: Instant = Inside,
      reverted: Boolean = false,
      restores: Boolean = false,
      revision: Long = 0
  ): TaggedEdit =
    // The same edit has the same id, and another one another.
    val id = if revision > 0 then revision else (page, at, reverted, restores).hashCode.abs.toLong
    TaggedEdit(None, page, RevisionId(id), at, reverted, restores)

  private def counted(found: Facts): ActivityCount =
    Rules.count(found, RuleSet.BuiltIn, Vector.empty)

  /** A wiki where the tool names OtherUser alone, and ExampleUser signed up. */
  private def week(edits: (String, Vector[TaggedEdit])*)(tool: ToolRead): FakeReads =
    changing()(edits*)(tool)

  /** The same, with what the edits of these ids did to the sources. */
  private def changing(changes: (Long, SourceChange)*)(
      edits: (String, Vector[TaggedEdit])*
  )(tool: ToolRead): FakeReads = FakeReads(
    changes = changes.map((id, change) => (Wikipedia, RevisionId(id)) -> change).toMap,
    pages = existing(
      facts(1, "Old", "Founder", Before),
      facts(2, "New", "OtherUser", Inside),
      facts(3, "Else", "Founder", Inside)
    ),
    users = Vector("ExampleUser", "OtherUser", "Founder").map(account(Wikipedia, _)).toMap +
      bot(Wikipedia, "ExampleBot"),
    hashtagged = edits.map((name, of) => (Wikipedia, name) -> of).toMap,
    tool = Map(Wikipedia -> tool)
  )

  it should "count whoever signed up by their own tagged edits, and tell those the tool lacks" in {
    val wikis = week("ExampleUser" -> Vector(tagged(article("Old")), tagged(article("New"))))(
      ToolRead(Map.empty)
    )
    val found = collect(wikis, Seq(TagRow, signUp("ExampleUser")))
    found.notes shouldBe Vector(Note.ToolLacks(2, 2))
    val count = counted(found)
    count.editors shouldBe Set("ExampleUser")
    count.value(Metric.Edits) shouldBe Some(2)
    count.value(Metric.NonEditors) shouldBe Some(0)
    wikis.calls.head shouldBe Call.HashtagTool(Wikipedia, Tag, Dates)
  }

  it should "read whom only the tool names from the wiki, and take only names from it" in {
    val wikis = week("OtherUser" -> Vector(tagged(article("New"))))(
      ToolRead(Map("OtherUser" -> 2, "Renamed" -> 1, "ExampleUser" -> 2))
    )
    val found = collect(wikis, Seq(TagRow))
    val count = counted(found)
    count.editors shouldBe Set("OtherUser")
    count.value(Metric.Edits) shouldBe Some(1)
    count.signedUp shouldBe empty
    found.notes shouldBe Vector(Note.TaggersUnknown(2, 1))
    wikis.calls.collect { case Call.Tagged(_, name, tag, period) => (name, tag, period) } shouldBe
      Vector(("ExampleUser", Tag, Dates), ("OtherUser", Tag, Dates))
  }

  it should "tell nothing of whom the tool names for a day beside the activity's" in {
    // The tool is asked for a day more at each end, and says no times.
    val beside = Vector(tagged(article("Old"), at = Before))
    val names = Vector("OtherUser", "ExampleBot", "192.0.2.1", "~2025-1")
    val wikis = week(names.map(_ -> beside)*)(ToolRead(names.map(_ -> 1).toMap))
    val found = collect(wikis, Seq(TagRow))
    found.notes shouldBe Vector(Note.NothingFound(2))
    found.byHashtag shouldBe ByHashtag.Nothing
    found.signedUp shouldBe empty
    val count = counted(found)
    count.editors ++ count.signedUp shouldBe empty
    count.value(Metric.Edits) shouldBe Some(0)
  }

  it should "tell the edits the tool lacks by account, so that none hides another's" in {
    val wikis = week(
      "ExampleUser" -> Vector(tagged(article("Old")), tagged(article("New"))),
      "OtherUser" -> Vector(tagged(article("New"))),
      "ExampleBot" -> Vector(tagged(article("Old")))
    )(ToolRead(Map("OtherUser" -> 9, "ExampleBot" -> 0)))
    val found = collect(wikis, Seq(TagRow, signUp("ExampleUser")))
    found.notes should contain(Note.ToolLacks(2, 2))
  }

  it should "make nobody an editor by a tagged edit reverted, or that restores a text" in {
    val wikis = week(
      "ExampleUser" -> Vector(tagged(article("Old"), reverted = true)),
      "OtherUser" -> Vector(tagged(article("New"), restores = true))
    )(ToolRead(Map("ExampleUser" -> 1, "OtherUser" -> 1)))
    val found = collect(wikis, Seq(TagRow, signUp("ExampleUser")))
    val count = counted(found)
    count.editors shouldBe empty
    count.created ++ count.improved shouldBe empty
    count.value(Metric.Edits) shouldBe Some(2)
    count.value(Metric.NonEditors) shouldBe Some(1)
    found.notes shouldBe Vector(Note.TaggedUndone(2))
    count.notes should contain(Note.SignedUpOnly(1))
  }

  it should "count a tagged edit whatever the rule improved says" in {
    val wikis =
      week("ExampleUser" -> Vector(tagged(article("Old"))))(ToolRead(Map("ExampleUser" -> 1)))
    val hard = rules("improved\tadded:100000\tedits:50")
    val found = collect(wikis, Seq(TagRow, signUp("ExampleUser")), hard)
    val count = Rules.count(found, hard.of(found.activity), Vector.empty)
    count.editors shouldBe Set("ExampleUser")
    count.comparisons.map(of => of.byValue -> of.byCompare) shouldBe Vector(1 -> 1)
    count.differences shouldBe empty
  }

  it should "take a tagged article begun inside the days as created, an older one as improved" in {
    val wikis = week(
      "ExampleUser" -> Vector(tagged(article("Old")), tagged(article("Else"))),
      "OtherUser" -> Vector(tagged(article("New")), tagged(article("Old")))
    )(ToolRead(Map("ExampleUser" -> 2, "OtherUser" -> 2)))
    val found = collect(wikis, Seq(TagRow, signUp("ExampleUser")))
    val count = counted(found)
    count.created.map(_.id.value) shouldBe Set(2L, 3L)
    count.improved.map(_.id.value) shouldBe Set(1L)
    // Else was begun by someone without a tagged edit, who is no editor by it.
    count.editors shouldBe Set("ExampleUser", "OtherUser")
    found.notes shouldBe empty
    wikis.calls.collect { case edits: Call.Edits => edits } shouldBe empty
  }

  /** An edit of the page `id`, which was `title` when it was made. */
  private def taggedById(id: Int, title: String): TaggedEdit =
    tagged(article(title)).copy(pageId = Some(PageId(id)))

  it should "look a tagged edit's page up by its id, whatever its title was" in {
    val edits = Vector(taggedById(1, "Earlier title"), taggedById(7, "Deleted"))
    // Another page has the earlier title now.
    val wikis = FakeReads(
      pages = existing(
        facts(1, "Later title", "Founder", Before),
        facts(2, "Earlier title", "Founder", Inside)
      ),
      users = Map(account(Wikipedia, "ExampleUser")),
      hashtagged = Map((Wikipedia, "ExampleUser") -> edits),
      tellsCreators = false
    )
    val found = collect(wikis, Seq(TagRow, signUp("ExampleUser")))
    found.byHashtag.articles.map(of => of.facts.page.title.value -> of.created) shouldBe
      Vector("Later title" -> false)
    found.notes should contain(Note.Missing(1))
    wikis.calls.collect { case Call.PagesById(_, ids) => ids } shouldBe
      Vector(Vector(1, 7).map(PageId(_)))
    // Nobody is credited by beginning a tagged article, so it is not asked who did.
    wikis.calls.collect {
      case pages: Call.Pages       => pages
      case creators: Call.Creators => creators
    } shouldBe empty
  }

  it should "make no article of a tagged page that has left the articles" in {
    val draft = facts(1, "User:ExampleUser/Draft", "ExampleUser", Inside)
    val wikis = FakeReads(
      pages = existing(draft.copy(page = draft.page.copy(ns = Namespace.User))),
      users = Map(account(Wikipedia, "ExampleUser")),
      hashtagged = Map((Wikipedia, "ExampleUser") -> Vector(taggedById(1, "Draft")))
    )
    val found = collect(wikis, Seq(TagRow, signUp("ExampleUser")))
    found.byHashtag.articles shouldBe empty
    found.notes should contain(Note.TaggedElsewhere(1))
    counted(found).value(Metric.Edits) shouldBe Some(1)
  }

  it should "count a tagged article whose earlier title, now another page's, a row lists" in {
    def found(now: ArticleFacts) =
      val wikis = FakeReads(
        categories = category(Articles, article("Earlier title")),
        pages = existing(facts(1, "Later title", "Founder", Before), now),
        users = Map(account(Wikipedia, "ExampleUser")),
        hashtagged = Map((Wikipedia, "ExampleUser") -> Vector(taggedById(1, "Earlier title")))
      )
      collect(wikis, Seq(TagRow, signUp("ExampleUser"), pages(Listed.Created)))
    val other = facts(2, "Earlier title", "Founder", Inside)
    val moved = found(redirect(other))
    moved.articles shouldBe empty
    moved.notes should contain(Note.Redirects(1))
    val replaced = found(other)
    titles(replaced) shouldBe Vector("Earlier title" -> true)
    for of <- Vector(moved, replaced) do
      of.byHashtag.articles.map(_.facts.page.id) shouldBe Vector(PageId(1))
  }

  /** An article begun at `at`, which a row lists by `title` and an edit tags by its id. The row's
    * answer has the id, so it is not looked up again.
    */
  private def listedAndTagged(title: String, at: Instant, listed: Listed): Facts =
    val wikis = FakeReads(
      categories = category(Articles, article(title)),
      pages = Map((Wikipedia, PageTitle(title)) -> facts(1, "Later title", "Founder", at)),
      users = Map(account(Wikipedia, "ExampleUser")),
      hashtagged = Map((Wikipedia, "ExampleUser") -> Vector(taggedById(1, "Earlier title")))
    )
    val found = collect(wikis, Seq(TagRow, signUp("ExampleUser"), pages(listed)))
    wikis.calls.collect { case byId: Call.PagesById => byId } shouldBe empty
    found

  it should "count once a tagged article that a row lists by another title" in {
    for title <- Vector("Title between", "Later title") do
      val found = listedAndTagged(title, Before, Listed.Created)
      titles(found) shouldBe Vector("Later title" -> true)
      found.byHashtag.articles shouldBe empty
  }

  it should "tell once a tagged article that a row lists and that counts as neither" in {
    listedAndTagged("Later title", After, Listed.Auto).notes should contain(Note.CreatedAfter(1))
  }

  it should "count an edit of another namespace, and no article by it" in {
    val project = PageRef(Namespace.Project, PageTitle("Project:Example"))
    val wikis = week("ExampleUser" -> Vector(tagged(project), tagged(talk("Old"))))(
      ToolRead(Map("ExampleUser" -> 2))
    )
    val count = counted(collect(wikis, Seq(TagRow, signUp("ExampleUser"))))
    count.editors shouldBe Set("ExampleUser")
    count.value(Metric.Edits) shouldBe Some(2)
    count.value(Metric.PagesCreated("wikipedia")) shouldBe Some(0)
    count.value(Metric.PagesImproved("wikipedia")) shouldBe Some(0)
  }

  it should "make no article of a tagged gallery on Commons, which has none" in {
    val wikis = FakeReads(
      pages = Map((Commons, PageTitle("Old")) -> facts(1, "Old", "Founder", Before)),
      users = Map(account(Commons, "ExampleUser")),
      hashtagged = Map((Commons, "ExampleUser") -> Vector(tagged(article("Old"))))
    )
    val found = collect(wikis, Seq(Commons -> Reading.Hashtag(Tag), signUp("ExampleUser")))
    found.byHashtag.articles shouldBe empty
    wikis.calls.collect { case read: Call.Pages => read } shouldBe empty
    val count = counted(found)
    count.editors shouldBe Set("ExampleUser")
    count.value(Metric.Edits) shouldBe Some(1)
  }

  it should "leave bots, names that are no people and addresses out of the tagged edits" in {
    def one(revision: Long) = Vector(tagged(article("Old"), revision = revision))
    val wikis = week("ExampleBot" -> one(1), "OtherUser" -> one(2), "192.0.2.1" -> one(3))(
      ToolRead(Map("ExampleBot" -> 0, "OtherUser" -> 1, "192.0.2.1" -> 1))
    )
    val found = collect(wikis, Seq(TagRow), notPeople = Set("OtherUser"))
    val count = counted(found)
    count.editors shouldBe empty
    count.improved shouldBe empty
    count.value(Metric.Edits) shouldBe Some(0)
    found.notes shouldBe Vector(Note.Bots(2), Note.Unregistered(1))
  }

  it should "count once an edit with the tags of two rows, and an article that a row lists too" in {
    val wikis = FakeReads(
      categories = category(Articles, article("Old")),
      pages = existing(facts(1, "Old", "Founder", Before)),
      users = Map(account(Wikipedia, "ExampleUser")),
      hashtagged = Map((Wikipedia, "ExampleUser") -> Vector(tagged(article("Old")))),
      tool = Map(Wikipedia -> ToolRead(Map("ExampleUser" -> 1)))
    )
    val other = Wikipedia -> Reading.Hashtag(Hashtag.of("#Other").get)
    val found = collect(wikis, Seq(TagRow, other, pages(Listed.Created)))
    val count = counted(found)
    count.value(Metric.Edits) shouldBe Some(1)
    // The organisers' word on the article wins.
    count.created.map(_.id.value) shouldBe Set(1L)
    count.improved shouldBe empty
    wikis.calls.count { case _: Call.Pages => true; case _ => false } shouldBe 1
  }

  it should "tell a hashtag that gives no edit, whose figures are 0" in {
    val found = collect(week()(ToolRead(Map.empty)), Seq(TagRow, signUp("ExampleUser")))
    found.notes shouldBe Vector(Note.NothingFound(2))
    val count = counted(found)
    count.value(Metric.Edits) shouldBe Some(0)
    count.value(Metric.Editors) shouldBe Some(0)
    count.value(Metric.Files) shouldBe None
  }

  it should "give no figure when the tool is down" in {
    a[HashtagToolNotAnswering] should be thrownBy collect(FakeReads(toolDown = true), Seq(TagRow))
  }

  it should "read a category's files, with their authors only when a rule needs them" in {
    val wikis = withPhotos(file("A", "ExampleUser", Some("OtherUser")))(
      account(Commons, "ExampleUser"),
      account(Commons, "OtherUser")
    )
    collect(wikis, Seq(PhotoRow)).photos.flatMap(_.facts.author) shouldBe empty

    val author = rules("photo-person\tuploader\tauthor")
    val found = collect(wikis, Seq(PhotoRow), author)
    found.photos shouldBe Vector(Photo(Commons, file("A", "ExampleUser", Some("OtherUser"))))
    found.evidence.accounts.keySet shouldBe
      Set((Commons, "ExampleUser"), (Commons, "OtherUser"))
  }

  it should "take a file of two categories once" in {
    val file = Example.file("A", "ExampleUser")
    val (categories, uploads) = photos(file)
    val wikis = FakeReads(
      categories = categories ++ categories.map((_, read) => (Commons, "More photos") -> read),
      uploads = uploads ++ uploads.map((_, files) => (Commons, "More photos") -> files)
    )
    val more = Commons -> Reading.Category("More photos", Listed.Auto)
    collect(wikis, Seq(PhotoRow, more)).photos should have size 1
  }

  it should "keep files of one title on two wikis apart" in {
    val file = Example.file("A", "ExampleUser")
    val (categories, uploads) = photos(file)
    val wikis = FakeReads(
      categories = categories ++ categories.map((_, read) => (Wikipedia, Photos) -> read),
      uploads = uploads ++ uploads.map((_, files) => (Wikipedia, Photos) -> files)
    )
    val local = Wikipedia -> Reading.Category(Photos, Listed.Auto)
    val found = collect(wikis, Seq(PhotoRow, local, PhotoRow))
    Rules.count(found, RuleSet.BuiltIn, Vector.empty).files shouldBe
      Set(FileKey(Commons, "A.jpg"), FileKey(Wikipedia, "A.jpg"))
  }

  private def filePage(title: String) = PageRef(Namespace.File, PageTitle(title))

  it should "tell the pages of files that give no file, each once, however titles are written" in {
    val members = Vector("File:A_b.jpg", "File:Redirect.jpg", "File:Empty.jpg").map(filePage)
    val found = collect(
      FakeReads(
        categories = Map((Commons, Photos) -> CategoryRead(members, 0)),
        uploads = Map((Commons, Photos) -> Vector(file("A b", "ExampleUser")))
      ),
      Seq(PhotoRow, PhotoRow)
    )
    found.photos should have size 1
    found.notes shouldBe Vector(Note.NoFile(2))
  }

  it should "tell them by their titles, also when as many files came since" in {
    val found = collect(
      FakeReads(
        categories =
          Map((Commons, Photos) -> CategoryRead(Vector(filePage("File:Redirect.jpg")), 0)),
        uploads = Map((Commons, Photos) -> Vector(file("Later", "ExampleUser")))
      ),
      Seq(PhotoRow)
    )
    found.notes shouldBe Vector(Note.NoFile(1))
  }

  it should "tell them beside a category that gives nothing else" in {
    val found = collect(
      FakeReads(categories =
        Map((Commons, Photos) -> CategoryRead(Vector(filePage("File:Redirect.jpg")), 0))
      ),
      Seq(PhotoRow)
    )
    found.notes shouldBe Vector(Note.NothingFound(2), Note.NoFile(1))
  }

  it should "tell the files uploaded outside the period, which count" in {
    val found = collect(
      withPhotos(
        file("A", "ExampleUser", at = First.minusSeconds(1)),
        file("B", "ExampleUser", at = First),
        file("C", "ExampleUser", at = After)
      )(account(Commons, "ExampleUser")),
      Seq(PhotoRow)
    )
    found.photos should have size 3
    found.notes shouldBe Vector(Note.FilesOutsidePeriod(2))
  }

  it should "tell the files without a date" in {
    val undated = file("A", "ExampleUser").copy(uploaded = None)
    val found = collect(withPhotos(undated)(), Seq(PhotoRow))
    found.photos should have size 1
    found.notes shouldBe Vector(Note.UndatedFiles(1))
  }

  it should "take the people of a category, a page and a file as signed up" in {
    val wikis = FakeReads(
      categories = category(
        "People",
        PageRef(Namespace.User, PageTitle("User:ExampleUser/Contest")),
        PageRef(Namespace.UserTalk, PageTitle("User talk:Other User")),
        article("Example")
      ),
      links = Map((Wikipedia, SignUp) -> Vector("ExampleUser", "ThirdUser")),
      users = Vector("ExampleUser", "Other User", "ThirdUser").map(account(Wikipedia, _)).toMap
    )
    val found = collect(
      wikis,
      Seq(
        Wikipedia -> Reading.PeopleCategory("People"),
        Wikipedia -> Reading.PeoplePage(SignUp),
        "" -> Reading.Accounts(Guests, Vector("user:third_User", "ThirdUser"))
      )
    )
    found.signedUp shouldBe Set("ExampleUser", "Other User", "ThirdUser", "Third User")
    found.notes shouldBe Vector(Note.OtherPages(1))
  }

  private def named(names: String*) =
    Wikipedia -> Reading.Accounts(Guests, names.toVector, PeopleAs.Editors)

  it should "take the people of a category, a page and a file as editors when told" in {
    val wikis = FakeReads(
      categories = category("People", PageRef(Namespace.User, PageTitle("User:ExampleUser"))),
      links = Map((Wikipedia, SignUp) -> Vector("ExampleUser", "OtherUser")),
      users = Map(
        account(Wikipedia, "ExampleUser"),
        account(Wikipedia, "OtherUser", Some(Inside)),
        account(Wikipedia, "Third User")
      )
    )
    val found = collect(
      wikis,
      Seq(
        Wikipedia -> Reading.PeopleCategory("People", PeopleAs.Editors),
        Wikipedia -> Reading.PeoplePage(SignUp, PeopleAs.Editors),
        named("User:third_User")
      )
    )
    found.signedUp shouldBe empty
    found.namedEditors shouldBe Set("ExampleUser", "OtherUser", "Third User")
    val count = counted(found)
    count.editors shouldBe found.namedEditors
    count.newEditors shouldBe Set("OtherUser")
    count.value(Metric.NonEditors) shouldBe None
    count.notes shouldBe Vector(Note.NamedEditors(3), Note.NamedUnchecked(3, all = true))
  }

  it should "look editors named up on their row's wiki and on those of the pages and files" in {
    val wikis = withPhotos(file("A", "ExampleUser"))(
      account(Commons, "ExampleUser", Some(Inside)),
      account(Commons, "OtherUser", Some(Inside)),
      account(Wikipedia, "ExampleUser"),
      account(Wikipedia, "OtherUser", Some(Inside))
    )
    val count = counted(collect(wikis, Seq(PhotoRow, named("OtherUser", "ExampleUser"))))
    count.editors shouldBe Set("ExampleUser", "OtherUser")
    count.newEditors shouldBe Set("OtherUser")
  }

  it should "keep an editor named whom the row's wiki does not know, not as new, and tell it" in {
    val count = counted(collect(FakeReads(), Seq(named("ExampleUser"))))
    count.editors shouldBe Set("ExampleUser")
    count.newEditors shouldBe empty
    count.notes shouldBe Vector(Note.UnknownAccounts(1), Note.NamedEditors(1))
  }

  it should "ask nothing of who is new where the activity has no wiki" in {
    val wikis = FakeReads(
      registrations = Map("ExampleUser" -> Inside),
      firstEdits = Map("ExampleUser" -> Some(Inside))
    )
    val nowhere = "" -> Reading.Accounts(Guests, Vector("ExampleUser"), PeopleAs.Editors)
    val found = collect(wikis, Seq(nowhere), rules("new\tglobal:0\tno-edits-before:0"))
    wikis.calls shouldBe empty
    counted(found).notes shouldBe Vector(
      Note.NewnessUnknown(1),
      Note.NamedEditors(1),
      Note.NamedUnchecked(1, all = true)
    )
  }

  it should "leave out of the editors named those who are no people, each told once" in {
    val wikis =
      FakeReads(users = Map(account(Wikipedia, "ExampleUser"), bot(Wikipedia, "ExampleBot")))
    val names = Vector("ExampleUser", "ExampleBot", "OtherUser", "192.0.2.1", "~2025-1")
    val found = collect(wikis, Seq(named(names*)), notPeople = Set("OtherUser"))
    val count = counted(found)
    count.editors shouldBe Set("ExampleUser")
    count.signedUp shouldBe empty
    count.notes shouldBe Vector(
      Note.Bots(2),
      Note.Unregistered(2),
      Note.NamedEditors(1),
      Note.NamedUnchecked(1, all = true)
    )
  }

  it should "look up at once the editors named, those that are people, and want their edits" in {
    val wikis = FakeReads(users =
      Map(
        account(Wikipedia, "ExampleUser"),
        account(Wikipedia, "OtherUser"),
        account(Wikipedia, "Listed"),
        bot(Wikipedia, "ExampleBot"),
        account(Quotes, "ExampleUser")
      )
    )
    val onQuotes = Quotes -> Reading.Accounts(Guests, Vector("ExampleUser"), PeopleAs.Editors)
    val signedUp = Wikipedia -> Reading.Accounts(Guests, Vector("SignedUp"))
    val rows = Seq(
      named("ExampleUser", "ExampleBot", "192.0.2.1", "Listed"),
      named("OtherUser", "Unknown"),
      onQuotes,
      signedUp
    )
    val on = Collector(wikis, RuleBook.BuiltIn, Vector.empty, Set("Listed"), None, Zone)
    on.gather(activity(rows*), _ => false).wanted shouldBe empty
    wikis.calls shouldBe empty
    val gathered = on.gather(activity(rows*), _ => true)
    wikis.calls shouldBe Vector(
      Call.TemporaryNames(Wikipedia),
      Call.TemporaryNames(Quotes),
      Call.Accounts(Wikipedia, Vector("ExampleBot", "ExampleUser", "OtherUser", "Unknown")),
      Call.Accounts(Quotes, Vector("ExampleUser"))
    )
    def ids(names: String*) = names.map(Example.account(_, None).id).toSet
    gathered.wanted shouldBe Map(
      Wikipedia -> Wanted(Dates, Set.empty, Set.empty, ids("ExampleUser", "OtherUser")),
      Quotes -> Wanted(Dates, Set.empty, Set.empty, ids("ExampleUser"))
    )
  }

  /** What is told of the lists of an activity with `readings`, as of a day after its end. */
  private def listed(wikis: Wikis, readings: (String, Reading)*): ListedSizes =
    Collector(wikis, RuleBook.BuiltIn, Vector.empty, Set.empty, Some(After), Zone)
      .gather(activity(readings*), _ => true)
      .listed

  "What the lists gave" should "be the articles, files and people, each once" in {
    val (categories, uploads) = photos(file("A", "ExampleUser"), file("B", "ExampleUser"))
    val wikis = FakeReads(
      categories =
        categories ++ category(Articles, article("Example"), talk("Example"), article("Lost")),
      templates = Map((Wikipedia, "Example") -> Vector(article("Example"), article("Other"))),
      uploads = uploads
    )
    def names(as: PeopleAs, of: String*) =
      Wikipedia -> Reading.Accounts(Guests, of.toVector, as)
    listed(
      wikis,
      pages(Listed.Auto),
      Wikipedia -> Reading.Template("Example", Listed.Improved),
      PhotoRow,
      PhotoRow,
      names(PeopleAs.SignedUp, "ExampleUser", "example User", "OtherUser"),
      names(PeopleAs.SignedUp, "OtherUser"),
      names(PeopleAs.Editors, "ExampleUser")
    ) shouldBe ListedSizes(3, 2, 3, 1, None, Vector.empty, Vector.empty, nothing = false)
  }

  it should "have the objects of a contest's page, and none where it does not tell them" in {
    val year = Example.activity().end.getYear
    val contest = Commons -> Reading.Wlx("Example")
    val other = Commons -> Reading.Wlx("Other")
    val page = Example.contestPage(1, After, (year, 61, 11))
    val wikis = FakeReads(texts = Map((Commons, "Example") -> page))
    val all = listed(wikis, contest)
    (all.objects, all.nothing) shouldBe (Some(61L), false)
    listed(wikis, contest, other).objects shouldBe None
    val lost = listed(wikis, other)
    (lost.objects, lost.nothing) shouldBe (None, false)
  }

  it should "name the hashtags and the wikis whose pages are still to be looked for" in {
    val source = "uk.wikisource"
    val works = WorksRead(Namespace(250), Set("Example.djvu"))
    val wikis = FakeReads(works = Map((source, Some("Project:Example")) -> works))
    val tag = Reading.Hashtag(Hashtag.of("#ExampleWeek").get)
    val found = listed(
      wikis,
      Wikipedia -> tag,
      Quotes -> tag,
      source -> Reading.Proofread(Some("Project:Example"))
    )
    found shouldBe
      ListedSizes(0, 0, 0, 0, None, Vector("#ExampleWeek"), Vector(source), nothing = false)
  }

  it should "be nothing only where lists were read and all are empty" in {
    val empty = FakeReads(categories = category(Articles))
    val typed = Wikipedia -> Reading.Typed(Metric.Organisers, 3)
    listed(empty, pages(Listed.Auto)).nothing shouldBe true
    listed(empty, pages(Listed.Auto), typed).nothing shouldBe true
    listed(empty, typed).nothing shouldBe false
    val tag = Wikipedia -> Reading.Hashtag(Hashtag.of("#ExampleWeek").get)
    listed(empty, pages(Listed.Auto), tag).nothing shouldBe false
    val works = WorksRead(Namespace(250), Set("A"))
    val scans = "uk.wikisource" -> Reading.Proofread(Some("Project:Example"))
    val withWorks = FakeReads(
      categories = category(Articles),
      works = Map(("uk.wikisource", Some("Project:Example")) -> works)
    )
    listed(withWorks, pages(Listed.Auto), scans).nothing shouldBe false
    val without = listed(empty, scans)
    withClue("a wiki without proofreading: ")(
      (without.proofread, without.nothing) shouldBe (Vector.empty, false)
    )
  }

  it should "tell a row that names no editor, whose figure is 0" in {
    val found = collect(FakeReads(), Seq(named()))
    found.notes shouldBe Vector(Note.NothingFound(2))
    counted(found).value(Metric.Editors) shouldBe Some(0)
  }

  it should "read the tagged edits of editors named, as of those who signed up" in {
    val wikis = week("ExampleUser" -> Vector(tagged(article("Old"))))(ToolRead(Map.empty))
    val count = counted(collect(wikis, Seq(TagRow, named("ExampleUser"))))
    count.editors shouldBe Set("ExampleUser")
    count.value(Metric.Edits) shouldBe Some(1)
    count.improved should have size 1
  }

  it should "ask for the unified accounts of editors named when a value needs them" in {
    val wikis = FakeReads(
      users = Map(account(Wikipedia, "ExampleUser")),
      registrations = Map("ExampleUser" -> Inside)
    )
    val byUnified = rules("new\tglobal:0\t")
    val found = collect(wikis, Seq(named("ExampleUser")), byUnified)
    Rules.count(found, byUnified.of(found.activity), Vector.empty).newEditors shouldBe
      Set("ExampleUser")
  }

  it should "tell a temporary account by the wiki's own pattern" in {
    val names = Vector("ExampleUser", "*Unregistered 5", "~2025-1")
    val wikis = FakeReads(
      users = Map(account(Wikipedia, "ExampleUser"), account(Wikipedia, "~2025-1")),
      temporary = Map(Wikipedia -> TemporaryNames(Vector("*Unregistered $1")))
    )
    val found = collect(wikis, Seq(named(names*)))
    counted(found).editors shouldBe Set("ExampleUser", "~2025-1")
    found.notes should contain(Note.Unregistered(1))
    wikis.calls.collect { case Call.Accounts(_, asked) => asked }.flatten should
      not contain "*Unregistered 5"
  }

  it should "tell one among names of no wiki by the wiki of another row" in {
    val names = "" -> Reading.Accounts(Guests, Vector("ExampleUser", "~2025-1"), PeopleAs.Editors)
    val decided = Decision("contest", RuleName.PhotoPerson, "~2025-2", Some(Verdict.Count), "")
    for row <- Vector(Quotes -> Reading.Proofread(None), Commons -> Reading.Wlx("Example")) do
      val found = collect(FakeReads(), Seq(row, names), decisions = Vector(decided))
      counted(found).editors shouldBe Set("ExampleUser")
      found.notes should contain(Note.Unregistered(2))
  }

  it should "leave out bots, addresses and temporary accounts, each told once" in {
    val byAddress = file("B", "").copy(uploader = Actor.Ip)
    val byTemporary = file("C", "").copy(uploader = Actor.Temporary)
    val (categories, uploads) = photos(
      file("A", "ExampleBot"),
      file("D", "ExampleBot"),
      file("E", "Script account"),
      file("F", "ExampleUser", Some("192.0.2.1")),
      byAddress,
      byTemporary
    )
    val wikis = FakeReads(
      categories = categories,
      uploads = uploads,
      links = Map(
        (Wikipedia, SignUp) ->
          Vector("ExampleBot", "192.0.2.1", "~2025-12345-6", "2001:DB8::1", "OtherUser")
      ),
      users = Map(
        bot(Commons, "ExampleBot"),
        account(Commons, "ExampleUser"),
        account(Wikipedia, "OtherUser")
      )
    )
    val found = collect(
      wikis,
      Seq(PhotoRow, Wikipedia -> Reading.PeoplePage(SignUp)),
      rules("photo-person\tuploader\tauthor"),
      notPeople = Set("user:script_account", "Elsewhere")
    )
    // Three names, and two files by nobody with a name.
    found.notes shouldBe Vector(Note.Bots(2), Note.Unregistered(5))
    val counted = Rules.count(found, RuleSet.BuiltIn, Vector.empty)
    counted.editors shouldBe Set("ExampleUser")
    counted.signedUp shouldBe Set("OtherUser")
    counted.files should have size 6
  }

  it should "leave out a bot that edited an article, but tell only what would have counted" in {
    val wikis = FakeReads(
      categories = category(Articles, article("Old")),
      pages = existing(facts(1, "Old", "Founder", Before)),
      history = Map(
        (Wikipedia, PageTitle("Old")) -> Vector(
          edit("ExampleBot", 9000),
          edit("SmallBot", 1),
          Edit(Actor.Ip, Inside, 1, reverted = false, restores = false),
          Edit(Actor.Hidden, Inside, 9000, reverted = false, restores = false)
        )
      ),
      users = Map(bot(Wikipedia, "ExampleBot"), bot(Wikipedia, "SmallBot"))
    )
    collect(wikis, Seq(pages(Listed.Auto))).notes shouldBe Vector(Note.Bots(1), Note.Hidden(1))
  }

  it should "tell who was left out by the value chosen, whatever is compared with it" in {
    val (categories, uploads) = photos(
      file("A", "ExampleUser", Some("ExampleBot")),
      file("B", "ExampleUser", Some("192.0.2.1")),
      file("C", "", Some("ExampleUser")).copy(uploader = Actor.Ip)
    )
    val wikis = FakeReads(
      categories = categories ++ category(Articles, article("Old")),
      uploads = uploads,
      pages = existing(facts(1, "Old", "Founder", Before)),
      history = Map(
        (Wikipedia, PageTitle("Old")) -> Vector(
          edit("SmallBot", 60),
          Edit(Actor.Hidden, Inside, 60, reverted = false, restores = false)
        )
      ),
      users = Map(
        account(Commons, "ExampleUser"),
        bot(Commons, "ExampleBot"),
        bot(Wikipedia, "SmallBot")
      )
    )
    def notes(rows: String*) =
      collect(wikis, Seq(PhotoRow, pages(Listed.Auto)), rules(rows*)).notes
    notes("photo-person\tuploader\tauthor", "improved\tadded:1000\tadded:50") shouldBe
      Vector(Note.Unregistered(1))
    notes("photo-person\tauthor\tuploader", "improved\tadded:50\tadded:1000") shouldBe
      Vector(Note.Bots(2), Note.Unregistered(1), Note.Hidden(1))
  }

  it should "not take two people without a name for one" in {
    for nameless <- Vector(Actor.Ip, Actor.Temporary, Actor.Hidden) do
      val wikis = FakeReads(
        categories = category(Articles, article("Old")),
        pages = existing(facts(1, "Old", "", Before).copy(creator = Some(nameless))),
        history = Map(
          (Wikipedia, PageTitle("Old")) -> Vector(
            Edit(nameless, Inside, 5000, reverted = false, restores = false)
          )
        )
      )
      collect(wikis, Seq(pages(Listed.Created))).notes shouldBe
        Vector(Note.CreatedOutsidePeriod(1))
  }

  it should "not add up the edits of people without a name, who may be several" in {
    def nameless(by: Actor, deltas: Long*) =
      deltas.toVector.map(Edit(by, Inside, _, reverted = false, restores = false))
    def notes(value: String, edits: Vector[Edit]) =
      val wikis = FakeReads(
        categories = category(Articles, article("Old")),
        pages = existing(facts(1, "Old", "Founder", Before)),
        history = Map((Wikipedia, PageTitle("Old")) -> edits)
      )
      collect(wikis, Seq(pages(Listed.Auto)), rules(s"improved\t$value\t")).notes
    for (by, note) <- Vector(
        Actor.Ip -> Note.Unregistered(1),
        Actor.Temporary -> Note.Unregistered(1),
        Actor.Hidden -> Note.Hidden(1)
      )
    do
      for value <- Vector("added:100", "net:100", "edits:2") do
        notes(value, nameless(by, 60, 60)) shouldBe empty
      for value <- Vector("added:100", "net:100", "edits:1") do
        notes(value, nameless(by, -50, 100, 100)) shouldBe Vector(note)
  }

  it should "keep an unknown account as an editor who is not new, and tell it" in {
    val found = collect(withPhotos(file("A", "ExampleUser"))(), Seq(PhotoRow))
    val counted = Rules.count(found, RuleSet.BuiltIn, Vector.empty)
    counted.editors shouldBe Set("ExampleUser")
    counted.newEditors shouldBe empty
    counted.notes shouldBe Vector(Note.UnknownAccounts(1))
  }

  it should "ask for no unified account and no earlier edit with the built-in rules" in {
    val wikis = withPhotos(file("A", "ExampleUser"))(account(Commons, "ExampleUser"))
    collect(wikis, Seq(PhotoRow))
    wikis.calls shouldBe Vector(
      Call.Category(Commons, Photos),
      Call.Files(Commons, Photos, withAuthor = false),
      Call.TemporaryNames(Commons),
      Call.Accounts(Commons, Vector("ExampleUser"))
    )
  }

  it should "ask for them, of the people who may be editors, when a value needs it" in {
    val (categories, uploads) = photos(file("A", "ExampleUser"), file("B", "ExampleBot"))
    val wikis = FakeReads(
      categories = categories,
      uploads = uploads,
      users = Map(account(Commons, "ExampleUser"), bot(Commons, "ExampleBot")),
      registrations = Map("ExampleUser" -> Before),
      firstEdits = Map("ExampleUser" -> Some(First.minusSeconds(1)))
    )
    val found = collect(
      wikis,
      Seq(PhotoRow, "" -> Reading.Accounts(Guests, Vector("OtherUser"))),
      rules("new\twiki:0\tglobal:0,global:7,no-edits-before:0,no-edits-before:1")
    )
    found.evidence.global shouldBe Map("ExampleUser" -> Some(Before))
    found.evidence.editedBefore shouldBe
      Map(("ExampleUser", 0) -> Some(true), ("ExampleUser", 1) -> Some(false))
    wikis.calls.drop(4) shouldBe Vector(
      Call.RegisteredGlobally("ExampleUser"),
      Call.EditedAnywhereBefore("ExampleUser", First),
      Call.EditedAnywhereBefore("ExampleUser", Instant.parse("2025-03-08T22:00:00Z"))
    )
  }

  it should "look up an account counted by hand, for this activity" in {
    val wikis = withPhotos(file("A", "ExampleUser"))(
      account(Commons, "ExampleUser"),
      account(Commons, "OtherUser", Some(Inside)),
      account(Commons, "ThirdUser")
    )
    val decisions = Vector(
      decision(RuleName.PhotoPerson, "otherUser", Verdict.Count),
      decision(RuleName.PhotoPerson, "ThirdUser", Verdict.Count).copy(activity = "marathon"),
      decision(RuleName.Improved, "ThirdUser", Verdict.LeaveOut)
    )
    val found = collect(wikis, Seq(PhotoRow), decisions = decisions)
    found.evidence.accounts.keySet shouldBe
      Set((Commons, "ExampleUser"), (Commons, "OtherUser"))
    Rules.count(found, RuleSet.BuiltIn, decisions).newEditors shouldBe Set("OtherUser")
  }

  it should "look everyone up on all the wikis of the pages and files" in {
    val (categories, uploads) = photos(file("A", "ExampleUser"))
    val wikis = FakeReads(
      categories = categories ++ category(Articles, article("New")),
      uploads = uploads,
      pages = existing(facts(1, "New", "OtherUser", Inside)),
      users = Map(
        account(Commons, "ExampleUser", Some(Inside)),
        account(Wikipedia, "ExampleUser"),
        account(Wikipedia, "OtherUser", Some(Inside))
      )
    )
    val found = collect(wikis, Seq(PhotoRow, pages(Listed.Auto)))
    Rules.count(found, RuleSet.BuiltIn, Vector.empty).newEditors shouldBe Set("OtherUser")
  }

  private val SourcesRow = Wikipedia -> Reading.Hashtag(Tag, sources = true)
  private val AddsTwo = SourceChange(begins = false, added = 2, cites = true, links = false)

  "The sources of tagged edits" should "be asked only for a row that says so" in {
    val wikis = changing(1L -> AddsTwo)("ExampleUser" -> Vector(tagged(article("Old"))))(
      ToolRead(Map("ExampleUser" -> 1))
    )
    val count = counted(collect(wikis, Seq(TagRow)))
    count.value(Metric.EditsWithSources) shouldBe None
    count.value(Metric.SourcesAdded) shouldBe None
    count.comparisons shouldBe empty
    wikis.calls.collect { case of: Call.SourceChanges => of } shouldBe empty
  }

  it should "be asked for the edits of articles that count, and counted" in {
    val talk = PageRef(Namespace.Talk, PageTitle("Talk:Old"))
    val undone = tagged(article("Old"), reverted = true, revision = 6)
    val wikis = changing(
      1L -> AddsTwo,
      2L -> SourceChange(begins = false, added = 0, cites = true, links = false),
      3L -> SourceChange(begins = true, added = 4, cites = true, links = false),
      4L -> SourceChange(begins = false, added = 0, cites = false, links = true),
      6L -> AddsTwo
    )(
      "ExampleUser" -> Vector(
        tagged(article("Old"), revision = 1),
        tagged(article("Old"), revision = 2),
        tagged(talk, revision = 7),
        undone
      ),
      "OtherUser" -> Vector(
        tagged(article("New"), revision = 3),
        tagged(article("Old"), revision = 4),
        tagged(article("Old"), revision = 5)
      )
    )(ToolRead(Map("ExampleUser" -> 4, "OtherUser" -> 3)))
    val found = collect(wikis, Seq(SourcesRow))
    val count = counted(found)
    wikis.calls.collect { case Call.SourceChanges(_, of) => of.map(_.value).toSet } shouldBe
      Vector(Set(1L, 2L, 3L, 4L, 5L))
    count.value(Metric.Edits) shouldBe Some(7)
    count.value(Metric.EditsWithSources) shouldBe Some(2)
    count.value(Metric.SourcesAdded) shouldBe Some(2)
    found.notes should contain allOf (
      Note.SourcesUnread(1),
      Note.SourcesOfNew(1, 4),
      Note.SourcesCitedAgain(1),
      Note.OnlyLinks(1)
    )
    found.notes should contain(Note.OnlyFootnotes(Vector(Wikipedia)))
  }

  it should "say of which wiki only the footnotes are read" in {
    val other = "de.wikipedia"
    val both = Seq(
      "en.wikipedia" -> Reading.Hashtag(Tag, sources = true),
      other -> Reading.Hashtag(Tag, sources = true)
    )
    val found = collect(changing()()(ToolRead(Map.empty)), both)
    found.notes should contain(Note.OnlyFootnotes(Vector(other)))
  }

  it should "count an edit once that two rows find, one of which asks for sources" in {
    val wikis = changing(1L -> AddsTwo)(
      "ExampleUser" -> Vector(tagged(article("Old"), revision = 1))
    )(ToolRead(Map("ExampleUser" -> 1)))
    val plain = Wikipedia -> Reading.Hashtag(Tag)
    for rows <- Vector(Seq(plain, SourcesRow), Seq(SourcesRow, plain)) do
      val count = counted(collect(wikis, rows))
      count.value(Metric.Edits) shouldBe Some(1)
      count.value(Metric.SourcesAdded) shouldBe Some(2)
  }

  it should "leave out the edits of whoever is no person" in {
    val wikis = changing(1L -> AddsTwo)("ExampleBot" -> Vector(tagged(article("Old"))))(
      ToolRead(Map("ExampleBot" -> 1))
    )
    val count = counted(collect(wikis, Seq(SourcesRow)))
    count.value(Metric.EditsWithSources) shouldBe Some(0)
    wikis.calls.collect { case Call.SourceChanges(_, of) => of }.flatten shouldBe empty
  }

  "The rule tagged" should "tell who would drop out, and drop them when it asks for a source" in {
    val talk = PageRef(Namespace.Talk, PageTitle("Talk:Old"))
    def reads = changing(
      1L -> AddsTwo,
      2L -> SourceChange.Nothing,
      3L -> SourceChange(begins = true, added = 1, cites = true, links = false),
      6L -> SourceChange(begins = true, added = 0, cites = false, links = false)
    )(
      "ExampleUser" -> Vector(tagged(article("Old"), revision = 1)),
      "OtherUser" -> Vector(tagged(article("Old"), revision = 2)),
      "Founder" -> Vector(tagged(article("Else"), revision = 3))
    )(ToolRead(Map("ExampleUser" -> 1, "OtherUser" -> 1, "Founder" -> 1)))
    val built = counted(collect(reads, Seq(SourcesRow)))
    built.editors shouldBe Set("ExampleUser", "OtherUser", "Founder")
    built.comparisons shouldBe Vector(Comparison(RuleName.Tagged, "tag", "source", 3, 2))
    built.differences.map(of => of.rule -> of.account) shouldBe
      Vector(RuleName.Tagged -> "OtherUser")

    val strict = rules("tagged\tsource\t")
    val found = collect(reads, Seq(SourcesRow), strict)
    Rules.count(found, strict.of(found.activity), Vector.empty).editors shouldBe
      Set("ExampleUser", "Founder")
    // Of a row that does not ask for the sources each edit counts.
    val other = collect(reads, Seq(TagRow), strict)
    Rules.count(other, strict.of(other.activity), Vector.empty).editors should have size 3

    // Nobody is dropped for an edit that could not be read; one on a talk page adds no source.
    val unread = changing()(
      "ExampleUser" -> Vector(tagged(article("Old"), revision = 4)),
      "OtherUser" -> Vector(tagged(talk, revision = 5))
    )(ToolRead(Map("ExampleUser" -> 1, "OtherUser" -> 1)))
    val ofUnread = collect(unread, Seq(SourcesRow), strict)
    Rules.count(ofUnread, strict.of(ofUnread.activity), Vector.empty).editors shouldBe
      Set("ExampleUser")
  }

  it should "be settled by a decision" in {
    val wikis = changing(1L -> SourceChange.Nothing)(
      "ExampleUser" -> Vector(tagged(article("Old")))
    )(ToolRead(Map("ExampleUser" -> 1)))
    val found = collect(wikis, Seq(SourcesRow))
    def settled(verdict: Verdict) = Rules.count(
      found,
      RuleSet.BuiltIn,
      Vector(Decision("contest", RuleName.Tagged, "ExampleUser", Some(verdict), ""))
    )
    settled(Verdict.LeaveOut).editors shouldBe empty
    settled(Verdict.LeaveOut).decisionsApplied shouldBe 1
    settled(Verdict.Count).editors shouldBe Set("ExampleUser")
    settled(Verdict.Count).decisionsApplied shouldBe 0
  }

  it should "be told by its decisions as applied only where they change who is an editor" in {
    val (listed, uploads) = photos(file("A", "ExampleUser"))
    val wikis = FakeReads(
      changes = Map((Wikipedia, RevisionId(1)) -> SourceChange.Nothing),
      categories = listed ++ category(Articles, article("Old")),
      uploads = uploads,
      pages = existing(facts(1, "Old", "Founder", Before)),
      history = Map((Wikipedia, PageTitle("Old")) -> Vector(edit("ExampleUser", 5000))),
      users = Map(account(Wikipedia, "ExampleUser"), account(Commons, "ExampleUser")),
      hashtagged = Map(
        (Wikipedia, "ExampleUser") -> Vector(tagged(article("Old"), revision = 1))
      ),
      tool = Map(Wikipedia -> ToolRead(Map("ExampleUser" -> 1)))
    )
    val rows = Seq(SourcesRow, pages(Listed.Auto), PhotoRow)
    val found = collect(wikis, rows)
    def leaving(rules: RuleName*) = Rules.count(
      found,
      RuleSet.BuiltIn,
      rules.toVector.map(Decision("contest", _, "ExampleUser", Some(Verdict.LeaveOut), ""))
    )
    leaving(RuleName.Tagged).decisionsIdle shouldBe 1
    leaving(RuleName.Tagged, RuleName.Improved).editors shouldBe Set("ExampleUser")
    val all = leaving(RuleName.Tagged, RuleName.Improved, RuleName.PhotoPerson)
    all.editors shouldBe empty
    (all.decisionsApplied, all.decisionsIdle) shouldBe (3, 0)
  }
