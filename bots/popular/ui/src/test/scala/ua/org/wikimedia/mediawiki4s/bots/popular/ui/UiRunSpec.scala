package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{Cards, DisplayName}
import ua.org.wikimedia.mediawiki4s.bots.popular.review.{Decision, Verdict}
import ua.org.wikimedia.mediawiki4s.bots.ui.{Guard, Response}
import ua.org.wikimedia.mediawiki4s.id.PageId

/** A whole run through the page, as a browser sends it, against the command line's run. */
class UiRunSpec extends AnyFlatSpec with Matchers:

  private val today = LocalDate.of(2026, 12, 21)
  private val token = "0123456789abcdef0123456789abcdef"
  private val port = 4321
  private val own = Some("127.0.0.1:4321")
  private val suggested: Map[PageId, DisplayName] = Map(
    PageId(1) -> DisplayName("First", None),
    PageId(2) -> DisplayName("Second", None)
  )

  private def body(fields: Vector[(String, String)]): String =
    fields
      .map((name, value) => s"${URLEncoder.encode(name, UTF_8)}=${URLEncoder.encode(value, UTF_8)}")
      .mkString("&")

  "a run driven through the page" should "write what the command line's run writes" in {
    val folder = Files.createTempDirectory("ui-run")
    val cache = folder.resolve("cache")
    val review = folder.resolve("review.tsv")
    val workspace = Workspace(tell => Engine(FakeSources(suggested), tell), run => run())
    val guard = Guard(token, port, Handlers(workspace, () => today, cache))
    def post(path: String, fields: (String, String)*): Response =
      guard(
        "POST",
        s"/$token/$path",
        own,
        None,
        Right(body(fields.toVector).getBytes(UTF_8).toVector)
      )

    val form = Vector(
      "language" -> "xx.wiki",
      "period" -> "dates",
      "from" -> "2026-01-01",
      "to" -> "2026-02-01",
      "selection" -> "top",
      "top" -> "1",
      "spare" -> "1",
      "review" -> review.toString
    )
    post("count", form*).status shouldBe 200
    post("review/1", "reason" -> "", "card_name" -> "Uno & one").status shouldBe 200
    post(
      "review/2",
      "leave_out" -> "on",
      "reason" -> "a stub",
      "card_name" -> ""
    ).status shouldBe 200
    val page = folder.resolve("page")
    Files.createDirectories(page)
    val written = post(
      "write",
      "format" -> "wiki",
      "folder" -> page.toString,
      "copy" -> "on"
    )
    written.status shouldBe 200

    val line = folder.resolve("line")
    Files.createDirectories(line)
    val counted = RunForm.options(form, today, cache).getOrElse(fail("the form is refused"))
    val options = counted.head.copy(
      format = Format.Wiki,
      out = Some(line.resolve("list.txt")),
      reviewOut = Some(line.resolve("table.tsv")),
      cards = counted.head.cards.map(_.copy(folder = line.resolve("cards")))
    )
    val decisions = Vector(
      Decision(Some(PageId(1)), PageTitle("One"), Some("Uno & one"), Verdict.Open),
      Decision(Some(PageId(2)), PageTitle("Two"), None, Verdict.Out(Some("a stub")))
    )
    val printed = Vector.newBuilder[String]
    Engine(FakeSources(suggested), _ => ()).run(options, Right(decisions), printed += _) shouldBe
      Outcome.Done
    printed.result() shouldBe Vector.empty[String]

    val named = "xx.wiki-2026-01-01-to-2026-02-01"
    def bytes(path: Path): Vector[Byte] = Files.readAllBytes(path).toVector
    bytes(page.resolve(s"list-$named.txt")) shouldBe bytes(line.resolve("list.txt"))
    bytes(page.resolve(s"review-$named.tsv")) shouldBe bytes(line.resolve("table.tsv"))
    val cards = Cards.files(page.resolve(s"cards-$named")).zip(Cards.files(line.resolve("cards")))
    cards.size shouldBe 5
    cards.foreach((ours, theirs) => bytes(ours) shouldBe bytes(theirs))
    Files.readString(page.resolve(s"cards-$named").resolve("cards.csv"), UTF_8) should include(
      "Uno & one"
    )
  }
