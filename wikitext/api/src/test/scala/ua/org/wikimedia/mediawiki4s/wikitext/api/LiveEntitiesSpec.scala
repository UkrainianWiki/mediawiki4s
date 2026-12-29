package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.net.SocketTimeoutException
import java.time.Instant
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch}

import scala.concurrent.duration.*
import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response, SttpClientException}
import sttp.monad.{IdentityMonad, MonadError}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.RetryPolicy
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.{EntityAnswer, Summary}

class LiveEntitiesSpec extends AnyFlatSpec with Matchers:

  import LiveEntitiesSpec.*

  private val page = PageTitle("Приклад")

  "The items of a page" should "be asked for before it is rendered, many at once" in:
    val whole = (1 to 12).toVector
    val named = (21 to 75).toVector
    val asked = Asked(
      usageOf("Приклад")(
        whole.map(number => s"Q$number" -> "C.P31") ++ named.map(number => s"Q$number" -> "T") ++
          Vector("Q21" -> "L.de", "L5" -> "L.de")*
      ),
      Site
    )(
      wholeOf(ids(whole.take(10))*)(whole.take(10).map(item)*),
      wholeOf(ids(whole.drop(10))*)(whole.drop(10).map(item)*),
      namesOf("uk|mul|en|de", ids(named.take(50))*)(named.take(50).map(item)*),
      namesOf("uk|mul|en|de", (ids(named.drop(50)) :+ "P31")*)(
        (named.drop(50).map(item) :+ ("P31" -> """{"type":"property","id":"P31"}"""))*
      )
    )
    asked.live.expect(page)
    asked.live.expect(page)
    whole.foreach: number =>
      asked.answer(number) shouldBe found(number)
    // of an item that is here whole its name is known too
    (whole ++ named).foreach: number =>
      asked.summary(number, "uk") shouldBe Some(summaryOf(number))
    asked.isWhole()

  it should "be found by the page when one of them is the page's" in:
    val asked = Asked(usageOf("Приклад")("Q1" -> "S"), Site)(
      namesOf("uk|mul|en", "Q1")(item(1, "Приклад"))
    )
    asked.live.expect(page)
    asked.live.itemsOf(Vector(page)) shouldBe Map(page -> Some(id(1)))
    asked.isWhole()

  "The properties whose statements a page reads" should "be asked for together, once one is" in:
    val all = (1 to 12).toVector.map(number => s"P$number")
    def claims(kind: String)(id: String) =
      s""""$id":[{"mainsnak":{"snaktype":"value","property":"$id","datatype":"$kind"}}]"""
    val statements = all.map(claims("external-id")) :+ claims("string")("P20")
    val whole = s"""{"type":"item","id":"Q1","claims":{${statements.mkString(",")}}}"""
    def property(id: String) = id -> s"""{"type":"property","id":"$id"}"""
    val asked = Asked(usageOf("Приклад")((all :+ "P20").map(id => "Q1" -> s"C.$id")*), Site)(
      wholeOf("Q1")("Q1" -> whole),
      namesOf("uk|mul|en", (all :+ "P20")*)((all :+ "P20").map(property)*),
      wholeOf(("P2" +: all.filter(_ != "P2").take(9))*)((all.take(10)).map(property)*),
      wholeOf("P20")(property("P20")),
      wholeOf("P12", "P11")(property("P12"), property("P11"))
    )
    asked.live.expect(page)
    for id <- Vector("P2", "P1", "P20", "P12", "P11") do
      val one = EntityId.parse(id).get
      asked.live.entities(Vector(one)).keySet shouldBe Set(one)
    asked.isWhole()

  it should "be all that an item has when the wiki does not tell which" in:
    val snaks = Vector("P1" -> "string", "P2" -> "external-id", "P3" -> "time").map: (id, kind) =>
      s""""$id":[{"mainsnak":{"snaktype":"value","property":"$id","datatype":"$kind"}}]"""
    val whole = s"""{"type":"item","id":"Q1","claims":{${snaks.mkString(",")}}}"""
    def property(id: String) = id -> s"""{"type":"property","id":"$id"}"""
    val asked = Asked(usageOf("Приклад")("Q1" -> "C"), Site)(
      wholeOf("Q1")("Q1" -> whole),
      wholeOf("P3", "P1")(property("P3"), property("P1"))
    )
    asked.live.expect(page)
    for id <- Vector("P3", "P1") do
      val one = EntityId.parse(id).get
      asked.live.entities(Vector(one)).keySet shouldBe Set(one)
    asked.isWhole()

  it should "be asked for together too when the item has no statements of them" in:
    val whole = """{"type":"item","id":"Q1","claims":{}}"""
    def property(id: String) = id -> s"""{"type":"property","id":"$id"}"""
    val asked = Asked(usageOf("Приклад")("Q1" -> "C.P1", "Q1" -> "C.P2"), Site)(
      wholeOf("Q1")("Q1" -> whole),
      namesOf("uk|mul|en", "P1", "P2")(property("P1"), property("P2")),
      wholeOf("P2", "P1")(property("P2"), property("P1"))
    )
    asked.live.expect(page)
    for id <- Vector("P2", "P1") do
      val one = EntityId.parse(id).get
      asked.live.entities(Vector(one)).keySet shouldBe Set(one)
    asked.isWhole()

  it should "begin with those that the wiki names" in:
    val many = (10 to 30).map: number =>
      s""""P$number":[{"mainsnak":{"snaktype":"value","property":"P$number","datatype":"string"}}]"""
    val country = s"""{"type":"item","id":"Q1","claims":{${many.mkString(",")}}}"""
    val person = """{"type":"item","id":"Q2","claims":{}}"""
    def property(id: String) = id -> s"""{"type":"property","id":"$id"}"""
    val together = Vector("P2", "P1") ++ (10 to 17).map(number => s"P$number")
    val asked =
      Asked(usageOf("Приклад")("Q1" -> "C", "Q2" -> "C.P1", "Q2" -> "C.P2"), Site)(
        wholeOf("Q1", "Q2")("Q1" -> country, "Q2" -> person),
        namesOf("uk|mul|en", "P1", "P2")(property("P1"), property("P2")),
        wholeOf(together*)(together.map(property)*)
      )
    asked.live.expect(page)
    for id <- Vector("P2", "P1") do
      val one = EntityId.parse(id).get
      asked.live.entities(Vector(one)).keySet shouldBe Set(one)
    asked.isWhole()

  "An item that was not expected" should "be asked for alone, and once" in:
    val asked = Asked()(
      namesOf("uk", "Q1")(item(1)),
      wholeOf("Q1")(item(1)),
      wholeOf("Q2")(item(2))
    )
    Vector.fill(2)(asked.summary(1, "uk")).distinct shouldBe Vector(Some(summaryOf(1)))
    Vector.fill(2)(asked.answer(1)).distinct should have size 1
    Vector.fill(2)(asked.answer(2)).distinct should have size 1
    asked.summary(2, "uk", "fr") shouldBe Some(summaryOf(2))
    asked.isWhole()

  it should "be asked for again for a language that was not asked, with all of them" in:
    val asked = Asked()(
      namesOf("uk", "Q1")(item(1)),
      namesOf("de|uk", "Q1")(item(1)),
      Step.api(
        ("sitefilter" -> "dewiki|ukwiki") +: Names :+ ("languages" -> "uk|de") :+ ("ids" -> "Q1")*
      )(entities(item(1)))
    )
    asked.summary(1, "uk"): Unit
    asked.summary(1, "de"): Unit
    asked.summary(1, "uk", "de"): Unit
    asked.live.summaries(Vector(id(1)), Vector("uk"), Vector("dewiki")).keySet shouldBe Set(id(1))
    asked.isWhole()

  it should "be asked for with all its names when a request cannot tell which" in:
    val asked = Asked()(
      Step.api((Names :+ ("ids" -> "Q1") :+ ("sitefilter" -> "ukwiki"))*)(entities(item(1)))
    )
    val many = Vector.tabulate(51)(number => s"x$number")
    asked.summary(1, many*) shouldBe Some(summaryOf(1))
    asked.summary(1, many*) shouldBe Some(summaryOf(1))
    asked.isWhole()

  "A merged item" should "lead to the other, which is known by that too" in:
    val asked = Asked()(
      wholeOf("Q5|Q7")(merged(5, 6), "Q7" -> """{"id":"Q7","missing":""}"""),
      namesOf("uk", "Q15")(merged(15, 16))
    )
    asked.live.entities(Vector(5, 7).map(id)) shouldBe
      Map(id(5) -> EntityAnswer.Redirect(id(6)), id(7) -> EntityAnswer.Missing)
    asked.answer(6) shouldBe found(6)
    asked.summary(5, "uk") shouldBe Some(summaryOf(6).copy(mergedInto = Some(id(6))))
    asked.summary(7, "uk") shouldBe Some(Summary.Missing)
    asked.summary(15, "uk") shouldBe Some(summaryOf(16).copy(mergedInto = Some(id(16))))
    asked.summary(16, "uk") shouldBe Some(summaryOf(16))
    asked.isWhole()

  "An item for which Wikidata refuses the others" should "alone be left out" in:
    val refused = Reply.json("""{"errors":[{"code":"unresolved-redirect","text":"x"}]}""")
    val asked = Asked()(
      wholeOf("Q1|Q2|Q3")(refused),
      wholeOf("Q1")(item(1)),
      wholeOf("Q2|Q3")(refused),
      wholeOf("Q2")(refused),
      wholeOf("Q3")(item(3))
    )
    def all = asked.live.entities(Vector(1, 2, 3).map(id)).keySet
    all shouldBe Set(1, 3).map(id)
    all shouldBe Set(1, 3).map(id)
    asked.isWhole()

  it should "be found by halves" in:
    val refused = Reply.json("""{"errors":[{"code":"no-such-entity","text":"x"}]}""")
    val asked = Asked()(
      wholeOf(ids((1 to 8).toVector)*)(refused),
      wholeOf(ids((1 to 4).toVector)*)((1 to 4).map(item)*),
      wholeOf("Q5", "Q6", "Q7", "Q8")(refused),
      wholeOf("Q5", "Q6")(refused),
      wholeOf("Q5")(item(5)),
      wholeOf("Q6")(refused),
      wholeOf("Q7", "Q8")(item(7), item(8))
    )
    asked.live.entities((1 to 8).toVector.map(id)).keySet shouldBe
      Set(1, 2, 3, 4, 5, 7, 8).map(id)
    asked.isWhole()

  "An error of Wikidata" should "be no answer to its question, and stop no other" in:
    val failure = Reply.json("""{"errors":[{"code":"internal_api_error_Example","text":"x"}]}""")
    val asked = Asked()(
      wholeOf("Q1")(failure),
      linksOf("ukwiki", "Приклад")(failure),
      linksOf("ukwiki", "Приклад")(item(1, "Приклад")),
      wholeOf("Q1")(item(1))
    )
    asked.live.entities(Vector(id(1))) shouldBe empty
    // not that the page has no item
    asked.live.itemsOf(Vector(page)) shouldBe empty
    asked.live.itemsOf(Vector(page)) shouldBe Map(page -> Some(id(1)))
    asked.answer(1) shouldBe found(1)
    asked.isWhole()

  "When Wikidata does not answer" should "no item be missing, and a while nothing be asked" in:
    val silent = Reply.status(503)
    val asked = Asked()(
      wholeOf("Q1")(item(1)),
      wholeOf("Q2")(silent),
      wholeOf("Q2")(item(2))
    )
    asked.answer(1): Unit
    asked.live.entities(Vector(1, 2).map(id)).keySet shouldBe Set(id(1))
    asked.live.entities(Vector(3).map(id)) shouldBe empty
    asked.live.summaries(Vector(id(3)), Vector("uk"), Vector("ukwiki")) shouldBe empty
    asked.live.itemsOf(Vector(page)) shouldBe empty
    asked.live.properties(Vector("рід"), "uk") shouldBe empty
    asked.now.updateAndGet(_.plus(LiveEntities.Pause)): Unit
    asked.answer(2) shouldBe a[EntityAnswer.Found]
    asked.isWhole()

  it should "the next page wait for the end of the pause too" in:
    val asked = Asked(usageOf("Приклад")("Q1" -> "O"), Site)(
      wholeOf("Q1")(Reply.status(503)),
      wholeOf("Q1")(item(1))
    )
    asked.live.expect(page)
    asked.live.expect(page)
    asked.live.entities(Vector(id(1))) shouldBe empty
    asked.now.updateAndGet(_.plus(LiveEntities.Pause)): Unit
    asked.live.expect(page)
    asked.live.entities(Vector(id(1))).keySet shouldBe Set(id(1))
    asked.isWhole()

  it should "those who wait for their turn not ask it again" in:
    val slow = SlowBackend()
    val live = liveOver(slow)
    val answers = ConcurrentLinkedQueue[Map[EntityId, EntityAnswer]]()
    val pages = Vector.tabulate(6): number =>
      Thread.ofPlatform().start(() => answers.add(live.entities(Vector(id(number + 1)))): Unit)
    try
      slow.isAsked.await()
      untilWaiting(pages)
    finally slow.end.countDown()
    pages.foreach(_.join())
    answers.asScala.toVector shouldBe Vector.fill(6)(Map.empty)
    slow.asked.get shouldBe 1

  "A page that is given up" should "not wait for its turn" in:
    val slow = SlowBackend()
    val live = liveOver(slow)
    val first = Thread.ofPlatform().start(() => live.entities(Vector(id(1))): Unit)
    val ended = AtomicReference[Option[Throwable]](None)
    val second = Thread
      .ofPlatform()
      .unstarted: () =>
        try live.entities(Vector(id(2))): Unit
        catch case error: InterruptedException => ended.set(Some(error))
    try
      slow.isAsked.await()
      second.start()
      untilWaiting(Vector(second))
      second.interrupt()
      second.join(Soon.toMillis)
      ended.get shouldBe defined
    finally slow.end.countDown()
    first.join()
    slow.asked.get shouldBe 1

  /** What two threads are told that ask for the first item, each in its language and with its page
    * on its wiki: the second begins while the first waits for its answer.
    */
  private def toldTwo(there: ScriptedBackend[Identity])(
      first: (String, String),
      second: (String, String)
  ): (LiveEntities, Vector[Option[Summary]]) =
    val slow = SlowBackend(Some(there))
    val live = liveOver(slow)
    val told = Vector.fill(2)(AtomicReference[Option[Summary]](None))
    val threads =
      for ((language, site), place) <- Vector(first, second).zip(told)
      yield Thread
        .ofPlatform()
        .unstarted: () =>
          place.set(live.summaries(Vector(id(1)), Vector(language), Vector(site)).get(id(1)))
    try
      threads.head.start()
      slow.isAsked.await()
      threads.last.start()
      untilWaiting(threads)
    finally slow.end.countDown()
    threads.foreach(_.join(Soon.toMillis))
    live -> told.map(_.get)

  private def namesOn(languages: String, sites: String): Step =
    val asked = Vector("ids" -> "Q1", "languages" -> languages, "sitefilter" -> sites)
    Step.api(Names ++ asked*)(entities(item(1)))

  "Two pages that ask for one item in other languages" should "both be told, now and later" in:
    val there =
      ScriptedBackend.sync(namesOn("uk", "ukwiki"), namesOn("de|uk", "dewiki|ukwiki"))
    val (live, told) = toldTwo(there)("uk" -> "ukwiki", "de" -> "dewiki")
    told shouldBe Vector.fill(2)(Some(summaryOf(1)))
    for (language, site) <- Vector("uk" -> "ukwiki", "de" -> "dewiki") do
      live.summaries(Vector(id(1)), Vector(language), Vector(site)) should have size 1
    there.assertExhausted()

  "Two pages that ask for the same of an item" should "ask once" in:
    val there = ScriptedBackend.sync(namesOn("uk", "ukwiki"))
    val (_, told) = toldTwo(there)("uk" -> "ukwiki", "uk" -> "ukwiki")
    told shouldBe Vector.fill(2)(Some(summaryOf(1)))
    there.assertExhausted()

  "When the wiki does not tell what a page takes" should "it be asked for as it is needed" in:
    val failure = Step.api(usageAsked("Приклад")*)(Reply.status(503))
    val asked = Asked(failure, usageOf("Приклад")("Q1" -> "X"), Site)(wholeOf("Q1")(item(1)))
    asked.live.expect(page)
    asked.live.expect(page)
    asked.answer(1) shouldBe a[EntityAnswer.Found]
    asked.isWhole()

  "A wiki without Wikibase" should "send nothing to Wikidata, and be asked once" in:
    val unknown = Reply.json(
      """{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues","text":"x",
        |"data":{"values":["wbentityusage"]},"module":"query"}],"query":{}}""".stripMargin
    )
    val asked = Asked(Step.api(usageAsked("Приклад")*)(unknown))()
    asked.live.expect(page)
    asked.live.expect(PageTitle("Інша"))
    asked.live.entities(Vector(id(1))) shouldBe empty
    asked.live.itemsOf(Vector(page)) shouldBe empty
    asked.isWhole()

  "The item of a page" should "be found by its wiki and title" in:
    val asked = Asked()(
      linksOf("ukwiki", "Перша|Друга")(
        item(1, "Перша"),
        "-1" -> """{"site":"ukwiki","title":"Друга","missing":""}"""
      ),
      linksOf("nosuchwiki", "Third")(
        Reply.json("""{"errors":[{"code":"param-missing","text":"x"}]}""")
      )
    )
    val titles = Vector("Перша", "Друга").map(PageTitle(_))
    asked.live.itemsOf(titles) shouldBe titles.zip(Vector(Some(id(1)), None)).toMap
    asked.live.itemsWith("ukwiki", Vector("Перша", "", " ")) shouldBe
      Map("Перша" -> Some(id(1)), "" -> None, " " -> None)
    asked.live.itemsWith("nosuchwiki", Vector("Third")) shouldBe Map("Third" -> None)
    asked.isWhole()

  private def hit(
      property: String,
      label: String,
      kind: String = "label",
      language: String = "uk"
  ): String =
    s"""{"id":"$property","title":"Property:$property","pageid":1,"concepturi":"c","url":"u",
       |"label":"$label","match":{"type":"$kind","language":"$language","text":"$label"}}""".stripMargin

  private def search(label: String)(hits: String*): Step = Step.api(
    "action" -> "wbsearchentities",
    "search" -> label,
    "language" -> "uk",
    "type" -> "property",
    "strictlanguage" -> "",
    "limit" -> "max"
  )(Reply.json(s"""{"search":[${hits.mkString(",")}],"success":1}"""))

  "A property" should "be found by the very label, and be none only when all hits are here" in:
    val others = Vector.tabulate(50)(number => hit(s"P${100 + number}", s"рід $number"))
    val asked = Asked()(
      search("рід")(
        hit("P1", "Рід"),
        hit("P2", "рід", "alias"),
        hit("P4", "рід", language = "ru"),
        hit("P3", "рід")
      ),
      search("вид")(hit("P1", "вид заняття")),
      search("ряд")(others*)
    )
    def found = asked.live.properties(Vector("рід", "вид", "ряд", ""), "uk")
    found shouldBe Map("рід" -> Some(EntityId.parse("P3").get), "вид" -> None, "" -> None)
    found.keySet shouldBe Set("рід", "вид", "")
    asked.isWhole()

  "Whole items" should "be kept only so far as there is room" in:
    val long = "а" * 1000
    val asked = Asked.withRoom(8000)()(
      wholeOf("Q1")(item(1, long)),
      wholeOf("Q2")(item(2)),
      wholeOf("Q3")(item(3, long)),
      wholeOf("Q1")(item(1))
    )
    for number <- Vector(1, 2, 3, 2, 1) do
      asked.now.updateAndGet(_.plusSeconds(1)): Unit
      asked.answer(number) shouldBe a[EntityAnswer.Found]
    asked.isWhole()

  it should "all be there for the page that takes them, however heavy" in:
    val many = (1 to 24).toVector
    val asked = Asked.withRoom(8000)(
      usageOf("Приклад")(many.map(number => s"Q$number" -> "C.P31")*),
      Site
    )(
      wholeOf(ids(many.take(10))*)(many.take(10).map(item(_, "а" * 1000))*),
      wholeOf(ids(many.slice(10, 20))*)(many.slice(10, 20).map(item(_, "а" * 1000))*),
      wholeOf(ids(many.drop(20))*)(many.drop(20).map(item(_, "а" * 1000))*),
      namesOf("uk|mul|en", "P31")("P31" -> """{"type":"property","id":"P31"}""")
    )
    asked.live.expect(page)
    many.foreach(asked.answer(_) shouldBe a[EntityAnswer.Found])
    asked.isWhole()

  private def property(number: Int): (String, String) =
    s"P$number" -> s"""{"type":"property","id":"P$number","labels":{},"descriptions":{}}"""

  private def propertyId(number: Int): EntityId = EntityId.parse(s"P$number").get

  "A property" should "be asked for again after a day, and an item after minutes" in:
    val asked = Asked()(
      wholeOf("Q1", "P1")(item(1), property(1)),
      namesOf("uk", "Q2", "P2")(item(2), property(2)),
      search("рід")(hit("P3", "рід")),
      wholeOf("Q1")(item(1)),
      namesOf("uk", "Q2")(item(2)),
      wholeOf("P1")(property(1)),
      namesOf("uk", "P2")(property(2)),
      search("рід")(hit("P3", "рід"))
    )
    val start = asked.now.get
    def items() =
      asked.live.entities(Vector(id(1), propertyId(1))) should have size 2
      asked.live
        .summaries(Vector(id(2), propertyId(2)), Vector("uk"), Vector("ukwiki")) should have size 2
    def properties() =
      asked.live.entities(Vector(propertyId(1))) should have size 1
      asked.live
        .summaries(Vector(propertyId(2)), Vector("uk"), Vector("ukwiki")) should have size 1
      asked.live.properties(Vector("рід"), "uk") shouldBe Map("рід" -> Some(propertyId(3)))
    items()
    properties()
    asked.now.set(start.plusSeconds(6 * 60))
    items()
    asked.now.set(start.plusSeconds(23 * 60 * 60))
    properties()
    asked.now.set(start.plusSeconds(25 * 60 * 60))
    properties()
    asked.isWhole()

  it should "be asked for again after minutes when there was none" in:
    val none = """{"id":"P1","missing":""}"""
    val refused = Reply.json("""{"errors":[{"code":"no-such-entity","text":"x"}]}""")
    val asked = Asked()(
      wholeOf("P1")("P1" -> none),
      namesOf("uk", "P2")("P2" -> none.replace("P1", "P2")),
      wholeOf("P4")(refused),
      search("рід")(),
      wholeOf("P1")(property(1)),
      namesOf("uk", "P2")(property(2)),
      wholeOf("P4")(property(4)),
      search("рід")(hit("P3", "рід"))
    )
    def found =
      asked.live.entities(Vector(propertyId(1))).values.toVector ++
        asked.live.summaries(Vector(propertyId(2)), Vector("uk"), Vector("ukwiki")).values ++
        asked.live.entities(Vector(propertyId(4))).values ++
        asked.live.properties(Vector("рід"), "uk").values
    found shouldBe Vector(EntityAnswer.Missing, Summary.Missing, None)
    asked.now.updateAndGet(_.plusSeconds(6 * 60)): Unit
    found.last shouldBe Some(propertyId(3))
    asked.isWhole()

  it should "stay when items need the room" in:
    val asked = Asked.withRoom(4000)()(
      wholeOf("P1")(property(1)),
      wholeOf("Q1")(item(1, "а" * 1500)),
      wholeOf("Q2")(item(2, "а" * 1500)),
      wholeOf("Q1")(item(1))
    )
    for entity <- Vector(propertyId(1), id(1), id(2), propertyId(1), id(1)) do
      asked.now.updateAndGet(_.plusSeconds(1)): Unit
      asked.live.entities(Vector(entity)) should have size 1
    asked.isWhole()

private object LiveEntitiesSpec:

  private val Soon = 10.seconds

  /** Wikidata that keeps each question waiting till the `end`, and then answers as `there`, or not
    * at all.
    */
  final class SlowBackend(there: Option[Backend[Identity]] = None) extends Backend[Identity]:
    val asked: AtomicInteger = AtomicInteger()
    val isAsked: CountDownLatch = CountDownLatch(1)
    val end: CountDownLatch = CountDownLatch(1)
    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      asked.incrementAndGet(): Unit
      isAsked.countDown()
      end.await()
      there.fold(throw SttpClientException.TimeoutException(request, SocketTimeoutException())):
        _.send(request)
    def close(): Unit = ()
    def monad: MonadError[Identity] = IdentityMonad

  private def liveOver(wikidata: Backend[Identity]): LiveEntities =
    val wiki = Wiki(config, ScriptedBackend.sync())
    LiveEntities(wiki, Wiki(config, wikidata), "ukwiki", () => Instant.EPOCH)

  /** Returns when all of `threads` wait. */
  private def untilWaiting(threads: Vector[Thread]): Unit =
    val until = Soon.fromNow
    def areWaiting = threads.forall(_.getState == Thread.State.WAITING)
    while !areWaiting && until.hasTimeLeft() do Thread.onSpinWait()
    assert(areWaiting)

  def id(number: Int): EntityId = EntityId.parse(s"Q$number").get

  def ids(numbers: Vector[Int]): Vector[String] = numbers.map(number => s"Q$number")

  /** An item as Wikidata writes it, with its id. */
  def item(number: Int): (String, String) = item(number, s"Стаття $number")

  def item(number: Int, page: String): (String, String) =
    s"Q$number" -> textOf(number, page)

  /** An item `to` as Wikidata answers for `from`, which was merged into it. */
  def merged(from: Int, to: Int): (String, String) =
    val redirects = s"""{"redirects":{"from":"Q$from","to":"Q$to"},"""
    s"Q$from" -> (redirects + textOf(to, s"Стаття $to").drop(1))

  def found(number: Int): EntityAnswer =
    EntityAnswer.Found(ujson.write(ujson.read(textOf(number, s"Стаття $number"))))

  private def textOf(number: Int, page: String): String =
    s"""{"type":"item","id":"Q$number","labels":{"uk":{"language":"uk","value":"н$number"}},
         |"descriptions":{},"sitelinks":{"ukwiki":{"site":"ukwiki","title":"$page",
         |"badges":[]}}}""".stripMargin

  def summaryOf(number: Int): Summary = Summary(
    Map("uk" -> s"н$number"),
    Map.empty,
    Map("ukwiki" -> s"Стаття $number"),
    None,
    isThere = true
  )

  def entities(all: (String, String)*): Reply =
    val texts = all.map((id, json) => s""""$id":$json""")
    Reply.json(s"""{"entities":{${texts.mkString(",")}},"success":1}""")

  def wholeOf(ids: String*)(all: (String, String)*): Step = wholeOf(ids*)(entities(all*))

  def wholeOf(ids: String*)(reply: Reply): Step = Step.api(
    "action" -> "wbgetentities",
    "ids" -> ids.mkString("|"),
    "props" -> "aliases|claims|datatype|descriptions|labels|sitelinks"
  )(reply)

  val Names: Vector[(String, String)] =
    Vector("action" -> "wbgetentities", "props" -> "descriptions|labels|sitelinks")

  def namesOf(languages: String, ids: String*)(all: (String, String)*): Step = Step.api(
    Names ++
      Vector("ids" -> ids.mkString("|"), "languages" -> languages, "sitefilter" -> "ukwiki")*
  )(entities(all*))

  def usageAsked(title: String): Vector[(String, String)] = Vector(
    "action" -> "query",
    "prop" -> "wbentityusage",
    "titles" -> title,
    "wbeulimit" -> "max"
  )

  /** The wiki tells what the page `title` takes from which entity. */
  def usageOf(title: String)(used: (String, String)*): Step =
    val rows = used
      .groupMap((id, _) => id)((_, aspect) => aspect)
      .toVector
      .sortBy((id, _) => used.indexWhere((other, _) => other == id))
      .map((id, aspects) => s""""$id":{"aspects":[${aspects.map(a => s"\"$a\"").mkString(",")}]}""")
    Step.api(usageAsked(title)*)(
      Reply.json(
        s"""{"batchcomplete":true,"query":{"pages":[{"pageid":101,"ns":0,"title":"$title",
           |"wbentityusage":{${rows.mkString(",")}}}]}}""".stripMargin
      )
    )

  /** The wiki tells its language, `uk`. */
  val Site: Step = Step.api(
    "action" -> "query",
    "meta" -> "siteinfo",
    "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions"
  )(Reply.fixture("/siteinfo", "site"))

  def linksOf(site: String, titles: String)(all: (String, String)*): Step =
    linksOf(site, titles)(entities(all*))

  def linksOf(site: String, titles: String)(reply: Reply): Step = Step.api(
    "action" -> "wbgetentities",
    "props" -> "sitelinks",
    "sites" -> site,
    "titles" -> titles,
    "sitefilter" -> site
  )(reply)

  private val config = TestWiki.config.copy(retry = RetryPolicy(maxAttempts = 1))

  /** The entities of a wiki that is asked for `own`, while Wikidata is for `there`. */
  final class Asked(own: ScriptedBackend[Identity], there: ScriptedBackend[Identity], room: Long):
    val now: AtomicReference[Instant] = AtomicReference(Instant.parse("2026-01-01T00:00:00Z"))
    val live: LiveEntities =
      LiveEntities(Wiki(config, own), Wiki(config, there), "ukwiki", () => now.get, room)

    def answer(number: Int): EntityAnswer = live.entities(Vector(id(number)))(id(number))

    def summary(number: Int, languages: String*): Option[Summary] =
      live.summaries(Vector(id(number)), languages.toVector, Vector("ukwiki")).get(id(number))

    def isWhole(): Unit =
      own.assertExhausted()
      there.assertExhausted()

  object Asked:
    def apply(own: Step*)(there: Step*): Asked =
      new Asked(ScriptedBackend.sync(own*), ScriptedBackend.sync(there*), LiveEntities.MostWhole)

    def withRoom(room: Long)(own: Step*)(there: Step*): Asked =
      new Asked(ScriptedBackend.sync(own*), ScriptedBackend.sync(there*), room)
