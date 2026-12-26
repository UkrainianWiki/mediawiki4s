package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.net.SocketException
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.{CountDownLatch, TimeUnit}

import scala.collection.mutable.ArrayBuffer
import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{CardSvg, DisplayName, Look, Shape}
import ua.org.wikimedia.mediawiki4s.bots.popular.publish.*
import ua.org.wikimedia.mediawiki4s.cli.{StopSignal, UsageError}
import ua.org.wikimedia.mediawiki4s.id.PageId

class PublisherSpec extends AnyFlatSpec with Matchers:

  private val page = "User:ExampleBot/Popular"
  private val folder: Path = Files.createTempDirectory("publisher")
  private val options = Options(
    "xx.wikipedia",
    LocalDate.of(2026, 1, 1),
    LocalDate.of(2026, 2, 1),
    Selection.Top(1),
    spare = 1,
    allTraffic = false,
    review = None,
    reviewOut = None,
    MobileFlag.Default,
    Format.Text,
    out = None,
    folder.resolve("cache"),
    connections = 3,
    cards = Some(CardOptions(Path.of(""), None, CardSvg.DefaultRows)),
    publish = None
  )

  private val toCommons =
    CardPublish(Some("Example"), CardPublish.DefaultLicence, Vector.empty, false)

  /** A workspace with an ended count and a publisher over a fake wiki, whose bodies run when
    * [[run]] is called.
    */
  private final class Fixture:
    val opened = ArrayBuffer.empty[Publish]
    val writes = ArrayBuffer.empty[String]
    val closed = ArrayBuffer.empty[String]
    val account = AtomicReference("ExampleUser")
    val failing = AtomicReference(Option.empty[Throwable])
    val existing = AtomicReference(Set.empty[String])
    val refusedLogin = AtomicReference(Option.empty[Throwable])
    private val waiting = ArrayBuffer.empty[() => Unit]
    val sources: FakeSources = FakeSources(Map(PageId(1) -> DisplayName("First", None)))
    val workspace: Workspace = Workspace(tell => Engine(sources, tell), body => body())
    workspace.count(options, folder.resolve(s"r${System.nanoTime.toString}.tsv")) shouldBe
      Right(())
    val publisher: Publisher = Publisher(
      workspace,
      (tell, port) => Engine(sources, tell, Some(port), () => LocalDate.of(2026, 3, 1)),
      (publish, _, _, _, stop) =>
        refusedLogin.get.foreach(e => throw e)
        opened += publish
        Port(publish.confirm, stop)
      ,
      body => waiting += body
    )

    def run(): Unit = while waiting.nonEmpty do waiting.remove(0)()

    def previewed(asked: PublishAsked): (String, Vector[String]) =
      publisher.preview(asked) shouldBe Right(())
      publisher.state shouldBe Publication.Working(false, Vector.empty)
      run()
      publisher.state match
        case Publication.Previewed(id, lines) => id -> lines
        case other                            => fail(other.toString)

    private final class Port(confirm: Boolean, stop: StopSignal)
        extends Publishing
        with AutoCloseable:
      val account: Option[String] = Some(Fixture.this.account.get)
      def saveList(page: String, list: String, summary: String): ListSaved =
        if !confirm then ListSaved.DryRun(None, ListPage.created(list))
        else
          stop.duringWrites {
            failing.get.foreach(e => throw e)
            writes += page
          }
          ListSaved.Saved
      def cardsExisting(names: Vector[String]): Set[String] = existing.get.intersect(names.toSet)
      def uploadCard(file: CardFile, svg: Array[Byte], replace: Boolean): CardUploaded =
        if !confirm then CardUploaded.DryRun
        else
          writes += s"${file.name}\n${file.description}"
          CardUploaded.Uploaded
      def close(): Unit = closed += "closed"

  "A preview" should "show what the command line's dry run shows and write nothing" in {
    val f = Fixture()
    val (_, lines) = f.previewed(PublishAsked.List(page))
    lines.head shouldBe s"page $page:"
    lines.exists(_.contains(ListPage.Open)) shouldBe true
    f.opened.map(_.confirm).toVector shouldBe Vector(false)
    f.writes shouldBe empty
    f.closed should have size 1
  }

  it should "be refused without a count, and at the field of a wrong setting" in {
    val f = Fixture()
    val none = Publisher(
      Workspace(tell => Engine(f.sources, tell), _ => ()),
      (tell, _) => Engine(f.sources, tell),
      (_, _, _, _, _) => fail("nothing is opened"),
      body => body()
    )
    none.preview(PublishAsked.List(page)) shouldBe
      Left(PublishRefusal.Held(Vector(Workspace.CountFirst)))
    f.publisher.preview(PublishAsked.List(" ")) shouldBe
      Left(
        PublishRefusal.Fields(
          Vector(Field.PublishList -> "List page is a page's title, not a blank")
        )
      )
    f.publisher.state shouldBe Publication.Idle
  }

  it should "be refused for a list the review leaves short" in {
    val f = Fixture()
    f.workspace.decide(PageId(1), true, Some("no"), None).isRight shouldBe true
    f.workspace.decide(PageId(2), true, Some("no"), None).isRight shouldBe true
    f.publisher.preview(PublishAsked.List(page)) shouldBe
      Left(PublishRefusal.Held(Vector("list short by 1: raise Extra articles and count again")))
  }

  it should "end without anything to confirm when the wiki refuses" in {
    val f = Fixture()
    f.refusedLogin.set(Some(UsageError("the account lacks a right")))
    f.publisher.preview(PublishAsked.List(page)) shouldBe Right(())
    f.run()
    f.publisher.state shouldBe Publication.Done(Vector("the account lacks a right"), false)
    f.publisher.confirm("1") shouldBe Left(Publisher.NotTheLast)
  }

  "The person's word" should "write once what was shown" in {
    val f = Fixture()
    val (id, _) = f.previewed(PublishAsked.List(page))
    f.publisher.confirm(id) shouldBe Right(())
    f.publisher.confirm(id) shouldBe Right(())
    f.run()
    f.writes.toVector shouldBe Vector(page)
    f.opened.map(_.confirm).toVector shouldBe Vector(false, true)
    f.publisher.state shouldBe Publication.Done(Vector(s"saved $page"), true)
    f.publisher.confirm(id) shouldBe Left(Publisher.NotTheLast)
    f.run()
    f.writes should have size 1
  }

  it should "count for the last preview only" in {
    val f = Fixture()
    val (first, _) = f.previewed(PublishAsked.List(page))
    val (second, _) = f.previewed(PublishAsked.List(s"$page/2"))
    f.publisher.confirm(first) shouldBe Left(Publisher.NotTheLast)
    f.publisher.confirm(second) shouldBe Right(())
    f.run()
    f.writes.toVector shouldBe Vector(s"$page/2")
  }

  it should "not write a list the person has changed since" in {
    val f = Fixture()
    val (id, _) = f.previewed(PublishAsked.List(page))
    f.workspace.decide(PageId(1), true, Some("a list"), None).isRight shouldBe true
    f.publisher.confirm(id) shouldBe Left(Publisher.Changed)
    f.publisher.state shouldBe Publication.Idle
    f.run()
    f.writes shouldBe empty
  }

  it should "not write as another account than the preview's" in {
    val f = Fixture()
    val (id, _) = f.previewed(PublishAsked.List(page))
    f.account.set("ExampleBot")
    f.publisher.confirm(id) shouldBe Right(())
    f.run()
    f.writes shouldBe empty
    f.publisher.state shouldBe Publication.Done(
      Vector("nothing published: the preview was another account's; preview again"),
      false
    )
  }

  it should "say that a failed write's outcome is not known" in {
    val f = Fixture()
    val (id, _) = f.previewed(PublishAsked.List(page))
    f.failing.set(Some(SocketException("a secret detail")))
    f.publisher.confirm(id) shouldBe Right(())
    f.run()
    f.publisher.state match
      case Publication.Done(lines, false) =>
        lines.last should include("may have been saved")
        lines.mkString should not include "secret"
      case other => fail(other.toString)
    f.closed should have size 2
  }

  "The cards" should "link the page this server saved the same count's list on" in {
    val f = Fixture()
    val (_, before) = f.previewed(PublishAsked.Cards(toCommons))
    before.mkString should not include page
    val (list, _) = f.previewed(PublishAsked.List(page))
    f.publisher.confirm(list) shouldBe Right(())
    f.run()
    val (cards, shown) = f.previewed(PublishAsked.Cards(toCommons))
    shown.mkString should include(page)
    f.publisher.confirm(cards) shouldBe Right(())
    f.run()
    f.writes should have size 5
    f.writes.tail.foreach(_ should include(page))
  }

  it should "tell the page's way to replace those on Commons" in {
    val f = Fixture()
    f.existing.set(
      Set(CardFiles.name("Example", Look.Blue, Shape.Square, options.from, options.to))
    )
    f.publisher.preview(PublishAsked.Cards(toCommons)) shouldBe Right(())
    f.run()
    f.publisher.state match
      case Publication.Done(lines, false) =>
        lines.head should endWith(
          "exists on Commons: tick \"Replace the cards that are on Commons\""
        )
      case other => fail(other.toString)
  }

  "Stopping" should "wait for the write in flight and start no other" in {
    val f = Fixture()
    val entered = CountDownLatch(1)
    val open = CountDownLatch(1)
    val publisher = Publisher(
      f.workspace,
      (tell, port) => Engine(f.sources, tell, Some(port)),
      (publish, _, _, _, stop) =>
        if publish.confirm then
          entered.countDown()
          open.await()
          stop.requested shouldBe true
        new Publishing with AutoCloseable:
          val account: Option[String] = None
          def saveList(page: String, list: String, summary: String): ListSaved =
            if publish.confirm then ListSaved.Saved else ListSaved.DryRun(None, list)
          def cardsExisting(names: Vector[String]): Set[String] = Set.empty
          def uploadCard(file: CardFile, svg: Array[Byte], replace: Boolean): CardUploaded =
            CardUploaded.DryRun
          def close(): Unit = ()
      ,
      body => Thread.ofVirtual.start(() => body()): Unit
    )
    publisher.stop(1.minute)
    publisher.preview(PublishAsked.List(page)) shouldBe Right(())
    val id = Iterator
      .continually(publisher.state)
      .collectFirst { case Publication.Previewed(id, _) => id }
      .getOrElse(fail("no preview"))
    publisher.confirm(id) shouldBe Right(())
    entered.await(1, TimeUnit.MINUTES) shouldBe true
    publisher.stop(10.millis)
    publisher.state shouldBe Publication.Working(true, Vector.empty)
    val waiting = Thread.ofVirtual.start(() => publisher.stop(1.minute))
    open.countDown()
    waiting.join()
    publisher.state shouldBe Publication.Done(Vector(s"saved $page"), true)
  }
