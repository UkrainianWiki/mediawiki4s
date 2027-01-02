package ua.org.wikimedia.mediawiki4s.codegen

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class RowMergeSpec extends AnyFlatSpec with Matchers:

  import Cell.{Open, Settled}

  private val asked = BindingMerge.Asked(Set("ids", "title", "user", "details"), generator = true)
  private val file = TestModules.resource("/rows/query+examples.json")
  private val example = RowFacts.parse(file)

  private def key(path: String, types: String*): RowKey =
    RowKey(
      path,
      types.toSet,
      missing = false,
      zero = false,
      empty = false,
      isNull = false,
      falseSeen = false,
      onlyImpossible = Vector.empty,
      parts = Vector(Vector("details")),
      partly = Set.empty,
      needs = Vector.empty,
      kinds = Set.empty,
      columns = Vector.empty
    )

  private def facts(keys: RowKey*): RowFacts = example.copy(keys = keys.toVector)

  private def merged(keys: RowKey*): BindingMerge.Merged = RowMerge(facts(keys*), asked, None)

  private def again(before: BindingFile, keys: RowKey*): BindingMerge.Merged =
    RowMerge(facts(keys*), asked, Some(before))

  private def line(keys: RowKey*): BindingLine = merged(keys*).file.lines match
    case one +: _ => one
    case _        => fail("no line")

  private def settled(file: BindingFile, key: String)(
      change: BindingLine => BindingLine
  ): BindingFile =
    file.copy(lines = file.lines.map(line => if line.key == key then change(line) else line))

  private def recording(facts: KeyFact*): Recording =
    Recording("query+examples", "query.examples[]", 3, Map.empty, facts.toVector, Vector.empty)

  private def recorded(path: String, json: String): KeyFact =
    KeyFact(
      path,
      Set(json),
      presentWith = Set("details"),
      singleValued = true,
      absentIn = Vector.empty,
      examplesOnly = false,
      zeroOrEmptySeen = false,
      falseSeen = false,
      timesSeen = false,
      timesOnly = false,
      matches = Set.empty,
      someMatches = Set.empty
    )

  "RowFacts" should "be read from what the rows tool writes" in {
    example.path shouldBe "query+examples"
    example.rows shouldBe "query.examples[]"
    example.covered shouldBe true
    example.onlyImpossible shouldBe Vector("old")
    example.keys.find(_.path == "hidden") shouldBe Some(
      key("hidden", "boolean").copy(
        missing = true,
        parts = Vector(Vector("ids", "title"), Vector("user")),
        partly = Set("details", "ids", "title", "user")
      )
    )
  }

  it should "not be covered where a line never ran, or nothing was counted" in {
    def covered(change: ujson.Value => Unit) =
      val json = ujson.read(file)
      change(json("coverage"))
      RowFacts.parse(ujson.write(json)).covered
    covered(_ => ()) shouldBe true
    covered(_("never") = ujson.Arr("ApiQueryExamples.php:9")) shouldBe false
    covered(_("statements") = ujson.Arr(6, 7)) shouldBe false
    covered(_("outcomes") = ujson.Arr(3, 4)) shouldBe false
    covered(_("statements") = ujson.Arr(0, 0)) shouldBe false
  }

  it should "refuse what is none, a file without rows and a kind nobody knows" in {
    def refused(change: ujson.Value => Unit) =
      val json = ujson.read(file)
      change(json)
      intercept[GenerationError](RowFacts.parse(ujson.write(json))).getMessage
    intercept[GenerationError](RowFacts.parse("{}"))
    intercept[GenerationError](RowFacts.parse("not JSON"))
    refused(_("counts")("possible") = 0) should include("no possible row")
    refused(_("keys") = ujson.Arr()) should include("no key")
    refused(_("keys")(0)("kinds") = ujson.Arr("Thing")) should include("Thing")
    refused(_("keys")(0)("types") = ujson.Arr("number")) should include("number")
    refused(_("keys")(0).obj.remove("with")) should include("with")
  }

  "RowMerge" should "fill in a file from the facts" in {
    val result = RowMerge(example, asked, None)
    result.contradictions shouldBe empty
    result.notSeen shouldBe empty
    result.file.rows shouldBe "query.examples[]"
    result.file.generator shouldBe true
    result.file.lines.map(l => (l.key, l.prop.text, l.tpe.text, l.presence.text)) shouldBe Vector(
      ("bot", "details", "Boolean", "always"),
      ("comment", "details", "String", "optional"),
      ("count", "details", "?Long", "?always"),
      ("hidden", "ids|title&user", "Boolean", "flag"),
      ("ns", "title", "Namespace", "optional"),
      ("pageid", "always", "PageId", "always"),
      ("tags", "details", "Vector[String]", "always"),
      ("title", "title", "PageTitle", "none-if-empty")
    )
    BindingFile.parse("query+examples", result.file.render) shouldBe result.file
  }

  it should "settle the prop by its parts, and name the values that give some of the key" in {
    val hidden = RowMerge(example, asked, None).file.lines.find(_.key == "hidden")
    hidden.map(_.propBasis) shouldBe Some(Some(Basis.Rows))
    hidden.map(_.group) shouldBe Some(Open(None))
    hidden.map(_.note) shouldBe Some("some of it by: details")
    line(key("a", "string")).group shouldBe Settled("")
    line(key("a", "string").copy(parts = Vector.empty)).prop shouldBe Open(None)
  }

  it should "settle the type of one JSON type, by the kind of its column where there is one" in {
    def typeOf(one: RowKey, more: RowKey*) =
      val made = line((one +: more)*)
      made.tpe -> made.typeBasis
    val rows = Some(Basis.Rows)
    typeOf(key("a", "string")) shouldBe (Settled("String") -> rows)
    typeOf(key("a", "boolean")) shouldBe (Settled("Boolean") -> rows)
    typeOf(key("a", "object")) shouldBe (Settled("Json") -> rows)
    typeOf(key("a", "integer")) shouldBe (Open(Some("Long")) -> None)
    typeOf(key("a", "integer").copy(kinds = Set("UserId"))) shouldBe (Settled("UserId") -> rows)
    typeOf(key("a", "time").copy(kinds = Set("Instant"))) shouldBe (Settled("Instant") -> rows)
    typeOf(key("a", "time")) shouldBe (Open(Some("Instant")) -> None)
    typeOf(key("a", "float")) shouldBe (Open(None) -> None)
    typeOf(key("a", "array")) shouldBe (Open(None) -> None)
    typeOf(key("a", "array"), key("a[]", "object")) shouldBe (Settled("Vector[Json]") -> rows)
    typeOf(key("a", "array"), key("a[]", "integer")) shouldBe (Open(Some("Vector[Long]")) -> None)
    typeOf(key("a", "array"), key("a[]", "integer").copy(kinds = Set("PageId"))) shouldBe
      (Settled("Vector[PageId]") -> rows)
    // an id that is sent as a text
    typeOf(key("a", "string").copy(kinds = Set("PageId"))) shouldBe (Open(None) -> None)
  }

  it should "leave the type open for two JSON types or two kinds, and say so" in {
    val types = line(key("a", "string", "time").copy(kinds = Set("Instant")))
    types.tpe shouldBe Open(None)
    types.note shouldBe "types in rows: string, time"
    val kinds = line(key("a", "integer").copy(kinds = Set("PageId", "UserId")))
    kinds.tpe shouldBe Open(None)
    kinds.note shouldBe "kinds in rows: PageId, UserId"
    line(key("a", "array"), key("a[]", "string", "object")).note shouldBe
      "elements in rows: object, string"
  }

  it should "read a user by `anon` and `temp` beside it, which then get no line" in {
    val user = key("user", "string").copy(kinds = Set("Actor"), missing = true)
    val flags = Vector("anon", "temp").map(key(_, "boolean").copy(missing = true))
    // no reader of a user tells that it is hidden from others
    val hidden = key("userhidden", "boolean")
      .copy(missing = true, parts = Vector(Vector("details", "user")))
    val file = merged((user +: flags :+ hidden)*).file
    file.lines.map(_.key) shouldBe Vector("user", "userhidden")
    file.lines.map(_.tpe) shouldBe Vector(Settled("actor"), Settled("Boolean"))
    file.lines.map(_.presence) shouldBe Vector(Settled("optional"), Settled("flag"))
    file.lines.map(_.prop.text) shouldBe Vector("details", "details|user")
    merged(user, key("userhidden", "boolean").copy(missing = true)).file.lines
      .map(l => l.key -> l.tpe) shouldBe
      Vector("user" -> Settled("Actor"), "userhidden" -> Settled("Boolean"))
  }

  it should "settle the presence of a boolean by whether it is missing and was ever false" in {
    val one = key("a", "boolean")
    line(one).presence shouldBe Settled("always")
    line(one.copy(falseSeen = true)).presence shouldBe Settled("always")
    line(one.copy(missing = true)).presence shouldBe Settled("flag")
    line(one.copy(missing = true, falseSeen = true)).presence shouldBe Settled("optional")
    line(one.copy(isNull = true, falseSeen = true)).presence shouldBe Settled("optional")
    line(one.copy(isNull = true)).presence shouldBe Settled("optional")
    line(one.copy(isNull = true, missing = true)).presence shouldBe Settled("optional")
    line(one.copy(path = "b.a", missing = true)).presence shouldBe Settled("flag")
  }

  it should "take 0 and empty as none for an id, a time, a user and a title alone" in {
    def presence(one: RowKey) = line(one).presence
    val none = Settled("none-if-empty")
    val id = key("a", "integer").copy(kinds = Set("PageId"))
    presence(id) shouldBe Settled("always")
    presence(id.copy(zero = true)) shouldBe none
    presence(id.copy(zero = true, missing = true)) shouldBe none
    presence(id.copy(missing = true)) shouldBe Settled("optional")
    // null is read as missing, and says nothing of 0
    presence(id.copy(isNull = true)) shouldBe Settled("optional")
    Vector("Instant" -> "time", "Actor" -> "string", "PageTitle" -> "string").foreach {
      (kind, json) =>
        withClue(kind)(
          presence(key("a", json).copy(kinds = Set(kind), empty = true)) shouldBe none
        )
    }
    val text = key("a", "string").copy(empty = true)
    presence(text) shouldBe Settled("always")
    presence(text.copy(missing = true)) shouldBe Settled("optional")
    line(text).note shouldBe "seen in rows: empty"
    val ns = key("a", "integer").copy(kinds = Set("Namespace"), zero = true)
    presence(ns) shouldBe Settled("always")
    presence(ns.copy(missing = true)) shouldBe Settled("optional")
  }

  it should "leave the presence open where it hangs on a type that is open" in {
    val number = key("a", "integer")
    line(number.copy(zero = true)).presence shouldBe Open(Some("always"))
    line(number.copy(zero = true, missing = true)).presence shouldBe Open(Some("optional"))
    line(number.copy(zero = true)).note shouldBe "seen in rows: 0"
    line(number).presence shouldBe Settled("always")
    line(number.copy(missing = true)).presence shouldBe Settled("optional")
    // a person gives the type, and the next run judges by it
    def typed(tpe: String) =
      val first = merged(number.copy(zero = true)).file
      val person = settled(first, "a")(
        _.copy(tpe = Settled(tpe), typeBasis = Some(Basis.Source))
      )
      again(person, number.copy(zero = true)).file.lines.map(l => l.presence -> l.presenceBasis)
    typed("Long") shouldBe Vector(Settled("always") -> Some(Basis.Rows))
    typed("UserId") shouldBe Vector(Settled("none-if-empty") -> Some(Basis.Rows))
  }

  it should "only suggest `always` where a line of the row code never ran" in {
    val never = facts(key("a", "string"), key("b", "string").copy(missing = true))
      .copy(covered = false)
    RowMerge(never, asked, None).file.lines.map(l => l.presence -> l.presenceBasis) shouldBe
      Vector(Open(Some("always")) -> None, Settled("optional") -> Some(Basis.Rows))
  }

  it should "never settle `always` for a key that needs a parameter, or that no prop brings whole" in {
    val one = key("a", "string").copy(needs = Vector("activeusers"))
    line(one).presence shouldBe Open(Some("optional"))
    line(one).note shouldBe "needs: activeusers"
    line(one.copy(missing = true)).presence shouldBe Settled("optional")
    val nested = key("a.b", "string").copy(needs = Vector("activeusers"))
    line(nested).presence shouldBe Open(Some("always"))
    line(key("a", "string").copy(parts = Vector.empty)).presence shouldBe Open(Some("always"))
  }

  it should "give no key of a module without prop values a group" in {
    val one = facts(key("a", "string").copy(parts = Vector(Vector("always"))))
    RowMerge(one, asked, None).file.lines.map(_.group) shouldBe Vector(Open(None))
    RowMerge(one, BindingMerge.Asked(Set.empty, generator = false), None).file.lines
      .map(line => (line.group, line.prop)) shouldBe Vector((Settled(""), Settled("always")))
  }

  it should "tell what only impossible rows have, and not use it" in {
    val one = line(key("a", "string").copy(onlyImpossible = Vector("missing", "null")))
    one.presence shouldBe Settled("always")
    one.note shouldBe "in impossible rows only: missing, null"
  }

  it should "write the columns anew in each run, of a settled line too" in {
    val first = merged(key("a", "string").copy(columns = Vector("page.page_a")))
    first.file.lines.map(_.columns) shouldBe Vector(Vector("page.page_a"))
    val next = again(first.file, key("a", "string").copy(columns = Vector("page.page_b")))
    next.file.lines.map(_.columns) shouldBe Vector(Vector("page.page_b"))
    next.contradictions shouldBe empty
  }

  it should "keep what a person settled, and report where the rows say otherwise, with both" in {
    val first = merged(key("a", "string").copy(missing = true, kinds = Set("PageTitle"))).file
    val person = settled(first, "a")(
      _.copy(
        prop = Settled("ids"),
        propBasis = Some(Basis.Recorded),
        tpe = Settled("String"),
        typeBasis = Some(Basis.Source),
        presence = Settled("always"),
        presenceBasis = Some(Basis.Source),
        doc = "A text.",
        note = "why"
      )
    )
    val result = again(person, key("a", "string").copy(missing = true, kinds = Set("PageTitle")))
    result.file shouldBe person
    result.contradictions shouldBe Vector(
      "a: prop `ids` (recorded), but `details` by the rows",
      "a: type `String` (source), but `PageTitle` by the rows",
      "a: presence `always` (source), but `optional` by the rows"
    )
    // what a person has read and written down is no fault any more
    val told = settled(person, "a")(
      _.copy(
        propBasis = Some(Basis.Source),
        note = "why; against the rows: presence, prop, type"
      )
    )
    again(
      told,
      key("a", "string").copy(missing = true, kinds = Set("PageTitle"))
    ).contradictions shouldBe empty
    // but a basis of another kind is not excused
    val table = settled(told, "a")(_.copy(propBasis = Some(Basis.Recorded)))
    again(
      table,
      key("a", "string").copy(missing = true, kinds = Set("PageTitle"))
    ).contradictions should have size 1
  }

  it should "take a person's closer reading of a text or a number as no contradiction" in {
    val text = key("a", "string").copy(empty = true, missing = true)
    def problems(one: RowKey, tpe: String, presence: String) =
      val person = settled(merged(one).file, "a")(
        _.copy(
          tpe = Settled(tpe),
          typeBasis = Some(Basis.Source),
          presence = Settled(presence),
          presenceBasis = Some(Basis.Source)
        )
      )
      again(person, one).contradictions
    problems(text, "ChangeType", "optional") shouldBe empty
    problems(text, "UserName", "none-if-empty") shouldBe empty
    problems(text, "String", "none-if-empty") shouldBe empty
    problems(text.copy(empty = false), "String", "none-if-empty") should have size 1
    problems(key("a", "integer"), "PageId", "always") shouldBe empty
    problems(key("a", "integer"), "String", "always") shouldBe
      Vector("a: type `String` (source), but integer in the rows")
    problems(key("a", "string", "time"), "String", "always") shouldBe empty
    problems(key("a", "string", "time"), "Instant", "always") shouldBe
      Vector("a: type `Instant` (source), but string in the rows")
    val nothing = key("a", "string").copy(needs = Vector("activeusers"))
    problems(nothing, "String", "always") shouldBe
      Vector("a: presence `always` (source), but `optional` by the rows")
  }

  it should "report a plain type where the columns are of several kinds, and none of them" in {
    val kinds = key("a", "integer").copy(kinds = Set("PageId", "UserId"))
    def problems(tpe: String, basis: Basis, note: String = "") =
      val before = settled(merged(key("a", "integer")).file, "a")(
        _.copy(tpe = Settled(tpe), typeBasis = Some(basis), note = note)
      )
      again(before, kinds).contradictions
    val said = "but of the kinds PageId, UserId in the rows"
    problems("Long", Basis.Recorded) shouldBe Vector(s"a: type `Long` (recorded), $said")
    problems("Long", Basis.Source) shouldBe Vector(s"a: type `Long` (source), $said")
    problems("Long", Basis.Source, "against the rows: type") shouldBe empty
    problems("PageId", Basis.Source) shouldBe empty
    val items = key("b[]", "integer").copy(kinds = Set("PageId", "UserId"))
    val vector = settled(merged(key("b", "array"), key("b[]", "integer")).file, "b")(
      _.copy(tpe = Settled("Vector[Long]"), typeBasis = Some(Basis.Recorded))
    )
    again(vector, key("b", "array"), items).contradictions shouldBe
      Vector(s"b: type `Vector[Long]` (recorded), $said")
  }

  it should "change nothing when the same facts are merged again" in {
    val first = RowMerge(example, asked, None)
    RowMerge(example, asked, Some(first.file)) shouldBe first
    val odd = Vector(
      key("a", "string", "integer").copy(missing = true, empty = true, needs = Vector("x")),
      key("b", "integer").copy(kinds = Set("PageId", "UserId"), onlyImpossible = Vector("zero")),
      key("c", "string").copy(partly = Set("ids", "user"))
    )
    val second = merged(odd*)
    again(second.file, odd*) shouldBe second
    // a person's words stay before and after the remarks
    val noted = settled(second.file, "c")(l => l.copy(note = s"why; ${l.note}; more"))
    again(noted, odd*).file shouldBe noted
    again(noted, key("c", "string")).file.lines.find(_.key == "c").map(_.note) shouldBe
      Some("why; more")
  }

  it should "keep a key that no row has, in its place, and say so" in {
    val first = merged(key("a", "string"), key("b", "string")).file
    val moved = first.copy(lines = first.lines.reverse)
    val result = again(moved, key("a", "string"), key("c", "string"))
    result.file.lines.map(_.key) shouldBe Vector("b", "a", "c")
    result.notSeen shouldBe Vector("b")
  }

  it should "report other rows than the file's, another generator and an unknown prop value" in {
    val first = merged(key("a", "string")).file
    again(
      first.copy(rows = "query.others[]", generator = false),
      key("a", "string")
    ).contradictions shouldBe Vector(
      "rows: query.others[], but the rows are at query.examples[]",
      "generator: false, but true in the snapshot"
    )
    merged(key("a", "string").copy(parts = Vector(Vector("titel")))).contradictions shouldBe
      Vector("a: titel is no value of the module's prop")
  }

  "a recording after the rows" should "contradict an `always` that it lacks, naming both" in {
    val rows = merged(key("a", "string"), key("z", "string").copy(parts = Vector(Vector("ids"))))
    val lacking = recorded("a", "string").copy(absentIn = Vector("a state" -> "Sysop"))
    val result = BindingMerge(recording(lacking), asked, Map.empty, Some(rows.file))
    result.file.lines shouldBe rows.file.lines
    result.contradictions shouldBe
      Vector("a: `always` by the rows, but missing in a state for Sysop in the recording")
  }

  it should "contradict an `always` of an id that it saw as 0" in {
    val id = key("a", "integer").copy(kinds = Set("PageId"))
    val rows = merged(id, key("z", "string").copy(parts = Vector(Vector("ids"))))
    val zero = recorded("a", "integer").copy(zeroOrEmptySeen = true)
    BindingMerge(recording(zero), asked, Map.empty, Some(rows.file)).contradictions shouldBe
      Vector("a: `always` by the rows, but seen 0 or empty in the recording")
    // 0 is a number, and "" a text
    val number = settled(rows.file, "a")(
      _.copy(tpe = Settled("Long"), typeBasis = Some(Basis.Source))
    )
    BindingMerge(recording(zero), asked, Map.empty, Some(number)).contradictions shouldBe empty
  }

  it should "stop the rows from settling an `always` that it had seen missing" in {
    val lacking = recorded("a", "string").copy(absentIn = Vector("a state" -> "Sysop"))
    val first = BindingMerge(recording(lacking), asked, Map.empty, None).file
    val result = again(first, key("a", "string"))
    result.file.lines.map(_.presence) shouldBe Vector(Open(Some("optional")))
    result.contradictions shouldBe
      Vector("a: `always` by the rows, but missing in a state in the recording")
    // nor a flag that it had seen false
    val wasFalse = BindingMerge(
      recording(recorded("a", "boolean").copy(falseSeen = true)),
      asked,
      Map.empty,
      None
    ).file
    again(wasFalse, key("a", "boolean").copy(missing = true)).contradictions shouldBe
      Vector("a: `flag` by the rows, but false in the recording")
  }

  it should "settle a number that neither of the two knows as anything else" in {
    val rows = merged(key("a", "integer")).file
    def next(before: BindingFile, fact: KeyFact) =
      BindingMerge(recording(fact), asked, Map.empty, Some(before)).file.lines
        .map(l => l.tpe -> l.typeBasis)
    next(rows, recorded("a", "integer")) shouldBe
      Vector(Settled("Long") -> Some(Basis.Recorded))
    val kinds = merged(key("a", "integer").copy(kinds = Set("PageId", "UserId"))).file
    next(kinds, recorded("a", "integer")) shouldBe Vector(Open(None) -> None)
  }

  it should "not take back that the rows had seen it missing, or that it needs a parameter" in {
    val rows = merged(key("a", "string").copy(needs = Vector("activeusers"))).file
    BindingMerge(recording(recorded("a", "string")), asked, Map.empty, Some(rows)).file.lines
      .map(_.presence) shouldBe Vector(Open(Some("optional")))
  }

  it should "not suggest one type where the rows had two" in {
    val rows = merged(key("expiry", "string", "time").copy(kinds = Set("Instant"))).file
    BindingMerge(recording(recorded("expiry", "string")), asked, Map.empty, Some(rows)).file.lines
      .map(_.tpe) shouldBe Vector(Open(None))
  }

  it should "agree with the rows that a value brings some of a key" in {
    val rows = merged(
      key("a", "boolean").copy(
        missing = true,
        partly = Set("details", "ids"),
        parts = Vector(Vector("ids"))
      )
    ).file
    def problems(by: String*) =
      val fact = recorded("a", "boolean").copy(presentWith = by.toSet)
      BindingMerge(recording(fact), asked, Map.empty, Some(rows)).contradictions
    problems("ids", "details") shouldBe empty
    problems("ids", "user") shouldBe Vector("a: brought by user too, which the line lacks")
  }

  it should "add no key of an object that the rows or a person know as data of any shape" in {
    val inside = Vector(
      recorded("a", "object"),
      recorded("a.b", "string"),
      recorded("a.c", "object"),
      recorded("a.c.d", "string")
    )
    def keys(before: BindingFile) =
      BindingMerge(recording(inside*), asked, Map.empty, Some(before)).file.lines.map(_.key)
    val rows = merged(key("a", "object")).file
    keys(rows) shouldBe Vector("a")
    keys(settled(rows, "a")(_.copy(typeBasis = Some(Basis.Source)))) shouldBe Vector("a")
    // of an object with lines a new key is news, and of one that only a recording knows
    keys(merged(key("a", "object"), key("a.b", "string")).file) shouldBe
      Vector("a", "a.b", "a.c", "a.c.d")
    keys(settled(rows, "a")(_.copy(typeBasis = Some(Basis.Recorded)))) shouldBe
      Vector("a", "a.b", "a.c", "a.c.d")
    val list = merged(key("a", "array"), key("a[]", "object")).file
    val items =
      Vector(recorded("a", "array"), recorded("a[]", "object"), recorded("a[].b", "string"))
    BindingMerge(recording(items*), asked, Map.empty, Some(list)).file.lines.map(_.key) shouldBe
      Vector("a")
  }

  it should "take null for none where the key may have none, and for a fault where it may not" in {
    val fact = recorded("a", "boolean").copy(types = Set("boolean", "null"), falseSeen = true)
    def problems(one: RowKey) =
      BindingMerge(recording(fact), asked, Map.empty, Some(merged(one).file)).contradictions
    val rows = key("a", "boolean").copy(falseSeen = true)
    problems(rows.copy(isNull = true)) shouldBe empty
    problems(rows) shouldBe Vector("a: Boolean, but recorded as null")
  }
