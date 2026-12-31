package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import java.nio.file.Path
import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.Collected as Facts
import ua.org.wikimedia.mediawiki4s.bots.metrics.Example
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{AccountFacts, Edit, EditedPages, FileFacts}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

class RulesSpec extends AnyFlatSpec with Matchers:

  import Example.*

  private val Photos = Commons -> Reading.Category("Example photos", Listed.Auto)
  private val Pages = Wikipedia -> Reading.Category("Example articles", Listed.Auto)
  private val Quotations = Quotes -> Reading.Category("Example quotes", Listed.Auto)

  private val Everyone = Vector("ExampleUser", "OtherUser", "ThirdUser")

  /** Everyone registered long ago on each wiki. */
  private val Registered: Map[(String, String), AccountFacts] =
    val all = for
      wiki <- Vector(Commons, Wikipedia, Quotes)
      name <- Everyone
    yield (wiki, name) -> Example.account(name, Some(Before))
    all.toMap

  private def registered(wiki: String, name: String, at: Option[Instant]) =
    (wiki, name) -> Example.account(name, at)

  private val Known = Evidence(Registered, Map.empty, Map.empty, Set.empty, Set.empty)

  private def known(accounts: ((String, String), AccountFacts)*): Evidence =
    Known.copy(accounts = Registered ++ accounts)

  private def collected(
      articles: Vector[Article] = Vector.empty,
      photos: Vector[FileFacts] = Vector.empty,
      signedUp: Set[String] = Set.empty,
      evidence: Evidence = Known,
      activity: Activity = Example.activity(Photos, Pages),
      notes: Vector[Note] = Vector.empty,
      named: Set[String] = Set.empty,
      namedEdits: NamedEdits = NamedEdits.Nothing
  ): Facts =
    Facts(
      activity,
      Zone,
      articles,
      photos.map(Photo(Commons, _)),
      ByHashtag.Nothing,
      signedUp,
      named,
      namedEdits,
      Proofreading.Nothing,
      evidence,
      None,
      Pictured.Nothing,
      notes
    )

  private def count(
      of: Facts,
      rules: RuleSet = RuleSet.BuiltIn,
      decisions: Vector[Decision] = Vector.empty
  ): ActivityCount = Rules.count(of, rules, decisions)

  private def setting[A](value: A, compare: A*): Setting[A] =
    Setting(value, compare.toVector, builtIn = false)

  private def improving(value: ImprovedRule, compare: ImprovedRule*): RuleSet =
    RuleSet.BuiltIn.copy(improved = setting(value, compare*))

  private def newBy(value: NewRule, compare: NewRule*): RuleSet =
    RuleSet.BuiltIn.copy(newEditor = setting(value, compare*))

  private def photosBy(value: PhotoPerson, compare: PhotoPerson*): RuleSet =
    RuleSet.BuiltIn.copy(photoPerson = setting(value, compare*))

  private def created(
      id: Int,
      creator: String,
      at: Instant = Inside,
      edits: Vector[Edit] = Vector.empty
  ): Article =
    Article(Wikipedia, facts(id, s"Example $id", creator, at), created = true, edits)

  private def improved(id: Int, edits: Edit*): Article =
    Article(
      Wikipedia,
      facts(id, s"Example $id", "Founder", Before),
      created = false,
      edits.toVector
    )

  "An uploader" should "be an editor by a file uploaded inside the period" in {
    val counted = count(
      collected(photos =
        Vector(
          file("A", "ExampleUser", at = First),
          file("B", "OtherUser", at = After),
          file("C", "ThirdUser", at = First.minusSeconds(1))
        )
      )
    )
    counted.editors shouldBe Set("ExampleUser")
    counted.files shouldBe
      Set("A.jpg", "B.jpg", "C.jpg").map(FileKey(Commons, _))
    counted.value(Metric.Files) shouldBe Some(3)
  }

  "Two files" should "be two when one title is on two wikis" in {
    val twice = collected(photos = Vector(file("A", "ExampleUser")))
    val both = twice.copy(photos = twice.photos :+ Photo(Wikipedia, file("A", "ExampleUser")))
    count(both).files shouldBe
      Set(FileKey(Commons, "A.jpg"), FileKey(Wikipedia, "A.jpg"))
    count(both).value(Metric.Files) shouldBe Some(2)
  }

  they should "be one when one file is read with the wiki's local prefix and with File:" in {
    val canonical = file("A", "ExampleUser")
    val local = canonical.copy(title = PageTitle("Файл:A.jpg"))
    val read = collected(photos = Vector(canonical))
    val both = read.copy(photos = read.photos :+ Photo(Commons, local))
    count(both).files shouldBe Set(FileKey(Commons, "A.jpg"))
    count(both).value(Metric.Files) shouldBe Some(1)
  }

  "An uploader of a contest" should "not be an editor by a file without a date, which still counts" in {
    val undated = file("A", "ExampleUser", Some("OtherUser")).copy(uploaded = None)
    val counted =
      count(collected(photos = Vector(undated)), photosBy(PhotoPerson.Uploader, PhotoPerson.Author))
    counted.editors shouldBe empty
    counted.differences shouldBe empty
    counted.files should have size 1
  }

  it should "be one account however the name is written" in {
    val counted = count(
      collected(
        photos = Vector(file("A", "Example_User"), file("B", "User:example User")),
        signedUp = Set("Example User")
      )
    )
    counted.editors shouldBe Set("Example User")
    counted.signedUp -- counted.editors shouldBe empty
  }

  "A created article" should "make its creator an editor, and nobody else" in {
    val counted = count(
      collected(Vector(created(1, "ExampleUser", edits = Vector(edit("OtherUser", 5000)))))
    )
    counted.editors shouldBe Set("ExampleUser")
    counted.created shouldBe Set(PageKey(Wikipedia, facts(1, "", "", Inside).page.id))
    counted.improved shouldBe empty
  }

  it should "make its creator an editor only by an edit in the period when begun outside it" in {
    val counted = count(
      collected(
        Vector(
          created(1, "ExampleUser", Before, Vector(edit("ExampleUser", 1))),
          created(2, "OtherUser", Before, Vector(edit("ExampleUser", 9000))),
          created(3, "ThirdUser", Before, Vector(edit("ThirdUser", 9000, After)))
        )
      )
    )
    counted.editors shouldBe Set("ExampleUser")
    counted.value(Metric.PagesCreated("wikipedia")) shouldBe Some(3)
  }

  "The rule improved" should "add up a person's edits to one article, not to several" in {
    val counted = count(
      collected(
        Vector(
          improved(1, edit("ExampleUser", 60), edit("ExampleUser", 50), edit("OtherUser", 60)),
          improved(2, edit("OtherUser", 60))
        )
      ),
      improving(ImprovedRule.Added(100))
    )
    counted.editors shouldBe Set("ExampleUser")
    counted.value(Metric.PagesImproved("wikipedia")) shouldBe Some(2)
  }

  it should "add what was added, or all the changes" in {
    val both = collected(Vector(improved(1, edit("ExampleUser", 300), edit("ExampleUser", -250))))
    count(both, improving(ImprovedRule.Added(100))).editors shouldBe Set("ExampleUser")
    count(both, improving(ImprovedRule.Net(100))).editors shouldBe empty
    count(both, improving(ImprovedRule.Net(50))).editors shouldBe Set("ExampleUser")
    count(both, improving(ImprovedRule.Edits(2))).editors shouldBe Set("ExampleUser")
    count(both, improving(ImprovedRule.Edits(3))).editors shouldBe empty
  }

  it should "take no reverted edit and none outside the period, by any value" in {
    val none = collected(
      Vector(
        improved(
          1,
          edit("ExampleUser", 5000, reverted = true),
          edit("OtherUser", 5000, After),
          edit("OtherUser", 5000, First.minusSeconds(1))
        )
      )
    )
    for rule <- ByEachValue do count(none, improving(rule)).editors shouldBe empty
  }

  private val ByEachValue =
    Vector(ImprovedRule.Added(100), ImprovedRule.Net(100), ImprovedRule.Edits(1))

  it should "take nothing from an edit that restores an earlier text, by any value" in {
    val blanked = collected(
      Vector(
        improved(
          1,
          edit("ThirdUser", -9000, reverted = true),
          edit("ExampleUser", 9000, restores = true)
        )
      )
    )
    for rule <- ByEachValue do count(blanked, improving(rule)).editors shouldBe empty
  }

  it should "count only what a person added beside restoring" in {
    val both = collected(
      Vector(improved(1, edit("ExampleUser", 9000, restores = true), edit("ExampleUser", 120)))
    )
    for (at, above) <- Vector(
        ImprovedRule.Added(120) -> ImprovedRule.Added(121),
        ImprovedRule.Net(120) -> ImprovedRule.Net(121),
        ImprovedRule.Edits(1) -> ImprovedRule.Edits(2)
      )
    do
      count(both, improving(at)).editors shouldBe Set("ExampleUser")
      count(both, improving(above)).editors shouldBe empty
  }

  "The creator of an article begun earlier" should "be an editor also by a restoring edit" in {
    val restored = Vector(edit("ExampleUser", 9000, restores = true))
    count(collected(Vector(created(1, "ExampleUser", Before, restored)))).editors shouldBe
      Set("ExampleUser")
  }

  private def newcomer(at: Option[Instant], rule: NewRule): ActivityCount =
    count(
      collected(
        photos = Vector(file("A", "ExampleUser")),
        evidence = known(registered(Commons, "ExampleUser", at)),
        activity = Example.activity(Photos)
      ),
      newBy(rule)
    )

  "The rule new" should "take a registration on or after the first day, less the days given" in {
    val early = First.minusSeconds(1)
    newcomer(Some(First), NewRule.Wiki(0)).newEditors shouldBe Set("ExampleUser")
    newcomer(Some(early), NewRule.Wiki(0)).newEditors shouldBe empty
    newcomer(Some(early), NewRule.Wiki(1)).newEditors shouldBe Set("ExampleUser")
  }

  it should "take an account without a date for an old one, as the wiki has none of old ones" in {
    for days <- Vector(0, 2) do
      val counted = newcomer(None, NewRule.Wiki(days))
      counted.editors shouldBe Set("ExampleUser")
      counted.newEditors shouldBe empty
      counted.newnessUnknown shouldBe empty
      counted.notes shouldBe empty
  }

  it should "say so of it in the differences" in {
    val of = collected(
      photos = Vector(file("A", "ExampleUser")),
      evidence = known(registered(Commons, "ExampleUser", None))
        .copy(global = Map("ExampleUser" -> Some(Inside))),
      activity = Example.activity(Photos)
    )
    count(of, newBy(NewRule.Wiki(0), NewRule.Global(0))).differences.map(_.detail) shouldBe
      Vector("registered on an unknown date, so long ago; unified account registered 2025-03-15")
  }

  it should "not know one whose unified account has no date" in {
    val counted = newcomer(None, NewRule.Global(0))
    counted.newEditors shouldBe empty
    counted.newnessUnknown shouldBe Set("ExampleUser")
    counted.notes shouldBe Vector(Note.NewnessUnknown(1))
  }

  it should "go by the earliest registration on the activity's wikis" in {
    def on(photos: Option[Instant], pages: Option[Instant]) =
      count(
        collected(
          Vector(created(1, "ExampleUser")),
          Vector(file("A", "ExampleUser")),
          evidence = known(
            registered(Commons, "ExampleUser", photos),
            registered(Wikipedia, "ExampleUser", pages)
          )
        )
      )
    on(Some(Inside), Some(Before)).newEditors shouldBe empty
    on(Some(Inside), Some(First)).newEditors shouldBe Set("ExampleUser")
    on(Some(Inside), None).newEditors shouldBe empty
    on(Some(Inside), None).notes shouldBe empty
    on(Some(Before), None).notes shouldBe empty
  }

  it should "leave the wiki of a sign-up page out of it" in {
    val counted = count(
      collected(
        photos = Vector(file("A", "ExampleUser")),
        evidence = known(registered(Commons, "ExampleUser", Some(Inside))),
        activity = Example.activity(Photos, Wikipedia -> Reading.PeoplePage("Example"))
      )
    )
    counted.newEditors shouldBe Set("ExampleUser")
  }

  it should "go by the unified account or the edits before when set so" in {
    val evidence = Known.copy(
      global = Map("ExampleUser" -> Some(First), "OtherUser" -> Some(Before), "ThirdUser" -> None),
      editedBefore = Map(
        ("ExampleUser", 0) -> Some(true),
        ("OtherUser", 0) -> Some(false),
        ("ThirdUser", 0) -> None,
        ("OtherUser", 7) -> Some(true)
      )
    )
    val of = collected(photos = Everyone.map(name => file(name, name)), evidence = evidence)
    count(of, newBy(NewRule.Global(0))).newEditors shouldBe Set("ExampleUser")
    count(of, newBy(NewRule.Global(0))).notes shouldBe Vector(Note.NewnessUnknown(1))
    count(of, newBy(NewRule.NoEditsBefore(0))).newEditors shouldBe Set("OtherUser")
    count(of, newBy(NewRule.NoEditsBefore(0))).notes shouldBe Vector(Note.NewnessUnknown(1))
    count(of, newBy(NewRule.NoEditsBefore(7))).newEditors shouldBe empty
  }

  it should "never take an account the wikis do not know, and tell it" in {
    val evidence = Known.copy(
      global = Map("Unknown" -> None),
      editedBefore = Map(("Unknown", 0) -> Some(false))
    )
    val of = collected(photos = Vector(file("A", "Unknown")), evidence = evidence)
    for rule <- Vector(NewRule.Wiki(0), NewRule.Global(0), NewRule.NoEditsBefore(0)) do
      val counted = count(of, newBy(rule))
      counted.editors shouldBe Set("Unknown")
      counted.newEditors shouldBe empty
      counted.notes shouldBe Vector(Note.UnknownAccounts(1))
  }

  /** Two uploaders, the second of whom names the first as the author. */
  private val TwoUploaders = collected(photos =
    Vector(file("A", "ExampleUser"), file("B", "OtherUser", Some("User:exampleUser")))
  )

  "The rule photo-person" should "credit the author, and the uploader where there is none" in {
    count(TwoUploaders).editors shouldBe Set("ExampleUser", "OtherUser")
    count(TwoUploaders, photosBy(PhotoPerson.Author)).editors shouldBe Set("ExampleUser")
  }

  "A value compared" should "be counted beside, with each account that differs" in {
    val counted = count(TwoUploaders, photosBy(PhotoPerson.Uploader, PhotoPerson.Author))
    counted.editors shouldBe Set("ExampleUser", "OtherUser")
    counted.comparisons shouldBe
      Vector(Comparison(RuleName.PhotoPerson, "uploader", "author", 2, 1))
    counted.differences shouldBe Vector(
      Difference(
        "contest",
        RuleName.PhotoPerson,
        "OtherUser",
        "uploader",
        "author",
        byValue = true,
        byCompare = false,
        "File:B.jpg"
      )
    )
  }

  it should "name ten files at most, and how many more" in {
    def detail(files: Int) =
      val photos = Vector.tabulate(files)(at => file(at.toString, "OtherUser", Some("ExampleUser")))
      val counted =
        count(collected(photos = photos), photosBy(PhotoPerson.Author, PhotoPerson.Uploader))
      counted.differences.map(found => found.account -> found.detail).toMap
    val ten = Vector.tabulate(10)(at => s"File:$at.jpg").mkString("; ")
    detail(10) shouldBe Map("ExampleUser" -> ten, "OtherUser" -> ten)
    detail(13)("OtherUser") shouldBe s"$ten; and 3 more"
  }

  it should "compare the activity's people, so that a creator differs by no rule" in {
    val counted = count(
      collected(
        Vector(
          created(1, "ExampleUser"),
          improved(2, edit("ExampleUser", 60), edit("OtherUser", 60), edit("ThirdUser", 200))
        )
      ),
      improving(ImprovedRule.Added(100), ImprovedRule.Added(50), ImprovedRule.Net(100))
    )
    counted.comparisons shouldBe Vector(
      Comparison(RuleName.Improved, "added:100", "added:50", 2, 3),
      Comparison(RuleName.Improved, "added:100", "net:100", 2, 2)
    )
    counted.differences.map(found => (found.account, found.byCompare, found.detail)) shouldBe
      Vector(("OtherUser", true, "Example 2"))
  }

  it should "give the dates for who is new" in {
    val counted = count(
      collected(
        photos = Vector(file("A", "ExampleUser"), file("B", "OtherUser")),
        evidence = known(registered(Commons, "ExampleUser", Some(First))).copy(
          global = Map("ExampleUser" -> Some(Before), "OtherUser" -> None),
          editedBefore = Map(("ExampleUser", 30) -> Some(true), ("OtherUser", 30) -> Some(true))
        ),
        activity = Example.activity(Photos)
      ),
      newBy(NewRule.Wiki(0), NewRule.Global(0), NewRule.NoEditsBefore(30))
    )
    counted.comparisons.map(_.byValue) shouldBe Vector(1, 1)
    counted.comparisons.map(_.byCompare) shouldBe Vector(0, 0)
    counted.differences.map(_.detail) shouldBe Vector(
      "registered 2025-03-10; unified account registered 2024-06-01",
      "registered 2025-03-10; edited before 2025-02-08"
    )
  }

  it should "say that the edits before are not known" in {
    val counted = count(
      collected(
        photos = Vector(file("A", "ExampleUser")),
        evidence = known(registered(Commons, "ExampleUser", Some(First))).copy(
          editedBefore = Map(("ExampleUser", 0) -> None)
        ),
        activity = Example.activity(Photos)
      ),
      newBy(NewRule.Wiki(0), NewRule.NoEditsBefore(0))
    )
    counted.differences.map(_.detail) shouldBe
      Vector("registered 2025-03-10; not known whether edited before 2025-03-10")
  }

  it should "still be a difference once a person has decided" in {
    val counted = count(
      TwoUploaders,
      photosBy(PhotoPerson.Uploader, PhotoPerson.Author),
      Vector(decision(RuleName.PhotoPerson, "OtherUser", Verdict.LeaveOut))
    )
    counted.editors shouldBe Set("ExampleUser")
    counted.comparisons.map(_.byValue) shouldBe Vector(2)
    counted.differences.map(_.account) shouldBe Vector("OtherUser")
  }

  /** One new uploader and one of long ago. */
  private val OneNew = collected(
    photos = Vector(file("A", "ExampleUser"), file("B", "OtherUser")),
    evidence = known(registered(Commons, "ExampleUser", Some(Inside))),
    activity = Example.activity(Photos)
  )

  "A decision" should "leave an account out" in {
    val out = count(
      OneNew,
      decisions = Vector(decision(RuleName.PhotoPerson, "user:exampleUser", Verdict.LeaveOut))
    )
    out.editors shouldBe Set("OtherUser")
    out.newEditors shouldBe empty
    out.decisionsApplied shouldBe 1

    val notNew = count(
      OneNew,
      decisions = Vector(decision(RuleName.New, "ExampleUser", Verdict.LeaveOut))
    )
    notNew.editors should have size 2
    notNew.newEditors shouldBe empty
    notNew.decisionsApplied shouldBe 1
  }

  it should "leave out only what its rule gives" in {
    val counted = count(
      collected(
        Vector(improved(1, edit("ExampleUser", 5000))),
        Vector(file("A", "ExampleUser"), file("B", "OtherUser"))
      ),
      decisions = Vector(
        decision(RuleName.PhotoPerson, "ExampleUser", Verdict.LeaveOut),
        decision(RuleName.PhotoPerson, "OtherUser", Verdict.LeaveOut)
      )
    )
    counted.editors shouldBe Set("ExampleUser")
    // ExampleUser stays an editor by the article, so only the other decision moved a figure.
    counted.decisionsApplied shouldBe 1
    counted.decisionsIdle shouldBe 1
  }

  /** How many of the decisions on ExampleUser moved a figure, and how many did not. */
  private def moved(
      articles: Vector[Article],
      photos: Vector[FileFacts],
      rules: RuleSet,
      decided: (RuleName, Verdict)*
  ): (Int, Int) =
    val decisions = decided.toVector.map((rule, says) => decision(rule, "ExampleUser", says))
    val counted = count(collected(articles, photos), rules, decisions)
    (counted.decisionsApplied, counted.decisionsIdle)

  it should "change nothing where the account is an editor by another work all the same" in {
    val improves = improved(1, edit("ExampleUser", 5000))
    val leftOut = RuleName.Improved -> Verdict.LeaveOut
    val none = Vector.empty[FileFacts]
    moved(Vector(improves, created(2, "ExampleUser")), none, RuleSet.BuiltIn, leftOut) shouldBe
      (0, 1)
    moved(Vector(improves), Vector(file("A", "ExampleUser")), RuleSet.BuiltIn, leftOut) shouldBe
      (0, 1)
    moved(Vector(improves), none, RuleSet.BuiltIn, leftOut) shouldBe (1, 0)
  }

  it should "be applied where two of them move a figure together" in {
    val articles = Vector(improved(1, edit("ExampleUser", 5000)))
    val photos = Vector(file("A", "ExampleUser"))
    val rules = Vector(RuleName.Improved, RuleName.PhotoPerson)
    moved(articles, photos, RuleSet.BuiltIn, rules.map(_ -> Verdict.LeaveOut)*) shouldBe (2, 0)
    moved(Vector.empty, Vector.empty, RuleSet.BuiltIn, rules.map(_ -> Verdict.Count)*) shouldBe
      (2, 0)
    // One brings back whom the other took out, who would be an editor without that other too.
    moved(
      articles,
      Vector.empty,
      RuleSet.BuiltIn,
      RuleName.Improved -> Verdict.LeaveOut,
      RuleName.PhotoPerson -> Verdict.Count
    ) shouldBe (1, 1)
  }

  it should "be applied where it moves a compared figure of another rule alone" in {
    val articles = Vector(improved(1, edit("ExampleUser", 5000)))
    val photos = Vector(file("A", "ExampleUser", Some("OtherUser")))
    val leftOut = RuleName.Improved -> Verdict.LeaveOut
    // By the uploader the account is an editor still; by the author it was one by the article only.
    val byAuthor = photosBy(PhotoPerson.Uploader, PhotoPerson.Author)
    moved(articles, photos, byAuthor, leftOut) shouldBe (1, 0)
    moved(articles, photos, RuleSet.BuiltIn, leftOut) shouldBe (0, 1)
    moved(articles :+ created(2, "ExampleUser"), photos, byAuthor, leftOut) shouldBe (0, 1)
  }

  it should "count an account that no value finds" in {
    val counted = count(
      OneNew.copy(evidence =
        known(registered(Commons, "ThirdUser", Some(Inside))) // new, once an editor
      ),
      decisions = Vector(decision(RuleName.Improved, "ThirdUser", Verdict.Count))
    )
    counted.editors should contain("ThirdUser")
    counted.newEditors shouldBe Set("ThirdUser")
    counted.decisionsApplied shouldBe 1
  }

  it should "make an editor new, and nobody else" in {
    val counted = count(
      OneNew,
      decisions = Vector(
        decision(RuleName.New, "OtherUser", Verdict.Count),
        decision(RuleName.New, "ThirdUser", Verdict.Count)
      )
    )
    counted.editors shouldBe Set("ExampleUser", "OtherUser")
    counted.newEditors shouldBe Set("ExampleUser", "OtherUser")
    counted.decisionsApplied shouldBe 1
  }

  it should "change nothing without a verdict, for another activity, or where the rule agrees" in {
    val counted = count(
      OneNew,
      decisions = Vector(
        Decision("contest", RuleName.PhotoPerson, "ExampleUser", None, "ask"),
        decision(RuleName.PhotoPerson, "OtherUser", Verdict.LeaveOut).copy(activity = "marathon"),
        decision(RuleName.PhotoPerson, "OtherUser", Verdict.Count)
      )
    )
    counted.editors shouldBe Set("ExampleUser", "OtherUser")
    counted.decisionsApplied shouldBe 0
  }

  "Who is no person" should "be left out everywhere, also when counted by hand" in {
    val counted = count(
      collected(
        Vector(created(1, "ExampleBot"), improved(2, edit("ExampleBot", 9000))),
        Vector(file("A", "ExampleBot"), file("B", "ExampleUser", Some("ExampleBot"))),
        Set("ExampleBot", "OtherUser"),
        Known.copy(notPeople = Set("ExampleBot"))
      ),
      photosBy(PhotoPerson.Uploader, PhotoPerson.Author),
      Vector(decision(RuleName.Improved, "ExampleBot", Verdict.Count))
    )
    counted.editors shouldBe Set("ExampleUser")
    counted.signedUp shouldBe Set("OtherUser")
    counted.differences.map(_.account) shouldBe Vector("ExampleUser")
    counted.decisionsApplied shouldBe 0
  }

  private val Named = Set("ExampleUser")
  private val NamedReading =
    Reading.Accounts(Path.of("results.txt"), Named.toVector, PeopleAs.Editors)
  private val NamedRow = Wikipedia -> NamedReading

  "An editor named by the register" should "be one without any work and whatever improved says" in {
    val of = collected(Vector(improved(1, edit("ExampleUser", 1))), named = Named)
    val counted = count(of, improving(ImprovedRule.Added(1000), ImprovedRule.Edits(1)))
    counted.editors shouldBe Named
    counted.comparisons.map(by => by.byValue -> by.byCompare) shouldBe Vector(1 -> 1)
    counted.differences shouldBe empty

    val alone = count(collected(named = Named, activity = Example.activity(NamedRow)))
    val people = Vector(Metric.Participants, Metric.Editors, Metric.NewEditors)
    people.map(alone.value) shouldBe Vector(Some(1), Some(1), Some(0))
    alone.value(Metric.ReturningEditors) shouldBe Some(1)
    alone.value(Metric.NonEditors) shouldBe None
  }

  it should "be counted once, also with works of their own or where they signed up too" in {
    val of = collected(
      Vector(created(1, "ExampleUser")),
      signedUp = Set("ExampleUser", "OtherUser"),
      named = Named
    )
    val counted = count(of)
    counted.people shouldBe People(1, 0, 1)
    counted.notes shouldBe Vector(Note.NamedEditors(1), Note.SignedUpOnly(1))
  }

  it should "be left out by no decision, and be new by one" in {
    val of = collected(named = Named)
    for rule <- Vector(RuleName.Improved, RuleName.PhotoPerson) do
      val counted = count(of, decisions = Vector(decision(rule, "ExampleUser", Verdict.LeaveOut)))
      counted.editors shouldBe Named
      counted.decisionsIdle shouldBe 1
    val fresh = Vector(decision(RuleName.New, "ExampleUser", Verdict.Count))
    count(of, decisions = fresh).newEditors shouldBe Named
  }

  it should "not be known as new or not where no wiki was asked, which is told" in {
    val nowhere = Example.activity("" -> NamedReading)
    val evidence =
      Evidence(Map.empty, Map("ExampleUser" -> Some(Inside)), Map.empty, Set.empty, Set.empty)
    for rule <- Vector(NewRule.Wiki(0), NewRule.Global(0)) do
      val counted =
        count(collected(named = Named, evidence = evidence, activity = nowhere), newBy(rule))
      counted.newEditors shouldBe empty
      counted.notes shouldBe Vector(Note.NewnessUnknown(1), Note.NamedEditors(1))
  }

  it should "be told without an edit when none of the wikis that name them has one" in {
    def on(standing: Int, deleted: Int = 0) = Some(EditedPages(standing, deleted))
    val edits = NamedEdits(
      Map(
        "Nowhere" -> Vector(Wikipedia -> on(0), Quotes -> on(0)),
        "Elsewhere" -> Vector(Wikipedia -> on(0, 3), Quotes -> on(2)),
        "Edited" -> Vector(Wikipedia -> on(1), Commons -> None),
        "Unsure" -> Vector(Wikipedia -> on(0), Commons -> None),
        "Unsure too" -> Vector(Wikipedia -> on(0, 1), Commons -> None),
        "Deleted" -> Vector(Wikipedia -> on(0, 1), Quotes -> on(0)),
        "ExampleBot" -> Vector(Wikipedia -> on(0)),
        "OtherBot" -> Vector(Wikipedia -> on(0, 1))
      )
    )
    val evidence = Known.copy(notPeople = Set("ExampleBot", "OtherBot"))
    val of = collected(named = edits.pages.keySet, namedEdits = edits, evidence = evidence)
    val counted = count(of)
    counted.editors shouldBe edits.pages.keySet -- evidence.notPeople
    counted.notes.filterNot(_.isInstanceOf[Note.UnknownAccounts]) shouldBe Vector(
      Note.NamedEditors(6),
      Note.NamedWithoutEdit(1),
      Note.NamedOnlyDeleted(1),
      Note.NamedUnchecked(2, all = false)
    )
    counted.comparisons shouldBe empty
    counted.differences.map(of => (of.rule, of.account, of.byValue, of.byCompare)) shouldBe
      Vector("Nowhere", "Deleted").map((RuleName.Named, _, true, false))
    for of <- counted.differences do of.detail should include(s"$Wikipedia, $Quotes")
  }

  it should "be added to the editors typed" in {
    val typed = "" -> Reading.Typed(Metric.Editors, 4)
    val counted = count(collected(named = Named, activity = Example.activity(NamedRow, typed)))
    counted.value(Metric.Editors) shouldBe Some(5)
    counted.newUnknown shouldBe 4
  }

  it should "be one account of the year when two activities name them" in {
    val one = collected(named = Named, activity = Example.activity(NamedRow))
    val other = one.copy(activity = one.activity.copy(id = "other"))
    val counts = Vector(one, other).map(count(_))
    val affiliate = Affiliate(Vector.empty, Vector.empty, Vector.empty)
    val year =
      Year.count(counts, affiliate, Incomplete.Nothing, Register(counts.map(_.activity)))
    year.sum.of(Metric.Editors) shouldBe Some(2)
    year.exact.of(Metric.Editors) shouldBe Some(1)
    year.exact.accounts(Metric.Editors) shouldBe Some(1)
  }

  "The values" should "join what was counted with what was typed" in {
    val typed = Example.activity(
      Photos,
      "" -> Reading.Typed(Metric.NonEditors, 30),
      "" -> Reading.Typed(Metric.NonEditors, 5),
      "" -> Reading.Typed(Metric.Editors, 4),
      "" -> Reading.Typed(Metric.NewEditors, 1),
      "" -> Reading.Typed(Metric.Files, 7),
      "" -> Reading.Typed(Metric.Organisers, 2)
    )
    val counted = count(OneNew.copy(activity = typed, signedUp = Set("ExampleUser", "ThirdUser")))
    counted.signedUp shouldBe Set("ExampleUser", "ThirdUser")
    counted.value(Metric.Editors) shouldBe Some(6)
    counted.value(Metric.NewEditors) shouldBe Some(2)
    counted.value(Metric.ReturningEditors) shouldBe Some(4)
    counted.value(Metric.NonEditors) shouldBe Some(36)
    counted.value(Metric.Participants) shouldBe Some(42)
    counted.value(Metric.Files) shouldBe Some(9)
    counted.value(Metric.Organisers) shouldBe Some(2)
    counted.value(Metric.Objects) shouldBe None
  }

  it should "not know what nothing of the activity could give, and tell a 0 that was found" in {
    def valued(readings: (String, Reading)*)(metric: Metric) =
      count(collected().copy(activity = Example.activity(readings*))).value(metric)
    val articles = Metric.PagesCreated("wikipedia")
    val signUp = valued(Example.Wikipedia -> Reading.PeoplePage("Example sign-up"))
    signUp(Metric.NonEditors) shouldBe Some(0)
    signUp(Metric.Participants) shouldBe Some(0)
    for metric <- Vector(Metric.Editors, Metric.NewEditors, Metric.ReturningEditors) do
      signUp(metric) shouldBe None
    signUp(Metric.Files) shouldBe None
    signUp(articles) shouldBe None
    val listed = valued(Example.Wikipedia -> Reading.Category("Example articles", Listed.Created))
    listed(articles) shouldBe Some(0)
    listed(Metric.Editors) shouldBe Some(0)
    listed(Metric.NewEditors) shouldBe Some(0)
    listed(Metric.NonEditors) shouldBe None
    listed(Metric.PagesImproved("wikipedia")) shouldBe None
  }

  it should "not know the new of the editors typed without them, also beside counted ones" in {
    def typing(readings: Reading*) =
      count(OneNew.copy(activity = Example.activity(Photos +: readings.map("" -> _)*)))
    val counted = typing(Reading.Typed(Metric.Editors, 4), Reading.Typed(Metric.Editors, 1))
    counted.newEditors should have size 1
    counted.value(Metric.Editors) shouldBe Some(7)
    counted.value(Metric.NewEditors) shouldBe None
    counted.value(Metric.ReturningEditors) shouldBe None
    counted.value(Metric.Participants) shouldBe Some(7)
    counted.newUnknown shouldBe 5

    val none = typing(Reading.Typed(Metric.Editors, 0))
    none.value(Metric.NewEditors) shouldBe Some(1)
    none.newUnknown shouldBe 0
    val said = typing(Reading.Typed(Metric.Editors, 4), Reading.Typed(Metric.NewEditors, 0))
    said.value(Metric.NewEditors) shouldBe Some(1)
    said.value(Metric.ReturningEditors) shouldBe Some(5)
    said.newUnknown shouldBe 0
  }

  it should "count pages for each project" in {
    val quote = Article(
      Quotes,
      facts(1, "Example", "ExampleUser", Inside),
      created = true,
      Vector.empty
    )
    val counted = count(
      collected(
        Vector(created(1, "ExampleUser"), quote, improved(2)),
        activity = Example.activity(Pages, Quotations)
      )
    )
    counted.created should have size 2
    counted.value(Metric.PagesCreated("wikipedia")) shouldBe Some(1)
    counted.value(Metric.PagesCreated("wikiquote")) shouldBe Some(1)
    counted.value(Metric.PagesImproved("wikipedia")) shouldBe Some(1)
  }

  "A page's project" should "be the wiki's, by its own name for a wiki of all languages" in {
    val id = facts(1, "", "", Inside).page.id
    PageKey("xx.wikipedia", id).project shouldBe "wikipedia"
    PageKey("commons.wikimedia", id).project shouldBe "commons"
    PageKey("www.wikidata", id).project shouldBe "wikidata"
  }

  "The notes" should "say who only signed up, where there are pages or files too" in {
    val signedUp = Set("ExampleUser", "OtherUser", "ThirdUser")
    count(collected(Vector(created(1, "ExampleUser")), signedUp = signedUp)).notes shouldBe
      Vector(Note.SignedUpOnly(2))
    count(collected(signedUp = signedUp)).notes shouldBe empty
  }

  it should "follow those of the collection" in {
    val counted = count(
      collected(Vector(created(1, "Unknown")), notes = Vector(Note.Bots(2)))
    )
    counted.notes shouldBe Vector(Note.Bots(2), Note.UnknownAccounts(1))
  }

  it should "call nobody unknown where there was no wiki to ask" in {
    val counted = count(
      collected(
        signedUp = Set("Unknown"),
        activity =
          Example.activity("" -> Reading.Accounts(Path.of("guests.txt"), Vector("Unknown")))
      )
    )
    counted.notes shouldBe empty
  }
