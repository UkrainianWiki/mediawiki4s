package ua.org.wikimedia.mediawiki4s.codegen

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class BindingFileSpec extends AnyFlatSpec with Matchers:

  private val Path = "query+examples"
  private val Head = "# rows: query.examples[]\n# generator: false\n"
  private val Columns = "key\tgroup\tfield\tprop\ttype\tpresence\tbasis\tnote\n"
  private val example = TsvFile.read("/bindings/example.tsv")

  private def line(
      key: String = "id",
      group: String = "-",
      field: String = "-",
      prop: String = "ids",
      tpe: String = "PageId",
      presence: String = "always",
      basis: String = "source/source",
      note: String = "-"
  ): String = Vector(key, group, field, prop, tpe, presence, basis, note).mkString("\t")

  private def parse(lines: String*): BindingFile =
    BindingFile.parse(Path, Head + Columns + lines.map(_ + "\n").mkString)

  private def refused(text: String): String =
    intercept[GenerationError](BindingFile.parse(Path, text)).getMessage

  private def refusedLine(lines: String*): String =
    refused(Head + Columns + lines.map(_ + "\n").mkString)

  /** The line of a file's first entry: two lines of head and the columns are before it. */
  private val First = s"$Path.tsv: line 4: "

  "BindingFile" should "render the file it parsed" in {
    BindingFile.parse(Path, example).render shouldBe example
  }

  it should "name the readers without an answer in the head, where there are any" in {
    val head = Head + "# unanswered: Anonymous|Sysop\n"
    BindingFile.parse(Path, head + Columns).unanswered shouldBe Vector("Anonymous", "Sysop")
    BindingFile.parse(Path, head + Columns).render shouldBe head + Columns
    parse().unanswered shouldBe empty
    refused(Head + "# unanswered: two words\n" + Columns) should startWith(s"$Path.tsv: line 3: ")
  }

  it should "parse what it rendered, with settled, open and suggested cells" in {
    val file = BindingFile(
      Path,
      "query.examples[]",
      generator = false,
      default = None,
      unanswered = Vector("Anonymous", "Sysop"),
      lines = Vector(
        BindingLine(
          "a",
          Cell.Settled(""),
          None,
          Cell.Settled("x|y"),
          Cell.Open(Some("PageId")),
          Cell.Open(None),
          None,
          None,
          ""
        ),
        BindingLine(
          "b",
          Cell.Open(Some("ids")),
          Some("other"),
          Cell.Open(None),
          Cell.Settled("Vector[String]"),
          Cell.Settled("optional"),
          Some(Basis.Source),
          Some(Basis.Recorded),
          "a note"
        )
      )
    )
    BindingFile.parse(Path, file.render) shouldBe file
  }

  it should "name each open cell" in {
    BindingFile.parse(Path, example).open shouldBe Vector(
      "expiry" -> "type",
      "expiry" -> "presence",
      "restrictions" -> "type",
      "restrictions.pages" -> "presence",
      "user" -> "group",
      "value" -> "group",
      "value" -> "prop"
    )
  }

  it should "take the kinds of id-keys.tsv, the plain types and a vector of each" in {
    BindingFile.Types should contain allElementsOf IdKeys.Kinds
    BindingFile.Types should contain allOf (
      "String",
      "Long",
      "Boolean",
      "Instant",
      "Json",
      "actor",
      "Vector[Json]",
      "Vector[PageId]"
    )
  }

  it should "refuse an unknown type, presence or basis, settled or suggested" in {
    refusedLine(line(tpe = "Int")) should startWith(First)
    refusedLine(line(tpe = "?Int", basis = "-/source")) should startWith(First)
    refusedLine(line(presence = "never")) should startWith(First)
    refusedLine(line(presence = "?never", basis = "source/-")) should startWith(First)
    refusedLine(line(basis = "guess/source")) should startWith(First)
    refusedLine(line(basis = "source")) should startWith(First)
  }

  it should "refuse a line with another number of columns, or an empty one" in {
    refusedLine(line().split('\t').init.mkString("\t")) should startWith(First)
    refusedLine(line() + "\tmore") should startWith(First)
    refusedLine(line(group = "")) should startWith(First)
  }

  it should "refuse a key twice and a line out of order, by its own number" in {
    val Second = s"$Path.tsv: line 5: "
    refusedLine(line(), line(note = "again")) should startWith(Second)
    refusedLine(line(key = "b"), line(key = "a")) should startWith(Second)
  }

  it should "refuse a settled type or presence without a basis, and an open one with one" in {
    refusedLine(line(basis = "-/source")) should startWith(First)
    refusedLine(line(basis = "source/-")) should startWith(First)
    refusedLine(line(tpe = "?")) should startWith(First)
    refusedLine(line(presence = "?always")) should startWith(First)
  }

  it should "refuse a note that would end or open a comment, or holds a control character" in {
    refusedLine(line(note = "ends */ here")) should startWith(First)
    refusedLine(line(note = "opens /* here")) should startWith(First)
    refusedLine(line(note = "a\u0007bell")) should startWith(First)
  }

  it should "refuse to render a note with a tab or a line break" in {
    val file = parse(line())
    Vector("a\ttab", "a\nbreak", "a\rreturn").foreach { note =>
      val broken = file.copy(lines = file.lines.map(_.copy(note = note)))
      intercept[GenerationError](broken.render).getMessage should startWith(s"$Path: id: ")
    }
  }

  it should "refuse a mark of an open cell inside a settled one" in {
    refusedLine(line(prop = "ids|?title")) should startWith(First)
    refusedLine(line(field = "?b")) should startWith(First)
    refusedLine(line(group = "a?")) should startWith(First)
    refusedLine(line(prop = "??")) should startWith(First)
  }

  it should "refuse a basis that cannot settle the value" in {
    // A recording shows no "always" and no "none", and the table says nothing of a presence.
    refusedLine(line(basis = "source/recorded")) should startWith(First)
    refusedLine(line(presence = "none-if-empty", basis = "source/recorded")) should startWith(First)
    refusedLine(line(presence = "optional", basis = "source/table")) should startWith(First)
    // An id, a name or a time may be none by its 0 or "" too.
    refusedLine(line(presence = "optional", basis = "table/recorded")) should startWith(First)
    refusedLine(line(tpe = "String", presence = "optional", basis = "recorded/recorded")) should
      startWith(First)
    parse(line(tpe = "Namespace", presence = "optional", basis = "table/recorded")).lines should
      have size 1
    // The table names kinds, and a recording only plain types.
    refusedLine(line(tpe = "String", basis = "table/source")) should startWith(First)
    refusedLine(line(tpe = "PageId", basis = "recorded/source")) should startWith(First)
    refusedLine(line(tpe = "Vector[PageId]", basis = "recorded/source")) should startWith(First)
    refusedLine(line(tpe = "Instant", basis = "recorded/source")) should startWith(First)
    parse(line(tpe = "Vector[String]", basis = "recorded/source")).lines should have size 1
  }

  it should "refuse a settled flag beside another suggested type" in {
    refusedLine(line(tpe = "?String", presence = "flag", basis = "-/recorded")) should
      startWith(First)
    parse(line(tpe = "?Boolean", presence = "flag", basis = "-/recorded")).lines should have size 1
  }

  it should "refuse a line of tabs or spaces alone" in {
    refusedLine("\t\t\t\t\t\t\t", line()) should startWith(First)
    refusedLine("  ", line()) should startWith(First)
  }

  it should "read a text with a byte order mark or Windows' line ends" in {
    BindingFile.parse(Path, "\uFEFF" + example.replace("\n", "\r\n")).render shouldBe example
  }

  it should "refuse to render what it would not read" in {
    val file = parse(line(key = "a"), line(key = "b"))
    Vector(
      file.copy(lines = file.lines.reverse),
      file.copy(lines = file.lines ++ file.lines.take(1)),
      file.copy(default = Some(Vector.empty)),
      file.copy(rows = "query x"),
      file.copy(unanswered = Vector("a b"))
    ).foreach(broken => intercept[GenerationError](broken.render))
  }

  it should "refuse a flag that is no Boolean, and none-if-empty of what has no empty value" in {
    refusedLine(line(presence = "flag")) should startWith(First)
    Vector("Long", "Boolean", "Json", "Namespace", "Vector[String]", "actor").foreach { tpe =>
      withClue(tpe)(
        refusedLine(line(tpe = tpe, presence = "none-if-empty")) should startWith(First)
      )
    }
    Vector("PageId", "String", "PageTitle", "UserName", "Instant").foreach { tpe =>
      parse(line(tpe = tpe, presence = "none-if-empty")).lines should have size 1
    }
  }

  it should "refuse a prop that is not `always` alone or distinct values" in {
    refusedLine(line(prop = "-")) should startWith(First)
    refusedLine(line(prop = "ids||title")) should startWith(First)
    refusedLine(line(prop = "ids|ids")) should startWith(First)
    refusedLine(line(prop = "always|ids")) should startWith(First)
    refusedLine(line(prop = "two words")) should startWith(First)
    // A suggestion is a value that a person can take as it stands.
    refusedLine(line(prop = "?ids|ids")) should startWith(First)
  }

  it should "refuse a key that is no path of one" in {
    refusedLine(line(key = "a b")) should startWith(First)
    refusedLine(line(key = "a..b")) should startWith(First)
    refusedLine(line(key = "a[]")) should startWith(First)
    refusedLine(line(key = "a{}")) should startWith(First)
    parse(line(key = "a[].b{}.c-d")).lines.map(_.key) shouldBe Vector("a[].b{}.c-d")
  }

  it should "refuse a head without rows or generator, an unknown one and one given twice" in {
    val body = Columns + line() + "\n"
    refused("# generator: false\n" + body) should startWith(s"$Path.tsv: ")
    refused("# rows: query.examples[]\n" + body) should startWith(s"$Path.tsv: ")
    refused("# rows: query.examples[]\n# generator: maybe\n" + body) should startWith(
      s"$Path.tsv: line 2: "
    )
    refused("# rows: any thing *\n# generator: true\n" + body) should startWith(
      s"$Path.tsv: line 1: "
    )
    refused("# rows: query.examples[]\n# generator: TRUE\n" + body) should startWith(
      s"$Path.tsv: line 2: "
    )
    refused(Head + "# other: x\n" + body) should startWith(s"$Path.tsv: line 3: ")
    refused(Head + "# rows: query.examples[]\n" + body) should startWith(s"$Path.tsv: line 3: ")
    refused(Head + line() + "\n") should startWith(s"$Path.tsv: line 3: ")
  }
