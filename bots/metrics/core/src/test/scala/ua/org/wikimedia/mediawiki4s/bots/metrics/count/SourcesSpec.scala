package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import java.nio.file.Path
import java.time.{Instant, LocalDate, ZoneId}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.Collected as Facts
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{
  Activity,
  Hashtag,
  Listed,
  Reading,
  RuleBook,
  RuleSet
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Call, Example, FakeReads, HistoryLines}
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** The rules over both sources of edits: one made-up wiki, given as it answers today and as the
  * history files had it at their version, gives equal counts.
  */
class SourcesSpec extends AnyFlatSpec with Matchers:

  import Example.*
  import SourcesSpec.*

  private def created(title: String) = Wikipedia -> Reading.Category(title, Listed.Auto)
  private val Pages = created(Category)
  private val TagRow = Wikipedia -> Reading.Hashtag(Tag)
  private def signUp(names: String*) =
    Wikipedia -> Reading.Accounts(Path.of("guests.txt"), names.toVector)

  private def collector(wikis: Wikis, zone: ZoneId) =
    Collector(wikis, RuleBook.BuiltIn, Vector.empty, Set.empty, None, zone)

  private def count(collected: Facts): ActivityCount =
    Rules.count(collected, RuleSet.BuiltIn, Vector.empty)

  /** The counts of `activity` over `world` by the wikis and by the files, and the reads of each. */
  private def both(world: World, activity: Activity, covered: Instant, zone: ZoneId = Zone): Both =
    val (live, under) = (world.today, world.today)
    val gathered = collector(under, zone).gather(activity, _ == Wikipedia)
    val indexes = temporary { folder =>
      val parts = world.parts(folder)
      gathered.wanted.view
        .filterKeys(_ == Wikipedia)
        .mapValues { wanted =>
          val read = EditIndex.read(parts, Vector(wanted))
          read -> KeptEditsSpec.readBack(read, Vector(wanted))
        }
        .toMap
    }
    val again = HistoryReads(world.today, indexes.view.mapValues((_, kept) => kept).toMap, covered)
    val byKept = count(collector(again, zone).collect(gathered))
    val reads = HistoryReads(under, indexes.view.mapValues((read, _) => read).toMap, covered)
    val byFiles = count(collector(reads, zone).collect(gathered))
    withClue("by the edits kept of the files: ")(byKept shouldBe byFiles)
    Both(count(collector(live, zone).collect(activity)), byFiles, live, under, reads)

  /** The count that both sources give. */
  private def same(world: World, readings: (String, Reading)*): ActivityCount =
    val of = both(world, activity(readings*), After)
    of.byFiles shouldBe of.byWikis
    of.under.calls.collect {
      case tool: Call.HashtagTool => tool
      case tagged: Call.Tagged    => tagged
    } shouldBe empty
    of.byFiles

  private val Founder = Person(11, "Founder")
  private val User = Person(12, "ExampleUser")
  private val Renamed = Person(13, "Later name", before = Some("Earlier name"))
  private val People = Vector(Founder, User, Renamed)

  private val Old = Page(1, "Old", Before, Founder)
  private val New = Page(2, "New", Inside, User)

  "Both sources" should "give one count, of a page moved, one deleted and an account renamed" in {
    val moved = Page(3, "Later title", Before, Founder, before = Some("Earlier title"))
    val deleted = Page(4, "Deleted", Before, Founder, today = false)
    val world = World(
      People,
      Vector(Old, New, moved, deleted),
      Vector(
        Made(Old, User, 2000),
        Made(Old, Founder, 9000, at = First.minusSeconds(1)),
        Made(Old, Founder, 9000, at = After),
        Made(New, User, 500, first = true),
        Made(New, Renamed, 5, tag = true),
        Made(moved, Renamed, 1500, tag = true),
        Made(deleted, Founder, 3000, tag = true)
      ),
      listed = Vector(Old, New, moved, deleted)
    )
    val found = same(world, Pages, TagRow, signUp("Later name"))
    found.editors shouldBe Set("ExampleUser", "Later name")
    found.created.map(_.id) shouldBe Set(PageId(2))
    found.improved.map(_.id) shouldBe Set(PageId(1), PageId(3))
    found.taggedEdits shouldBe 2
    // Listed and tagged, and told once.
    found.notes should contain(Note.Missing(1))
  }

  they should "count a page that was deleted at the version and is back" in {
    val back = Page(3, "Restored", Before, Founder, inFiles = false)
    val world = World(People, Vector(Old, back), Vector(Made(back, User, 2000)), Vector(Old, back))
    val of = both(world, activity(Pages), After)
    of.byFiles shouldBe of.byWikis
    of.byFiles.editors shouldBe Set("ExampleUser")
    of.reads.articlesAskedOfWiki shouldBe 0
  }

  they should "count a draft that was moved into the articles since the version" in {
    val draft = Page(3, "Example", Inside, User, before = Some("ExampleUser/Example"), nsBefore = 2)
    val world = World(
      People,
      Vector(draft),
      Vector(Made(draft, User, 2000, first = true, tag = true)),
      Vector.empty
    )
    same(world, TagRow).created.map(_.id) shouldBe Set(PageId(3))
    same(world.copy(listed = Vector(draft)), Pages, TagRow).created.map(_.id) shouldBe
      Set(PageId(3))
  }

  they should "tell a redirect at a listed page's earlier title, and count the page by its tag" in {
    val moved = Page(3, "Later title", Before, Founder, before = Some("Earlier title"))
    val left = Page(4, "Earlier title", After, Founder, redirect = true, inFiles = false)
    val world =
      World(People, Vector(moved, left), Vector(Made(moved, User, 20, tag = true)), Vector(left))
    val found = same(world, Pages, TagRow)
    found.improved.map(_.id) shouldBe Set(PageId(3))
    found.notes should contain(Note.Redirects(1))
  }

  they should "make nobody an editor by an edit whose user is hidden" in {
    val world = World(
      People,
      Vector(Old, New),
      Vector(Made(Old, Hidden, 2000), Made(New, User, 10, first = true)),
      Vector(Old, New)
    )
    val found = same(world, Pages)
    found.editors shouldBe Set("ExampleUser")
    found.notes should contain(Note.Hidden(1))
  }

  they should "count an edit without its change in size, by the wiki's" in {
    val world = World(
      People,
      Vector(Old),
      Vector(Made(Old, User, 600), Made(Old, User, 700, sized = false)),
      Vector(Old)
    )
    val of = both(world, activity(Pages), After)
    of.byFiles shouldBe of.byWikis
    of.byFiles.editors shouldBe Set("ExampleUser")
    of.reads.articlesAskedOfWiki shouldBe 1
  }

  they should "answer two rows with one tag in different case both" in {
    val world = World(People, Vector(Old), Vector(Made(Old, User, 5, tag = true)), Vector.empty)
    val lower = Wikipedia -> Reading.Hashtag(Hashtag.of("#exampleweek").get)
    val found = same(world, TagRow, lower)
    found.taggedEdits shouldBe 1
    found.notes shouldBe empty
  }

  they should "take an edit of the last hour of the year before, in a zone ahead of UTC" in {
    val paris = ZoneId.of("Europe/Paris")
    val january = activity(Pages).copy(
      start = LocalDate.of(2025, 1, 1),
      end = LocalDate.of(2025, 1, 31)
    )
    val old = Old.copy(begun = Instant.parse("2020-01-01T00:00:00Z"))
    val edits = Vector(
      Made(old, Founder, 5000, at = Instant.parse("2024-12-31T22:59:59Z")),
      Made(old, User, 5000, at = Instant.parse("2024-12-31T23:30:00Z"))
    )
    val world = World(People, Vector(old), edits, Vector(old))
    val of = both(world, january, After, paris)
    of.byFiles shouldBe of.byWikis
    of.byFiles.editors shouldBe Set("ExampleUser")
    of.under.calls.collect { case read: Call.Edits => read } shouldBe empty
  }

  they should "count a contest on two wikis of which one has a file" in {
    val quote = facts(9, "Quote", "Founder", Before)
    val world = World(People, Vector(Old), Vector(Made(Old, User, 2000)), Vector(Old))
      .copy(quotes = Map(quote -> Vector(edit("Later name", 3000))))
    val of = both(world, activity(Pages, Quotes -> Reading.Category(Category, Listed.Auto)), After)
    of.byFiles shouldBe of.byWikis
    of.byFiles.editors shouldBe Set("ExampleUser", "Later name")
    of.under.calls.collect { case Call.Edits(wiki, _, _) => wiki } shouldBe Vector(Quotes)
  }

  they should "count two periods of which the files cover one" in {
    val late = Instant.parse("2025-04-05T12:00:00Z")
    val world = World(
      People,
      Vector(Old),
      Vector(Made(Old, User, 2000), Made(Old, Founder, 2000, at = late)),
      Vector(Old)
    )
    val march = both(world, activity(Pages), After)
    val april = both(
      world,
      activity(Pages).copy(start = LocalDate.of(2025, 4, 1), end = LocalDate.of(2025, 4, 10)),
      After
    )
    for of <- Vector(march, april) do of.byFiles shouldBe of.byWikis
    march.byFiles.editors shouldBe Set("ExampleUser")
    april.byFiles.editors shouldBe Set("Founder")
    march.under.calls.exists { case _: Call.Edits => true; case _ => false } shouldBe false
    april.under.calls shouldBe april.live.calls
  }

  they should "agree on edits undone, restoring, by a bot and imported, and on older articles" in {
    val restored = Page(3, "Restored text", Before, Founder)
    val byBot = Page(4, "By a bot", Before, Founder)
    val imported = Page(5, "Imported", Before, Founder)
    val quiet = Page(6, "Quiet", Before, Founder)
    val pages = Vector(Old, restored, byBot, imported, quiet)
    val world = World(
      People ++ Vector(Bot, Imported),
      pages,
      Vector(
        Made(Old, User, 5000, reverted = true, tag = true),
        Made(Old, Founder, 3000),
        Made(restored, Renamed, 5000, restores = true, tag = true),
        Made(byBot, Bot, 5000, tag = true),
        Made(imported, Imported, 5000)
      ),
      pages
    )
    val found = same(world, Pages, TagRow)
    found.editors shouldBe Set("Founder", "Yy>Imported")
    found.improved.map(_.id) shouldBe pages.map(page => PageId(page.id)).toSet
    found.taggedEdits shouldBe 2
    found.notes should contain allOf (Note.TaggedUndone(2), Note.Bots(1), Note.UnknownAccounts(1))
    // An older article listed as created is its creator's by an edit in the period.
    val created = same(world, Wikipedia -> Reading.Category(Category, Listed.Created))
    created.editors shouldBe Set("Founder")
    created.created.size shouldBe pages.size
  }

  they should "count nobody and no page by a tagged edit imported from another wiki" in {
    val world = World(
      People :+ Imported,
      Vector(Old, New),
      Vector(Made(Old, Imported, 5000, tag = true), Made(New, User, 5, tag = true)),
      Vector.empty
    )
    val found = same(world, TagRow)
    found.editors shouldBe Set("ExampleUser")
    found.improved shouldBe empty
    found.taggedEdits shouldBe 1
  }

  "The files" should "count whoever has the tag, whom neither the tool nor a list names" in {
    val world = World(People, Vector(Old), Vector(Made(Old, User, 5, tag = true)), Vector.empty)
      .copy(toolKnows = false)
    val of = both(world, activity(TagRow), After)
    of.byWikis.editors shouldBe empty
    of.byFiles.editors shouldBe Set("ExampleUser")
    of.byFiles.notes shouldBe empty
  }

  they should "tell tagged edits without a name, and pages that are gone, once each" in {
    val gone = Page(4, "Deleted", Before, Founder, today = false)
    val alsoGone = Page(5, "Also deleted", Before, Founder, today = false)
    val world = World(
      People,
      Vector(Old, New, gone, alsoGone),
      Vector(
        Made(Old, Hidden, 5, tag = true),
        Made(New, Address, 5, tag = true),
        Made(New, Address, 6, tag = true),
        Made(gone, User, 5, tag = true),
        Made(gone, User, 6, tag = true),
        Made(alsoGone, User, 6, tag = true)
      ),
      Vector(gone)
    )
    val lower = Wikipedia -> Reading.Hashtag(Hashtag.of("#exampleweek").get)
    val of = both(world, activity(Pages, TagRow, lower), After).byFiles
    of.editors shouldBe empty
    of.taggedEdits shouldBe 0
    of.notes should contain allOf (Note.Missing(2), Note.Unregistered(1), Note.Hidden(1))
  }

  they should "tell once a tagged page that is deleted after it was found in a list" in {
    // Its beginning is in the files or, for one that they do not have it of, asked in vain.
    for begun <- Vector(true, false) do
      val world = World(People, Vector(Old), Vector(Made(Old, User, 5, tag = true)), Vector(Old))
        .copy(deletedSince = Set(PageId(1)), begunInFiles = begun)
      val found = both(world, activity(Pages, TagRow), After).byFiles
      found.taggedEdits shouldBe 0
      found.improved shouldBe empty
      found.editors shouldBe empty
      found.notes should contain(Note.Missing(1))
  }

  "What an activity wants" should "be the pages it may ask of and its tags, read once" in {
    val redirect = Page(5, "Redirect", Before, Founder, redirect = true)
    val late = Page(6, "Late", After, Founder)
    val pages = Vector(Old, New, redirect, late)
    val world = World(People, pages, Vector.empty, pages)
    val wikis = world.today
    val on = collector(wikis, Zone)
    val gathered = on.gather(
      activity(Pages, Pages, TagRow, Quotes -> Reading.Hashtag(Tag)),
      _ => true
    )
    gathered.wanted shouldBe Map(
      Wikipedia -> Wanted(Dates, Set(1, 2, 6).map(PageId(_)), Set(Tag), Set.empty),
      Quotes -> Wanted(Dates, Set.empty, Set(Tag), Set.empty)
    )
    val before = wikis.calls
    on.collect(gathered): Unit
    def lists(calls: Vector[Call]) = calls.collect {
      case read: Call.Category => read
      case read: Call.Pages    => read
    }
    lists(wikis.calls) shouldBe lists(before)
    wikis.calls.collectFirst { case Call.Begun(_, asked, _) => asked.toSet } shouldBe
      Some(gathered.wanted(Wikipedia).pages)
  }

  it should "be nothing for an activity without articles and tags" in {
    collector(FakeReads(), Zone)
      .gather(activity(signUp("ExampleUser")), _ => true)
      .wanted shouldBe empty
  }

object SourcesSpec:

  import Example.*

  private val Category = "Example articles"
  private val Tag = Hashtag.of("#ExampleWeek").get

  private final case class Both(
      byWikis: ActivityCount,
      byFiles: ActivityCount,
      live: FakeReads,
      under: FakeReads,
      reads: HistoryReads
  )

  /** An account, its name today and at the files' version; an `imported` one is of another wiki. */
  private final case class Person(
      id: Long,
      name: String,
      before: Option[String] = None,
      bot: Boolean = false,
      imported: Boolean = false
  )

  private val Bot = Person(14, "ExampleBot", bot = true)
  private val Imported = Person(-2, "yy>Imported", imported = true)

  private val Hidden = Person(0, "Hidden")
  private val Address = Person(-1, "192.0.2.1")

  /** A page, its title today and at the files' version, and whether each source has it. */
  private final case class Page(
      id: Int,
      title: String,
      begun: Instant,
      by: Person,
      before: Option[String] = None,
      nsBefore: Int = 0,
      redirect: Boolean = false,
      today: Boolean = true,
      inFiles: Boolean = true
  )

  private final case class Made(
      page: Page,
      by: Person,
      delta: Long,
      at: Instant = Inside,
      first: Boolean = false,
      tag: Boolean = false,
      sized: Boolean = true,
      reverted: Boolean = false,
      restores: Boolean = false
  )

  /** A wiki's people, pages and edits; `listed` are in the category, each by its talk page.
    * `quotes` are the articles of the other wiki, which has no file. `deletedSince` are gone once a
    * list has given them.
    */
  private final case class World(
      people: Vector[Person],
      pages: Vector[Page],
      edits: Vector[Made],
      listed: Vector[Page],
      quotes: Map[ArticleFacts, Vector[Edit]] = Map.empty,
      toolKnows: Boolean = true,
      deletedSince: Set[PageId] = Set.empty,
      begunInFiles: Boolean = true
  ):

    private def actor(person: Person): Actor = person match
      case Hidden  => Actor.Hidden
      case Address => Actor.Ip
      case known   => Actor.Account(known.name)

    private def talk(title: String) = PageRef(Namespace.Talk, PageTitle(s"Talk:$title"))

    /** The wikis as they answer today. */
    def today: FakeReads =
      val standing = pages.filter(_.today)
      val articles = standing.map { page =>
        val facts = PageFacts(PageId(page.id), Namespace.Main, PageTitle(page.title), page.redirect)
        (Wikipedia, facts.title) -> ArticleFacts(facts, page.begun, Some(actor(page.by)))
      }
      val history = edits.sortBy(_.at).groupMap(made => (Wikipedia, PageTitle(made.page.title))) {
        made => Edit(actor(made.by), made.at, made.delta, made.reverted, made.restores)
      }
      // The wiki has no contributions of somebody imported.
      val byTag =
        edits.zipWithIndex.filter((made, _) => made.tag && made.page.today && !made.by.imported)
      val tagged = byTag.groupMap((made, _) => made.by.name) { (made, index) =>
        val on = PageRef(Namespace.Main, PageTitle(made.page.title))
        TaggedEdit(
          Some(PageId(made.page.id)),
          on,
          RevisionId(index + 1),
          made.at,
          made.reverted,
          made.restores
        )
      }
      val users = for
        wiki <- Vector(Wikipedia, Quotes)
        person <- people.filterNot(_.imported)
      yield (wiki, person.name) ->
        AccountFacts(UserId(person.id), person.name, Some(Before), person.bot)
      FakeReads(
        categories = Map(
          (Wikipedia, Category) -> CategoryRead(listed.map(page => talk(page.title)), 0),
          (Quotes, Category) ->
            CategoryRead(quotes.keys.map(of => talk(of.page.title.value)).toVector, 0)
        ),
        pages = articles.toMap ++ quotes.keys.map(of => (Quotes, of.page.title) -> of),
        history = history ++ quotes.map((of, made) => (Quotes, of.page.title) -> made),
        users = users.toMap,
        hashtagged = tagged.map((name, made) => (Wikipedia, name) -> made),
        tool =
          if toolKnows then Map(Wikipedia -> ToolRead(tagged.view.mapValues(_.size).toMap))
          else Map.empty,
        deleted = deletedSince
      )

    /** The files of 2024 and 2025 as they were at their version. */
    def parts(folder: Path) =
      val (before, after) = edits.zipWithIndex
        .filter((made, _) => made.page.inFiles)
        .sortBy((made, _) => made.at)
        .partition((made, _) => made.at.isBefore(Instant.parse("2025-01-01T00:00:00Z")))
      Vector(2024 -> before, 2025 -> after).map((year, made) =>
        HistoryLines.part(folder, year)(made.map(line)*)
      )

    private def line(made: Made, index: Int): Array[Byte] =
      val by = made.by match
        case Hidden  => Seq("hidden" -> "user")
        case Address => Seq("user" -> Address.name, "userId" -> "", "anonymous" -> "true")
        case other if other.imported => Seq("user" -> other.name, "userId" -> "")
        case known                   =>
          Seq("user" -> known.before.getOrElse(known.name), "userId" -> known.id.toString)
      val page = made.page
      val changes = by ++ Seq(
        "revision" -> (index + 1).toString,
        "title" -> page.before.getOrElse(page.title).replace(' ', '_'),
        "namespace" -> page.nsBefore.toString,
        "pageBegun" -> (if begunInFiles then HistoryLines.time(page.begun) else ""),
        "parent" -> (if made.first then "" else "7001"),
        "delta" -> (if made.sized then made.delta.toString else ""),
        "tags" -> (
          Option.when(made.reverted)("mw-reverted") ++ Option.when(made.restores)("mw-undo")
        ).mkString(","),
        "summary" -> (if made.tag then "an example #ExampleWeek" else "an example")
      )
      HistoryLines.edit(page.id.toLong, made.at, changes*)
