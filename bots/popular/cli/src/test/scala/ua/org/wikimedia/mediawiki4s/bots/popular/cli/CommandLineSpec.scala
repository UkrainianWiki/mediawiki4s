package ua.org.wikimedia.mediawiki4s.bots.popular.cli

import java.nio.file.{Files, Path}
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.{
  CardOptions,
  CardPublish,
  Format,
  MobileFlag,
  Options,
  Publish,
  Selection
}
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.CardSvg

class CommandLineSpec extends AnyFlatSpec with Matchers:

  private val today = LocalDate.of(2026, 12, 21)
  private val cache = Path.of("cache")

  /** With a wiki unless the arguments name one. */
  private def parse(args: String*) =
    val wiki = if args.contains("--wiki") then Vector.empty else Vector("--wiki", "xx.wikipedia")
    CommandLine.parse(wiki ++ args, today, cache)
  private def refused(args: String*): String =
    parse(args*).left.toOption.filterNot(_.helpWanted).get.text

  /** The options of a count's line; a line of the `ui` command fails the case. */
  private def options(args: String*): Either[CommandLine.Stop, Options] =
    parse(args*).map {
      case Invocation.Count(options) => options
      case Invocation.Ui(_, _)       => fail("a count's line read as the ui command")
    }

  "parse" should "read a year with the defaults" in {
    parse("--year", "2025") shouldBe Right(
      Invocation.Count(
        Options(
          "xx.wikipedia",
          LocalDate.of(2025, 1, 1),
          LocalDate.of(2025, 12, 31),
          Selection.Top(50),
          spare = 50,
          allTraffic = false,
          review = None,
          reviewOut = None,
          MobileFlag.Default,
          Format.Text,
          out = None,
          cache,
          connections = 3,
          cards = None,
          publish = None
        )
      )
    )
  }

  it should "read every option" in {
    val args = "--wiki xx.wikibooks --from 2026-02-24 --to 2026-05-24 --min-views 10000 " +
      "--all-traffic --review r.tsv --review-out r.tsv --flag-mobile-below 10 " +
      "--flag-mobile-above 90 --format wiki --out list.txt --cache here --connections 2"
    parse(args.split(' ')*) shouldBe Right(
      Invocation.Count(
        Options(
          "xx.wikibooks",
          LocalDate.of(2026, 2, 24),
          LocalDate.of(2026, 5, 24),
          Selection.AtLeast(10000),
          spare = 0,
          allTraffic = true,
          Some(Path.of("r.tsv")),
          Some(Path.of("r.tsv")),
          MobileFlag(10, 90),
          Format.Wiki,
          Some(Path.of("list.txt")),
          Path.of("here"),
          connections = 2,
          cards = None,
          publish = None
        )
      )
    )
  }

  it should "refuse mobile cut-offs out of order or out of range" in {
    refused(
      "--year",
      "2025",
      "--flag-mobile-below",
      "95",
      "--flag-mobile-above",
      "5"
    ) should include(
      "--flag-mobile-below is less than --flag-mobile-above"
    )
    refused("--year", "2025", "--flag-mobile-above", "101") should include("0 to 100")
    refused("--year", "2025", "--flag-mobile-below", "-1") should include("0 to 100")
  }

  it should "read the cards' options" in {
    options("--year", "2025", "--cards", "out", "--bar-width", "600")
      .map(_.cards) shouldBe Right(
      Some(CardOptions(Path.of("out"), Some(600), CardSvg.DefaultRows))
    )
    options("--year", "2025", "--cards", "out", "--card-rows", "5").map(_.cards) shouldBe Right(
      Some(CardOptions(Path.of("out"), None, 5))
    )
  }

  it should "refuse a card's rows out of range, above --top or without --cards" in {
    val past = (CardSvg.RowRange.end + 1).toString
    refused("--year", "2025", "--cards", "out", "--card-rows", "0") should include("--card-rows")
    refused("--year", "2025", "--cards", "out", "--card-rows", past) should
      include(s"1 to ${CardSvg.RowRange.end.toString}")
    refused("--year", "2025", "--card-rows", "5") should include("need --cards")
    refused("--year", "2025", "--top", "4", "--cards", "out", "--card-rows", "5") should
      include("--card-rows is at most --top")
    parse(
      "--year",
      "2025",
      "--min-views",
      "4",
      "--cards",
      "out",
      "--card-rows",
      "5"
    ).isRight shouldBe
      true
  }

  it should "read the spare rows" in {
    options("--year", "2025", "--top", "10", "--spare", "0").map(_.counted) shouldBe
      Right(Selection.Top(10))
    options("--year", "2025", "--top", "10", "--spare", "5").map(_.counted) shouldBe
      Right(Selection.Top(15))
    options("--year", "2025", "--min-views", "10").map(_.counted) shouldBe
      Right(Selection.AtLeast(10))
  }

  it should "refuse spare rows below 0 or beside --min-views" in {
    refused("--year", "2025", "--spare", "-1") should include("--spare is at least 0")
    refused("--year", "2025", "--min-views", "10", "--spare", "5") should
      include("--spare goes with --top")
  }

  it should "refuse the options the review table replaced" in {
    refused("--year", "2025", "--exclude", "x.tsv") should include("--exclude")
    refused("--year", "2025", "--names", "n.tsv") should include("--names")
    refused("--year", "2025", "--no-default-exclusions") should include("--no-default-exclusions")
  }

  it should "write the list, the table and the cards to different files" in {
    val apart = "--out, --review-out and the cards' files are all different"
    refused("--year", "2025", "--out", "t.tsv", "--review-out", "t.tsv") should include(apart)
    refused("--year", "2025", "--cards", "d", "--review-out", "d/cards.csv") should include(apart)
    refused("--year", "2025", "--review", "t.tsv", "--out", "t.tsv") should include(apart)
    refused("--year", "2025", "--cards", "d", "--review", "d/cards.csv") should include(apart)
    parse("--year", "2025", "--review", "t.tsv", "--review-out", "t.tsv").isRight shouldBe true
  }

  it should "refuse a count beyond the largest whole number" in {
    refused("--year", "2025", "--top", "1", "--spare", Int.MaxValue.toString) should
      include("--top and --spare")
  }

  it should "tell a file reached through a link from the file itself" in {
    val folder = Files.createTempDirectory("options")
    val review = Files.writeString(folder.resolve("review.tsv"), "title\tleave_out\n")
    val link = Files.createSymbolicLink(folder.resolve("list.txt"), review)
    refused("--year", "2025", "--review", review.toString, "--out", link.toString) should
      include("are all different")
    val newOut = folder.resolve("sub")
    Files.createSymbolicLink(newOut, folder)
    refused(
      "--year",
      "2025",
      "--review-out",
      review.toString,
      "--out",
      newOut.resolve("review.tsv").toString
    ) should include("are all different")
  }

  it should "refuse a list written where a card goes" in {
    refused("--year", "2025", "--cards", "out", "--out", "out/blue-square.svg") should
      include("--out")
    refused("--year", "2025", "--cards", "out", "--out", "./out/../out/cards.csv") should
      include("--out")
    parse("--year", "2025", "--cards", "out", "--out", "out/list.txt").isRight shouldBe true
  }

  it should "refuse the cards' options without --cards" in {
    refused("--year", "2025", "--bar-width", "600") should include(
      "--bar-width and --card-rows need --cards"
    )
    refused("--year", "2025", "--cards", "out", "--bar-width", "0") should
      include("--bar-width is at least 1")
  }

  private def published(args: String*) =
    options(Vector("--year", "2025") ++ args*).map(_.publish)

  it should "publish nothing unless asked" in {
    published("--cards", "d") shouldBe Right(None)
  }

  it should "read the list's page, a dry run unless confirmed" in {
    published("--publish-list", "Page", "--confirm") shouldBe
      Right(Some(Publish(Some("Page"), None, confirm = true)))
    published("--publish-list", "Page") shouldBe
      Right(Some(Publish(Some("Page"), None, confirm = false)))
  }

  it should "read the cards' publication with its defaults" in {
    published(
      "--cards",
      "d",
      "--publish-cards",
      "--card-category",
      "A",
      "--card-category",
      "B"
    ) shouldBe Right(
      Some(
        Publish(
          None,
          Some(CardPublish(None, "Cc-by-sa-4.0", Vector("A", "B"), replace = false)),
          confirm = false
        )
      )
    )
  }

  it should "take the canonical prefix off a category" in {
    published(
      "--cards",
      "d",
      "--publish-cards",
      "--card-category",
      "Category:A",
      "--card-category",
      "category: B"
    ).map(_.flatMap(_.cards).map(_.categories)) shouldBe Right(Some(Vector("A", "B")))
  }

  it should "read every option of a publication" in {
    published(
      "--cards",
      "d",
      "--publish-list",
      "Page",
      "--publish-cards",
      "--card-prefix",
      "Example cards",
      "--card-licence",
      "Cc-zero",
      "--replace-cards",
      "--confirm"
    ) shouldBe Right(
      Some(
        Publish(
          Some("Page"),
          Some(CardPublish(Some("Example cards"), "Cc-zero", Vector.empty, replace = true)),
          confirm = true
        )
      )
    )
  }

  it should "refuse --confirm with nothing to publish" in {
    refused("--year", "2025", "--confirm") should
      include("--confirm needs --publish-list or --publish-cards")
  }

  it should "refuse the cards' publication options without --publish-cards" in {
    val need = "--card-prefix, --card-licence, --card-category and --replace-cards need " +
      "--publish-cards"
    val lines = Vector(
      Vector("--replace-cards"),
      Vector("--card-prefix", "p"),
      Vector("--card-licence", "Cc-zero"),
      Vector("--card-category", "A")
    )
    for line <- lines do
      withClue(s"${line.mkString(" ")}: ") {
        refused(Vector("--year", "2025", "--cards", "d") ++ line*) should include(need)
      }
  }

  it should "refuse --publish-cards without --cards" in {
    refused("--year", "2025", "--publish-cards") should include("--publish-cards needs --cards")
  }

  it should "name a publication's refused values by their flags" in {
    refused("--year", "2025", "--publish-list", " ") should include("--publish-list is a page's")
    refused(
      "--year",
      "2025",
      "--cards",
      "d",
      "--publish-cards",
      "--card-prefix",
      "a/b"
    ) should include("--card-prefix: a file name cannot have the character '/'")
    val cards = Vector("--year", "2025", "--cards", "d", "--publish-cards")
    refused(cards ++ Vector("--card-licence", " ")*) should
      include("--card-licence is a licence template's name, not a blank")
    refused(cards ++ Vector("--card-category", "Category:")*) should
      include("--card-category is a category's name, not a blank")
    refused(cards ++ Vector("--card-category", "a|b")*) should
      include("--card-category: a category's name cannot have the character '|'")
  }

  it should "ask for the wiki" in {
    CommandLine.parse(Vector("--year", "2025"), today, cache).left.toOption.get.text should
      include("--wiki")
  }

  it should "refuse a period without counted views" in {
    refused("--year", "2026") should include("must end before today")
    refused("--from", "2026-12-20", "--to", "2026-12-21") should include("must end before today")
    refused("--year", "2015") should include("counted from 2015-07-01")
    refused("--from", "2026-02-02", "--to", "2026-02-01") should include("before the first")
    refused("--from", "2026-02-02") should include("--to")
    refused() should include("--year")
  }

  it should "tell a request for help from an error" in {
    CommandLine.parse(Vector("--help"), today, cache).left.toOption.get.helpWanted shouldBe true
    val stop = parse("--year", "2025", "--help").left.toOption.get
    stop.helpWanted shouldBe true
    stop.text should include("--min-views")
  }

  it should "refuse other wrong values" in {
    refused("--year", "2000000000") should include("four digits")
    refused("--year", "2025", "--top", "0") should include("at least 1")
    refused("--year", "2025", "--wiki", "https://x") should include("{language}.{project}")
    refused("--year", "2025", "--format", "pdf") should include("text, wiki or tsv")
    refused("--year", "2025", "--connections", "4") should include("1 to 3")
    refused("--year", "2025", "--connections", "0") should include("1 to 3")
    refused("--from", "soon", "--to", "2026-02-01") should include("--from is a date")
  }

  /** What the bot prints for a line without arguments: the count's errors and its usage, word for
    * word.
    */
  private val bareLine: String =
    """Missing expected flag --wiki!
      |Missing expected flag (--year or --to)!
      |
      |Usage:
      |    popular --wiki <name> --year <yyyy> [--top <n> | --min-views <n>] [--spare <n>] [--all-traffic] [--review <path>] [--review-out <path>] [--flag-mobile-below <percent>] [--flag-mobile-above <percent>] [--format <string>] [--out <path>] [--cache <path>] [--connections <integer>] [--cards <path>] [--bar-width <px>] [--card-rows <n>] [--publish-list <page>] [--publish-cards] [--card-prefix <text>] [--card-licence <template>] [--card-category <name>]... [--replace-cards] [--confirm]
      |    popular --wiki <name> --from <yyyy-mm-dd> --to <yyyy-mm-dd> [--top <n> | --min-views <n>] [--spare <n>] [--all-traffic] [--review <path>] [--review-out <path>] [--flag-mobile-below <percent>] [--flag-mobile-above <percent>] [--format <string>] [--out <path>] [--cache <path>] [--connections <integer>] [--cards <path>] [--bar-width <px>] [--card-rows <n>] [--publish-list <page>] [--publish-cards] [--card-prefix <text>] [--card-licence <template>] [--card-category <name>]... [--replace-cards] [--confirm]
      |
      |The most read articles of a Wikimedia wiki over a period.
      |
      |Options and flags:
      |    --help
      |        Display this help text.
      |    --wiki <name>
      |        the wiki: {language}.{project}
      |    --year <yyyy>
      |        a whole year
      |    --from <yyyy-mm-dd>
      |        the first day
      |    --to <yyyy-mm-dd>
      |        the last day
      |    --top <n>
      |        how many articles (50)
      |    --min-views <n>
      |        every article with at least so many views
      |    --spare <n>
      |        articles counted beyond --top for the review to leave out (50)
      |    --all-traffic
      |        also count views by crawlers and scripts (REST API, slower)
      |    --review <path>
      |        the review table: what to leave out, the cards' names
      |    --review-out <path>
      |        write the review table, filled with this count, here
      |    --flag-mobile-below <percent>
      |        mark an article with a smaller mobile share (5)
      |    --flag-mobile-above <percent>
      |        mark an article with a larger mobile share (95)
      |    --format <string>
      |        text, wiki (a wikitext table) or tsv (text)
      |    --out <path>
      |        write the list to this file
      |    --cache <path>
      |        folder for the counted parts of the dumps
      |    --connections <integer>
      |        connections to the dumps at once (3, the site's cap)
      |    --cards <path>
      |        write SVG cards of the list's first rows and a sheet here
      |    --bar-width <px>
      |        the longest bar of the Figma template, in pixels
      |    --card-rows <n>
      |        the rows of a card (10)
      |    --publish-list <page>
      |        publish the list on this page of the wiki
      |    --publish-cards
      |        upload the cards to Wikimedia Commons
      |    --card-prefix <text>
      |        what the cards' file names start with
      |    --card-licence <template>
      |        the licence template on Commons (Cc-by-sa-4.0)
      |    --card-category <name>
      |        a category on Commons for the cards, with or without Category: (repeatable)
      |    --replace-cards
      |        upload over files that are there already
      |    --confirm
      |        publish: without it, only show what would be published""".stripMargin

  "a count's line" should "be refused, without arguments, with the count's errors and its usage" in {
    CommandLine.parse(Vector.empty, today, cache) shouldBe
      Left(CommandLine.Stop(bareLine, helpWanted = false))
    CommandLine.parse(Vector("--top", "5"), today, cache) shouldBe
      Left(CommandLine.Stop(bareLine, helpWanted = false))
  }

  /** The text the bot prints for a count's line whose one error is `error`: the error, then the
    * count's usage and options word for word.
    */
  private def before(error: String): String =
    s"$error\n\n" + bareLine.substring(bareLine.indexOf("Usage:"))

  it should "keep its errors beside a request for help, with the count's usage" in {
    val unexpected = before("Unexpected option: --bogus")
    CommandLine.parse(Vector("--bogus", "-h"), today, cache) shouldBe
      Left(CommandLine.Stop(unexpected, helpWanted = true))
    CommandLine.parse(Vector("--bogus", "--help"), today, cache) shouldBe
      Left(CommandLine.Stop(unexpected, helpWanted = true))
  }

  it should "read -h alone as before ui: decline knows only --help, which names both commands" in {
    CommandLine.parse(Vector("-h"), today, cache) shouldBe
      Left(CommandLine.Stop(before("Unexpected option: -h"), helpWanted = true))
    val help = CommandLine.parse(Vector("--help"), today, cache).left.toOption.get
    help.helpWanted shouldBe true
    help.text should include("popular ui")
    help.text should include("--min-views")
    help.text should not include "Unexpected"
  }

  it should "name --wiki without arguments, and not the ui command" in {
    val text = CommandLine.parse(Vector.empty, today, cache).left.toOption.get.text
    text should include("Missing expected flag --wiki!")
    text should not include "command (ui)"
  }

  "the ui command" should "read alone as the ui" in {
    CommandLine.parse(Vector("ui"), today, cache) shouldBe
      Right(Invocation.Ui(browser = true, signInFromInput = false))
  }

  it should "open no browser with --no-browser" in {
    CommandLine.parse(Vector("ui", "--no-browser"), today, cache) shouldBe
      Right(Invocation.Ui(browser = false, signInFromInput = false))
  }

  it should "have its sign-in kept by the program that shows the page only" in {
    CommandLine.parse(Vector("ui", "--no-browser", "--sign-in-from-input"), today, cache) shouldBe
      Right(Invocation.Ui(browser = false, signInFromInput = true))
    val stop =
      CommandLine.parse(Vector("ui", "--sign-in-from-input"), today, cache).left.toOption.get
    stop.helpWanted shouldBe false
    stop.text should include("--sign-in-from-input needs --no-browser")
  }

  "--no-browser" should "be the ui command's alone" in {
    val stop = CommandLine.parse(Vector("--no-browser"), today, cache).left.toOption.get
    stop.helpWanted shouldBe false
    stop.text should include("--no-browser")
  }

  "the ui command" should "take no option of a count" in {
    val stop = CommandLine.parse(Vector("ui", "--top", "5"), today, cache).left.toOption.get
    stop.helpWanted shouldBe false
    stop.text should include("--top")
  }

  it should "give its usage for --help" in {
    val stop = CommandLine.parse(Vector("ui", "--help"), today, cache).left.toOption.get
    stop.helpWanted shouldBe true
    stop.text should include("popular ui")
    stop.text should not include "--min-views"
  }

  it should "be named in the bot's help" in {
    val stop = CommandLine.parse(Vector("--help"), today, cache).left.toOption.get
    stop.text.linesIterator.map(_.trim).toVector should contain("popular ui")
    stop.text should include("the local UI")
  }
