package ua.org.wikimedia.mediawiki4s.codegen

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class BindingMergeSpec extends AnyFlatSpec with Matchers:

  import Cell.{Open, Settled}

  private val asked = BindingMerge.Asked(Set("ids", "title", "user", "details"), generator = true)
  private val everywhere = Map("pageid" -> "PageId", "ns" -> "Namespace")

  private def fact(path: String, types: String*): KeyFact =
    KeyFact(
      path,
      if types.isEmpty then Set("string") else types.toSet,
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

  private def recording(facts: KeyFact*): Recording =
    Recording("query+examples", "query.examples[]", 3, Map.empty, facts.toVector, Vector.empty)

  private def merged(facts: KeyFact*): BindingMerge.Merged =
    BindingMerge(recording(facts*), asked, everywhere, None)

  private def again(before: BindingFile, facts: KeyFact*): BindingMerge.Merged =
    BindingMerge(recording(facts*), asked, everywhere, Some(before))

  /** The first line, where every prop value brought some key. */
  private def line(facts: KeyFact*): BindingLine =
    merged((facts :+ others).distinct*).file.lines match
      case one +: _ => one
      case _        => fail("no line")

  /** A key that the other prop values bring, so that every value brought some key. */
  private val others = fact("z").copy(presentWith = Set("ids", "title", "user"))

  private val Absent = Vector("a state" -> "Sysop", "other state" -> "Sysop")

  /** The file with the line of `key` changed. */
  private def settled(file: BindingFile, key: String)(
      change: BindingLine => BindingLine
  ): BindingFile =
    file.copy(lines = file.lines.map(line => if line.key == key then change(line) else line))

  "BindingMerge" should "take the head from the recording and the module" in {
    val file = merged(fact("a")).file
    file.path shouldBe "query+examples"
    file.rows shouldBe "query.examples[]"
    file.generator shouldBe true
    file.default shouldBe None
  }

  it should "sort the keys of a new file, and add new ones after a file's own" in {
    val first = merged(fact("b"), fact("a")).file
    first.lines.map(_.key) shouldBe Vector("a", "b")
    val moved = first.copy(lines = first.lines.reverse)
    again(moved, fact("aa"), fact("b"), fact("a"), fact("Z")).file.lines.map(_.key) shouldBe
      Vector("b", "a", "Z", "aa")
    // one that was not seen keeps its place
    again(moved, fact("a"), fact("c")).file.lines.map(_.key) shouldBe Vector("b", "a", "c")
  }

  it should "say that the recording settled a prop, and keep what it does not know of" in {
    line(fact("a")).propBasis shouldBe Some(Basis.Recorded)
    line(fact("a").copy(singleValued = false)).propBasis shouldBe None
    val own = merged(fact("a"), others).file
    val person = settled(own, "a")(
      _.copy(since = Some("1.41"), columns = Vector("page.page_id"), doc = "A text.")
    ).copy(model = Some("Example"), checked = Some(Checked.Unchecked("a reason")))
    val result = again(person, fact("a").copy(absentIn = Absent), others).file
    result.copy(lines = result.lines.drop(1)) shouldBe person.copy(lines = person.lines.drop(1))
    result.lines.take(1).map(l => (l.since, l.columns, l.doc)) shouldBe
      Vector((Some("1.41"), Vector("page.page_id"), "A text."))
  }

  it should "ask of a prop of parts only that no other value brought the key" in {
    val base = merged(fact("a"), others).file
    def problems(prop: String, by: String*) =
      again(
        settled(base, "a")(_.copy(prop = Settled(prop), propBasis = Some(Basis.Rows))),
        fact("a").copy(presentWith = by.toSet),
        others,
        fact("zz")
      ).contradictions
    // Each part alone gives some of it: what one brought in the seeded states shows no more.
    problems("ids|title&user", "ids") shouldBe empty
    problems("ids|title&user", "ids", "details") shouldBe
      Vector("a: brought by details too, which the line lacks")
    problems("always&user", "ids", "title", "user", "details") shouldBe empty
    problems("ids&titel", "ids") shouldBe Vector("a: titel is no value of the module's prop")
    val open = settled(base, "a")(_.copy(prop = Open(Some("ids&user")), propBasis = None))
    again(open, fact("a").copy(presentWith = Set("ids")), others).file.lines
      .map(_.prop)
      .headOption shouldBe Some(Open(Some("ids&user")))
  }

  it should "settle the prop values that brought a key alone" in {
    line(fact("a"), others).prop shouldBe Settled("details")
    line(fact("a"), others).group shouldBe Settled("")
    val two = line(fact("a").copy(presentWith = Set("user", "details")), others)
    two.prop shouldBe Settled("details|user")
    two.group shouldBe Open(None)
  }

  it should "settle `always` for a key every prop value brought, or a module without them" in {
    line(fact("a").copy(presentWith = asked.propValues)).prop shouldBe Settled("always")
    BindingMerge(
      recording(fact("a").copy(presentWith = Set(""))),
      BindingMerge.Asked(Set.empty, generator = false),
      everywhere,
      None
    ).file.lines.map(_.prop) shouldBe Vector(Settled("always"))
  }

  it should "give no key of a module without prop values a group" in {
    BindingMerge(
      recording(fact("a").copy(presentWith = Set(""))),
      BindingMerge.Asked(Set.empty, generator = false),
      everywhere,
      None
    ).file.lines.map(_.group) shouldBe Vector(Settled(""))
  }

  it should "only suggest `always` when a prop value brought no key at all, or there is one value" in {
    val most = Set("ids", "title", "user")
    def alone(one: KeyFact) = merged(one).file.lines.map(_.prop)
    alone(fact("a").copy(presentWith = most)) shouldBe Vector(Open(Some("always")))
    alone(fact("a")) shouldBe Vector(Open(Some("always")))
    // A key written under `isset( $prop['url'] )` is in every answer that asked for `url`.
    BindingMerge(
      recording(fact("url").copy(presentWith = Set("url"))),
      BindingMerge.Asked(Set("url"), generator = false),
      everywhere,
      None
    ).file.lines.map(_.prop) shouldBe Vector(Open(Some("always")))
  }

  it should "only suggest the prop values when another brought no key at all" in {
    val few = Seq(fact("a").copy(presentWith = Set("ids")), fact("z"))
    val first = merged(few*)
    first.file.lines.map(_.prop) shouldBe Vector(Open(Some("ids")), Open(Some("details")))
    again(first.file, few*).file shouldBe first.file
    val every = fact("z").copy(presentWith = Set("title", "user", "details"))
    again(first.file, few.head, every).file.lines.map(_.prop) shouldBe
      Vector(Settled("ids"), Settled("details|title|user"))
  }

  it should "remember which values brought a key that was `?always`" in {
    val three = fact("a").copy(presentWith = Set("ids", "title", "user"))
    val rest = fact("z").copy(presentWith = Set("title", "user", "details"))
    def propOf(merge: BindingMerge.Merged) = merge.file.lines.map(_.prop).headOption
    val first = merged(three)
    first.file.lines.map(_.prop) shouldBe Vector(Open(Some("always")))
    first.file.lines.map(_.note) shouldBe Vector("brought by: ids, title, user")
    val fewer = again(first.file, fact("a").copy(presentWith = Set("ids")), rest)
    propOf(fewer) shouldBe Some(Open(Some("ids|title|user")))
    propOf(again(first.file, three, fact("z"))) shouldBe Some(Settled("ids|title|user"))
    propOf(again(fewer.file, three, fact("z"))) shouldBe Some(Settled("ids|title|user"))
    // One that still shows no more adds its values to those.
    val two = again(first.file, fact("a").copy(presentWith = Set("details", "ids")))
    two.file.lines.map(_.prop) shouldBe Vector(Open(Some("always")))
    two.file.lines.map(_.note) shouldBe Vector("brought by: details, ids, title, user")
  }

  it should "add the values of a recording that shows `?always` to suggested ones" in {
    val first = merged(fact("a").copy(presentWith = Set("ids")), fact("z"))
    again(first.file, fact("a").copy(presentWith = Set("ids", "user"))).file.lines
      .map(_.prop)
      .headOption shouldBe Some(Open(Some("ids|user")))
  }

  it should "leave the prop open for a key that came with several values together only" in {
    val one = line(fact("a").copy(presentWith = Set("ids", "title"), singleValued = false))
    one.prop shouldBe Open(None)
  }

  it should "record the plain types" in {
    Vector(
      "string" -> "String",
      "integer" -> "Long",
      "boolean" -> "Boolean",
      "object" -> "Json"
    ).foreach { (json, tpe) =>
      val one = line(fact("a", json))
      one.tpe shouldBe Settled(tpe)
      one.typeBasis shouldBe Some(Basis.Recorded)
    }
    line(fact("a", "number")).tpe shouldBe Open(None)
  }

  it should "leave a key of two JSON types open, and name them" in {
    val one = line(fact("a", "string", "integer"))
    one.tpe shouldBe Open(None)
    one.typeBasis shouldBe None
    one.note shouldBe "recorded as: integer, string"
  }

  it should "take an array's type from its elements, which have no line of their own" in {
    val file = merged(fact("a", "array"), fact("a[]", "string")).file
    file.lines.map(_.key) shouldBe Vector("a")
    file.lines.map(_.tpe) shouldBe Vector(Settled("Vector[String]"))
    line(fact("a", "array"), fact("a[]", "object")).tpe shouldBe Settled("Vector[Json]")
    line(fact("a", "array"), fact("a[]", "object", "string")).tpe shouldBe Open(None)
    line(fact("a", "array"), fact("a[]", "object", "string")).note shouldBe
      "elements recorded as: object, string"
    // Seen empty only.
    line(fact("a", "array")).tpe shouldBe Open(None)
  }

  it should "give a nested key its path" in {
    val file = merged(
      fact("a", "array"),
      fact("a[]", "object"),
      fact("a[].b"),
      fact("m", "object"),
      fact("m{}", "object"),
      fact("m{}.c")
    ).file
    file.lines.map(_.key) shouldBe Vector("a", "a[].b", "m", "m{}.c")
  }

  it should "settle a kind by a `*` line, for a key of the row itself and of its JSON type" in {
    val one = line(fact("pageid", "integer").copy(matches = Set("UserId")))
    one.tpe shouldBe Settled("PageId")
    one.typeBasis shouldBe Some(Basis.Table)
    // The lines are of the keys of the object a selection reads.
    line(fact("a.pageid", "integer")).tpe shouldBe Open(Some("PageId"))
    line(fact("pageid", "string")).tpe.isOpen shouldBe true
  }

  it should "read a user beside `anon` and `temp` as an actor, and give these no line" in {
    val file = merged(
      fact("user"),
      fact("anon", "boolean"),
      fact("temp", "boolean"),
      fact("userhidden", "boolean"),
      others
    ).file
    file.lines.map(_.key) shouldBe Vector("user", "userhidden", "z")
    file.lines.map(_.tpe).headOption shouldBe Some(Settled("actor"))
    file.lines.map(_.note).headOption shouldBe Some("reads: anon, temp")
    // In another object the flags are another user's.
    merged(fact("user"), fact("other.anon", "boolean")).file.lines.map(_.key) shouldBe
      Vector("other.anon", "user")
  }

  it should "keep `userhidden` as a flag beside a user without `anon` and `temp`" in {
    val file = merged(
      fact("user"),
      fact("userhidden", "boolean").copy(absentIn = Absent)
    ).file
    file.lines.map(_.key) shouldBe Vector("user", "userhidden")
    file.lines.map(_.presence) should contain(Settled("flag"))
  }

  it should "suggest the kind a name tells, and name the match that agrees" in {
    val one = line(fact("old_revid", "integer").copy(matches = Set("RevisionId", "UserId")))
    one.tpe shouldBe Open(Some("RevisionId"))
    one.note shouldBe "values match: RevisionId"
    line(fact("old_revid", "integer")).tpe shouldBe Open(Some("RevisionId"))
    line(fact("old_revid", "integer")).note shouldBe ""
    line(fact("fromtitle")).tpe shouldBe Open(Some("PageTitle"))
    line(fact("blockuser")).tpe shouldBe Open(Some("Actor"))
    line(fact("spaces", "array"), fact("spaces[]", "integer")).tpe shouldBe
      Settled("Vector[Long]")
    line(fact("namespaces", "array"), fact("namespaces[]", "integer")).tpe shouldBe
      Open(Some("Vector[Namespace]"))
  }

  it should "take which id a bare `id` is from the one kind its values match" in {
    line(fact("id", "integer").copy(matches = Set("BlockId"))).tpe shouldBe Open(Some("BlockId"))
    line(fact("id", "integer").copy(matches = Set("BlockId", "UserId"))).tpe shouldBe Open(None)
    line(fact("id", "integer")).tpe shouldBe Open(None)
  }

  it should "suggest nothing by the match of numbers alone" in {
    val width = line(fact("width", "integer").copy(matches = Set("LogId")))
    width.tpe shouldBe Settled("Long")
    width.note shouldBe "values match: LogId"
  }

  it should "suggest a name by the match of texts, which are seldom equal by chance" in {
    val one = line(fact("name").copy(matches = Set("FileName")))
    one.tpe shouldBe Open(Some("FileName"))
    one.note shouldBe "values match: FileName"
    line(fact("names", "array"), fact("names[]").copy(matches = Set("UserName"))).tpe shouldBe
      Open(Some("Vector[UserName]"))
    line(fact("name").copy(matches = Set("FileName", "PageTitle"))).tpe shouldBe Open(None)
    // A number written as a text is among the small ids by chance, as a number is.
    line(fact("depth").copy(matches = Set("UserId"))).tpe shouldBe Settled("String")
  }

  it should "only suggest the types under a value of more than one JSON type" in {
    val lines = merged(
      fact("value", "array", "string"),
      fact("value[]", "object"),
      fact("value[].name"),
      fact("value[].name.deep", "integer")
    ).file.lines
    lines.map(_.tpe) shouldBe Vector(Open(None), Open(Some("String")), Open(Some("Long")))
    // PHP writes an object without keys as an empty array.
    merged(fact("value", "array", "object"), fact("value.name")).file.lines.map(_.tpe) shouldBe
      Vector(Open(None), Settled("String"))
  }

  it should "suggest the kind that some texts of a key were of" in {
    val one = line(fact("owner").copy(someMatches = Set("UserName")))
    one.tpe shouldBe Open(Some("UserName"))
    one.note shouldBe "some values match: UserName"
    val two = line(fact("owner").copy(someMatches = Set("UserName", "PageTitle")))
    two.tpe shouldBe Open(None)
    two.note shouldBe "some values match: PageTitle, UserName"
  }

  it should "only suggest the types in a nested object whose keys differ between rows" in {
    val lines = merged(
      fact("params", "object"),
      fact("params.a"),
      fact("params.b", "integer").copy(absentIn = Absent),
      fact("params.c", "object"),
      fact("params.c.d")
    ).file.lines
    lines.map(line => line.key -> line.tpe) shouldBe Vector(
      "params" -> Settled("Json"),
      "params.a" -> Open(Some("String")),
      "params.b" -> Open(Some("Long")),
      "params.c" -> Open(Some("Json")),
      "params.c.d" -> Open(Some("String"))
    )
    // The rows themselves are of one form.
    line(fact("a"), fact("b").copy(absentIn = Absent)).tpe shouldBe Settled("String")
  }

  it should "suggest a time by its name or its values" in {
    Vector("timestamp", "touchedtimestamp", "expiry", "blockexpiry").foreach { name =>
      withClue(name)(line(fact(name)).tpe shouldBe Open(Some("Instant")))
    }
    line(fact("touched").copy(timesSeen = true, timesOnly = true)).tpe shouldBe
      Open(Some("Instant"))
    val some = line(fact("until").copy(timesSeen = true))
    some.tpe shouldBe Open(None)
    some.note shouldBe "seen: some times"
  }

  it should "read a boolean that is absent somewhere as a flag" in {
    val one = line(fact("a", "boolean").copy(absentIn = Absent), others)
    one.presence shouldBe Settled("flag")
    one.presenceBasis shouldBe Some(Basis.Recorded)
    one.note shouldBe "missing in: a state, other state"
    line(fact("a", "boolean"), others).presence shouldBe Open(Some("always"))
  }

  it should "read a boolean that is missing somewhere and was seen false as optional" in {
    val missing = fact("a", "boolean").copy(absentIn = Absent, falseSeen = true)
    val one = line(missing, others)
    one.presence shouldBe Settled("optional")
    one.presenceBasis shouldBe Some(Basis.Recorded)
    one.note shouldBe "missing in: a state, other state; seen: false"
    // Its type is open in an object whose keys differ, and its presence with it.
    line(missing.copy(path = "a.b")).presence shouldBe Open(Some("optional"))
    val always = line(fact("a", "boolean").copy(falseSeen = true), others)
    always.presence shouldBe Open(Some("always"))
    always.note shouldBe "seen: false"
  }

  it should "only suggest `flag` in a nested object, which may write false where it was not seeded" in {
    val facts = Vector(fact("a", "object"), fact("a.b", "boolean").copy(absentIn = Absent))
    val first = merged(facts*)
    first.file.lines.map(_.presence).lastOption shouldBe Some(Open(Some("flag")))
    // A recording that was never without the key does not take the suggestion back.
    again(first.file, facts.map(_.copy(absentIn = Vector.empty))*).file shouldBe first.file
  }

  it should "remember that an earlier recording saw false" in {
    val first = merged(fact("a", "boolean").copy(falseSeen = true), others)
    val one = again(first.file, fact("a", "boolean").copy(absentIn = Absent), others).file.lines
    one.map(_.presence).headOption shouldBe Some(Settled("optional"))
    one.map(_.note).headOption shouldBe Some("seen: false; missing in: a state, other state")
  }

  it should "report a settled flag that was seen false" in {
    val flag = fact("a", "boolean").copy(absentIn = Absent)
    val first = merged(flag)
    val result = again(first.file, flag.copy(falseSeen = true))
    result.file.lines.map(_.presence) shouldBe Vector(Settled("flag"))
    result.contradictions shouldBe Vector("a: `flag`, but seen false")
  }

  it should "settle the prop values of a boolean that was seen false, as those of any other key" in {
    val several =
      fact("a", "boolean").copy(
        presentWith = Set("ids", "title"),
        absentIn = Absent,
        falseSeen = true
      )
    line(several, fact("z")).prop shouldBe Settled("ids|title")
  }

  it should "only suggest the prop values of a flag" in {
    def flag(values: String*) =
      fact("a", "boolean").copy(presentWith = values.toSet, absentIn = Absent)
    val first = merged(flag("ids", "title"), fact("z"))
    first.file.lines.map(_.prop).headOption shouldBe Some(Open(Some("ids|title")))
    // Another state's rows add values and take none away.
    again(first.file, flag("title", "user"), fact("z")).file.lines.map(_.prop).headOption shouldBe
      Some(Open(Some("ids|title|user")))
    again(first.file, flag("title"), fact("z")).file shouldBe first.file
    // Nor is one that is in every kept row: no row says false.
    line(flag("ids").copy(absentIn = Vector.empty), others).prop shouldBe Open(Some("ids"))
    // One value is no better: the state of another is not seeded.
    line(flag("ids"), fact("z")).prop shouldBe Open(Some("ids"))
  }

  it should "suggest that an empty value means none, whether the key is absent too or not" in {
    val one = line(fact("a").copy(zeroOrEmptySeen = true, absentIn = Absent))
    one.presence shouldBe Open(Some("none-if-empty"))
    one.note shouldBe "missing in: a state, other state; seen: 0 or empty"
    // 0 is the main namespace.
    line(fact("ns", "integer").copy(zeroOrEmptySeen = true)).presence shouldBe Open(Some("always"))
  }

  it should "not suggest that a plain number's 0 means none" in {
    val zero = fact("size", "integer").copy(zeroOrEmptySeen = true)
    line(zero).presence shouldBe Open(Some("always"))
    line(zero.copy(absentIn = Absent)).presence shouldBe Settled("optional")
  }

  it should "settle a key absent in some state as optional, and name the states" in {
    val one = line(fact("a", "integer").copy(absentIn = Absent))
    one.presence shouldBe Settled("optional")
    one.presenceBasis shouldBe Some(Basis.Recorded)
    one.note shouldBe "missing in: a state, other state"
  }

  it should "only suggest `optional` for an id or a text, whose 0 or empty may mean none" in {
    Vector(
      fact("plain"),
      fact("userid", "integer"),
      fact("user"),
      fact("timestamp"),
      fact("a", "string", "integer")
    )
      .foreach { one =>
        withClue(one.path)(
          line(one.copy(absentIn = Absent)).presence shouldBe Open(Some("optional"))
        )
      }
    // A later recording without an absence takes the suggestion not back.
    val first = merged(fact("userid", "integer").copy(absentIn = Absent))
    again(first.file, fact("userid", "integer")).file shouldBe first.file
    line(fact("ns", "integer").copy(absentIn = Absent)).presence shouldBe Settled("optional")
  }

  it should "report 0 beside a settled `optional` of an id, and no empty text beside that of a text" in {
    val zero = fact("a", "integer").copy(zeroOrEmptySeen = true, absentIn = Absent)
    val id = settled(merged(fact("a", "integer")).file, "a")(
      _.copy(
        tpe = Settled("PageId"),
        typeBasis = Some(Basis.Source),
        presence = Settled("optional"),
        presenceBasis = Some(Basis.Source)
      )
    )
    again(id, zero).contradictions shouldBe Vector("a: `optional`, but seen 0 or empty")
    // A person has read that an empty text is one.
    val text = settled(id, "a")(_.copy(tpe = Settled("String")))
    again(text, zero.copy(types = Set("string"))).contradictions shouldBe empty
  }

  it should "escape what it quotes of the file's prop values" in {
    val odd = settled(merged(fact("a"), others).file, "a")(
      _.copy(prop = Settled("i\u202eds"), propBasis = Some(Basis.Source))
    )
    again(odd, fact("a"), others).contradictions.foreach(_ should not include "\u202e")
    again(odd, fact("a"), others).contradictions should contain(
      "a: i\\u202eds is no value of the module's prop"
    )
  }

  it should "report 0 beside a settled `always` of an id" in {
    val id = settled(merged(fact("a", "integer")).file, "a")(
      _.copy(
        tpe = Settled("PageId"),
        typeBasis = Some(Basis.Source),
        presence = Settled("always"),
        presenceBasis = Some(Basis.Source)
      )
    )
    val zero = fact("a", "integer").copy(zeroOrEmptySeen = true)
    again(id, zero).contradictions shouldBe Vector("a: `always`, but seen 0 or empty")
  }

  it should "judge a presence by the type that the line has settled" in {
    val id = settled(merged(fact("target", "integer")).file, "target")(
      _.copy(tpe = Settled("PageId"), typeBasis = Some(Basis.Source))
    )
    def presence(fact: KeyFact) = again(id, fact).file.lines.map(_.presence)
    val missing = fact("target", "integer").copy(absentIn = Absent)
    presence(missing) shouldBe Vector(Open(Some("optional")))
    presence(missing.copy(zeroOrEmptySeen = true)) shouldBe Vector(Open(Some("none-if-empty")))
  }

  it should "only suggest `always` for a key never absent" in {
    val one = line(fact("a"))
    one.presence shouldBe Open(Some("always"))
    one.presenceBasis shouldBe None
  }

  it should "name the readers that got no answer for a key's prop values" in {
    val denied =
      recording(fact("a"), fact("b").copy(presentWith = Set("ids")))
        .copy(notAnswered = Map("Anonymous" -> Set("details")))
    BindingMerge(denied, asked, everywhere, None).file.lines.map(_.note) shouldBe
      Vector("not answered to: Anonymous", "")
  }

  it should "name a reader that got no answer at all once, in the head" in {
    val facts = Vector(fact("a"), fact("b").copy(presentWith = Set("ids")))
    val denied = recording(facts*)
      .copy(notAnswered = Map("Anonymous" -> Set("details", "ids", "title"), "Sysop" -> Set("ids")))
    val first = BindingMerge(denied, asked, everywhere, None).file
    first.unanswered shouldBe Vector("Anonymous")
    first.lines.map(_.note) shouldBe Vector("", "not answered to: Sysop")
    BindingMerge(denied, asked, everywhere, Some(first)).file shouldBe first
    // The head is of the last recording.
    again(first, facts*).file.unanswered shouldBe empty
  }

  it should "leave every column open for a key of MediaWiki's examples only" in {
    val one = line(fact("a").copy(examplesOnly = true, presentWith = Set("ids")))
    one.open shouldBe Vector("group", "prop", "type", "presence")
    one.note shouldBe "seen in: MediaWiki's examples only"
  }

  it should "report what MediaWiki's examples show against a settled type or flag" in {
    val before = settled(merged(fact("a", "boolean"), others).file, "a")(
      _.copy(
        prop = Settled("details"),
        propBasis = Some(Basis.Source),
        presence = Settled("flag"),
        presenceBasis = Some(Basis.Source)
      )
    )
    val example = fact("a", "boolean").copy(
      examplesOnly = true,
      falseSeen = true,
      presentWith = Set.empty,
      absentIn = Absent
    )
    val flag = again(before, example, others)
    flag.contradictions shouldBe Vector("a: `flag`, but seen false")
    flag.file shouldBe before
    again(before, example.copy(falseSeen = false), others).contradictions shouldBe Vector.empty
    again(
      before,
      example.copy(types = Set("string"), falseSeen = false),
      others
    ).contradictions shouldBe Vector("a: Boolean, but recorded as string")
  }

  it should "remember an array seen empty only, which no text or number settles" in {
    val empty = merged(fact("list", "array"), others)
    empty.file.lines.map(line => line.tpe -> line.note).headOption shouldBe
      Some(Open(None) -> "recorded as: array")
    def next(facts: KeyFact*) =
      again(empty.file, (facts :+ others)*).file.lines.headOption.map(_.tpe)
    next(fact("list")) shouldBe Some(Open(None))
    next(fact("list", "array"), fact("list[]")) shouldBe Some(Settled("Vector[String]"))
    next(fact("list", "object")) shouldBe Some(Settled("Json"))
  }

  it should "not settle a user whose object had other keys in an earlier recording" in {
    val user = fact("params.user")
    val anon = fact("params.anon", "boolean")
    val rows = Seq(fact("params", "object"), user, others)
    def typeOf(file: BindingFile) = file.lines.find(_.key == "params.user").map(_.tpe)
    val first = merged((rows :+ anon.copy(absentIn = Absent))*).file
    typeOf(first) shouldBe Some(Open(Some("actor")))
    typeOf(again(first, (rows :+ anon)*).file) shouldBe Some(Open(Some("actor")))
    typeOf(merged((rows :+ anon)*).file) shouldBe Some(Settled("actor"))
  }

  it should "escape what a key of the answer could do to a terminal" in {
    val before = merged(fact("a\u202eb"), others).file
    again(before, fact("a\u202eb", "integer"), others).contradictions shouldBe
      Vector("a\\u202eb: String, but recorded as integer")
  }

  it should "change nothing when the same recording is merged again" in {
    val facts = Vector(
      fact("pageid", "integer"),
      fact("user", "string", "integer").copy(absentIn = Absent),
      fact("anon", "boolean"),
      fact("id", "integer").copy(matches = Set("BlockId")),
      fact("list", "array"),
      fact("only").copy(examplesOnly = true)
    )
    val first = merged(facts*)
    val second = again(first.file, facts*)
    second.file shouldBe first.file
    second.contradictions shouldBe empty
    second.notSeen shouldBe empty
  }

  it should "join what the type and the presence say was seen, and keep it" in {
    val both = fact("when").copy(timesSeen = true, zeroOrEmptySeen = true, absentIn = Absent)
    val first = merged(both, others)
    first.file.lines.map(_.note).headOption shouldBe
      Some("seen: 0 or empty, some times; missing in: a state, other state")
    again(first.file, both, others).file shouldBe first.file
    val less = again(first.file, both.copy(zeroOrEmptySeen = false), others)
    less.file shouldBe first.file
    less.file.lines.map(_.presence).headOption shouldBe Some(Open(Some("none-if-empty")))
  }

  it should "add a new key, and keep one that was not seen and say so" in {
    val result = again(merged(fact("a"), fact("b")).file, fact("b"), fact("c"))
    result.file.lines.map(_.key) shouldBe Vector("a", "b", "c")
    result.notSeen shouldBe Vector("a")
    result.contradictions shouldBe empty
  }

  it should "fill in an open cell and keep a settled one, whatever was recorded" in {
    val first = merged(fact("a"), fact("z").copy(presentWith = Set("title")))
    val person = settled(first.file, "a")(
      _.copy(
        group = Settled("own"),
        field = Some("better"),
        tpe = Settled("PageTitle"),
        typeBasis = Some(Basis.Source),
        note = "ApiQueryExamples::run"
      )
    )
    val result = again(person, fact("a").copy(absentIn = Absent), others)
    result.contradictions shouldBe empty
    result.file.lines.take(1) shouldBe Vector(
      BindingLine(
        "a",
        Settled("own"),
        Some("better"),
        Settled("details"),
        Settled("PageTitle"),
        Open(Some("optional")),
        None,
        Vector.empty,
        Some(Basis.Recorded),
        Some(Basis.Source),
        None,
        "",
        "ApiQueryExamples::run; missing in: a state, other state"
      )
    )
  }

  it should "not change the note of a line without an open cell" in {
    val person = settled(merged(fact("a"), others).file, "a")(
      _.copy(presence = Settled("optional"), presenceBasis = Some(Basis.Source), note = "Why.")
    )
    again(person, fact("a").copy(absentIn = Absent), others).file shouldBe person
  }

  it should "keep a suggestion when the match or the evidence is gone" in {
    val known = merged(fact("id", "integer").copy(matches = Set("BlockId"), zeroOrEmptySeen = true))
    val result = again(known.file, fact("id", "integer").copy(absentIn = Absent))
    result.contradictions shouldBe empty
    result.file.lines.map(_.tpe) shouldBe Vector(Open(Some("BlockId")))
    result.file.lines.map(_.presence) shouldBe Vector(Open(Some("none-if-empty")))
    val other = again(known.file, fact("id", "integer").copy(matches = Set("UserId")))
    other.contradictions shouldBe empty
    other.file.lines.map(_.tpe) shouldBe Vector(Open(Some("BlockId")))
  }

  it should "not settle a type on less than what had left it open" in {
    val two = merged(fact("name").copy(matches = Set("FileName", "PageTitle")))
    again(two.file, fact("name")).file shouldBe two.file
    val some = merged(fact("until").copy(timesSeen = true))
    again(some.file, fact("until")).file shouldBe some.file
    val mixed = merged(fact("list", "array"), fact("list[]", "object", "string"))
    again(mixed.file, fact("list", "array"), fact("list[]")).file shouldBe mixed.file
    val float = merged(fact("length", "number"))
    again(float.file, fact("length", "integer")).file shouldBe float.file
    val texts = merged(fact("pageid", "string", "integer"))
    again(texts.file, fact("pageid", "integer")).file shouldBe texts.file
    val nested = merged(fact("list", "array"), fact("list[]", "array"), fact("list[][]"))
    nested.file.lines.map(_.note) shouldBe
      Vector("brought by: details; elements recorded as: array")
    again(nested.file, fact("list", "array"), fact("list[]")).file shouldBe nested.file
    // An array seen empty left no reason.
    val empty = merged(fact("list", "array"))
    again(empty.file, fact("list", "array"), fact("list[]")).file.lines.map(_.tpe) shouldBe
      Vector(Settled("Vector[String]"))
  }

  it should "not settle a type that an earlier recording saw two of" in {
    val two = merged(fact("a", "string", "boolean"))
    again(two.file, fact("a", "string")).file shouldBe two.file
  }

  it should "report an `always` that a state lacks, by key, state and reader" in {
    val always = settled(merged(fact("a"), others).file, "a")(
      _.copy(presence = Settled("always"), presenceBasis = Some(Basis.Source))
    )
    val result = again(always, fact("a").copy(absentIn = Vector("a state" -> "Sysop")), others)
    result.file shouldBe always
    result.contradictions shouldBe Vector("a: `always`, but missing in a state for Sysop")
  }

  it should "report a settled type that the recorded value is not" in {
    val first = merged(fact("a", "integer"))
    val result = again(first.file, fact("a", "string"))
    result.file.lines.map(_.tpe) shouldBe Vector(Settled("Long"))
    result.contradictions shouldBe Vector("a: Long, but recorded as string")
    val list = merged(fact("a", "array"), fact("a[]", "string"))
    again(list.file, fact("a", "array"), fact("a[]", "integer")).contradictions shouldBe
      Vector("a: Vector[String], but its elements recorded as integer")
    // An array seen empty says nothing of its elements.
    again(list.file, fact("a", "array")).contradictions shouldBe empty
  }

  it should "take a closed list and a shared enum as texts" in {
    Vector("one-of:Kind", "ChangeType").foreach { tpe =>
      val person = settled(merged(fact("a"), others).file, "a")(
        _.copy(tpe = Settled(tpe), typeBasis = Some(Basis.Source))
      )
      withClue(tpe) {
        again(
          person.copy(lists = Vector(ClosedList("Kind", Vector("x")))),
          fact("a"),
          others
        ).contradictions shouldBe empty
      }
    }
  }

  it should "report the same of the same recording, however often it is merged" in {
    val first = merged(fact("a", "integer"), others)
    val two = Vector(fact("a", "integer", "string"), others)
    val second = again(first.file, two*)
    second.contradictions shouldBe Vector("a: Long, but recorded as string")
    again(second.file, two*) shouldBe second
    val source = settled(first.file, "a")(_.copy(typeBasis = Some(Basis.Source)))
    val person = again(source, two*)
    person.contradictions should not be empty
    again(person.file, two*) shouldBe person
    // What a recording settled is not excused by a note.
    val noted = settled(first.file, "a")(_.copy(note = "recorded as: integer, string"))
    again(noted, two*).contradictions should not be empty
  }

  it should "merge to a file that reads back and stays, whatever two recordings show" in {
    val variants = for
      types <- Vector(
        Seq("integer"),
        Seq("string"),
        Seq("boolean"),
        Seq("array"),
        Seq("string", "boolean")
      )
      key <- Vector("a", "user", "pageid", "ns", "expiry", "params.id")
      absent <- Vector(Vector.empty, Absent)
      empty <- Vector(false, true)
      wasFalse <- Vector(false, true)
      times <- Vector(false, true)
      values <- Vector(Set("details"), Set("ids", "details"))
    yield fact(key, types*).copy(
      absentIn = absent,
      zeroOrEmptySeen = empty,
      falseSeen = wasFalse,
      timesSeen = times,
      presentWith = values,
      matches = if empty then Set("UserName") else Set.empty
    )
    for
      (key, facts) <- variants.groupBy(_.path)
      one <- facts
      two <- facts
    do
      withClue(s"$key: $one, then $two: ") {
        val first = merged(one, others)
        val second = again(first.file, two, others)
        BindingFile.parse("query+examples", second.file.render) shouldBe second.file
        again(second.file, two, others) shouldBe second
      }
  }

  it should "not report a second JSON type that the line's note names" in {
    val two = merged(fact("a", "string", "integer"))
    val person = settled(two.file, "a")(
      _.copy(tpe = Settled("UserName"), typeBasis = Some(Basis.Source))
    )
    again(person, fact("a", "string", "integer")).contradictions shouldBe empty
  }

  it should "report a settled prop value that did not bring the key, and one that did beside it" in {
    val byUser = fact("zy").copy(presentWith = Set("user"))
    val first = merged(fact("a").copy(presentWith = Set("ids", "title")), fact("z"), byUser)
    val byTitle = fact("zz").copy(presentWith = Set("title"))
    val result =
      again(first.file, fact("a").copy(presentWith = Set("ids", "user")), fact("z"), byTitle)
    result.file.lines.map(_.prop).headOption shouldBe Some(Settled("ids|title"))
    result.contradictions shouldBe Vector(
      "a: brought by title, but not in this recording",
      "a: brought by user too, which the line lacks"
    )
    // A value that brought no key at all, as one that was refused, says nothing.
    again(first.file, fact("a").copy(presentWith = Set("ids")), fact("z")).contradictions shouldBe
      empty
  }

  it should "not report a flag's settled prop values that no seeded state shows" in {
    val flag = fact("a", "boolean").copy(presentWith = Set("ids", "title"), absentIn = Absent)
    val person =
      settled(merged(flag, fact("z")).file, "a")(
        _.copy(prop = Settled("ids|title|user"), propBasis = Some(Basis.Source))
      )
    again(person, flag, fact("z")).contradictions shouldBe empty
    // Nor when every kept row has it.
    again(person, flag.copy(absentIn = Vector.empty), fact("z")).contradictions shouldBe empty
    val more = flag.copy(presentWith = Set("details", "ids"))
    again(person, more, fact("z")).contradictions shouldBe
      Vector("a: brought by details too, which the line lacks")
  }

  it should "report a settled prop value that the module does not have, seen or not" in {
    val typo = settled(merged(fact("a"), others).file, "a")(
      _.copy(prop = Settled("details|titel"), propBasis = Some(Basis.Source))
    )
    val expected = Vector("a: titel is no value of the module's prop")
    again(typo, fact("a"), others).contradictions shouldBe expected
    again(typo, others).contradictions shouldBe expected
  }

  it should "report the flags that appear beside a user whose settled type does not read them" in {
    val person = settled(merged(fact("user"), others).file, "user")(
      _.copy(tpe = Settled("Actor"), typeBasis = Some(Basis.Source))
    )
    val flags = Vector(fact("user"), fact("anon", "boolean"), fact("temp", "boolean"), others)
    val result = again(person, flags*)
    result.file.lines.map(_.key) shouldBe Vector("user", "z")
    result.contradictions shouldBe
      Vector("user: Actor, which does not read anon, temp beside it")
    // An open line takes the reader.
    again(merged(fact("user"), others).file, flags*).file.lines.map(_.tpe).headOption shouldBe
      Some(Settled("actor"))
  }

  it should "report a boolean over a settled other type and leave the presence open" in {
    val first = merged(fact("a", "integer"), others)
    val result = again(first.file, fact("a", "boolean").copy(absentIn = Absent), others)
    result.contradictions shouldBe Vector("a: Long, but recorded as boolean")
    result.file.lines.map(_.presence).headOption shouldBe Some(Open(Some("always")))
  }

  it should "report another `generator` than the snapshot's" in {
    val before = merged(fact("a")).file.copy(generator = false)
    again(before, fact("a")).contradictions shouldBe
      Vector("generator: false, but true in the snapshot")
  }

  it should "report other rows than the file's" in {
    val before = merged(fact("a")).file.copy(rows = "query.others[]")
    again(before, fact("a")).contradictions shouldBe
      Vector("rows: query.others[], but recorded at query.examples[]")
  }

  it should "refuse a recording without a kept row" in {
    val empty = recording(fact("a")).copy(keptRows = 0)
    intercept[GenerationError](
      BindingMerge(empty, asked, everywhere, None)
    ).getMessage should include("no kept row")
  }

  "Recording.parse" should "take the keys under the rows, by their path there" in {
    val read = Recording.parse(TestModules.resource("/recordings/query+samples.json"))
    read.path shouldBe "query+samples"
    read.rows shouldBe "query.samples[]"
    read.keptRows shouldBe 4
    read.notAnswered shouldBe Map("Anonymous" -> Set("title"))
    // `baseline` is of the page and not of the module; `pages` is another module's.
    read.keys.map(_.path) shouldBe Vector("pageid", "size")
    read.outside shouldBe Vector("query.total")
    read.keys.headOption.map(_.absentIn) shouldBe Some(Vector("example state" -> "Sysop"))
  }

  it should "name the oracle for a recording made before it wrote a fact" in {
    val old = ujson.read(TestModules.resource("/recordings/query+samples.json"))
    old("keys").arr.foreach(key => key.obj.remove("someMatches"))
    intercept[GenerationError](Recording.parse(ujson.write(old))).getMessage should include(
      "record it again"
    )
  }

  it should "refuse what is no recording, and one of a module whose answer is one row" in {
    intercept[GenerationError](Recording.parse("{}"))
    intercept[GenerationError](Recording.parse("not JSON"))
    val single = ujson.read(TestModules.resource("/recordings/query+samples.json"))
    single("rows") = ujson.Null
    intercept[GenerationError](Recording.parse(ujson.write(single))).getMessage should include(
      "one row"
    )
  }
