package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget

import org.scalatest.flatspec.AnyFlatSpec
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.{BudgetFixture, StatementRequests}
import ua.org.wikimedia.mediawiki4s.bots.ui.{Method, Response}

/** The requests by which a person says what payments were for, and payments that stand in two
  * statements.
  */
class BudgetCategoriesSpec extends AnyFlatSpec with StatementRequests:

  private val List = "budget/categories.tsv"
  private val Later = "later.csv"

  private def categories(view: ujson.Value): ujson.Value = view("categories")

  /** The keys of the list with the numbers of their payments. */
  private def listed(view: ujson.Value): Vector[(String, String, Double)] =
    categories(view)("all").arr.toVector.map(of =>
      (of("key").str, of("name").str, of("payments").num)
    )

  private def entry(key: ujson.Value, name: String): ujson.Obj =
    ujson.Obj("key" -> key, "name" -> name)

  private def change(of: BudgetFixture, removed: (String, Int)*)(all: ujson.Obj*): Response =
    of.put(
      "categories",
      ujson.Obj(
        "version" -> categories(view(of))("version"),
        "year" -> 2026,
        "categories" -> ujson.Arr(all*),
        "removed" -> ujson.Arr.from(
          removed.map((key, payments) => ujson.Obj("key" -> key, "payments" -> payments))
        )
      )
    )

  /** Saves payments where the project may have no list, by that of a `language`. */
  private def saveIn(of: BudgetFixture, language: ujson.Value, chosen: ujson.Value*): Response =
    of.put("payments", having(asked(of, chosen*), "offered" -> language))

  private def sums(of: ujson.Value): Vector[(String, String)] =
    of.arr.toVector.map(one =>
      (if one("category").isNull then "" else one("category").str, one("amount").str)
    )

  /** The rows of statements, each `day;sum;document;own account;payee's`. */
  private def twoStatements(first: Vector[String], second: Vector[String]): BudgetFixture =
    val of = planned()
    val columns = having(
      Columns,
      "payee" -> Null,
      "purpose" -> Null,
      "taxNumber" -> Null,
      "ownAccount" -> "Own",
      "otherAccount" -> "Account"
    )
    for (file, rows) <- Vector(Statement -> first, Later -> second) do
      of.write(file, rows.mkString("Day;Sum;Document;Own;Account\n", "\n", "\n"))
    val tables =
      Vector(Statement, Later).map(file => having(Chosen, "file" -> file, "columns" -> columns))
    ok(choose(of, tables*)): Unit
    of

  private val Accounts = s"${Account}1;${Account}2"

  "A project without categories" should "be offered some, and have none by looking" in {
    val of = stated("2026-01-10;100;7")
    val seen = categories(view(of))
    (seen("version").str, seen("all"), seen("unknown")) shouldBe ("", ujson.Arr(), ujson.Arr())
    seen("offered").arr.map(_("language").str) shouldBe Vector("en", "uk")
    seen("offered")(0)("categories")(8) shouldBe entry("bank-fees", "Bank fees")
    of.has(List) shouldBe false
    // A line alone needs none.
    ok(saveIn(of, "uk", put(paid(of, "7"), on("example-prizes")))): Unit
    of.has(List) shouldBe false
    // Without a language nobody knows which names to write.
    val category = put(paid(of, "7"), part("category" -> "prizes"))
    why(save(of, category), 409) should include("category")
    of.has(List) shouldBe false
    val first = ok(saveIn(of, "uk", category))
    categories(first)("offered") shouldBe ujson.Arr()
    of.text(List).linesIterator.take(2).toVector shouldBe Vector("key\tname", "prizes\tПризи")
    listed(first).take(2) shouldBe Vector(("prizes", "Призи", 1.0), ("souvenirs", "Сувеніри", 0.0))
    // Now the project's list counts, whatever the page's language is.
    val written = of.text(List)
    ok(saveIn(of, "en", put(paid(of, "7"), part("category" -> "food")))): Unit
    of.text(List) shouldBe written
  }

  "A category" should "be saved with a line, alone, and by the parts of a payment" in {
    val of = stated("2026-01-10;100;7", "2026-01-12;50;8", "2026-01-13;30;9")
    val parts = Vector(
      having(on("example-prizes", "60"), "category" -> "prizes"),
      having(on("example-prizes", "25"), "category" -> "food"),
      on("example-postage", "15")
    )
    val after = ok(
      saveIn(
        of,
        "en",
        put(paid(of, "7"), parts*),
        put(paid(of, "8"), part("category" -> "travel")),
        put(paid(of, "9"), having(ofNoGrant(), "category" -> "food"))
      )
    )
    of.text(Choices) shouldBe Header +
      "2026-01-10\t100\tUSD\t7\t\tmain\t2026\texample-prizes\t\tprizes\t60\n" +
      "2026-01-10\t100\tUSD\t7\t\tmain\t2026\texample-prizes\t\tfood\t25\n" +
      "2026-01-10\t100\tUSD\t7\t\tmain\t2026\texample-postage\t\t\t15\n" +
      "2026-01-12\t50\tUSD\t8\t\t\t\t\t\ttravel\t\n" +
      "2026-01-13\t30\tUSD\t9\t\t\t\t\tyes\tfood\t\n"
    // One alone puts the payment on no line, and it counts nothing.
    notPlaced(after) shouldBe Vector(("no-line", 1.0))
    sums(line(after, "example-prizes")("categories")) shouldBe
      Vector(("food", "25"), ("prizes", "60"))
    sums(line(after, "example-contests")("categories")) shouldBe
      Vector(("food", "25"), ("prizes", "60"), ("", "15"))
    val total = after("shown")(0)("total")
    sums(total("categories")) shouldBe Vector(("food", "25"), ("prizes", "60"), ("", "15"))
    total("spent")("amount").str shouldBe "100"
    val whole = after("byCategory")
    whole.arr should have size 1
    (whole(0)("currency").str, whole(0)("funds"), whole(0)("atLeast").bool) shouldBe
      ("USD", ujson.Arr("main"), true)
    sums(whole(0)("sums")) shouldBe Vector(("food", "25"), ("prizes", "60"), ("", "15"))
    val seen = paid(of, "7")
    seen("choice") shouldBe ujson.Arr(parts*)
    seen("parts").arr.map(_("category")) shouldBe
      Vector(ujson.Str("prizes"), ujson.Str("food"), Null)
    paid(of, "8")("parts")(0)("reason").str shouldBe "no-line"
    paid(of, "8")("choice") shouldBe ujson.Arr(part("category" -> "travel"))
    nothingOfPeople(of)
  }

  it should "be shown in cents that make the whole" in {
    val of = planned()
    state(of, "2026-01-10;10;1", "2026-01-11;10;2", "2026-01-12;10;3")
    ok(choose(of, having(Chosen, "currency" -> "XXX"))): Unit
    val rate = ujson.Obj("currency" -> "USD", "local" -> "XXX", "period" -> "2026", "rate" -> "30")
    val rates = ujson.Obj(
      "version" -> view(of)("version"),
      "year" -> 2026,
      "rates" -> ujson.Arr(rate)
    )
    ok(of.put("rates", rates)): Unit
    def on(document: String, category: ujson.Value) =
      put(paid(of, document), having(this.on("example-prizes"), "category" -> category))
    val after = ok(saveIn(of, "en", on("1", "food"), on("2", "prizes"), on("3", Null)))
    spent(after, "example-prizes") shouldBe "1.00"
    sums(line(after, "example-prizes")("categories")).map((_, sum) => BigDecimal(sum)).sum shouldBe
      BigDecimal(1)
  }

  it should "be refused where the list has it not, or nothing is said" in {
    val of = stated("2026-01-10;100;7")
    val seven = paid(of, "7")
    val nowhere = put(seven, part("category" -> "secret-word"))
    val said = why(saveIn(of, "en", nowhere), 409)
    said should include("category")
    said should not include "secret-word"
    why(saveIn(of, "en", put(seven, part())), 422): Unit
    of.has(Choices) shouldBe false
    of.has(List) shouldBe false
  }

  it should "be suggested by the payee's last payments, and count once it is taken" in {
    val of = planned()
    stateTo(of, "2026-01-10;1;1" -> 1, "2026-01-11;2;2" -> 1, "2026-01-13;8;4" -> 2)
    ok(choose(of, Chosen)): Unit
    val chosen = having(on("example-postage"), "category" -> "postage")
    ok(saveIn(of, "en", put(paid(of, "1"), chosen))): Unit
    paid(of, "2")("suggestedCategories") shouldBe ujson.Arr("postage")
    paid(of, "4")("suggestedCategories") shouldBe ujson.Arr()
    paid(of, "1")("suggestedCategories") shouldBe ujson.Arr()
    listed(view(of)).collect { case (key, _, payments) if payments > 0 => key -> payments } shouldBe
      Vector("postage" -> 1.0)
  }

  "PUT api/budget/categories" should "add and rename, which changes no payment" in {
    val of = stated("2026-01-10;100;7")
    val chosen = having(on("example-prizes"), "category" -> "prizes")
    ok(saveIn(of, "en", put(paid(of, "7"), chosen))): Unit
    val before = of.text(Choices)
    val after = ok(
      change(of, "souvenirs" -> 0)(
        entry("prizes", "  Prizes for winners "),
        entry("food", "Food"),
        entry(Null, "Example rent"),
        entry(Null, "Приклад")
      )
    )
    listed(after) shouldBe Vector(
      ("prizes", "Prizes for winners", 1.0),
      ("food", "Food", 0.0),
      ("example-rent", "Example rent", 0.0),
      ("приклад", "Приклад", 0.0)
    )
    of.text(Choices) shouldBe before
    sums(line(after, "example-prizes")("categories")) shouldBe Vector(("prizes", "100"))
  }

  it should "write a first list of a person's own" in {
    val of = stated("2026-01-10;100;7")
    val after = ok(change(of)(entry("food", "Meals"), entry(Null, "Example rent")))
    listed(after).map((key, name, _) => key -> name) shouldBe
      Vector("food" -> "Meals", "example-rent" -> "Example rent")
    // An empty one is a list too: nothing is offered any more.
    val none = categories(ok(change(of)()))
    (none("all"), none("offered")) shouldBe (ujson.Arr(), ujson.Arr())
    of.text(List) shouldBe "key\tname\n"
  }

  it should "remove one in use only with the number of its payments, and tell them after" in {
    val of = stated("2026-01-10;100;7", "2026-01-12;50;8")
    val chosen = having(on("example-prizes"), "category" -> "prizes")
    ok(saveIn(of, "en", put(paid(of, "7"), chosen), put(paid(of, "8"), chosen))): Unit
    val before = of.text(List)
    for removed <- Vector(Vector.empty, Vector("prizes" -> 1), Vector("food" -> 2)) do
      val said = why(change(of, removed*)(entry("food", "Food")), 409)
      said should include("(2)")
      said should not include "rizes"
      of.text(List) shouldBe before
    val after = ok(change(of, "prizes" -> 2)(entry("food", "Food")))
    listed(after).map((key, _, _) => key) shouldBe Vector("food")
    categories(after)("unknown") shouldBe
      ujson.Arr(ujson.Obj("key" -> "prizes", "payments" -> 2))
    // They are counted as before, under the key, which no new category gets.
    sums(line(after, "example-prizes")("categories")) shouldBe Vector(("prizes", "150"))
    val other = ok(change(of)(entry("food", "Food"), entry(Null, "Prizes")))
    listed(other).map((key, _, _) => key) shouldBe Vector("food", "prizes-2")
    // It can come back.
    val back = ok(change(of)(entry("prizes", "Gifts")))
    listed(back) shouldBe Vector(("prizes", "Gifts", 2.0))
    categories(back)("unknown") shouldBe ujson.Arr()
  }

  it should "leave a removed one to the payments that have it, also when they are saved" in {
    val of = stated("2026-01-10;100;7", "2026-01-12;50;8")
    val chosen = having(on("example-prizes"), "category" -> "prizes")
    ok(saveIn(of, "en", put(paid(of, "7"), chosen))): Unit
    ok(change(of, "prizes" -> 1)(entry("food", "Food"))): Unit
    val moved = having(on("example-postage"), "category" -> "prizes")
    ok(save(of, put(paid(of, "7"), moved), put(paid(of, "8"), on("example-postage")))): Unit
    ok(save(of, put(paid(of, "7"), having(moved, "category" -> "food")))): Unit
    // An undo gives it back; nobody else gets it.
    ok(save(of, put(paid(of, "7"), moved))): Unit
    paid(of, "7")("choice") shouldBe ujson.Arr(moved)
    why(save(of, put(paid(of, "8"), moved)), 409) should include("2026-01-12, 50 USD")
  }

  it should "be refused on another version, with a key not known, twice, or without a name" in {
    val of = stated("2026-01-10;100;7")
    ok(change(of)(entry("food", "Food"))): Unit
    val before = of.text(List)
    val old = ujson.Obj(
      "version" -> "",
      "year" -> 2026,
      "categories" -> ujson.Arr(),
      "removed" -> ujson.Arr()
    )
    why(of.put("categories", old), 412): Unit
    why(change(of)(entry("prizes", "Prizes")), 409): Unit
    why(change(of)(entry("food", "Food"), entry("food", "Meals")), 422) should include("twice")
    why(change(of)(entry("food", " ")), 422) should include("name")
    why(change(of)(entry("food", "Food"), entry(Null, "FOOD")), 422) should include("one name")
    def bad(body: ujson.Value) = answer(of.put("categories", body), 400): Unit
    bad(having(old, "purpose" -> Purpose))
    bad(having(old, "categories" -> ujson.Arr(entry("Some words", "Food"))))
    bad(having(old, "categories" -> ujson.Arr(having(entry("food", "Food"), "payee" -> Payee))))
    bad(having(old, "removed" -> ujson.Arr(ujson.Obj("key" -> "food"))))
    of.request(Method.Get, "api/budget/categories", Null).status shouldBe 405
    of.text(List) shouldBe before
  }

  "Categories that do not read" should "be told, and nothing be saved over them" in {
    val of = stated("2026-01-10;100;7")
    of.write(List, "key\tname\nSecret words\tFood\n")
    val seen = view(of)
    (seen("canSave").bool, seen("problems")(0)("file").str) shouldBe (false, "categories.tsv")
    seen("problems").toString should not include "Secret"
    why(change(of)(), 422) should include("categories.tsv")
  }

  "A payment in two statements" should "be counted once, and no account be told" in {
    val both = s"2026-01-20;60;12;$Accounts"
    val of = twoStatements(
      Vector(s"2026-01-10;100;11;$Accounts", both, "2026-01-21;5;;;"),
      Vector(both, s"2026-02-01;7;13;$Accounts", "2026-01-21;5;;;")
    )
    val seen = view(of)
    seen("joined") shouldBe
      ujson.Arr(ujson.Obj("table" -> Statement, "other" -> Later, "payments" -> 1))
    // Nothing tells those without a number and accounts apart, nor that they are one.
    seen("repeated").arr.map(_("rows").num) shouldBe Vector(1.0)
    notPlaced(seen) shouldBe Vector(("no-line", 5.0))
    val twelve = paid(of, "12")
    (twelve("table").str, twelve("row").num) shouldBe (Statement, 3.0)
    twelve("others") shouldBe
      ujson.Arr(ujson.Obj("table" -> Later, "row" -> 2, "written" -> ""))
    val after = ok(save(of, put(twelve, on("example-prizes"))))
    spent(after, "example-prizes") shouldBe "60"
    nothingOfPeople(of)
  }

  "Payments of two accounts that are equal otherwise" should "each have a line of its own" in {
    val of = twoStatements(
      Vector(s"2026-01-20;60;12;$Accounts"),
      Vector(s"2026-01-20;60;12;${Account}3;${Account}2")
    )
    val (first, second) = (payments(of)(0), payments(of)(1))
    (first("nth").num, second("nth").num, second("of").num) shouldBe (1, 2, 2)
    val after = ok(save(of, put(first, on("example-prizes")), put(second, on("example-postage"))))
    (spent(after, "example-prizes"), spent(after, "example-postage")) shouldBe ("60", "60")
    nothingOfPeople(of)
  }

  "The columns of accounts" should "be proposed, with nothing of what they have" in {
    val of = planned()
    of.write(
      Statement,
      s"Дата;Сума;Рахунок;Рахунок кореспондента\n2026-01-10;5;${Account}1;${Account}2\n"
    )
    val asked =
      ujson.Obj("file" -> Statement, "sheet" -> Null, "head" -> Null, "separator" -> Null)
    val columns = ok(of.post("expenses/headings", asked))("columns").arr
    columns.map(of => (of("proposal"), of("examples").arr.size)).drop(2) shouldBe
      Vector((ujson.Str("ownAccount"), 0), (ujson.Str("otherAccount"), 0))
  }
