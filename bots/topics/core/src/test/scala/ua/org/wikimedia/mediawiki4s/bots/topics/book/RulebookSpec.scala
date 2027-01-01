package ua.org.wikimedia.mediawiki4s.bots.topics.book

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.util.Comparator

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Property
import ua.org.wikimedia.mediawiki4s.bots.topics.project.ProjectName
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{Direction, RuleParser}
import ua.org.wikimedia.mediawiki4s.bots.topics.{SmallCategory, SmallLink, SmallWiki}
import ua.org.wikimedia.mediawiki4s.dumps.categories.RatingNames.{Kind, Level, Weight}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ItemId, LinkId, RatingNames, Ukrainian}
import ua.org.wikimedia.mediawiki4s.record.{Importance, Quality}
import ua.org.wikimedia.mediawiki4s.tables.ReadError
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, PageTitle}

class RulebookSpec extends AnyFlatSpec with Matchers:

  private val Wiki = Vector(
    "wiki\tuk.wikipedia",
    "prefix\tКатегорія",
    "root\tКатегорія:Статті",
    "references\tde.wikipedia\tru.wikipedia",
    "split\tза"
  )

  private val SplitRule = Vector(
    "# follow",
    "# reason: a split holds only parts",
    "?child mediawiki:isInCategory ?parent .",
    "?parent rdfs:label ?p .",
    """FILTER(CONTAINS(?p, " за "))"""
  )

  private val PlaceRule = Vector(
    "# stop",
    "# reason: a place has everything in it",
    "?child mediawiki:isInCategory ?parent .",
    "?child schema:about/wdt:P31 wd:Q27096213 ."
  )

  private val Marks = Vector(
    "# plain facts, one a line",
    "",
    "lock\tКатегорія:Абстрактні поняття\tholds structures of anything",
    "link\tstop\tКатегорія:Час\tКатегорія:Майбутнє\tplanning hangs under it",
    "share\tФізика\tХімія\t15%\tphysical chemistry",
    "nested\tПтахи\tБіологія\tbirds are a part of biology",
    "avoid\tP47\tneighbours share all"
  )

  private val Cossacks = Vector(
    "topic\tКатегорія:Козацтво",
    "except\tplace-stop\tthe places are the topic",
    "except\tАбстрактні_поняття\tits own",
    "link\tfollow\tКозацтво\tФізика\ta made-up link",
    "inside\tP641\tQ718\tplayed by them",
    "outside\tP31\tQ16521\twith subclasses\tno living things",
    "project\tІсторія"
  )

  // A main subject may be a general one too.
  private val Subjects = Vector(
    "general\tФізика",
    "general\tХімія",
    "local\tКатегорія:Козацтво",
    "main\tФізика",
    "main\tБіологія"
  )

  private val Foreign = Vector("Фізика\tМайбутнє")

  private val Concepts = Vector(
    "lock\tQ223557\tanything one can touch",
    "topic\tФізика\tin\tQ483247\twhat physics studies",
    "topic\tКатегорія:Фізика\tout\tQ11023\tengineering is no physics"
  )

  private val Ratings = Vector(
    "project\tпроєкту",
    "kind\tВибрана стаття\tВибрані статті",
    "kind\t-\tСтатті",
    "level\tI\tI рівня",
    "level\t-\tневідомого рівня",
    "kind\tСписок\tСписки",
    "importance\tвисока\tвисокої важливості",
    "importance\t-\tневідомої важливості"
  )

  private val Full: Map[String, Vector[String]] = Map(
    "wiki.tsv" -> Wiki,
    "rules/split-follow.rq" -> SplitRule,
    "rules/place-stop.rq" -> PlaceRule,
    "marks.tsv" -> Marks,
    "topics/kozatstvo.tsv" -> Cossacks,
    "subjects.tsv" -> Subjects,
    "foreign.tsv" -> Foreign,
    "concepts.tsv" -> Concepts
  )

  private def put(folder: Path, name: String, text: String): Unit =
    val file = folder.resolve(name)
    Files.createDirectories(file.getParent)
    Files.write(file, text.getBytes(UTF_8)): Unit

  private def write(folder: Path, files: Map[String, Vector[String]]): Unit =
    files.foreach((name, lines) => put(folder, name, lines.map(_ + "\n").mkString))

  /** What `use` makes of a new folder, which is removed after. */
  private def inFolder[A](use: Path => A): A =
    val root = Files.createTempDirectory("rulebook-spec")
    try use(root)
    finally
      Using.resource(Files.walk(root)) { paths =>
        paths.sorted(Comparator.reverseOrder[Path]).forEach(Files.delete(_))
      }

  private def read(files: Map[String, Vector[String]]): Either[Vector[ReadError], Rulebook] =
    inFolder { folder =>
      write(folder, files)
      Rulebook.read(folder).left.map(_.toList.toVector)
    }

  private def book(files: Map[String, Vector[String]]): Rulebook =
    read(files).fold(errors => fail(errors.map(_.text).mkString("\n")), identity)

  private def errors(files: Map[String, Vector[String]]): Vector[String] =
    read(files).fold(_.map(_.text), _ => fail("the rulebook was read"))

  "The root" should "keep its first letter on a Wiktionary, as every category does" in {
    def root(wiki: String): String =
      val lines = Vector(s"root\tКатегорія:час", "prefix\tКатегорія", "references\tde.wikipedia")
      book(Map("wiki.tsv" -> (lines :+ s"wiki\t$wiki"))).wiki.root.value
    root("uk.wiktionary") shouldBe "час"
    root("uk.wikipedia") shouldBe "Час"
  }

  "A book with another entry" should "hold one mark of a pair of categories, in any order" in {
    val percent = Percent.parse("30%").get
    val pairs = Vector(
      Mark.Share(CategoryName("Фізика"), CategoryName("Хімія"), percent, "made up"),
      Mark.Share(CategoryName("Хімія"), CategoryName("Фізика"), percent, "made up"),
      Mark.Nested(CategoryName("Фізика"), CategoryName("Хімія"), "made up"),
      Mark.Nested(CategoryName("Хімія"), CategoryName("Фізика"), "made up")
    )
    val made = book(
      Full - "topics/kozatstvo.tsv" - "subjects.tsv" - "foreign.tsv" -
        "concepts.tsv"
    )
    for
      first <- pairs
      second <- pairs
    do
      val both = made.withEntry(Entry.OfMark(first)).withEntry(Entry.OfMark(second))
      both.marks.filter(pairs.contains) shouldBe Vector(second)
      both.marks should have size made.marks.size
      // The reader takes it.
      val lines = both.marks.map(_.line)
      book(Map("wiki.tsv" -> Wiki, "marks.tsv" -> lines)).marks shouldBe both.marks
  }

  private def version(prepare: Path => Unit): String =
    inFolder { folder =>
      write(folder, Full)
      prepare(folder)
      Rulebook.read(folder).fold(e => fail(e.toString), _.version)
    }

  "A rulebook" should "read every kind of line" in {
    val read = book(Full)
    read.wiki shouldBe WikiFile(
      "uk.wikipedia",
      "Категорія",
      CategoryName("Статті"),
      Vector("de.wikipedia", "ru.wikipedia"),
      Some("за")
    )
    read.rules.map(_.name) shouldBe Vector("place-stop", "split-follow")
    read.marks shouldBe Vector(
      Mark.Lock(CategoryName("Абстрактні поняття"), "holds structures of anything"),
      Mark.Link(
        Direction.Stop,
        CategoryName("Час"),
        CategoryName("Майбутнє"),
        "planning hangs under it"
      ),
      Mark.Share(
        CategoryName("Фізика"),
        CategoryName("Хімія"),
        Percent.parse("15%").get,
        "physical chemistry"
      ),
      Mark.Nested(CategoryName("Птахи"), CategoryName("Біологія"), "birds are a part of biology"),
      Mark.Avoid("P47", "neighbours share all")
    )
    read.concepts shouldBe Vector(
      Concept.Lock(ItemId(223557), "anything one can touch"),
      Concept.In(CategoryName("Фізика"), ItemId(483247), "what physics studies"),
      Concept.Out(CategoryName("Фізика"), ItemId(11023), "engineering is no physics")
    )
    read.topics shouldBe Vector(
      TopicFile(
        CategoryName("Козацтво"),
        Vector(
          Except(Excepted.OfRule("place-stop"), "the places are the topic"),
          Except(Excepted.OfLock(CategoryName("Абстрактні_поняття")), "its own")
        ),
        Vector(Statement(Property.parse("P641").get, ItemId(718), false, "played by them")),
        Vector(Statement(Property.InstanceOf, ItemId(16521), true, "no living things")),
        Vector(
          Mark.Link(
            Direction.Follow,
            CategoryName("Козацтво"),
            CategoryName("Фізика"),
            "a made-up link"
          )
        ),
        Some(OwnProject.Named("Історія")),
        None
      )
    )
    read.subjects shouldBe Vector("Фізика", "Хімія", "Козацтво").map(CategoryName(_))
    read.main shouldBe Vector("Фізика", "Біологія").map(CategoryName(_))
    read.local shouldBe Set(CategoryName("Козацтво"))
    read.foreign shouldBe Vector(ForeignPair(CategoryName("Фізика"), CategoryName("Майбутнє")))
  }

  it should "take the word of a split as a title keeps it, and do without one" in {
    def split(lines: Vector[String]) = book(Map("wiki.tsv" -> lines)).wiki.split
    split(Wiki.updated(4, "split\t по роках ")) shouldBe Some("по роках")
    split(Wiki.take(4)) shouldBe None
    errors(Map("wiki.tsv" -> (Wiki :+ "split\tза"))) shouldBe
      Vector("wiki.tsv:6: a second split line")
    errors(Map("wiki.tsv" -> Wiki.updated(4, "split"))) shouldBe
      Vector("wiki.tsv:5: a line is: split, its value")
  }

  it should "take the forms of a category as one" in {
    val wiki = book(Map("wiki.tsv" -> Wiki)).wiki
    Vector(
      "Категорія:Час життя",
      "Category:Час_життя",
      "Час життя",
      " категорія: Час  життя "
    ).map(wiki.category).distinct shouldBe Vector(Some(CategoryName("Час життя")))
    wiki.category("час") shouldBe Some(CategoryName("Час"))
    wiki.category("Категорія:час") shouldBe Some(CategoryName("Час"))
    wiki.category("ßa") shouldBe Some(CategoryName("ßa"))
    wiki.category("2001: odyssey") shouldBe Some(CategoryName("2001: odyssey"))
    wiki.category("") shouldBe None
    wiki.category("Категорія:") shouldBe None
  }

  it should "keep the first letter's case on a Wiktionary" in {
    val wiki = book(Map("wiki.tsv" -> Wiki.updated(0, "wiki\tuk.wiktionary"))).wiki
    wiki.category("Категорія:час") shouldBe Some(CategoryName("час"))
  }

  it should "read an article's title with every word before a colon a part of it" in {
    val wiki = book(Map("wiki.tsv" -> Wiki)).wiki
    wiki.article(" час  життя") shouldBe Some(PageTitle("Час життя"))
    wiki.article("Категорія:Час") shouldBe Some(PageTitle("Категорія:Час"))
    wiki.article(" ") shouldBe None
  }

  it should "read a category as the wiki would" in {
    val wiki = book(Map("wiki.tsv" -> Wiki)).wiki
    Vector(
      "Час\u00a0життя",
      "\u200eЧас життя\u200f",
      "Категорія : Час __ життя",
      "Category\u00a0: Час_ життя"
    ).map(wiki.category).distinct shouldBe Vector(Some(CategoryName("Час життя")))
    wiki.category("Краи\u0306") shouldBe Some(CategoryName("Край"))
    wiki.category("\u200e") shouldBe None
  }

  it should "give the errors of a topic's file whose first line is wrong" in {
    val links = Vector("link\tstop\tА\tБ\tx", "link\tstop\tА\tБ\ty")
    errors(
      Map(
        "wiki.tsv" -> Wiki,
        "topics/bad.tsv" -> (Vector("topic\tА\tБ", "except\tnone\tx") ++ links),
        "topics/untitled.tsv" -> Vector("inside\tX31\tQ5\tx", "topic\tФізика", "guess\tx")
      )
    ) shouldBe Vector(
      "topics/bad.tsv:1: a line is: topic, category",
      "topics/bad.tsv:2: none names no rule and no lock",
      "topics/bad.tsv:4: a second link from А to Б, the first at line 3",
      "topics/untitled.tsv:1: the first line is: topic, category",
      "topics/untitled.tsv:1: X31 is not a property",
      "topics/untitled.tsv:3: unknown word guess"
    )
  }

  it should "find an avoided property where the rule uses it, however it is written" in {
    val direct = "<http://www.wikidata.org/prop/direct/P31>"
    val start = Vector("# stop", "# reason: x", "?child mediawiki:isInCategory ?parent .")
    errors(
      Map(
        "wiki.tsv" -> Wiki,
        "marks.tsv" -> Vector("avoid\tP31\tpoor data"),
        "rules/iri.rq" -> (start ++ Vector(
          "# wdt:P31 in a comment",
          "?child rdfs:label ?c . FILTER(CONTAINS(?c, 'wdt:P31'))",
          s"?child schema:about/$direct ?x ."
        )),
        "rules/prefixed.rq" -> (start :+ "?child schema:about/wdt:P31 ?x . # wdt:P31")
      )
    ) shouldBe Vector(
      "rules/iri.rq:6: P31 is avoided: poor data",
      "rules/prefixed.rq:4: P31 is avoided: poor data"
    )
  }

  it should "give one error for one bad line that others name" in {
    errors(
      Map(
        "wiki.tsv" -> Wiki,
        "marks.tsv" -> Vector("lock\tЧас"),
        "topics/a.tsv" -> Vector("topic\tФізика", "except\tЧас\tx"),
        "subjects.tsv" -> Vector("both\tФізика", "general\tХімія\textra"),
        "foreign.tsv" -> Vector("Фізика\tЧас", "Хімія\tЧас")
      )
    ) shouldBe Vector(
      "marks.tsv:1: a line is: lock, category, reason",
      "subjects.tsv:1: both is not general, local or main",
      "subjects.tsv:2: a line is: general, local or main, category"
    )
  }

  it should "refuse two categories nested in each other" in {
    errors(
      Map(
        "wiki.tsv" -> Wiki,
        "marks.tsv" -> Vector("nested\tПтахи\tБіологія\tx", "nested\tБіологія\tПтахи\ty")
      )
    ) shouldBe Vector(
      "marks.tsv:2: Біологія cannot be nested in Птахи, which line 1 nests in it"
    )
  }

  /** The errors of the full rulebook after `change`. */
  private def broken(change: Path => Unit): Vector[String] =
    inFolder { folder =>
      write(folder, Full)
      change(folder)
      Rulebook.read(folder).fold(_.toList.toVector.map(_.text), _ => fail("the rulebook was read"))
    }

  private def remove(path: Path): Unit =
    if Files.isDirectory(path) then
      Using.resource(Files.list(path))(_.iterator.asScala.toVector).foreach(remove)
    Files.delete(path)

  private def dangle(path: Path): Unit =
    if Files.exists(path) then remove(path)
    Files.createSymbolicLink(path, path.resolveSibling("nowhere")): Unit

  it should "not pass over what stands where a file or a folder should" in {
    broken(folder => dangle(folder.resolve("marks.tsv"))) should contain(
      "marks.tsv: cannot be read"
    )
    broken(folder => dangle(folder.resolve("rules/more.rq"))) shouldBe
      Vector("rules/more.rq: cannot be read")
    broken(folder => dangle(folder.resolve("topics"))) shouldBe Vector("topics: cannot be read")
    broken { folder =>
      Files.createDirectory(folder.resolve("rules/x.rq")): Unit
    } shouldBe Vector("rules/x.rq: is not a file")
    broken { folder =>
      remove(folder.resolve("foreign.tsv"))
      Files.createDirectory(folder.resolve("foreign.tsv")): Unit
    } shouldBe Vector("foreign.tsv: is not a file")
    broken { folder =>
      remove(folder.resolve("topics"))
      put(folder, "topics", "x")
    } shouldBe Vector("topics: is not a folder")
  }

  it should "give no second error for a rule file that cannot be read" in {
    broken(folder => dangle(folder.resolve("rules/place-stop.rq"))) shouldBe
      Vector("rules/place-stop.rq: cannot be read")
  }

  it should "be empty but for wiki.tsv, and skip a BOM, CRs, comments and blank lines" in {
    val bare = book(
      Map(
        "wiki.tsv" -> (("\uFEFF# a wiki" +: Wiki) :+ "   ").map(_ + "\r"),
        "log.tsv" -> Vector("anything at all"),
        "notes.txt" -> Vector("unknown")
      )
    )
    bare.wiki.wiki shouldBe "uk.wikipedia"
    bare.rules shouldBe empty
    bare.marks shouldBe empty
    bare.topics shouldBe empty
    bare.subjects shouldBe empty
    bare.foreign shouldBe empty
  }

  it should "give a mark's name and a line that reads back as the same mark" in {
    val read = book(Full)
    val marks = read.marks
    marks.map(_.name) shouldBe Vector(
      "lock Абстрактні поняття",
      "link stop Час > Майбутнє",
      "share Фізика, Хімія",
      "nested Птахи in Біологія",
      "avoid P47"
    )
    book(Map("wiki.tsv" -> Wiki, "marks.tsv" -> marks.map(_.line))).marks shouldBe marks
    Entry.OfMark(marks.head).name shouldBe "lock Абстрактні поняття"
    Entry.OfRule(read.rules.head).name shouldBe "place-stop"
  }

  it should "read a link to discuss, in marks.tsv and in a topic's file" in {
    val question = "does time hold every plan? https://example.org/talk"
    val line = s"link\tdiscuss\tЧас\tКатегорія:Фізика\t$question"
    val read = book(
      Full ++ Map("marks.tsv" -> (Marks :+ line), "topics/kozatstvo.tsv" -> (Cossacks :+ line))
    )
    val mark = Mark.Discuss(CategoryName("Час"), CategoryName("Фізика"), question)
    read.marks.last shouldBe mark
    read.topics.head.marks.last shouldBe mark
    mark.name shouldBe "link discuss Час > Фізика"
    Mark.read(mark.line, read.wiki) shouldBe Right(mark)
  }

  it should "have one line for a link, whatever its word" in {
    val twice = "link\tdiscuss\tЧас\tМайбутнє\tis planning a part of time?"
    val own = "link\tdiscuss\tКозацтво\tФізика\ta question"
    errors(
      Full ++ Map("marks.tsv" -> (Marks :+ twice), "topics/kozatstvo.tsv" -> (Cossacks :+ own))
    ) shouldBe Vector(
      "marks.tsv:8: a second link from Час to Майбутнє, the first at line 4",
      "topics/kozatstvo.tsv:8: a second link from Козацтво to Фізика, the first at line 4"
    )
  }

  it should "need the question of a link to discuss" in {
    errors(Map("wiki.tsv" -> Wiki, "marks.tsv" -> Vector("link\tdiscuss\tЧас\tФізика\t"))) shouldBe
      Vector("marks.tsv:1: no question to discuss")
  }

  "A book with a link to discuss" should "have it in the place of the link's own line" in {
    val read = book(Full)
    val stop = read.marks.collectFirst { case link: Mark.Link => link }.get
    val discuss = Entry.OfMark(Mark.Discuss(stop.parent, stop.child, "a question"))
    read.replaced(discuss) shouldBe Some(Entry.OfMark(stop))
    val asking = read.withEntry(discuss)
    asking.marks should not contain stop
    asking.replaced(Entry.OfMark(stop)) shouldBe Some(discuss)
    asking.held(Entry.OfMark(Mark.Discuss(stop.parent, stop.child, "other words"))) shouldBe
      Some(discuss)
  }

  "One line" should "read as the mark that marks.tsv would have" in {
    val read = book(Full)
    read.marks.foreach(mark => Mark.read(mark.line, read.wiki) shouldBe Right(mark))
    Mark.read(" lock \tкатегорія:час\t a reason \r\n", read.wiki) shouldBe
      Right(Mark.Lock(CategoryName("Час"), "a reason"))
  }

  it should "be refused as in marks.tsv, without a line" in {
    val wiki = book(Full).wiki
    def error(line: String): String =
      Mark.read(line, wiki).fold(_.text, mark => fail(s"read as ${mark.name}"))
    val wrong = Vector(
      "lock\tЧас",
      "lock\tЧас\t",
      "guess\tЧас\tx",
      "link\tsideways\tЧас\tФізика\tx",
      "link\tstop\tЧас\tCategory:Час\titself",
      "share\tПтахи\tФізика\t101%\tx",
      "nested\tПтахи\tПтахи\titself",
      "avoid\tQ47\tx"
    )
    wrong.map(error) shouldBe wrong.map { line =>
      errors(Map("wiki.tsv" -> Wiki, "marks.tsv" -> Vector(line))).head
        .replace("marks.tsv:1: ", "marks.tsv: ")
    }
    error("lock\tЧас\tx\nlock\tФізика\tx") shouldBe "marks.tsv: more than one line"
    Vector("", " \t", "# lock\tЧас\tx").map(error).distinct shouldBe
      Vector("marks.tsv: the line says nothing")
  }

  "An entry" should "be refused for an avoided property as the files are" in {
    val made = book(Full)
    def rule(where: String): Entry =
      val text = (PlaceRule.take(3) :+ where).mkString("\n")
      Entry.OfRule(RuleParser.parse("new-stop", text).fold(e => fail(e.message), identity))
    val poor = rule("?child schema:about/wdt:P31 ?x .")
    val avoid = Mark.Avoid("P31", "poor data")
    made.refusals(poor) shouldBe empty
    made.refusals(Entry.OfMark(made.marks.head)) shouldBe empty
    made.withEntry(Entry.OfMark(avoid)).refusals(poor).map(_.text) shouldBe
      Vector("rules/new-stop.rq:4: P31 is avoided: poor data")
    made.refusals(Entry.OfMark(avoid)).map(_.text) shouldBe
      Vector("rules/place-stop.rq:4: P31 is avoided: poor data")
    made.refusals(Entry.OfMark(Mark.Avoid("P641", "x"))).map(_.text) shouldBe
      Vector("topics/kozatstvo.tsv: P641 is avoided: x")
  }

  it should "be told of the except lines that name it, a rule or a lock" in {
    val made = book(Full)
    made.rules.flatMap(rule => made.excepting(Entry.OfRule(rule))).map(_.text) shouldBe
      Vector("topics/kozatstvo.tsv:2: except place-stop, the places are the topic")
    made.marks.flatMap(mark => made.excepting(Entry.OfMark(mark))).map(_.text) shouldBe
      Vector("topics/kozatstvo.tsv:3: except Абстрактні поняття, its own")
  }

  "The reader" should "give every error of every file, with its file and line" in {
    val found = errors(
      Full ++ Map(
        "wiki.tsv" -> (Wiki :+ "root\tФізика" :+ "colour\tred"),
        "rules/broken.rq" -> Vector("# follow", "# reason: x", "?child ?any ?parent ."),
        "rules/avoided.rq" -> Vector(
          "# stop",
          "# reason: x",
          "?child mediawiki:isInCategory ?parent .",
          "?child schema:about/wdt:P425 ?x ."
        ),
        "marks.tsv" -> (Marks ++ Vector(
          "lock\tЧас",
          "guess\tЧас\tx",
          "link\tfollow\tЧас\tМайбутнє\tagain",
          "share\tПтахи\tФізика\t101%\tx",
          "share\tПтахи\tФізика\t1.5%\tx",
          "lock\tАбстрактні поняття\ttwice",
          "share\tХімія\tФізика\t2%\ttwice",
          "nested\tПтахи\tБіологія\ttwice",
          "nested\tФізика\tХімія\tshared too",
          "nested\tПтахи\tПтахи\titself",
          "link\tstop\tЧас\tCategory:Час\titself",
          "link\tsideways\tЧас\tФізика\tx",
          "avoid\tQ47\tx",
          "lock\tЧас\t",
          "avoid\tP425\tpoor data",
          "avoid\tP1\tpoor data",
          "avoid\tP1\ttwice"
        )),
        "topics/kozatstvo.tsv" -> (Cossacks ++ Vector(
          "except\tnone-such\tx",
          "inside\tX31\tQ5\tx",
          "outside\tP31\tP5\tx",
          "inside\tP47\tQ5\tx",
          "inside\tP31\tQ5\twith subclasses",
          "topic\tФізика",
          "link\tstop\tКозацтво\tФізика\tagain"
        )),
        "topics/other.tsv" -> Vector("topic\tКозацтво"),
        "topics/untitled.tsv" -> Vector("except\tplace-stop\tx"),
        "subjects.tsv" -> (Subjects :+ "both\tФізика" :+ "local\tФізика" :+ "main\tБіологія"),
        "foreign.tsv" -> (Foreign :+ "Біологія\tЧас" :+ "Фізика" :+ "Фізика\tФізика"),
        "concepts.tsv" -> (Concepts ++ Vector(
          "both\tQ1\tx",
          "lock\tP31\tx",
          "lock\tQ223557\tagain",
          "lock\tQ5",
          "topic\tФізика\tnear\tQ1\tx",
          "topic\tБіологія\tin\tQ1\tx",
          "topic\tФізика\tout\tQ483247\tx",
          "topic\tФізика\tin\tQ2\t",
          // A lock is for every topic, and one topic may differ.
          "topic\tФізика\tin\tQ223557\tx"
        ))
      )
    )
    val expected = Vector(
      "concepts.tsv:4: unknown word both",
      "concepts.tsv:5: P31 is not an item",
      "concepts.tsv:6: a second lock of Q223557, the first at line 1",
      "concepts.tsv:7: a line is: lock, item, reason",
      "concepts.tsv:8: near is not in or out",
      "concepts.tsv:9: Біологія is not a subject",
      "concepts.tsv:10: a second line of Q483247 for Фізика, the first at line 2",
      "concepts.tsv:11: no reason",
      "foreign.tsv:2: Біологія is not a subject",
      "foreign.tsv:3: a line is: subject, category",
      "foreign.tsv:4: Фізика is foreign to itself",
      "marks.tsv:8: a line is: lock, category, reason",
      "marks.tsv:9: unknown word guess",
      "marks.tsv:10: a second link from Час to Майбутнє, the first at line 4",
      "marks.tsv:11: 101% is not a whole percentage from 0% to 100%",
      "marks.tsv:12: 1.5% is not a whole percentage from 0% to 100%",
      "marks.tsv:13: a second lock of Абстрактні поняття, the first at line 3",
      "marks.tsv:14: a second share of Фізика and Хімія, the first at line 5",
      "marks.tsv:15: a second nested of Птахи in Біологія, the first at line 6",
      "marks.tsv:16: Фізика and Хімія are shared at line 5 and cannot be nested too",
      "marks.tsv:17: Птахи is nested in itself",
      "marks.tsv:18: a link from Час to itself",
      "marks.tsv:19: sideways is not follow, stop or discuss",
      "marks.tsv:20: Q47 is not a property",
      "marks.tsv:21: no reason",
      "marks.tsv:24: a second avoid of P1, the first at line 23",
      "rules/avoided.rq:4: P425 is avoided: poor data",
      "subjects.tsv:6: both is not general, local or main",
      "subjects.tsv:7: a second subject Фізика, the first at line 1",
      "subjects.tsv:8: a second main subject Біологія, the first at line 5",
      "topics/kozatstvo.tsv:8: none-such names no rule and no lock",
      "topics/kozatstvo.tsv:9: X31 is not a property",
      "topics/kozatstvo.tsv:10: P5 is not an item",
      "topics/kozatstvo.tsv:11: P47 is avoided: neighbours share all",
      "topics/kozatstvo.tsv:12: no reason",
      "topics/kozatstvo.tsv:13: a second topic line",
      "topics/kozatstvo.tsv:14: a second link from Козацтво to Фізика, the first at line 4",
      "topics/other.tsv:1: a second file of the topic Козацтво, the first is topics/kozatstvo.tsv",
      "topics/untitled.tsv:1: the first line is: topic, category",
      "wiki.tsv:6: a second root line",
      "wiki.tsv:7: unknown word colour"
    )
    val (broken, rest) = found.partition(_.startsWith("rules/broken.rq"))
    rest shouldBe expected.filterNot(_.startsWith("rules/broken.rq"))
    broken should have size 1
    broken.head should startWith("rules/broken.rq:3: ")
  }

  it should "need wiki.tsv with each of its lines" in {
    errors(Map.empty) shouldBe Vector("wiki.tsv: no such file")
    errors(Map("wiki.tsv" -> Vector("wiki\tuk.wikipedia", "references"))) shouldBe Vector(
      "wiki.tsv: no prefix line",
      "wiki.tsv: no root line",
      "wiki.tsv:2: a line is: references, wiki, …"
    )
  }

  it should "refuse a file that is not UTF-8" in {
    inFolder { folder =>
      write(folder, Full)
      Files.write(folder.resolve("topics/kozatstvo.tsv"), Array[Byte](-1, -2))
      Rulebook.read(folder).left.map(_.toList.map(_.text)) shouldBe
        Left(List("topics/kozatstvo.tsv: not UTF-8"))
    }
  }

  private val Graph = SmallWiki(
    Vector(
      "Статті",
      "Абстрактні_поняття",
      "Час",
      "Майбутнє",
      "Фізика",
      "Хімія",
      "Козацтво",
      "Біологія",
      "Птахи"
    ).map(title => SmallCategory(CategoryName(title), None, 0)),
    Vector(SmallLink(2, 3), SmallLink(6, 4), SmallLink(0, 2)),
    Vector.empty
  )

  "The names of ratings" should "have their ranks from the order of the lines" in {
    book(Full).ratings shouldBe None
    book(Full + ("ratings.tsv" -> Ratings)).ratings shouldBe Some(
      RatingNames(
        "проєкту",
        Vector(
          Kind(Some(Quality("Вибрана стаття", 0)), "Вибрані статті"),
          Kind(None, "Статті"),
          Kind(Some(Quality("Список", 2)), "Списки")
        ),
        Vector(Level(Some(Quality("I", 1)), "I рівня"), Level(None, "невідомого рівня")),
        Vector(
          Weight(Some(Importance("висока", 0)), "високої важливості"),
          Weight(None, "невідомої важливості")
        )
      )
    )
  }

  they should "be those of the Ukrainian Wikipedia in the rulebook that comes with the tool" in {
    val folder = Path.of("bots/topics/rules/uk.wikipedia")
    Rulebook.read(folder).toOption.get.ratings shouldBe Some(Ukrainian.Names)
  }

  they should "be a part of the version" in {
    book(Full + ("ratings.tsv" -> Ratings)).version should not be book(Full).version
  }

  they should "be refused with every mistake and its line" in {
    val more = Vector(
      "project\tпроекту",
      "colour\tred",
      "level\tII",
      "level\tII\t",
      "level\t\tII рівня",
      "level\tII\tI рівня",
      "kind\tI\tСтатейки",
      "importance\tвисока\tвеликої важливості",
      "kind\t-\tСтатті"
    )
    errors(Full + ("ratings.tsv" -> (Ratings ++ more))) shouldBe Vector(
      "ratings.tsv:9: a second project line",
      "ratings.tsv:10: unknown word colour",
      "ratings.tsv:11: a line is: level, its word or -, how a name ends",
      "ratings.tsv:12: a line is: level, its word or -, how a name ends",
      "ratings.tsv:13: a line is: level, its word or -, how a name ends",
      "ratings.tsv:14: a second level I рівня, the first at line 4",
      "ratings.tsv:15: a second quality I, the first at line 4",
      "ratings.tsv:16: a second importance висока, the first at line 7",
      "ratings.tsv:17: a second kind Статті, the first at line 3"
    )
    errors(Full + ("ratings.tsv" -> Vector("project"))) shouldBe Vector(
      "ratings.tsv: no kind line",
      "ratings.tsv:1: a line is: project, the word before a project's name"
    )
    errors(Full + ("ratings.tsv" -> Vector.empty)) shouldBe
      Vector("ratings.tsv: no project line", "ratings.tsv: no kind line")
  }

  "The project of a topic" should "be named once" in {
    val lines = Cossacks ++ Vector("project\tФізика", "project")
    errors(Full + ("topics/kozatstvo.tsv" -> lines)) shouldBe Vector(
      "topics/kozatstvo.tsv:8: a second project line",
      "topics/kozatstvo.tsv:9: a line is: project, its name on the wiki or -",
      "topics/kozatstvo.tsv:9: a second project line"
    )
  }

  it should "be told to be none by a dash" in {
    val files = Full + ("topics/kozatstvo.tsv" -> (Cossacks.filterNot(
      _.startsWith("project")
    ) :+ "project\t-"))
    book(files).topics.head.project shouldBe Some(OwnProject.NoProject)
  }

  "The project of another wiki" should "stand beside the topic's own" in {
    val files = Full + ("topics/kozatstvo.tsv" -> (Cossacks :+ "project\ten.wikipedia\tCossacks"))
    val read = book(files)
    read.topics.head.project shouldBe Some(OwnProject.Named("Історія"))
    read.topics.head.beside shouldBe Some(ProjectName("en.wikipedia", "Cossacks"))
    val (resolved, _) = read.resolve(Graph.graph)
    resolved.topics.values.head.beside shouldBe Some(ProjectName("en.wikipedia", "Cossacks"))
  }

  it should "be named once, with a wiki that is another" in {
    val own = book(Full).wiki.wiki
    val lines = Cossacks ++ Vector(
      "project\ten.wikipedia\tCossacks",
      "project\tpl.wikipedia\tKozacy",
      "project\tenglish\tChess",
      s"project\t$own\tФізика",
      "project\ten.wikipedia\tA\tB"
    )
    val second = "a second project of another wiki"
    errors(Full + ("topics/kozatstvo.tsv" -> lines)) shouldBe Vector(
      s"topics/kozatstvo.tsv:9: $second",
      "topics/kozatstvo.tsv:10: english is not a wiki's name, such as en.wikipedia; the line of the wiki's own project is: project, its name or -",
      s"topics/kozatstvo.tsv:10: $second",
      s"topics/kozatstvo.tsv:11: $own is the wiki of the rulebook: leave it out",
      s"topics/kozatstvo.tsv:11: $second",
      "topics/kozatstvo.tsv:12: a line is: project, another wiki, its project's name there; the line of the wiki's own project is: project, its name or -",
      s"topics/kozatstvo.tsv:12: $second"
    )
  }

  "Resolving" should "put nodes in the place of titles" in {
    val wiki = Graph
    val graph = wiki.graph
    def node(title: String) = wiki.node(title)
    def link(parent: String, child: String): LinkId =
      graph.linksFrom(node(parent)).map(LinkId(_)).find(graph.child(_) == node(child)).get
    val read = book(Full)
    val (resolved, notes) = read.resolve(graph)
    notes shouldBe empty
    resolved.root shouldBe Some(node("Статті"))
    resolved.rules shouldBe read.rules
    resolved.locks.keySet shouldBe Set(node("Абстрактні_поняття"))
    resolved.links.keySet shouldBe Set(link("Час", "Майбутнє"))
    resolved.links(link("Час", "Майбутнє")).name shouldBe "link stop Час > Майбутнє"
    resolved.shares.map(s => (s.a, s.b, s.ceiling.value)) shouldBe
      Vector((node("Фізика"), node("Хімія"), 15))
    resolved.nested shouldBe Vector(ResolvedNested(node("Птахи"), node("Біологія")))
    resolved.subjects shouldBe Vector("Фізика", "Хімія", "Козацтво").map(node)
    resolved.main shouldBe Vector("Фізика", "Біологія").map(node)
    resolved.local shouldBe Set(node("Козацтво"))
    resolved.foreign shouldBe Vector(ResolvedPair(node("Фізика"), node("Майбутнє")))
    resolved.concepts shouldBe ResolvedConcepts(
      Set(ItemId(223557)),
      Map(node("Фізика") -> TopicConcepts(Vector(ItemId(483247)), Set(ItemId(11023))))
    )
    val topic = resolved.topics(node("Козацтво"))
    topic.exceptRules shouldBe Set("place-stop")
    topic.exceptLocks shouldBe Set(node("Абстрактні_поняття"))
    topic.links.keySet shouldBe Set(link("Козацтво", "Фізика"))
    topic.inside shouldBe read.topics.head.inside
    topic.outside shouldBe read.topics.head.outside
    topic.project shouldBe Some(OwnProject.Named("Історія"))
  }

  it should "note what is gone and keep the rest" in {
    val files = Full ++ Map(
      "marks.tsv" -> (Marks ++ Vector(
        "lock\tЗникле\tx",
        "link\tfollow\tФізика\tХімія\tnot linked",
        "link\tfollow\tЗникле\tФізика\tx",
        "share\tФізика\tЗникле\t2%\tx",
        "nested\tЗникле\tБіологія\tx"
      )),
      "topics/gone.tsv" -> Vector("topic\tЗникле", "link\tstop\tЧас\tЗникле\tx"),
      "topics/other.tsv" -> Vector("topic\tФізика", "except\tЗникле\tx"),
      "subjects.tsv" -> (Subjects :+ "general\tЗникле" :+ "main\tЗникле"),
      "foreign.tsv" -> (Foreign :+ "Зникле\tЧас"),
      "concepts.tsv" -> (Concepts :+ "topic\tЗникле\tin\tQ1\tx")
    )
    val (resolved, notes) = book(files).resolve(Graph.graph)
    notes.map(_.text) shouldBe Vector(
      "concepts.tsv:4: no category Зникле",
      "foreign.tsv:2: no category Зникле",
      "marks.tsv:8: no category Зникле",
      "marks.tsv:9: no link from Фізика to Хімія",
      "marks.tsv:10: no category Зникле",
      "marks.tsv:11: no category Зникле",
      "marks.tsv:12: no category Зникле",
      "subjects.tsv:6: no category Зникле",
      "subjects.tsv:7: no category Зникле",
      "topics/gone.tsv:1: no category Зникле",
      "topics/other.tsv:2: no category Зникле"
    )
    resolved.locks should have size 1
    resolved.links should have size 1
    resolved.shares should have size 1
    resolved.nested should have size 1
    resolved.subjects should have size 3
    resolved.foreign should have size 1
    resolved.concepts.topics.keySet shouldBe Set(Graph.node("Фізика"))
    resolved.topics.keySet shouldBe Set(Graph.node("Козацтво"), Graph.node("Фізика"))
  }

  it should "note a root that is gone" in {
    val files = Map("wiki.tsv" -> Wiki.updated(2, "root\tЗникле"))
    val (resolved, notes) = book(files).resolve(Graph.graph)
    resolved.root shouldBe None
    notes.map(_.text) shouldBe Vector("wiki.tsv:3: no category Зникле")
  }

  "The version" should "be 12 hex digits of the files read, whatever their line ends" in {
    val plain = version(_ => ())
    plain should fullyMatch regex "[0-9a-f]{12}"
    version(folder =>
      put(folder, "marks.tsv", "\uFEFF" + Marks.map(_ + "\r\n").mkString)
    ) shouldBe plain
    version(folder => put(folder, "log.tsv", "a line\n")) shouldBe plain
    version(folder => put(folder, "README.md", "about\n")) shouldBe plain
    version(folder => put(folder, "rules/notes.txt", "about\n")) shouldBe plain
    version(folder => put(folder, "marks.tsv", Marks.map(_ + "\n").mkString + "# more\n")) should
      not be plain
    version(folder => put(folder, "concepts.tsv", "")) should not be plain
    version(folder =>
      Files.move(folder.resolve("topics/kozatstvo.tsv"), folder.resolve("topics/k.tsv")): Unit
    ) should not be plain
  }
