package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.util.concurrent.{CountDownLatch, TimeUnit}

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.Outcome
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run.Workspace
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.{BudgetFixture, Handlers, StatementRequests}
import ua.org.wikimedia.mediawiki4s.bots.ui.Method

/** The requests by which a person puts payments of a bank's statement on lines of the budget. */
class BudgetPaymentsSpec extends AnyFlatSpec with StatementRequests:
  import BudgetFixture.*

  /** A line that the budget does not have, as the file of the choices has it. */
  private val Gone = "\tmain\t2026\texample-old"

  "A statement without a line" should "be chosen, and tell its payments in one answer alone" in {
    val of = stated("2026-01-10;100.50;7", "2026-01-12;-20;8", ";5;9")
    val seen = view(of)
    seen("tables")("chosen")(0)("asked") shouldBe Chosen
    notPlaced(seen) should contain theSameElementsAs Vector(("no-line", 1.0), ("no-date", 1.0))
    val answer = single(of)
    (answer("year").num, answer("version").str, answer("canSave").bool) shouldBe (2026, "", true)
    answer("tables") shouldBe ujson.Arr(ujson.Obj("name" -> Statement, "problem" -> Null))
    answer("payments").arr.map(_("document").str) shouldBe Vector("8", "7", "9")
    answer("payments")(1) shouldBe ujson.Obj(
      "table" -> Statement,
      "row" -> 2,
      "day" -> "2026-01-10",
      "amount" -> "100.50",
      "currency" -> "USD",
      "document" -> "7",
      "nth" -> 1,
      "of" -> 1,
      "payee" -> s"$Payee 1",
      "purpose" -> s"$Purpose 1",
      "written" -> "",
      "others" -> ujson.Arr(),
      "maybeIn" -> ujson.Arr(),
      "parts" -> ujson.Arr(
        ujson.Obj(
          "amount" -> "100.50",
          "category" -> Null,
          "line" -> Null,
          "named" -> Null,
          "noGrant" -> false,
          "reason" -> "no-line",
          "needsLine" -> true
        )
      ),
      "choice" -> Null,
      "suggested" -> ujson.Arr(),
      "suggestedCategories" -> ujson.Arr(),
      "lacks" -> ujson.Arr()
    )
    // Nobody can choose for a payment without its day.
    val undated = answer("payments")(2)
    (undated("day"), undated("nth"), undated("of")) shouldBe (Null, Null, Null)
    undated("lacks") shouldBe ujson.Arr("day")
    single(of, 2027)("payments").arr.map(_("document").str) shouldBe Vector("9")
    of.has(Choices) shouldBe false
    nothingOfPeople(of)
  }

  "PUT api/budget/payments" should "put payments on lines, and take that back" in {
    val of = stated("2026-01-10;100;7", "2026-01-12;-20;8", "2026-01-13;5;9")
    val after = ok(
      save(
        of,
        put(paid(of, "7"), on("example-prizes")),
        put(paid(of, "8"), on("example-prizes")),
        put(paid(of, "9"), ofNoGrant())
      )
    )
    spent(after, "example-prizes") shouldBe "80"
    after("unused") shouldBe ujson.Arr()
    of.text(Choices) shouldBe Header +
      "2026-01-10\t100\tUSD\t7\t\tmain\t2026\texample-prizes\t\t\t\n" +
      "2026-01-12\t-20\tUSD\t8\t\tmain\t2026\texample-prizes\t\t\t\n" +
      "2026-01-13\t5\tUSD\t9\t\t\t\t\tyes\t\t\n"
    val sums = after("payments")
    sums("version") shouldBe single(of)("version")
    sums("noGrant") shouldBe ujson.Obj(
      "paid" -> ujson.Obj(
        "rows" -> 1,
        "sums" -> ujson.Arr(ujson.Obj("currency" -> "USD", "amount" -> "5")),
        "unsummed" -> 0
      ),
      "received" -> ujson.Obj("rows" -> 0, "sums" -> ujson.Arr(), "unsummed" -> 0)
    )
    ok(of.get(2027))("payments")("noGrant") shouldBe Null
    val seven = paid(of, "7")
    seven("parts")(0) shouldBe ujson.Obj(
      "amount" -> "100",
      "category" -> Null,
      "line" -> ujson.Obj("fund" -> "main", "year" -> 2026, "key" -> "example-prizes"),
      "named" -> ujson.Obj("fund" -> "main", "year" -> 2026, "key" -> "example-prizes"),
      "noGrant" -> false,
      "reason" -> Null,
      "needsLine" -> false
    )
    seven("choice") shouldBe ujson.Arr(on("example-prizes"))
    paid(of, "9")("parts")(0)("noGrant").bool shouldBe true
    paid(of, "9")("choice") shouldBe ujson.Arr(ofNoGrant())
    // Another line in its place, and one taken back.
    val moved = ok(save(of, put(seven, on("example-postage")), put(paid(of, "8"))))
    (spent(moved, "example-postage"), notPlaced(moved)) shouldBe ("100", Vector(("no-line", 0.0)))
    of.text(Choices).linesIterator.size shouldBe 3
    nothingOfPeople(of)
  }

  it should "divide a payment, and refuse parts that do not make it" in {
    val of = stated("2026-01-10;100;7", "2026-01-12;-20;8")
    def refused(document: String, parts: ujson.Value*) =
      why(save(of, put(paid(of, document), parts*)), 422) should include("parts")
      of.has(Choices) shouldBe false
    refused("7", on("example-prizes", "60"), on("example-postage", "39.99"))
    refused("7", on("example-prizes", "120"), on("example-postage", "-20"))
    refused("7", on("example-prizes", "99"))
    refused("7", on("example-prizes"), on("example-postage"))
    refused("8", on("example-prizes", "10"), on("example-postage", "10"))
    val parts =
      Vector(on("example-prizes", "60"), on("example-postage", "30.5"), ofNoGrant("9.5"))
    val after = ok(save(of, put(paid(of, "7"), parts*)))
    (spent(after, "example-prizes"), spent(after, "example-postage")) shouldBe ("60", "30.5")
    after("payments")("noGrant")("paid")("sums")(0)("amount").str shouldBe "9.5"
    paid(of, "7")("choice") shouldBe ujson.Arr(parts*)
  }

  it should "keep a choice in newer and overlapping statements, and ask of the new alone" in {
    val of = stated("2026-01-10;100;0007", "2026-01-12;50;8")
    ok(save(of, put(paid(of, "7"), on("example-prizes")))): Unit
    state(of, "2026-01-12;50;8", "2026-01-10;100;7", "2026-01-15;30;9")
    val newer = view(of)
    (spent(newer, "example-prizes"), notPlaced(newer)) shouldBe ("100", Vector(("no-line", 2.0)))
    told(newer) shouldBe (0, 0, 0)
    // A corrected amount is another payment.
    state(of, "2026-01-10;101;7")
    val corrected = view(of)
    (spent(corrected, "example-prizes"), told(corrected)) shouldBe ("0", (1, 0, 0))
    val unused = single(of)("unused")
    unused shouldBe ujson.Arr(
      ujson.Obj(
        "day" -> "2026-01-10",
        "amount" -> "100",
        "currency" -> "USD",
        "document" -> "7",
        "nth" -> 1,
        "of" -> 1,
        "choice" -> ujson.Arr(on("example-prizes"))
      )
    )
    // It can only be taken back.
    why(save(of, put(unused(0), on("example-postage"))), 409) should include("payment")
    told(ok(save(of, put(unused(0))))) shouldBe (0, 0, 0)
    single(of)("unused") shouldBe ujson.Arr()
  }

  it should "tell equal payments apart, and ask again once there is a third" in {
    val of = stated("2026-01-10;100;", "2026-01-10;100;")
    val (first, second) = (payments(of)(0), payments(of)(1))
    (first("nth").num, second("nth").num, second("of").num) shouldBe (1, 2, 2)
    val two = ok(save(of, put(first, on("example-prizes")), put(second, on("example-postage"))))
    (spent(two, "example-prizes"), spent(two, "example-postage")) shouldBe ("100", "100")
    of.text(Choices) should include("\t2 of 2\t")
    state(of, "2026-01-10;100;", "2026-01-10;100;", "2026-01-10;100;")
    val three = view(of)
    (told(three), notPlaced(three)) shouldBe ((0, 2, 0), Vector(("no-line", 3.0)))
    single(of)("unused").arr should have size 2
    // What was said of two is of no use once a person was asked about the three.
    val chosen = ok(save(of, put(payments(of)(2), on("example-prizes"))))
    (told(chosen), spent(chosen, "example-prizes")) shouldBe ((0, 0, 0), "100")
    of.text(Choices).linesIterator.toVector.drop(1) shouldBe
      Vector("2026-01-10\t100\tUSD\t\t3 of 3\tmain\t2026\texample-prizes\t\t\t")
    why(save(of, put(first, on("example-prizes"))), 409) should include("payment")
  }

  it should "drop what was said of equal payments only when every table was read" in {
    val of = stated("2026-01-10;100;", "2026-01-10;100;")
    val other = "other.csv"
    of.write(other, "Day;Sum;Document\n2026-01-10;100;\n")
    val bare = having(Columns, "payee" -> Null, "purpose" -> Null, "taxNumber" -> Null)
    ok(choose(of, Chosen, having(Chosen, "file" -> other, "columns" -> bare))): Unit
    val all = payments(of)
    val (alone, two) = all.partition(_("of").num == 1)
    (alone.size, two.size) shouldBe (1, 2)
    ok(save(of, two.map(put(_, on("example-prizes")))*)): Unit
    val whole = of.text(Statement)
    // The bank's program is still writing it.
    of.write(Statement, "Day\n")
    val after = ok(save(of, put(alone(0), on("example-postage"))))
    (spent(after, "example-postage"), told(after)) shouldBe ("100", (0, 2, 0))
    of.text(Choices).linesIterator.toVector.drop(1).map(_.split('\t')(4)) should
      contain theSameElementsAs Vector("1 of 2", "2 of 2", "")
    of.write(Statement, whole)
    val again = view(of)
    (spent(again, "example-prizes"), told(again)) shouldBe ("200", (0, 0, 0))
  }

  it should "suggest the line of the payee's latest payments, which counts nothing" in {
    val of = planned()
    stateTo(
      of,
      "2026-01-10;1;1" -> 1,
      "2026-01-11;2;2" -> 1,
      "2026-01-12;4;3" -> 1,
      "2026-01-13;8;4" -> 2
    )
    ok(choose(of, Chosen)): Unit
    ok(
      save(
        of,
        put(paid(of, "1"), on("example-prizes")),
        put(paid(of, "2"), on("example-postage"))
      )
    ): Unit
    def line(key: String) = ujson.Obj("fund" -> "main", "year" -> 2026, "key" -> key)
    paid(of, "3")("suggested") shouldBe ujson.Arr(line("example-postage"), line("example-prizes"))
    paid(of, "4")("suggested") shouldBe ujson.Arr()
    paid(of, "1")("suggested") shouldBe ujson.Arr()
    notPlaced(view(of)) shouldBe Vector(("no-line", 2.0))
  }

  it should "count a payment in other money once there is a rate, by its own sum" in {
    val of = planned()
    state(of, "2026-01-10;400;7")
    ok(choose(of, having(Chosen, "currency" -> "XXX"))): Unit
    val without = ok(save(of, put(paid(of, "7"), on("example-prizes"))))
    notPlaced(without) shouldBe Vector(("no-rate", 1.0))
    paid(of, "7")("parts")(0)("reason").str shouldBe "no-rate"
    val rate = ujson.Obj("currency" -> "USD", "local" -> "XXX", "period" -> "2026", "rate" -> "40")
    val rates =
      ujson.Obj("version" -> without("version"), "year" -> 2026, "rates" -> ujson.Arr(rate))
    spent(ok(of.put("rates", rates)), "example-prizes") shouldBe "10"
  }

  it should "know a payment again where the money received has a column of its own" in {
    val of = stated("2026-01-10;100;7", "2026-01-12;-20;8")
    ok(
      save(
        of,
        put(paid(of, "7"), on("example-prizes")),
        put(paid(of, "8"), on("example-prizes"))
      )
    ): Unit
    of.write(Statement, "Day;Sum;Received;Document\n2026-01-10;100;;7\n2026-01-12;;20;8\n")
    val columns = having(
      Columns,
      "payments" -> "own-column",
      "received" -> "Received",
      "payee" -> Null,
      "purpose" -> Null,
      "taxNumber" -> Null
    )
    val after = ok(choose(of, having(Chosen, "columns" -> columns)))
    (spent(after, "example-prizes"), told(after)) shouldBe ("80", (0, 0, 0))
  }

  it should "be refused on another version of the file, and write nothing" in {
    val of = stated("2026-01-10;100;7", "2026-01-12;50;8")
    val old = asked(of, put(paid(of, "8"), on("example-postage")))
    ok(save(of, put(paid(of, "7"), on("example-prizes")))): Unit
    val before = of.text(Choices)
    why(of.put("payments", old), 412) should include("changed")
    of.text(Choices) shouldBe before
  }

  it should "be refused whole where one payment, line or part cannot be" in {
    val of = stated("2026-01-10;100;7", "2026-01-12;50;8")
    val fine = put(paid(of, "7"), on("example-prizes"))
    val eight = paid(of, "8")
    def refused(status: Int, chosen: ujson.Value*) =
      val said = why(save(of, chosen*), status)
      of.has(Choices) shouldBe false
      said
    refused(409, fine, put(having(eight.obj, "amount" -> "51"), on("example-prizes")))
    refused(409, fine, put(having(eight.obj, "nth" -> 1, "of" -> 2), on("example-prizes")))
    refused(409, fine, put(eight, on("nothing"))) should include("line")
    refused(409, fine, put(eight, on("total"))) should include("line")
    refused(409, fine, put(eight, having(on("example-prizes"), "year" -> 2027)))
    refused(409, fine, put(eight, having(on("example-prizes"), "fund" -> "nobody")))
    refused(422, fine, put(eight, on("example-prizes")), fine) should include("twice")
    of.write(Statement, "nothing")
    val gone = asked(of, put(eight, on("example-prizes")))
    why(of.put("payments", gone), 409) should include("payment")
  }

  it should "keep the line that a payment has, though the budget has it no more" in {
    val of = stated("2026-01-10;100;7", "2026-01-12;50;8")
    ok(
      save(
        of,
        put(paid(of, "7"), on("example-prizes")),
        put(paid(of, "8"), on("example-prizes"))
      )
    ): Unit
    of.write(Choices, of.text(Choices).replace("8\t\tmain\t2026\texample-prizes", s"8\t$Gone"))
    of.write(Choices, of.text(Choices).replace("7\t\tmain\t2026\texample-prizes", s"7\t$Gone"))
    val old = on("example-old")
    paid(of, "8")("choice") shouldBe ujson.Arr(old)
    val withCategory = having(old, "category" -> "food")
    def saved(chosen: ujson.Value*) =
      of.put("payments", having(asked(of, chosen*), "offered" -> "en"))
    ok(saved(put(paid(of, "7"), withCategory), put(paid(of, "8"), withCategory))): Unit
    of.text(Choices).linesIterator.count(_.contains(Gone)) shouldBe 2
    // On another line it goes, and an undo puts it back.
    val moved = saved(put(paid(of, "7"), on("example-prizes")), put(paid(of, "8"), withCategory))
    ok(moved): Unit
    ok(saved(put(paid(of, "7"), withCategory))): Unit
    paid(of, "7")("choice") shouldBe ujson.Arr(withCategory)
    // Another payment does not get it by that.
    state(of, "2026-01-10;100;7", "2026-01-12;50;8", "2026-01-15;30;9")
    why(save(of, put(paid(of, "9"), old)), 409) should include("line")
  }

  it should "tell by day and sum of which payments it is refused" in {
    val of = stated("2026-01-10;100;7", "2026-01-12;50;8", "2026-01-13;30.50;9")
    val chosen = put(paid(of, "7"), on("example-prizes"))
    val line = why(
      save(of, chosen, put(paid(of, "8"), on("nothing")), put(paid(of, "9"), on("nothing"))),
      409
    )
    line should include("2026-01-12, 50 USD; 2026-01-13, 30.50 USD")
    line should not include "2026-01-10"
    val category = put(paid(of, "8"), part("category" -> "nothing"))
    why(save(of, chosen, category), 409) should include("2026-01-12, 50 USD")
    val none = put(having(paid(of, "8").obj, "amount" -> "51"), on("example-prizes"))
    why(save(of, chosen, none), 409) should include("2026-01-12, 51 USD")
  }

  it should "be refused with a field that it does not know, whatever it holds" in {
    val of = stated("2026-01-10;100;7")
    val whole = put(paid(of, "7"), on("example-prizes"))
    def bad(body: ujson.Value) =
      withClue(ujson.write(body))(answer(of.put("payments", body), 400): Unit)
      of.has(Choices) shouldBe false
    bad(having(asked(of, whole), "payee" -> s"$Payee 1"))
    bad(asked(of, having(whole, "payee" -> s"$Payee 1")))
    bad(asked(of, having(whole, "purpose" -> s"$Purpose 1")))
    bad(asked(of, put(paid(of, "7"), having(on("example-prizes"), "account" -> Account))))
    bad(asked(of))
    for key <- whole.value.keys.toVector do
      bad(asked(of, ujson.Obj.from(whole.value.toVector.filterNot((name, _) => name == key))))
    bad(asked(of, having(whole, "nth" -> 2)))
    bad(asked(of, having(whole, "nth" -> 0)))
    bad(asked(of, having(whole, "amount" -> "1e5")))
    bad(asked(of, having(whole, "day" -> "10.01.2026")))
    val one = on("example-prizes")
    for part <- Vector[(String, ujson.Value)](
        "fund" -> Null,
        "key" -> Null,
        "noGrant" -> true,
        "noGrant" -> Null,
        "category" -> s"$Purpose 1",
        "category" -> ""
      )
    do bad(asked(of, put(paid(of, "7"), having(one, part))))
    for key <- one.value.keys.toVector do
      val less = ujson.Obj.from(one.value.toVector.filterNot((name, _) => name == key))
      bad(asked(of, put(paid(of, "7"), less)))
    bad(having(asked(of, whole), "offered" -> Purpose))
  }

  it should "take 1,500 payments at once" in {
    val many = 1500
    val of = stated(Vector.tabulate(many)(at => s"2026-01-10;0.01;${(at + 1).toString}")*)
    val all = payments(of).map(put(_, on("example-prizes")))
    all should have size many
    val after = ok(save(of, all*))
    (spent(after, "example-prizes"), after("unused")) shouldBe ("15.00", ujson.Arr())
    of.text(Choices).linesIterator.size shouldBe many + 1
  }

  "POST api/budget/payments/sums" should "add up payments, each currency by itself" in {
    val of = stated("2026-01-10;100.50;7", "2026-01-12;-20;8", "2026-01-13;5;9")
    def sums(all: ujson.Value*) = of.post("payments/sums", ujson.Obj("payments" -> ujson.Arr(all*)))
    val names = payments(of).map(of => ujson.Obj.from(Named.map(key => key -> of(key))))
    def tally(rows: Int, of: (String, String)*) = ujson.Obj(
      "rows" -> rows,
      "sums" -> ujson.Arr.from(
        of.map((currency, amount) => ujson.Obj("currency" -> currency, "amount" -> amount))
      ),
      "unsummed" -> 0
    )
    ok(sums(names*)) shouldBe
      ujson.Obj("paid" -> tally(2, "USD" -> "105.50"), "received" -> tally(1, "USD" -> "20"))
    val other = having(names(0), "currency" -> "EUR", "amount" -> "1")
    ok(sums(names(2), other))("paid") shouldBe tally(2, "EUR" -> "1", "USD" -> "100.50")
    answer(sums(having(names(0), "payee" -> s"$Payee 1")), 400): Unit
    answer(sums(), 400): Unit
    of.has(Choices) shouldBe false
  }

  "PUT api/budget/payments" should "take its own method, and the answer with single payments its own" in {
    val of = planned()
    of.post("payments", Null).status shouldBe 405
    of.put("payments", Null).status shouldBe 400
    of.put("payments/2026", Null).status shouldBe 405
    of.request(Method.Get, "api/budget/payments", Null).status shouldBe 405
  }

  "A payment whose money is not certain" should "tell what it lacks" in {
    val of = planned()
    of.write(Statement, "Day;Sum;Money;Own\n2026-01-30;7;;0\n2026-01-31;;USD;\n;8;?;0\n")
    val columns = having(
      Columns,
      "currency" -> "Money",
      "inFund" -> "Own",
      "payee" -> Null,
      "purpose" -> Null,
      "taxNumber" -> Null,
      "document" -> Null
    )
    ok(choose(of, having(Chosen, "columns" -> columns, "currency" -> Null))): Unit
    val seen = payments(of).map(of => (of("row").num, of("nth"), of("lacks")))
    seen should contain theSameElementsAs Vector(
      (2.0, Null, ujson.Arr("currency")),
      (3.0, Null, ujson.Arr("amount")),
      (4.0, Null, ujson.Arr("day", "currency"))
    )
  }

  "The list of a year" should "have every payment that the year's numbers tell" in {
    val of = planned()
    of.write(Statement, "Day;Sum;Of\n2026-01-30;7;2027\n2026-01-31;8;2026\n2026-01-31;9;?\n")
    val columns = having(
      Columns,
      "year" -> "Of",
      "payee" -> Null,
      "purpose" -> Null,
      "taxNumber" -> Null,
      "document" -> Null
    )
    ok(choose(of, having(Chosen, "columns" -> columns))): Unit
    def rows(year: Int) = single(of, year)("payments").arr.map(_("amount").str).toSet
    def numbers(year: Int) = notPlaced(ok(of.get(year))).toMap
    (numbers(2026), rows(2026)) shouldBe
      (Map("no-line" -> 1.0, "no-year" -> 1.0), Set("7", "8", "9"))
    (numbers(2027), rows(2027)) shouldBe (Map("no-line" -> 1.0, "no-year" -> 1.0), Set("7", "9"))
  }

  "A statement" should "leave no fund certain on which its payments may be put" in {
    val of = stated("2026-01-10;100;7", "2026-01-12;50;8")
    val seen = view(of)
    val camp = ujson.Obj(
      "id" -> Null,
      "name" -> "Camp",
      "currency" -> "USD",
      "first" -> "2026-01-01",
      "last" -> "2026-06-30",
      "byYear" -> false
    )
    val funds = ujson.Obj(
      "version" -> seen("version"),
      "year" -> 2026,
      "funds" -> ujson.Arr(seen("funds")(0), camp)
    )
    ok(of.put("funds", funds)): Unit
    ok(choose(of, having(Chosen, "fund" -> "camp"))): Unit
    def spentOfMain(view: ujson.Value) = line(view, "example-prizes")("spent")
    val open = ok(save(of, put(paid(of, "7"), on("example-prizes"))))
    spentOfMain(open) shouldBe ujson.Obj("amount" -> "100", "atLeast" -> true)
    val all = ok(save(of, put(paid(of, "8"), ofNoGrant())))
    spentOfMain(all) shouldBe ujson.Obj("amount" -> "100", "atLeast" -> false)
  }

  /** A statement of two payments without headings, with the columns that its first row would name.
    */
  private def bare(of: BudgetFixture): ujson.Obj =
    state(of, "2026-01-10;100.50;7", "2026-01-12;50;8")
    of.write(Statement, of.text(Statement).linesWithSeparators.drop(1).mkString)
    having(
      Columns,
      "head" -> 1,
      "date" -> "2026-01-10",
      "amount" -> "100.50",
      "document" -> "7",
      "payee" -> s"$Payee 1",
      "purpose" -> s"$Purpose 1",
      "taxNumber" -> s"${Tax}1",
      "otherAccount" -> Account
    )

  private val Lettered = having(
    Columns,
    "head" -> 0,
    "date" -> "A",
    "amount" -> "B",
    "document" -> "C",
    "payee" -> "D",
    "purpose" -> "E",
    "taxNumber" -> "F",
    "otherAccount" -> "G"
  )

  "A payment that a person takes for the headings" should "name no column, and be written nowhere" in {
    val of = planned()
    val columns = bare(of)
    val headings =
      ujson.Obj("file" -> Statement, "sheet" -> Null, "head" -> 1, "separator" -> Null)
    val told = ok(of.post("expenses/headings", headings))
    (told("problem")("problem").str, told("problem")("values"), told("columns")) shouldBe
      ("payment-row", ujson.Arr("1"), ujson.Arr())
    for head <- Vector[ujson.Value](1, Null, 2) do
      withClue(head) {
        val asked = having(Chosen, "columns" -> having(columns, "head" -> head))
        val said = why(choose(of, asked), 422)
        for word <- Vector("100.50", "2026-01-10") do said should not include word
        of.has(Settings) shouldBe false
      }
    val seen = ok(choose(of, having(Chosen, "columns" -> Lettered)))
    seen("tables")("chosen")(0)("rows").num shouldBe 2
    nothingOfPeople(of)
  }

  it should "not be shown when it was written before, and its table asks for the columns again" in {
    val of = planned()
    val columns = bare(of)
    val more = "more.csv"
    of.write(more, "Day;Sum;Document\n2026-01-15;30;9\n")
    val other = having(
      Chosen,
      "file" -> more,
      "columns" -> having(Columns, "payee" -> Null, "purpose" -> Null, "taxNumber" -> Null)
    )
    val old = having(Chosen, "columns" -> columns)
    ok(choose(of, other)): Unit
    for (file, head) <- Vector[(Boolean, ujson.Value)]((true, 1), (true, Null), (false, 1)) do
      withClue((file, head)) {
        if !file then of.write(Statement, "Nothing;of;it\n")
        val written = having(old, "columns" -> having(columns, "head" -> head))
        val settings = ujson.read(of.text(Settings))
        settings("expenses") = ujson.Arr(written)
        of.write(Settings, ujson.write(settings))
        val table = view(of)("tables")("chosen")(0)
        (table("problem")("problem").str, table("rows").num) shouldBe ("columns-again", 0)
        val shown = table("asked")("columns")
        for key <- Vector("date", "amount") do withClue(key)(shown(key).str shouldBe "")
        for key <- Vector("document", "payee", "purpose", "taxNumber", "otherAccount") do
          withClue(key)(shown(key) shouldBe Null)
        single(of)("tables")(0)("problem")("problem").str shouldBe "columns-again"
        // Another table may be saved beside it, and nothing of the payment is left by that.
        val both = ok(choose(of, table("asked"), other))
        both("tables")("chosen").arr.map(_("rows").num) shouldBe Vector(0, 1)
        nothingOfPeople(of)
        of.text(Settings) should not include "100.50"
      }
    state(of, "2026-01-10;100.50;7")
    val again = ok(choose(of, Chosen, other))
    again("tables")("chosen")(0)("problem") shouldBe Null
  }

  "A column that tells of people" should "be no other column too, and not be named" in {
    val of = planned()
    state(of, "2026-01-10;100;7")
    def refused(change: (String, ujson.Value)*) =
      withClue(change) {
        val said = why(choose(of, having(Chosen, "columns" -> having(Columns, change*))), 422)
        said should startWith(s"columns of $Statement: ")
        for (_, heading) <- change do said should not include heading.str
      }
    val others = Vector("document", "line", "fund", "currency", "year", "inFund", "date", "amount")
    for
      other <- others
      heading <- Vector("To whom", "What for", "Tax")
    do refused(other -> heading)
    // Known by its heading, though nobody chose it as the payee's.
    for
      other <- others
      heading <- Vector("Payee", "Payee (2)", "Purpose of payment", "Код ЄДРПОУ отримувача")
    do refused(other -> heading)
    for heading <- Vector(
        "Account",
        "Recipient's name",
        "Counterparty bank",
        "Beneficiary's tax no"
      )
    do refused("document" -> heading)
    // One whose table calls the kind of an expense so has a way out.
    val line = having(Chosen, "columns" -> having(Columns, "line" -> "Account"))
    why(choose(of, line), 422) should include("give it another heading in the file")
    // An account's column has no other use, nor another account's.
    for
      other <- others ++ Vector("payee", "purpose", "taxNumber", "otherAccount")
      own = having(Columns, "ownAccount" -> "Account", other -> "Account")
    do
      why(choose(of, having(Chosen, "columns" -> own)), 422) should
        startWith(s"columns of $Statement: ")
    val received = having(Columns, "payments" -> "own-column", "received" -> "Tax")
    why(choose(of, having(Chosen, "columns" -> received)), 422) should
      startWith(s"columns of $Statement: ")
    view(of)("tables")("chosen") shouldBe ujson.Arr()
    ok(choose(of, Chosen)): Unit
    // One chosen earlier that another table is to be saved beside.
    val other = "other.csv"
    of.write(other, of.text(Statement))
    val settings = ujson.read(of.text(Settings))
    settings("expenses")(0)("columns")("document") = "To whom"
    of.write(Settings, ujson.write(settings))
    val before = view(of)("tables")("chosen")(0)("asked")
    before("columns")("document").str shouldBe "To whom"
    why(choose(of, having(Chosen, "file" -> other), before), 422) should
      startWith(s"columns of $Statement: ")
  }

  "Whom somebody paid" should "be in no other answer, refusal or file" in {
    val of = stated("2026-01-10;100;7", "2026-01-12;50;8")
    ok(save(of, put(paid(of, "7"), on("example-prizes")))): Unit
    val headings =
      ujson.Obj("file" -> Statement, "sheet" -> Null, "head" -> Null, "separator" -> Null)
    ok(of.post("expenses/headings", headings)): Unit
    val nowhere = having(Chosen, "columns" -> having(Columns, "payee" -> Payee))
    why(choose(of, nowhere), 422): Unit
    for path <- Vector("api/project", "api/budget/2026", "api/budget/2027", "api/runs/current") do
      ok(of.request(Method.Get, path, Null)): Unit
    answer(of.request(Method.Get, "api/budget/payments", Null), 405): Unit
    nothingOfPeople(of)
  }

  "A statement without the payee's column any more" should "be counted, with its payments bare" in {
    val of = stated("2026-01-10;100;7")
    ok(save(of, put(paid(of, "7"), on("example-prizes")))): Unit
    of.write(Statement, "Day;Sum;Document\n2026-01-10;100;7\n")
    val seen = view(of)
    seen("tables")("chosen")(0)("problem") shouldBe Null
    spent(seen, "example-prizes") shouldBe "100"
    val answer = single(of)
    answer("tables")(0)("problem")("problem").str shouldBe "no-heading"
    (answer("payments")(0)("payee").str, answer("payments")(0)("amount").str) shouldBe ("", "100")
  }

  "A table chosen before" should "read without the columns that came later" in {
    val of = stated("2026-01-10;100;7")
    val settings = ujson.read(of.text(Settings))
    val columns = settings("expenses")(0)("columns").obj
    val later =
      Vector("payee", "purpose", "taxNumber", "document", "ownAccount", "otherAccount")
    for key <- later do columns.remove(key)
    columns("line") = "Document"
    of.write(Settings, ujson.write(settings))
    val seen = view(of)
    seen("tables")("problem") shouldBe Null
    val asked = seen("tables")("chosen")(0)("asked")("columns")
    (asked("line").str, asked("payee"), asked("document")) shouldBe ("Document", Null, Null)
    ok(choose(of, Chosen))("tables")("chosen")(0)("asked") shouldBe Chosen
  }

  "A line that has a payment" should "stay when a workbook lacks it, and its fund too" in {
    val of = stated("2026-01-10;100;7")
    ok(save(of, put(paid(of, "7"), on("example-prizes")))): Unit
    val rows = Vector(
      row("Example grant"),
      row("", "Item", "Unit", "Units", "Price (USD)", "Total (USD)", "Notes"),
      row("", "Expenses"),
      row("2", "Example lessons", "", "", "", "400"),
      row("", "Total expenses", "", "", "", "400")
    )
    of.book("plan.xlsx", sheet("Budget 2026", rows*))
    val asked =
      ujson.Obj("file" -> "plan.xlsx", "year" -> 2026, "fund" -> "main", "fills" -> "granted")
    val read = ok(of.post("read", asked))
    read("staying").arr.toVector should contain(
      ujson.Obj("key" -> "example-prizes", "moves" -> 0, "pairs" -> 0, "payments" -> 1)
    )
    ok(of.post("keep", ujson.Obj("read" -> read("read"), "fund" -> Null))): Unit
    spent(view(of), "example-prizes") shouldBe "100"
    // All lines taken out of the file by hand: told, and not counted.
    val lines = "budget/lines.tsv"
    of.write(
      lines,
      of.text(lines).linesWithSeparators.take(1).mkString
    )
    val gone = view(of)
    (told(gone), notPlaced(gone)) shouldBe ((0, 0, 1), Vector(("line-gone", 1.0)))
    val fund = gone("funds")(0).obj
    val other = having(ujson.Obj.from(fund), "byYear" -> false)
    val funds = ujson.Obj("version" -> gone("version"), "year" -> 2026, "funds" -> ujson.Arr(other))
    why(of.put("funds", funds), 422) should include("stays by year")
  }

  it should "be refused for a year with which it is not shown, and for a part too fine" in {
    val of = stated("2026-01-10;100;7", "2027-01-10;100;8")
    val body = asked(of, put(paid(of, "7"), on("example-prizes")))
    why(of.put("payments", having(body, "year" -> 2027)), 422) should startWith("year")
    why(of.put("payments", having(body, "year" -> 1999)), 422) should startWith("year")
    val fine = Vector(on("example-prizes", "33.333"), ofNoGrant("66.667"))
    why(save(of, put(paid(of, "7"), fine*)), 422) should include("digits")
    of.has(Choices) shouldBe false
    ok(of.put("payments", body)): Unit
    // What was once said may be taken back or changed from wherever it is told.
    val again = asked(of, put(paid(of, "7"), on("example-postage")))
    ok(of.put("payments", having(again, "year" -> 2027))): Unit
  }

  "A payment that two statements may have" should "be told by each, at the fund and its table" in {
    val of = stated("2026-01-10;100;", "2026-01-11;7;")
    of.write("second.csv", "Day;Sum;Document;To whom;What for;Tax;Account\n2026-01-10;100;;;;;\n")
    val second = having(Chosen, "file" -> "second.csv")
    ok(choose(of, Chosen, second)): Unit
    payments(of).map(one => (one("table").str, one("row").num, one("maybeIn"))) shouldBe Vector(
      (Statement, 3, ujson.Arr()),
      (Statement, 2, ujson.Arr("second.csv")),
      ("second.csv", 2, ujson.Arr(Statement))
    )
    view(of)("shown")(0)("maybeTwice") shouldBe ujson.Num(0)
    val twice = ok(save(of, put(payments(of)(1), on("example-prizes"))))
    (spent(twice, "example-prizes"), twice("shown")(0)("maybeTwice").num) shouldBe ("200", 1)
    val instead = having(second, "replaces" -> ujson.Arr(Statement))
    val once = ok(choose(of, Chosen, instead))
    (spent(once, "example-prizes"), once("shown")(0)("maybeTwice").num) shouldBe ("100", 0)
    once("tables")("chosen").arr.map(_("countAgain")) shouldBe
      Vector(ujson.Arr(), ujson.Arr(Statement))
  }

  it should "tell the line that is meant for it while a rate is wanting" in {
    val of = planned()
    of.write(Statement, "Day;Sum;Document;To whom;What for;Tax;Line\n2026-01-10;5;7;;;;1.1\n")
    val columns = having(Columns, "line" -> "Line")
    ok(choose(of, having(Chosen, "currency" -> "XXX", "columns" -> columns))): Unit
    val named = view(of)("shown")(0)("lines")
    named.arr should not be empty
    val part = paid(of, "7")("parts")(0)
    (part("line"), part("reason").str, part("needsLine").bool) shouldBe (Null, "no-rate", false)
    part("named")("fund").str shouldBe "main"
  }

  /** A project with a table of expenses that has all that is private, and names lines too. */
  private def described(): BudgetFixture =
    val of = planned()
    of.write(
      Statement,
      s"""Day;Sum;Document;To whom;What for;Tax;Account;Line
         |2026-01-10;100.50;7;$Payee 1;$Purpose 1;${Tax}1;$Account;Example way
         |2026-01-11;7.75;8;$Payee 2;$Purpose 2;${Tax}2;$Account;Example prizes
         |""".stripMargin
    )
    val columns = having(Columns, "line" -> "Line", "ownAccount" -> "Account")
    ok(choose(of, having(Chosen, "columns" -> columns))): Unit
    ok(save(of, put(paid(of, "8"), on("example-postage")))): Unit
    of

  private def busy(of: BudgetFixture)(use: Handlers => Unit): Unit =
    val (began, ends) = (CountDownLatch(1), CountDownLatch(1))
    val busy = Workspace(
      (_, _, _) =>
        began.countDown()
        ends.await()
        Outcome.Done
      ,
      () => Now
    )
    val options = of.project.options(2026, false, false, None).fold(fail(_), identity)
    busy.start(options) shouldBe true
    began.await(30, TimeUnit.SECONDS) shouldBe true
    try use(of.handlersOn(busy))
    finally ends.countDown()

  /** Each request by which the budget changes, as the page sends it. */
  private def changes(of: BudgetFixture): Vector[(Method, String, ujson.Value)] =
    val now = view(of)
    def body(version: ujson.Value, more: (String, ujson.Value)*) =
      ujson.Obj.from(Vector("version" -> version, "year" -> ujson.Num(2026)) ++ more)
    val read = ok(
      of.post(
        "read",
        ujson.Obj("file" -> "plan.xlsx", "year" -> 2026, "fund" -> "main", "fills" -> "granted")
      )
    )("read")
    val move = Vector[(String, ujson.Value)](
      "date" -> "2026-02-01",
      "fund" -> "main",
      "from" -> "example-prizes",
      "to" -> "example-lessons",
      "amount" -> "5",
      "reason" -> "Example reason"
    )
    ok(of.post("moves", body(now("version"), move*))): Unit
    val after = view(of)
    val version = after("version")
    val finding = ujson.Obj("key" -> "example", "sum" -> "1", "other" -> "2")
    val pair = ujson.Obj("written" -> "Example way", "key" -> "example-prizes")
    val rate = ujson.Obj("currency" -> "USD", "local" -> "XXX", "period" -> "2026", "rate" -> "4")
    Vector(
      (Method.Post, "keep", ujson.Obj("read" -> read, "fund" -> Null)),
      (
        Method.Put,
        "lines/main/example-prizes",
        body(after("version"), "programmes" -> ujson.Arr(), "activity" -> Null, "note" -> Null)
      ),
      (Method.Put, "funds", body(after("version"), "funds" -> after("funds"))),
      (
        Method.Put,
        "explained",
        body(
          after("explainedVersion"),
          "findings" -> ujson.Arr(finding),
          "reason" -> "Example reason"
        )
      ),
      (
        Method.Put,
        "expenses",
        body(
          after("tables")("version"),
          "tables" -> ujson.Arr(after("tables")("chosen")(0)("asked"))
        )
      ),
      (
        Method.Put,
        "expense-lines",
        body(version, "fund" -> "main", "pairs" -> ujson.Arr(pair))
      ),
      (Method.Put, "rates", body(version, "rates" -> ujson.Arr(rate))),
      (Method.Post, "moves", body(version, move*)),
      (Method.Post, "moves/remove", body(version, ("at" -> ujson.Num(0)) +: move*)),
      (Method.Put, "payments", asked(of, put(paid(of, "7"), on("example-prizes")))),
      (
        Method.Put,
        "categories",
        body(after("categories")("version"), "categories" -> ujson.Arr(), "removed" -> ujson.Arr())
      )
    )

  "Every way to change the budget" should "be refused while a count runs, and write nothing" in {
    val of = described()
    val all = changes(of)
    def files() = Files
      .list(of.path("budget"))
      .iterator
      .asScala
      .toVector
      .sorted
      .map(file => file -> Files.readString(file))
    val before = files() -> of.text(Settings)
    busy(of) { handlers =>
      for (method, path, body) <- all do
        withClue(path)(why(of.requestOn(handlers, method, s"api/budget/$path", body), 409)) should
          include("count")
      ok(of.requestOn(handlers, Method.Get, "api/budget/2026", Null)): Unit
    }
    (files() -> of.text(Settings)) shouldBe before
  }

  "Whom somebody paid, and for what" should "be in no answer but the one list" in {
    val of = described()
    def told(method: Method, path: String, body: ujson.Value): String =
      val text = String(of.request(method, path, body).body, UTF_8)
      for word <- OfPeople do withClue(path)(text should not include word)
      text
    view(of)("ways").toString should include("Example way")
    // Outside the budget's own answers not even a line, a way to write one, or a sum.
    val outside = Vector(
      "api/project",
      "api/runs/current",
      "api/runs/current/live",
      "api/reports/2026",
      "api/reports/2026/published",
      "api/reports/2026/decisions",
      "api/reports/2026/undecided",
      "api/documents/register",
      "api/documents/budget",
      s"api/names/$Statement",
      "api/names/budget%2Fpayments.tsv",
      "api/names/project.json",
      "budget/payments.tsv",
      Statement
    ).map(told(Method.Get, _, Null)) :+
      told(Method.Post, "api/check", ujson.Obj("year" -> 2026))
    for
      text <- outside
      secret <- Vector("Example way", "Example prizes", "example-postage", "100.5", "7.75")
    do text should not include secret
    val headings =
      ujson.Obj("file" -> Statement, "sheet" -> Null, "head" -> Null, "separator" -> Null)
    told(Method.Post, "api/budget/expenses/headings", headings): Unit
    told(Method.Post, "api/budget/offered", ujson.Obj("year" -> 2026)): Unit
    val seven = ujson.Obj("payments" -> ujson.Arr(put(paid(of, "7"))))
    told(Method.Post, "api/budget/payments/sums", seven): Unit
    for (method, path, body) <- changes(of) do
      told(method, s"api/budget/$path", body): Unit
      // And once more, when most are of an older version.
      told(method, s"api/budget/$path", body): Unit
    nothingOfPeople(of)
  }

  "Choices that do not read" should "be told, and nothing be saved over them" in {
    val of = stated("2026-01-10;100;7")
    ok(save(of, put(paid(of, "7"), on("example-prizes")))): Unit
    val seven = paid(of, "7")
    val broken = of.text(Choices).replace("\t100\t", "\tmuch\t")
    of.write(Choices, broken)
    val seen = view(of)
    (seen("canSave").bool, seen("problems")(0)("file").str) shouldBe (false, "payments.tsv")
    val bare = single(of)
    (bare("canSave").bool, bare("payments")) shouldBe (false, ujson.Arr())
    bare("problems")(0)("file").str shouldBe "payments.tsv"
    why(save(of, put(seven, on("example-postage"))), 422) should include("payments.tsv")
    of.text(Choices) shouldBe broken
  }
