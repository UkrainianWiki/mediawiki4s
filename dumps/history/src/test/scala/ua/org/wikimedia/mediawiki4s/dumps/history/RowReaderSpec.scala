package ua.org.wikimedia.mediawiki4s.dumps.history

import java.nio.file.Path
import java.time.{Instant, YearMonth}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.dumps.history.RowReader.Line
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, TitleText}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class RowReaderSpec extends AnyFlatSpec with Matchers:

  private val Name =
    PartName(HistoryVersion(YearMonth.of(2026, 11)), Rows.Wiki, PartSpan.OfYear(2025))
  private val Part = HistoryPart(Name, Path.of("history", Name.fileName))

  private val RowNumber = 4321L

  /** The time of a row that a spec gives no other. */
  private val Saved = Instant.parse("2025-03-04T05:06:07Z")

  private def read(line: Array[Byte]): Line =
    RowReader.read(line, 0, line.length, RowNumber, Part)(_ => true)

  private def row(changes: (String, String)*): RevisionRow =
    read(Rows.line(changes*)) match
      case Line.Revision(row) => row
      case other              => fail(s"not a revision: $other")

  private def damage(line: Array[Byte]): String =
    intercept[DumpError.Damaged](read(line)).getMessage

  "A row" should "give every field of a plain edit, names and titles as at the version" in {
    row() shouldBe RevisionRow(
      at = Instant.parse("2025-03-04T05:06:07Z"),
      revision = RevisionId(7002),
      parent = Some(RevisionId(7001)),
      page = PageId(101),
      namespace = Some(Namespace.Main),
      title = Some(TitleText("Example page")),
      pageBegun = Some(Instant.parse("2024-01-02T03:04:05Z")),
      user = Some(UserTarget.Name(UserName("ExampleUser"))),
      userId = Some(UserId(1001)),
      summary = Some("an example summary"),
      bytes = Some(1500),
      delta = Some(-20),
      tags = Set("visualeditor", "mw-reverted"),
      reverted = true,
      hidden = Set.empty
    )
  }

  it should "be read only between its ends" in {
    val before = "the row before it\t".getBytes
    val line = Rows.line("tags" -> "minor")
    val buffer = before ++ line ++ "\tthe row after it".getBytes
    val end = before.length + line.length
    RowReader.read(buffer, before.length, end, RowNumber, Part)(_ => true) shouldBe Line.Revision(
      row("tags" -> "minor")
    )
  }

  it should "give a title in another alphabet and its namespace" in {
    val talk = row("title" -> "Приклад_сторінки", "namespace" -> "1")
    talk.title shouldBe Some(TitleText("Приклад сторінки"))
    talk.namespace shouldBe Some(Namespace.Talk)
  }

  it should "give none for what the file leaves empty" in {
    val bare = row(
      "summary" -> "",
      "userId" -> "",
      "user" -> "",
      "pageBegun" -> "",
      "parent" -> "",
      "bytes" -> "",
      "tags" -> ""
    )
    bare.summary shouldBe None
    bare.userId shouldBe None
    bare.user shouldBe None
    bare.pageBegun shouldBe None
    bare.parent shouldBe None
    bare.bytes shouldBe None
    bare.tags shouldBe Set.empty
    bare.reverted shouldBe false
  }

  it should "be read without a title and a namespace, the page known by its id" in {
    val untitled = row("title" -> "", "namespace" -> "")
    untitled.title shouldBe None
    untitled.namespace shouldBe None
    untitled.page shouldBe PageId(101)
  }

  it should "read an empty flag as not set" in {
    val edit = row(
      "anonymous" -> "",
      "temporary" -> "",
      "pageDeleted" -> "",
      "deletedWithPage" -> ""
    )
    edit.user shouldBe Some(UserTarget.Name(UserName("ExampleUser")))
    row("anonymous" -> "", "hidden" -> "user").user shouldBe None
  }

  it should "read a parent of 0 as none" in {
    row("parent" -> "0").parent shouldBe None
  }

  it should "give no change in bytes when the file has none, and 0 when it is 0" in {
    row("delta" -> "").delta shouldBe None
    row("delta" -> "0").delta shouldBe Some(0)
  }

  "A user" should "be an IP address when the row is anonymous" in {
    val edit = row("user" -> "192.0.2.1", "userId" -> "", "anonymous" -> "true")
    edit.user shouldBe Some(UserTarget.Ip("192.0.2.1"))
    edit.userId shouldBe None
    row("userId" -> "0").userId shouldBe None
  }

  it should "be a temporary account when the row says so" in {
    val edit = row("user" -> "~2025-1", "temporary" -> "true")
    edit.user shouldBe Some(UserTarget.Temp(UserName("~2025-1")))
    edit.userId shouldBe Some(UserId(1001))
  }

  it should "be an imported author when the name has a >, also in an anonymous row" in {
    val imported = Some(UserTarget.Interwiki("w>ExampleUser"))
    row("user" -> "w>ExampleUser", "userId" -> "").user shouldBe imported
    row("user" -> "w>ExampleUser", "userId" -> "", "anonymous" -> "true").user shouldBe imported
  }

  it should "be none when hidden, whatever else the row says" in {
    val edit = row("hidden" -> "text,user", "anonymous" -> "false")
    edit.user shouldBe None
    edit.userId shouldBe None
    edit.summary shouldBe Some("an example summary")
    edit.hidden shouldBe Set(HiddenPart.Text, HiddenPart.User)
    row("hidden" -> "user", "anonymous" -> "true").user shouldBe None
  }

  "A summary" should "be none when hidden" in {
    val edit = row("hidden" -> "comment")
    edit.summary shouldBe None
    edit.hidden shouldBe Set(HiddenPart.Summary)
    row("summary" -> "").hidden shouldBe empty
    edit.user shouldBe Some(UserTarget.Name(UserName("ExampleUser")))
  }

  it should "have its tabs and line ends decoded and every other backslash kept" in {
    row("summary" -> raw"a\tb\nc\rd \x \\ e\ ").summary shouldBe Some(
      "a\tb\nc\rd " + raw"\x \\ e\ "
    )
  }

  "A title" should "keep every backslash" in {
    row("title" -> raw"A\tB\nC\D").title shouldBe Some(TitleText(raw"A\tB\nC\D"))
  }

  /** The row of a deleted edit, its values not yet read. */
  private def deleted(changes: (String, String)*): () => DeletedRow =
    read(Rows.line(changes*)) match
      case Line.Deleted(Saved, row) => row
      case other                    => fail(s"not a deleted revision: $other")

  "A deleted page's row" should "be Deleted, as one of a revision deleted with its page" in {
    for flag <- Vector("pageDeleted", "deletedWithPage") do
      deleted(flag -> "true", "summary" -> "")() shouldBe DeletedRow(
        at = Saved,
        revision = RevisionId(7002),
        parent = Some(RevisionId(7001)),
        page = Some(PageId(101)),
        namespace = Some(Namespace.Main),
        title = Some(TitleText("Example page")),
        titleIsOfEditTime = false,
        pageBegun = Some(Instant.parse("2024-01-02T03:04:05Z")),
        user = Some(UserTarget.Name(UserName("ExampleUser"))),
        userId = Some(UserId(1001)),
        bytes = Some(1500),
        delta = Some(-20),
        tags = Set("visualeditor", "mw-reverted"),
        hidden = Set.empty
      )
  }

  it should "have the title and namespace of the edit's time where the version's are missing" in {
    val untitled = Seq("deletedWithPage" -> "true", "title" -> "", "namespace" -> "")
    val earlier = deleted(untitled*)()
    earlier.title shouldBe Some(TitleText("Example before"))
    earlier.namespace shouldBe Some(Namespace.User)
    earlier.titleIsOfEditTime shouldBe true
    val neither = deleted(untitled ++ Seq("titleThen" -> "", "namespaceThen" -> "")*)()
    neither.title shouldBe None
    neither.namespace shouldBe None
    neither.titleIsOfEditTime shouldBe false
  }

  it should "have no page id where the file gives none, as for the pages deleted by 2007" in {
    deleted("deletedWithPage" -> "true", "page" -> "")().page shouldBe None
  }

  it should "give no hidden name, and an address as one" in {
    val hidden = deleted("pageDeleted" -> "true", "hidden" -> "comment,user")()
    hidden.user shouldBe None
    hidden.userId shouldBe None
    hidden.hidden shouldBe Set(HiddenPart.Summary, HiddenPart.User)
    val address = Seq("user" -> "192.0.2.1", "userId" -> "", "anonymous" -> "true")
    deleted(("pageDeleted" -> "true") +: address*)().user shouldBe Some(UserTarget.Ip("192.0.2.1"))
  }

  it should "be damage only once its values are read" in {
    val untitled = Seq("title" -> "", "namespace" -> "", "namespaceThen" -> "12x34")
    val cases = Vector(
      Seq("page" -> "12x34") -> "column 28 (page_id)",
      untitled -> "column 31 (page_namespace_historical)"
    )
    for (changes, column) <- cases do
      val row = deleted(("deletedWithPage" -> "true") +: changes*)
      intercept[DumpError.Damaged](row()).getMessage should include(column)
  }

  "A row of a page or a user" should "be Other, with its time or none, its other values not read" in {
    for entity <- Seq("page", "user") do
      read(Rows.line("entity" -> entity, "revision" -> "")) shouldBe Line.Other(Some(Saved))
      read(Rows.line("entity" -> entity, "time" -> "")) shouldBe Line.Other(None)
  }

  "A row of an unknown entity" should "be Other, also when its name is as long as revision" in {
    read(Rows.line("entity" -> "category")) shouldBe Line.Other(Some(Saved))
  }

  "A row's time" should "be read to the tenth of a second, on a leap day too" in {
    row("time" -> "2024-02-29 23:59:59.7").at shouldBe Instant.parse("2024-02-29T23:59:59.700Z")
  }

  it should "be damage in every kind of row when it does not read" in {
    val times = Seq(
      "yesterday",
      "2025-02-29 05:06:07.0",
      "2025-13-01 05:06:07.0",
      "2025-03-04 24:00:00.0",
      "2025-03-04 05:06:60.0",
      "2025-03-04T05:06:07.0",
      "2025-03-04 05:06:07",
      "2025-03-04 05:06:07.00",
      "2025-03-04 05:06:0x.0"
    )
    val kinds = Seq("tags" -> "", "pageDeleted" -> "true", "entity" -> "page")
    for
      time <- times
      kind <- kinds
    do
      withClue(s"$time, $kind: ") {
        val message = damage(Rows.line("time" -> time, kind))
        message should include("column 4 (event_timestamp)")
        message should not include time
      }
  }

  it should "be there for every revision, a deleted one as well" in {
    damage(Rows.line("pageDeleted" -> "true", "time" -> "")) should include("(event_timestamp)")
  }

  "Damage" should "be told for a row with a column too few or too many" in {
    val values = Rows.values()
    val short = damage(Rows.bytes(values.init))
    val long = damage(Rows.bytes(values :+ "more"))
    for message <- Seq(short, long) do
      message should include(Part.path.toString)
      message should include(RowNumber.toString)
    short should include("77 columns")
    long should include("79 columns")
  }

  it should "be told for a row of another entity as well" in {
    damage(Rows.bytes(Rows.values("entity" -> "page").init)) should include("77 columns")
    damage(Rows.line("entity" -> "page", "wiki" -> "examplewiki")) should include("wiki_db")
  }

  it should "name the file, the row and the column, never the value" in {
    val cases = Seq(
      ("wiki", "examplewiki", "wiki_db"),
      ("wiki", "ukwikiquote", "wiki_db"),
      ("wiki", "dewiki", "wiki_db"),
      ("time", "2025-02-30 05:06:07.0", "event_timestamp"),
      ("time", "", "event_timestamp"),
      ("userId", "12x34", "event_user_id"),
      ("anonymous", "perhaps", "event_user_is_anonymous"),
      ("temporary", "perhaps", "event_user_is_temporary"),
      ("page", "12x34", "page_id"),
      ("page", "", "page_id"),
      ("namespace", "12x34", "page_namespace"),
      ("pageDeleted", "perhaps", "page_is_deleted"),
      ("pageBegun", "yesterday", "page_first_edit_timestamp"),
      ("revision", "12x34", "revision_id"),
      ("revision", "0", "revision_id"),
      ("revision", "-12", "revision_id"),
      ("parent", "12x34", "revision_parent_id"),
      ("hidden", "text,perhaps", "revision_deleted_parts"),
      ("bytes", "12x34", "revision_text_bytes"),
      ("delta", "12x34", "revision_text_bytes_diff"),
      ("deletedWithPage", "perhaps", "revision_is_deleted_by_page_deletion")
    )
    for (field, value, column) <- cases do
      withClue(s"$field '$value': ") {
        val message = damage(Rows.line(field -> value))
        message should include(Part.path.toString)
        message should include(RowNumber.toString)
        message should include(s"($column)")
        if value.length > 1 then message should not include value
      }
  }

  it should "tell a required value that is empty from one that does not read" in {
    for field <- Seq("time", "page", "revision") do
      withClue(field)(damage(Rows.line(field -> "")) should endWith("is empty"))
    damage(Rows.line("revision" -> "0")) should endWith("does not read as what it should be")
  }

  /** A plain edit with `changes`, in which each `#` is the byte 0xFF, which no UTF-8 text has. */
  private def malformed(changes: (String, String)*): Array[Byte] =
    Rows.line(changes*).map(byte => if byte == '#' then 0xff.toByte else byte)

  "A text that is not UTF-8" should "be damage that names the column and not the value" in {
    for (field, column) <- Seq(
        "title" -> "column 30 (page_title)",
        "user" -> "column 9 (event_user_text)",
        "summary" -> "column 5 (event_comment)",
        "tags" -> "column 77 (revision_tags)"
      )
    do
      withClue(field) {
        damage(malformed(field -> "Example#value")) should endWith(
          s"${Part.path}: row $RowNumber: $column is not UTF-8"
        )
      }
  }

  it should "be damage beside a U+FFFD of the file's own" in {
    damage(malformed("summary" -> "\uFFFD#")) should endWith("is not UTF-8")
  }

  it should "not be read in a row outside the span" in {
    val line = malformed("title" -> "Example#", "summary" -> "#")
    RowReader.read(line, 0, line.length, RowNumber, Part)(_ => false) shouldBe Line.Outside(Saved)
  }

  "A U+FFFD that the file has" should "be kept" in {
    row("summary" -> "an \uFFFD example").summary shouldBe Some("an \uFFFD example")
  }

  "A row outside the span" should "be Outside, its columns, wiki and time checked and no more" in {
    def outside(line: Array[Byte]): Line =
      RowReader.read(line, 0, line.length, RowNumber, Part)(_ => false)
    outside(Rows.line("page" -> "12x34", "pageDeleted" -> "perhaps")) shouldBe Line.Outside(Saved)
    outside(Rows.line("entity" -> "page", "time" -> "")) shouldBe Line.Other(None)
    for line <- Seq(
        Rows.line("wiki" -> "examplewiki"),
        Rows.line("time" -> "yesterday"),
        Rows.line("time" -> ""),
        Rows.bytes(Rows.values().init)
      )
    do a[DumpError.Damaged] should be thrownBy outside(line)
  }

  "Damage of a time" should "carry no cause that would show the value" in {
    val error = intercept[DumpError.Damaged](read(Rows.line("time" -> "yesterday")))
    Option(error.getCause) shouldBe None
  }
