package ua.org.wikimedia.mediawiki4s.codegen

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class BindingFileSpec extends AnyFlatSpec with Matchers:

  private val Path = "query+examples"
  private val Head = "# rows: query.examples[]\n# generator: false\n"
  private val Columns = "key\tgroup\tfield\tprop\ttype\tpresence\tsince\tcolumn\tbasis\tdoc\tnote\n"
  private val example = TsvFile.read("/bindings/example.tsv")

  private def line(
      key: String = "id",
      group: String = "-",
      field: String = "-",
      prop: String = "ids",
      tpe: String = "PageId",
      presence: String = "always",
      basis: String = "source/source",
      note: String = "-",
      since: String = "-",
      column: String = "-",
      doc: String = "-",
      propBasis: String = "source"
  ): String =
    Vector(
      key,
      group,
      field,
      prop,
      tpe,
      presence,
      since,
      column,
      s"$propBasis/$basis",
      doc,
      note
    ).mkString("\t")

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
      model = Some("Example"),
      default = None,
      unanswered = Vector("Anonymous", "Sysop"),
      lists = Vector(ClosedList("Kind", Vector("edit", "new page"))),
      checked = Some(Checked.By("0123456789abcdef")),
      lines = Vector(
        BindingLine(
          "a",
          Cell.Settled(""),
          None,
          Cell.Settled("x|y"),
          Cell.Open(Some("PageId")),
          Cell.Open(None),
          None,
          Vector.empty,
          Some(Basis.Rows),
          None,
          None,
          "",
          ""
        ),
        BindingLine(
          "b",
          Cell.Open(Some("ids")),
          Some("other"),
          Cell.Open(None),
          Cell.Settled("Vector[String]"),
          Cell.Settled("optional"),
          Some("1.41"),
          Vector("page.page_id", "revision.rev_page"),
          None,
          Some(Basis.Source),
          Some(Basis.Recorded),
          "What it means.",
          "a note"
        ),
        BindingLine(
          "a.kind",
          Cell.Settled(""),
          None,
          Cell.Settled("x&y|z"),
          Cell.Settled("one-of:Kind"),
          Cell.Settled("always"),
          None,
          Vector.empty,
          Some(Basis.Rows),
          Some(Basis.Source),
          Some(Basis.Rows),
          "",
          ""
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
    refusedLine(line(propBasis = "guess")) should startWith(First)
  }

  it should "refuse a line with another number of columns, or an empty one" in {
    refusedLine(line().split('\t').init.mkString("\t")) should startWith(First)
    refusedLine(line() + "\tmore") should startWith(First)
    refusedLine(line(group = "")) should startWith(First)
  }

  it should "refuse a key twice, by its own number" in {
    val Third = s"$Path.tsv: line 6: "
    refusedLine(line(), line(key = "b"), line(note = "again")) should startWith(Third)
  }

  it should "keep the lines in the file's order, which is that of the fields" in {
    val file = parse(line(key = "b"), line(key = "a"), line(key = "c"))
    file.lines.map(_.key) shouldBe Vector("b", "a", "c")
    BindingFile.parse(Path, file.render) shouldBe file
  }

  it should "refuse a settled type or presence without a basis, and an open one with one" in {
    refusedLine(line(basis = "-/source")) should startWith(First)
    refusedLine(line(basis = "source/-")) should startWith(First)
    refusedLine(line(tpe = "?")) should startWith(First)
    refusedLine(line(presence = "?always")) should startWith(First)
    refusedLine(line(propBasis = "-")) should startWith(First)
    refusedLine(line(prop = "?ids")) should startWith(First)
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
    refusedLine("\t" * 10, line()) should startWith(First)
    refusedLine("  ", line()) should startWith(First)
  }

  it should "read a text with a byte order mark or Windows' line ends" in {
    BindingFile.parse(Path, "\uFEFF" + example.replace("\n", "\r\n")).render shouldBe example
  }

  it should "refuse to render what it would not read" in {
    val file = parse(line(key = "a"), line(key = "b"))
    Vector(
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
    refusedLine(line(prop = "title&ids|always")) should startWith(First)
    refusedLine(line(prop = "two words")) should startWith(First)
    // A suggestion is a value that a person can take as it stands.
    refusedLine(line(prop = "?ids|ids", propBasis = "-")) should startWith(First)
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

  it should "read the parts of a prop, each with its alternatives" in {
    def props(prop: String) =
      parse(line(prop = prop)).lines.flatMap(_.props).map(_.parts)
    props("ids|title&user") shouldBe Vector(Vector(Vector("ids", "title"), Vector("user")))
    props("always") shouldBe Vector(Vector(Vector("always")))
    props("always&ids|title") shouldBe Vector(Vector(Vector("always"), Vector("ids", "title")))
    parse(line(prop = "?ids", propBasis = "-")).lines.map(_.props) shouldBe Vector(None)
    Vector("ids&", "&ids", "ids&&title", "ids&ids", "ids & title").foreach { prop =>
      withClue(prop)(refusedLine(line(prop = prop)) should startWith(First))
    }
  }

  it should "refuse a description that is code, or would end a comment" in {
    Vector("of Api::run", "sent by run()", "ends */ here", "opens /* here", " spaced", "a\u0007b")
      .foreach { doc =>
        withClue(doc)(refusedLine(line(doc = doc)) should startWith(First))
      }
    // a tab is another column
    refusedLine(line(doc = "a\tb")) should startWith(First)
    val file = parse(line())
    intercept[GenerationError](file.copy(lines = file.lines.map(_.copy(doc = "a\tb"))).render)
    parse(line(doc = "The page's id (never 0).")).lines.map(_.doc) shouldBe
      Vector("The page's id (never 0).")
  }

  it should "refuse a `since` that is no version, and a column without its table" in {
    Vector("1", "1.x", "2.0", "1.41.1", "1.041", "REL1_41").foreach { since =>
      withClue(since)(refusedLine(line(since = since)) should startWith(First))
    }
    parse(line(since = "1.41")).lines.map(_.since) shouldBe Vector(Some("1.41"))
    Vector("page_id", "page.", ".page_id", "a.b.c", "a.b||c.d", "a.b|a.b", "a b.c").foreach {
      column => withClue(column)(refusedLine(line(column = column)) should startWith(First))
    }
    parse(line(column = "a.b|c.d")).lines.map(_.columns) shouldBe Vector(Vector("a.b", "c.d"))
  }

  it should "take a closed list of the head, and a type that files share" in {
    def refusedWith(heads: String, lines: String*) =
      refused(Head + heads + Columns + lines.map(_ + "\n").mkString)
    val kind = line(key = "kind", tpe = "one-of:Kind")
    val list = "# one-of Kind: edit, new\n"
    val file = BindingFile.parse(Path, Head + list + Columns + kind + "\n")
    file.lists shouldBe Vector(ClosedList("Kind", Vector("edit", "new")))
    refusedWith("", kind) shouldBe s"$Path.tsv: line 4: no `# one-of Kind: …` in the head"
    refusedWith(list, line()) shouldBe
      s"$Path.tsv: line 3: no line has the type one-of:Kind"
    refusedWith(list + list, kind) shouldBe s"$Path.tsv: line 4: the list Kind twice"
    Vector("Kind: edit,, new", "Kind: edit, edit", "kind: edit", "PageId: edit", "ChangeType: a")
      .foreach { head =>
        val used = line(tpe = s"one-of:${head.takeWhile(_ != ':')}")
        withClue(head)(
          refusedWith(s"# one-of $head\n", used) should startWith(s"$Path.tsv: line 3: ")
        )
      }
    parse(line(tpe = "ChangeType")).lines should have size 1
    refusedLine(line(tpe = "OtherType")) should startWith(First)
    // Rows and recordings show the values they met, not that there are no others.
    refusedLine(line(tpe = "ChangeType", basis = "rows/source")) should startWith(First)
  }

  it should "refuse a type that the rows do not show: a number may be an id or a count" in {
    refusedLine(line(tpe = "Long", basis = "rows/source")) should startWith(First)
    refusedLine(line(tpe = "Vector[Long]", basis = "rows/source")) should startWith(First)
    parse(line(tpe = "PageId", basis = "rows/rows")).lines should have size 1
    parse(line(tpe = "String", presence = "optional", basis = "rows/rows")).lines should have size 1
  }

  it should "read whether the groups were checked, or why not" in {
    def checked(value: String) =
      BindingFile.parse(Path, Head + s"# checked: $value\n" + Columns).checked
    checked("0123456789abcdef") shouldBe Some(Checked.By("0123456789abcdef"))
    checked("no, a pack's") shouldBe Some(Checked.Unchecked("a pack's"))
    parse().checked shouldBe None
    Vector("no", "no, ", "yes", "0123", "0123456789ABCDEF").foreach { value =>
      withClue(value)(intercept[GenerationError](checked(value)))
    }
    val model = Head + "# model: small\n" + Columns
    refused(model) should startWith(s"$Path.tsv: line 3: ")
  }

  it should "change the fingerprint with a group, a prop, a type and the default alone" in {
    val file = parse(line(), line(key = "b", prop = "title"))
    val print = file.fingerprint
    print should fullyMatch regex "[0-9a-f]{16}"
    def changed(change: BindingLine => BindingLine) =
      file.copy(lines = file.lines.map(change)).fingerprint
    changed(_.copy(group = Cell.Settled("own"))) should not be print
    changed(_.copy(prop = Cell.Settled("ids|title"))) should not be print
    // An `actor` is read with its flags.
    changed(_.copy(tpe = Cell.Settled("actor"))) should not be print
    changed(l => l.copy(key = l.key + "x")) should not be print
    file.copy(default = Some(Vector("ids"))).fingerprint should not be print
    file.copy(lines = file.lines.take(1)).fingerprint should not be print
    changed(_.copy(doc = "A text.")) shouldBe print
    changed(_.copy(note = "a note")) shouldBe print
    changed(_.copy(presence = Cell.Settled("optional"))) shouldBe print
    file.copy(lines = file.lines.reverse).fingerprint shouldBe print
    file.copy(checked = Some(Checked.By(print))).fingerprint shouldBe print
  }

  it should "give the fingerprint that the rows tool writes" in {
    // The same file and the same figure are in the self-test of docker/mediawiki/rows.
    BindingFile.parse(Path, example).fingerprint shouldBe "dd838c05fc6e2d24"
  }

  "shared.tsv" should "name types that no file has as its own" in {
    BindingFile.Shared.get("ChangeType") shouldBe
      Some("ua.org.wikimedia.mediawiki4s.modules.RecentChanges.ChangeType")
    BindingFile.Shared.keySet.intersect(BindingFile.Types) shouldBe empty
  }
