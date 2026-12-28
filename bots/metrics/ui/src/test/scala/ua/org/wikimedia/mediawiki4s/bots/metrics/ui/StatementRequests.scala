package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.TestSuite
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.bots.ui.{Method, Response}

/** Requests of a project with a made-up statement of a bank. */
private[ui] trait StatementRequests extends Matchers with InputFiles:
  this: TestSuite =>

  import BudgetFixture.*

  protected val Null = ujson.Null
  protected val Statement = "statement.csv"
  protected val Choices = "budget/payments.tsv"
  protected val Settings = "project.json"
  protected val Header =
    "day\tamount\tcurrency\tdocument\tnth\tfund\tyear\tkey\tno_grant\tcategory\tpart\n"

  protected val Payee = "Example Payee"
  protected val Purpose = "Example purpose"
  protected val Tax = "10203040"
  protected val Account = "XX00EXAMPLE"
  protected val OfPeople = Vector(Payee, Purpose, Tax, Account)

  /** An answer that tells nothing of whom somebody paid. */
  protected def answer(response: Response, status: Int): ujson.Value =
    val text = String(response.body, UTF_8)
    withClue(text)(response.status shouldBe status)
    for word <- OfPeople do text should not include word
    ujson.read(text)

  protected def ok(response: Response): ujson.Value = answer(response, 200)

  protected def why(response: Response, status: Int): String = answer(response, status)("why").str

  /** A project with the plan of its one fund, `main`. */
  protected def planned(): BudgetFixture =
    val of = BudgetFixture(Files.createDirectory(folder().resolve("example-project")), None)
    of.book("plan.xlsx", Plan)
    val fund = ujson.Obj(
      "name" -> "Main",
      "currency" -> "USD",
      "first" -> "2026-01-01",
      "last" -> "2027-12-31",
      "byYear" -> true
    )
    val asked = ujson.Obj(
      "file" -> "plan.xlsx",
      "year" -> 2026,
      "fund" -> Null,
      "fills" -> "granted"
    )
    val read = ok(of.post("read", asked))("read")
    ok(of.post("keep", ujson.Obj("read" -> read, "fund" -> fund))): Unit
    of

  protected def having(of: ujson.Obj, change: (String, ujson.Value)*): ujson.Obj =
    val now = change.toMap
    ujson.Obj.from(
      of.value.toVector.map((key, had) => key -> now.getOrElse(key, had)) ++
        change.filterNot((key, _) => of.value.contains(key))
    )

  protected val Columns = ujson.Obj(
    "head" -> Null,
    "separator" -> Null,
    "date" -> "Day",
    "amount" -> "Sum",
    "line" -> Null,
    "currency" -> Null,
    "inFund" -> Null,
    "fund" -> Null,
    "year" -> Null,
    "payments" -> "positive",
    "received" -> Null,
    "dates" -> Null,
    "trueDates" -> Null,
    "decimal" -> Null,
    "payee" -> "To whom",
    "purpose" -> "What for",
    "taxNumber" -> "Tax",
    "document" -> "Document",
    "ownAccount" -> Null,
    "otherAccount" -> Null
  )

  protected val Chosen = ujson.Obj(
    "file" -> Statement,
    "sheet" -> Null,
    "fund" -> "main",
    "currency" -> "USD",
    "replaces" -> ujson.Arr(),
    "columns" -> Columns
  )

  protected def view(of: BudgetFixture): ujson.Value = ok(of.get(2026))

  protected def choose(of: BudgetFixture, tables: ujson.Value*): Response = of.put(
    "expenses",
    ujson.Obj(
      "version" -> view(of)("tables")("version"),
      "year" -> 2026,
      "tables" -> ujson.Arr(tables*)
    )
  )

  /** A statement of payments, each `day;sum;document`, all to one payee. */
  protected def state(of: BudgetFixture, payments: String*): Unit =
    stateTo(of, payments.map(_ -> 1)*)

  /** The same, each with the number of its payee. */
  protected def stateTo(of: BudgetFixture, payments: (String, Int)*): Unit = of.write(
    Statement,
    payments
      .map((row, to) =>
        val payee = to.toString
        s"$row;$Payee $payee;$Purpose $payee;$Tax$payee;$Account\n"
      )
      .mkString("Day;Sum;Document;To whom;What for;Tax;Account\n", "", "")
  )

  protected def stated(payments: String*): BudgetFixture =
    val of = planned()
    state(of, payments*)
    ok(choose(of, Chosen)): Unit
    of

  /** The one answer that tells of single payments. */
  protected def single(of: BudgetFixture, year: Int = 2026): ujson.Value =
    val response = of.request(Method.Get, s"api/budget/payments/${year.toString}", Null)
    val text = String(response.body, UTF_8)
    withClue(text)(response.status shouldBe 200)
    text should not include Account
    ujson.read(text)

  protected def payments(of: BudgetFixture): Vector[ujson.Value] =
    single(of)("payments").arr.toVector

  protected def on(key: String, of: ujson.Value = Null): ujson.Obj =
    part("fund" -> "main", "year" -> 2026, "key" -> key, "part" -> of)

  protected def ofNoGrant(of: ujson.Value = Null): ujson.Obj = part("noGrant" -> true, "part" -> of)

  /** A part of a choice, or the whole, that says no more than this. */
  protected def part(says: (String, ujson.Value)*): ujson.Obj = having(
    ujson.Obj(
      "fund" -> Null,
      "year" -> Null,
      "key" -> Null,
      "noGrant" -> false,
      "category" -> Null,
      "part" -> Null
    ),
    says*
  )

  protected val Named = Vector("day", "amount", "currency", "document", "nth", "of")

  /** A payment as the answer names it, with the `parts` of a choice. */
  protected def put(payment: ujson.Value, parts: ujson.Value*): ujson.Obj =
    ujson.Obj.from(Named.map(key => key -> payment(key)) :+ ("parts" -> ujson.Arr(parts*)))

  protected def asked(of: BudgetFixture, chosen: ujson.Value*): ujson.Obj = ujson.Obj(
    "version" -> single(of)("version"),
    "year" -> 2026,
    "offered" -> Null,
    "payments" -> ujson.Arr(chosen*)
  )

  protected def save(of: BudgetFixture, chosen: ujson.Value*): Response =
    of.put("payments", asked(of, chosen*))

  protected def paid(of: BudgetFixture, document: String): ujson.Value =
    payments(of).find(_("document").str == document).getOrElse(fail(s"no payment $document"))

  protected def line(view: ujson.Value, key: String): ujson.Value =
    def all(lines: ujson.Value): Vector[ujson.Value] =
      lines.arr.toVector.flatMap(line => line +: all(line("under")))
    all(view("shown")(0)("lines")).find(_("key").str == key).getOrElse(fail(s"no line $key"))

  protected def spent(view: ujson.Value, key: String): String = line(view, key)("spent") match
    case ujson.Null => ""
    case sum        => sum("amount").str

  protected def notPlaced(view: ujson.Value): Vector[(String, Double)] =
    view("unused").arr.toVector.map(one => one("reason").str -> one("paid")("rows").num)

  protected def told(view: ujson.Value): (Double, Double, Double) =
    val of = view("payments")
    (of("withoutPayment").num, of("otherNumber").num, of("gone").num)

  /** No file of the project but the statements has a word of whom somebody paid. */
  protected def nothingOfPeople(of: BudgetFixture): Unit =
    Using.resource(Files.walk(of.path("").getParent)) { all =>
      val files = all.iterator.asScala
        .filter(Files.isRegularFile(_))
        .filterNot(_.getFileName.toString.endsWith(".csv"))
        .toVector
      files should not be empty
      for
        file <- files
        word <- OfPeople
      do withClue(file)(String(Files.readAllBytes(file), UTF_8) should not include word)
    }
