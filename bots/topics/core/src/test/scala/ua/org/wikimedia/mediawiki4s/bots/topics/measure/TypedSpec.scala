package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Concept, Mark, Percent}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Property.*
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Property, Scope, StatementSource, Wanted}
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class TypedSpec extends AnyFlatSpec with Matchers:

  private val Chemistry = 1L
  private val Physics = 2L
  private val Birds = 3L

  // Items from 10 are concepts, from 100 articles.
  private val Organic = 10L
  private val Alchemy = 11L
  private val Substance = 12L
  private val Chemist = 13L
  private val OrganicChemist = 14L
  private val Assayer = 15L
  private val Physicist = 20L
  private val Thing = 21L
  private val Stone = 22L
  private val Matter = 23L
  private val Unknown = 30L

  private val names = Map(
    Chemistry -> "chemistry",
    Physics -> "physics",
    Organic -> "organic chemistry",
    Alchemy -> "alchemy",
    Substance -> "substance",
    Chemist -> "chemist",
    OrganicChemist -> "organic chemist",
    Assayer -> "assayer",
    Physicist -> "physicist",
    Thing -> "thing",
    Stone -> "stone",
    Matter -> "matter"
  )

  private def name(item: ItemId): String = names.getOrElse(item.value, item.text)

  private val chains = Vector(
    MadeStatement(SubclassOf, Organic, Chemistry),
    MadeStatement(FacetOf, Alchemy, Chemistry),
    MadeStatement(PartOf, Substance, Chemistry),
    MadeStatement(FieldOfOccupation, Chemist, Chemistry),
    MadeStatement(FieldOfOccupation, OrganicChemist, Organic),
    MadeStatement(SubclassOf, Assayer, Chemist),
    MadeStatement(FieldOfOccupation, Physicist, Physics),
    MadeStatement(PartOf, Thing, Physics),
    MadeStatement(SubclassOf, Stone, Thing)
  )

  private val statements = Vector(
    MadeStatement(Occupation, 100, Chemist),
    MadeStatement(Occupation, 101, OrganicChemist),
    MadeStatement(InstanceOf, 102, Substance),
    MadeStatement(MainSubject, 103, Alchemy),
    MadeStatement(FieldOfWork, 104, Chemistry),
    MadeStatement(Genre, 105, Organic),
    MadeStatement(Sport, 106, Assayer),
    MadeStatement(SubclassOf, 107, Organic),
    MadeStatement(PartOf, 108, Alchemy),
    MadeStatement(FacetOf, 109, Substance),
    MadeStatement(StudiedBy, 110, Chemistry),
    // Studied by a part of the topic says nothing, nor does what nobody knows.
    MadeStatement(StudiedBy, 111, Organic),
    MadeStatement(InstanceOf, 112, Unknown),
    MadeStatement(Occupation, 113, Physicist),
    MadeStatement(Occupation, 114, Physicist),
    MadeStatement(Occupation, 114, Chemist),
    MadeStatement(InstanceOf, 115, Stone)
  )

  private val wiki = MadeSubjects(
    Vector("Chemistry" -> Some(Chemistry), "Physics" -> Some(Physics), "Birds" -> Some(Birds)),
    // The last ones are articles about concepts, and one without a statement.
    (100L to 115L).toVector ++ Vector(Organic, Chemistry, Thing, 116L),
    chains ++ statements,
    Set.empty
  )

  private val typed = wiki.typed(Vector.empty, Vector.empty)
  private val ofChemistry = 0
  private val ofPhysics = 1
  private val ofBirds = 2

  private def why(from: Typed, topic: Int, item: Long): String =
    from.said(topic, wiki.article(item)) match
      case Said.In(reason)     => reason.text(name)
      case Said.Out(other, by) => s"out by ${other.value.toString}: ${by.text(name)}"
      case Said.Silent         => "silent"

  "An article" should "be in a topic by each kind of statement, with the chain as the reason" in {
    wiki.items(typed.in(ofChemistry)) shouldBe
      (100L to 110L).toVector ++ Vector(114L, Organic, Chemistry)
    Vector(100L, 101L, 102L, 103L, 104L, 105L, 106L, 107L, 108L, 109L, 110L, Organic, Chemistry)
      .map(why(typed, ofChemistry, _)) shouldBe Vector(
      "occupation: chemist, works in chemistry",
      "occupation: organic chemist, works in organic chemistry, kind of chemistry",
      "class: substance, part of chemistry",
      "main subject: alchemy, facet of chemistry",
      "field of work: chemistry",
      "genre: organic chemistry, kind of chemistry",
      "sport: assayer, kind of chemist, works in chemistry",
      "kind of: organic chemistry, kind of chemistry",
      "part of: alchemy, facet of chemistry",
      "facet of: substance, part of chemistry",
      "studied by: chemistry",
      "kind of: chemistry",
      "itself: chemistry"
    )
  }

  it should "be silent without a statement that leads anywhere" in {
    Vector(111L, 112L, 116L).map(why(typed, ofChemistry, _)).distinct shouldBe Vector("silent")
    Vector(111L, 112L, 116L).map(why(typed, ofBirds, _)).distinct shouldBe Vector("silent")
  }

  it should "be out of a topic only when it is in another subject and not in this one" in {
    wiki.items(typed.out(ofChemistry)) shouldBe Vector(113L, 115L, Thing)
    val physics = wiki.node("Physics").value.toString
    why(
      typed,
      ofChemistry,
      113
    ) shouldBe s"out by $physics: occupation: physicist, works in physics"
    // Both a physicist and a chemist.
    why(typed, ofChemistry, 114) shouldBe "occupation: chemist, works in chemistry"
    why(typed, ofPhysics, 114) shouldBe "occupation: physicist, works in physics"
  }

  it should "not be out of a topic by one that is nested with it or shares with it" in {
    val nested = Vector(
      Mark.Nested(CategoryName("Birds"), CategoryName("Physics"), "made up"),
      Mark.Nested(CategoryName("Physics"), CategoryName("Chemistry"), "made up")
    )
    val inside = wiki.typed(nested, Vector.empty)
    // Birds lie in chemistry by two lines.
    Vector(ofChemistry, ofPhysics, ofBirds).map(inside.out(_).size) shouldBe Vector(0, 0, 0)
    val share = Mark.Share(
      CategoryName("Physics"),
      CategoryName("Chemistry"),
      Percent.parse("5%").get,
      "made up"
    )
    val shared = wiki.typed(Vector(share), Vector.empty)
    shared.out(ofChemistry).size shouldBe 0
    shared.out(ofPhysics).size shouldBe 0
    // Birds share with neither.
    shared.out(ofBirds) shouldBe typed.out(ofBirds)
    typed.out(ofBirds).size should be > 0
  }

  it should "not be out of a local topic, nor out of another by a local one" in {
    val local = wiki.copy(local = Set("Physics")).typed(Vector.empty, Vector.empty)
    local.in(ofPhysics) shouldBe typed.in(ofPhysics)
    local.out(ofPhysics).size shouldBe 0
    local.out(ofChemistry).size shouldBe 0
  }

  "A lock" should "say that nothing below the concept belongs, for any topic" in {
    val lock = Concept.Lock(ItemId(Thing), "made up")
    val locked = wiki.typed(Vector.empty, Vector(lock))
    why(typed, ofPhysics, 115) shouldBe "class: stone, kind of thing, part of physics"
    why(locked, ofPhysics, 115) shouldBe "silent"
    // The concept's own article stays.
    why(locked, ofPhysics, Thing) shouldBe "part of: physics"
    // A line of the topic wins over it.
    val taken = wiki.typed(
      Vector.empty,
      Vector(lock, Concept.In(CategoryName("Physics"), ItemId(Thing), "x"))
    )
    why(taken, ofPhysics, 115) shouldBe
      "class: stone, kind of thing, which concepts.tsv gives to the topic"
  }

  it should "not lock the subject of a topic for that topic" in {
    val locked = wiki.typed(Vector.empty, Vector(Concept.Lock(ItemId(Chemistry), "made up")))
    locked.in(ofChemistry) shouldBe typed.in(ofChemistry)
  }

  "A concept" should "be added to one topic or taken from it" in {
    val lines = Vector(
      Concept.In(CategoryName("Birds"), ItemId(Unknown), "made up"),
      Concept.Out(CategoryName("Physics"), ItemId(Thing), "made up")
    )
    val changed = wiki.typed(Vector.empty, lines)
    wiki.items(changed.in(ofBirds)) shouldBe Vector(112L)
    wiki.items(changed.in(ofPhysics)) shouldBe Vector(113L, 114L)
    // The concept's own article too, though it names the topic.
    why(changed, ofPhysics, Thing) shouldBe "silent"
    changed.in(ofChemistry) shouldBe typed.in(ofChemistry)
  }

  it should "be reached in a loop of classes, which ends" in {
    val loop = Vector(
      MadeStatement(SubclassOf, Organic, Assayer),
      MadeStatement(SubclassOf, Chemistry, Organic),
      MadeStatement(SubclassOf, Thing, Stone)
    )
    val looped = wiki.copy(statements = wiki.statements ++ loop)
    val found = looped.typed(Vector.empty, Vector.empty)
    found.in(ofChemistry) shouldBe typed.in(ofChemistry)
    found.in(ofPhysics) shouldBe typed.in(ofPhysics)
  }

  "The widest concepts" should "be those one step from the topic that bring the most articles" in {
    val widest = typed.widest(ofChemistry, 3)
    widest.map(wide => (wide.concept.value, wide.step.text, wide.articles, wide.alone)) shouldBe
      Vector(
        // 101, 105, 107 and its own article, which names the topic too.
        (Organic, "kind of", 4, 3),
        // 100, 106 and 114.
        (Chemist, "works in", 3, 3),
        // 103 and 108.
        (Alchemy, "facet of", 2, 2)
      )
    val both = wiki.copy(statements = wiki.statements :+ MadeStatement(Genre, 105, Alchemy))
    both.typed(Vector.empty, Vector.empty).widest(ofChemistry, 1).map(_.alone) shouldBe Vector(2)
    // Not one that comes back to the topic through a loop.
    val looped =
      wiki.copy(statements = wiki.statements :+ MadeStatement(SubclassOf, Chemistry, Organic))
    // The topic's own article now names it.
    looped.typed(Vector.empty, Vector.empty).widest(ofChemistry, 3) shouldBe
      widest.updated(0, widest.head.copy(articles = 5))
  }

  they should "have a concept that a longer way reached first, by the one step that joins it" in {
    // Stone is a kind of a kind of physics and a facet of it; the assayer, a kind of it in the same
    // way, works in it.
    val direct = MadeSubjects(
      Vector("Physics" -> Some(Physics)),
      Vector(100L, 101L, 102L),
      Vector(
        MadeStatement(SubclassOf, Matter, Physics),
        MadeStatement(SubclassOf, Stone, Matter),
        MadeStatement(SubclassOf, Assayer, Matter),
        MadeStatement(FacetOf, Stone, Physics),
        MadeStatement(FieldOfOccupation, Assayer, Physics),
        MadeStatement(InstanceOf, 100, Stone),
        MadeStatement(Occupation, 101, Assayer),
        MadeStatement(InstanceOf, 102, Matter)
      ),
      Set.empty
    )
    val judge = direct.typed(Vector.empty, Vector.empty)
    judge.widest(0, 3) shouldBe Vector(
      Wide(ItemId(Matter), Step.KindOf, 3, 1),
      Wide(ItemId(Assayer), Step.WorksIn, 1, 0),
      Wide(ItemId(Stone), Step.FacetOf, 1, 0)
    )
    def reason(item: Long) = judge.said(0, direct.article(item)) match
      case Said.In(why) => why.text(name)
      case other        => other.toString
    Vector(100L, 101L, 102L).map(reason) shouldBe Vector(
      "class: stone, facet of physics",
      "occupation: assayer, works in physics",
      "class: matter, kind of physics"
    )
  }

  they should "not lead an occupation to the topic by a facet of it, which brings none" in {
    // Stone is a kind of a kind of physics and a facet of it: the assayer works in it as the first.
    val direct = MadeSubjects(
      Vector("Physics" -> Some(Physics)),
      Vector(100L, 101L, 102L),
      Vector(
        MadeStatement(SubclassOf, Matter, Physics),
        MadeStatement(SubclassOf, Stone, Matter),
        MadeStatement(FacetOf, Stone, Physics),
        MadeStatement(FieldOfOccupation, Assayer, Stone),
        MadeStatement(SubclassOf, Chemist, Assayer),
        MadeStatement(Occupation, 100, Assayer),
        MadeStatement(Occupation, 101, Chemist),
        MadeStatement(InstanceOf, 102, Stone)
      ),
      Set.empty
    )
    def reason(item: Long) =
      direct.typed(Vector.empty, Vector.empty).said(0, direct.article(item)) match
        case Said.In(why) => why.text(name)
        case other        => other.toString
    Vector(100L, 101L, 102L).map(reason) shouldBe Vector(
      "occupation: assayer, works in stone, kind of matter, kind of physics",
      "occupation: chemist, kind of assayer, works in stone, kind of matter, kind of physics",
      "class: stone, facet of physics"
    )
  }

  they should "have a concept by the first of two steps that join it" in {
    val direct = MadeSubjects(
      Vector("Physics" -> Some(Physics)),
      Vector(100L),
      Vector(
        MadeStatement(SubclassOf, Matter, Physics),
        MadeStatement(SubclassOf, Stone, Matter),
        MadeStatement(FieldOfOccupation, Stone, Physics),
        MadeStatement(FacetOf, Stone, Physics),
        MadeStatement(InstanceOf, 100, Stone)
      ),
      Set.empty
    )
    val judge = direct.typed(Vector.empty, Vector.empty)
    judge.widest(0, 3).map(wide => wide.concept -> wide.step) should
      contain(ItemId(Stone) -> Step.WorksIn)
  }

  they should "count only the articles that are in the topic" in {
    // The article about a concept taken from the topic names organic chemistry.
    val taken = wiki.typed(
      Vector.empty,
      Vector(Concept.Out(CategoryName("Chemistry"), ItemId(107), "made up"))
    )
    val organic = taken.widest(ofChemistry, 3).find(_.concept == ItemId(Organic))
    organic.map(wide => (wide.articles, wide.alone)) shouldBe Some((3, 2))
  }

  "The judge" should "need each set for the items it reads, and take one of every item" in {
    val wanted = StatementSource.forRules("uk.example") ++ StatementSource.forJudging("uk.example")
    val pages = Scope.PagesOf("uk.example")
    def scoped(property: Property, scope: Scope) =
      wanted.map(set => if set.property == property then Wanted(property, scope) else set)
    val book = wiki.book(Vector.empty, Vector.empty)
    // As a topic's file that names "part of" had it fetched.
    val (none, notes) = Typed.of(wiki.facts(scoped(PartOf, pages)), book)
    none shouldBe None
    notes.map(_.text) shouldBe Vector(
      "wikidata: no P361 statements of every item: prepare fetches them"
    )
    val (more, nothing) = Typed.of(wiki.facts(scoped(Occupation, Scope.Whole)), book)
    nothing shouldBe empty
    more.map(_.in(ofChemistry)) shouldBe Some(typed.in(ofChemistry))
    // What the categories' topics are is asked by rules only.
    val articles = wanted.filterNot(_.scope == Scope.TopicsOf("uk.example"))
    val (enough, _) = Typed.of(wiki.facts(articles), book)
    enough should not be None
  }

  it should "say so when a line takes from a topic what it is about" in {
    val out = Concept.Out(CategoryName("Chemistry"), ItemId(Chemistry), "made up")
    val (some, notes) = Typed.of(wiki.facts, wiki.book(Vector.empty, Vector(out)))
    val judge = some.getOrElse(fail("nothing is judged"))
    notes.map(_.text) shouldBe Vector(
      "topic Chemistry: Wikidata says nothing of it: concepts.tsv takes its main topic from it"
    )
    // Neither what chemistry studies nor what names it.
    wiki.items(judge.in(ofChemistry)) shouldBe empty
    val chemists = Concept.In(CategoryName("Chemistry"), ItemId(Chemist), "made up")
    val (both, silent) = Typed.of(wiki.facts, wiki.book(Vector.empty, Vector(out, chemists)))
    silent shouldBe empty
    both.map(judging => wiki.items(judging.in(ofChemistry))) shouldBe Some(Vector(100L, 106L, 114L))
  }

  it should "say which statements it lacks, and which topics have no main topic" in {
    val book = wiki.book(Vector.empty, Vector.empty)
    val (none, notes) = Typed.of(wiki.facts(StatementSource.forRules("uk.example")), book)
    none shouldBe None
    notes.map(_.text) should contain(
      "wikidata: no P361 statements of every item: prepare fetches them"
    )
    notes.map(_.text) should contain(
      "wikidata: no P106 statements of the wiki's pages: prepare fetches them"
    )
    notes should have size Property.Judging.size
    val nameless = MadeSubjects(Vector("Chemistry" -> None), Vector(100L), statements, Set.empty)
    val (some, few) = Typed.of(nameless.facts, nameless.book(Vector.empty, Vector.empty))
    few.map(_.text) shouldBe Vector(
      "topic Chemistry: Wikidata says nothing of it: its category's item has no main topic (P301)"
    )
    some.map(_.in(ofChemistry).size) shouldBe Some(0)
    // A line of concepts.tsv is enough.
    val lined = nameless.book(
      Vector.empty,
      Vector(Concept.In(CategoryName("Chemistry"), ItemId(Chemist), "x"))
    )
    val (judging, silent) = Typed.of(nameless.facts, lined)
    silent shouldBe empty
    judging.map(_.in(ofChemistry).size) shouldBe Some(1)
  }
