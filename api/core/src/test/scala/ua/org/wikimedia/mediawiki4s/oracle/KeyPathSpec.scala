package ua.org.wikimedia.mediawiki4s.oracle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class KeyPathSpec extends AnyFlatSpec with Matchers:

  "KeyPath.of" should "list every key path, arrays as []" in {
    KeyPath.of(ujson.read("""{"a":{"b":1},"c":[{"d":2},{"e":3}]}""")).map(_.show) shouldBe
      Set("a", "a.b", "c", "c[]", "c[].d", "c[].e")
  }

  it should "give just the key for an empty array" in {
    val paths = KeyPath.of(ujson.read("""{"c":[]}"""))
    paths.map(_.show) shouldBe Set("c")
    paths.foreach(path => KeyPath.parse(path.show) shouldBe path)
  }

  it should "give nested arrays one [] each and parse them back" in {
    val paths = KeyPath.of(ujson.read("""{"a":[[{"b":1}]]}"""))
    paths.map(_.show) shouldBe Set("a", "a[]", "a[][]", "a[][].b")
    paths.foreach(path => KeyPath.parse(path.show) shouldBe path)
    KeyPath.parse("a[][]").segments shouldBe Vector("a", "[]", "[]")
  }

  "KeyPath.parse" should "round-trip show" in {
    KeyPath.parse("query.pages[].revisions[].user").show shouldBe "query.pages[].revisions[].user"
    (KeyPath.Root / "a").elements.show shouldBe "a[]"
    KeyPath.parse("a").isPrefixOf(KeyPath.parse("a[].b")) shouldBe true
    KeyPath.parse("a[].b").isPrefixOf(KeyPath.parse("a")) shouldBe false
  }

  "KeyPath.at" should "collect the values at every match" in {
    KeyPath.at(ujson.read("""{"c":[{"d":2},{"e":3},{"d":4}]}"""), KeyPath.parse("c[].d")) shouldBe
      Vector(ujson.Num(2), ujson.Num(4))
  }

  "KeyPath.generalise" should "write every key of a map as {} and parse it back" in {
    val maps = Set(KeyPath.parse("query.limits"), KeyPath.parse("query.limits{}"))
    val general = KeyPath.generalise(KeyPath.parse("query.limits.edit.user.hits"), maps)
    general.show shouldBe "query.limits{}{}.hits"
    KeyPath.parse(general.show) shouldBe general
    general.segments shouldBe Vector("query", "limits", "{}", "{}", "hits")
    KeyPath.generalise(KeyPath.parse("query.other.edit"), maps).show shouldBe "query.other.edit"
    KeyPath.generalise(KeyPath.parse("query.limits"), maps).show shouldBe "query.limits"
  }

  "KeyPath.at" should "collect every value of a map at {}" in {
    val body = ujson.read("""{"ns":{"0":{"id":0},"1":{"id":1,"canonical":"Talk"}}}""")
    KeyPath.at(body, KeyPath.parse("ns{}.id")) shouldBe Vector(ujson.Num(0), ujson.Num(1))
    KeyPath.at(body, KeyPath.parse("ns{}.canonical")) shouldBe Vector(ujson.Str("Talk"))
  }

  "Alteration" should "alter the key in every value of a map" in {
    val body = ujson.read("""{"ns":{"0":{"id":0},"1":{"id":1,"canonical":"Talk"}}}""")
    Alteration(body, KeyPath.parse("ns{}.id"), Alteration.Remove) shouldBe
      Some(ujson.read("""{"ns":{"0":{},"1":{"canonical":"Talk"}}}"""))
    Alteration(body, KeyPath.parse("ns{}.canonical"), Alteration.SetNull) shouldBe
      Some(ujson.read("""{"ns":{"0":{"id":0},"1":{"id":1,"canonical":null}}}"""))
    Alteration(body, KeyPath.parse("ns{}.name"), Alteration.Remove) shouldBe None
  }

  "Alteration.Change" should "give a scalar another value of its type, and leave the rest" in {
    val body = ujson.read("""{"n":0,"b":false,"s":"a","z":null,"o":{"k":1},"a":[1]}""")
    def changed(key: String) = Alteration(body, KeyPath.parse(key), Alteration.Change).map(_(key))
    changed("n") shouldBe Some(ujson.Num(1))
    changed("b") shouldBe Some(ujson.True)
    changed("s") shouldBe Some(ujson.Str("ax"))
    changed("z") shouldBe Some(ujson.Null)
    changed("o") shouldBe Some(ujson.read("""{"k":1}"""))
    changed("a") shouldBe Some(ujson.read("[1]"))
  }

  "JsonType.of" should "tell whole numbers from others" in {
    JsonType.of(ujson.Num(1)) shouldBe JsonType.Integer
    JsonType.of(ujson.Num(1.5)) shouldBe JsonType.Number
    JsonType.of(ujson.Str("x")) shouldBe JsonType.Text
  }

  "Alteration" should "remove a key in every element" in {
    Alteration(
      ujson.read("""{"c":[{"d":2},{"d":3}]}"""),
      KeyPath.parse("c[].d"),
      Alteration.Remove
    ) shouldBe Some(ujson.read("""{"c":[{},{}]}"""))
  }

  it should "give None when the path holds nothing" in {
    Alteration(ujson.read("""{"c":[]}"""), KeyPath.parse("c[].d"), Alteration.SetNull) shouldBe None
  }

  it should "empty a string, an array and an object by their kind" in {
    Alteration(
      ujson.read("""{"s":"x","a":[1],"o":{"k":1}}"""),
      KeyPath.parse("a"),
      Alteration.SetEmpty
    ) shouldBe Some(ujson.read("""{"s":"x","a":[],"o":{"k":1}}"""))
  }

  it should "change the type of a value" in {
    Alteration(
      ujson.read("""{"s":"x","n":2,"b":true,"a":[],"o":{}}"""),
      KeyPath.parse("s"),
      Alteration.OtherType
    ) shouldBe Some(ujson.read("""{"s":1,"n":2,"b":true,"a":[],"o":{}}"""))
    Alteration(ujson.read("""{"o":{}}"""), KeyPath.parse("o"), Alteration.OtherType) shouldBe
      Some(ujson.read("""{"o":[]}"""))
  }

  "ValueDiff.changes" should "find the changed cells of named tuples inside vectors" in {
    val before = Vector((revid = 5L, user = Option("ExampleOracle")))
    val after = Vector((revid = 5L, user = Option.empty[String]))
    ValueDiff.changes(before, after) shouldBe Vector(Some("ExampleOracle") -> None)
  }

  it should "find nothing in equal values and compare maps by key" in {
    ValueDiff.changes(Map("a" -> 1), Map("a" -> 1)) shouldBe empty
    ValueDiff.changes(Map("a" -> 1), Map("a" -> 2)) shouldBe Vector(1 -> 2)
  }

  it should "give the two whole vectors when their lengths differ" in {
    ValueDiff.changes(Vector(1, 2), Vector(1)) shouldBe Vector(Vector(1, 2) -> Vector(1))
  }

  "ValueDiff.isNone" should "hold for None, false, empty text and empty collections" in {
    Seq(None, false, "", Vector.empty, Map.empty).forall(ValueDiff.isNone) shouldBe true
    ValueDiff.isNone(0L) shouldBe false
  }
