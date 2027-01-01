package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import scala.util.Random

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{Bool, LuaString, Nil, Num, Value}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class LuaTableSpec extends AnyFlatSpec with Matchers:

  private def text(value: String) = LuaString.of(value)
  private def table = LuaTable(Meter(Long.MaxValue, Long.MaxValue), 0, 0)

  "A table" should "give back what was set, whatever the kind of the key" in {
    val built = table
    val inner = table
    val function = LuaFunction.host(Machine(Meter(Long.MaxValue, Long.MaxValue)))(_.values)
    val keys = Vector(text("a"), Num(1), Num(2.5), Num(-3), Num(1e10), Bool.True, inner, function)
    keys.zipWithIndex.foreach((key, n) => built.set(key, Num(n)))
    keys.map(built.get(_)).collect { case n: Num => n.value } shouldBe keys.indices.map(_.toDouble)
    built.get(1) should be theSameInstanceAs built.get(Num(1))
    built.get(text("a")) should be theSameInstanceAs built.get(text("a"): Value)
    built.get(Bool.False) shouldBe Nil
    built.get(Nil) shouldBe Nil
    built.get(Num(Double.NaN)) shouldBe Nil
    built.get(table) shouldBe Nil
  }

  it should "hold a list in its array, up to its length" in {
    val built = table
    (1 to 100).foreach(n => built.set(n, Num(n)))
    built.length shouldBe 100
    built.set(100, Nil)
    built.length shouldBe 99
    RandomLua.keys(built).collect { case n: Num => n.value } shouldBe (1 to 99).map(_.toDouble)
  }

  it should "keep the walk when a value is taken away in it" in {
    val built = table
    val names = (1 to 50).map(n => s"name $n")
    names.foreach(name => built.set(text(name), Bool.True))
    val seen = Iterator
      .iterate(built.after(-1)): place =>
        val key = built.keyAt(place)
        built.set(key, Nil)
        built.after(built.place(key))
      .takeWhile(_ >= 0)
      .size
    seen shouldBe names.size
    built.after(-1) shouldBe -1
  }

  it should "tell the place of a key it never had" in {
    table.place(text("a")) shouldBe LuaTable.Nowhere
    table.place(Nil) shouldBe -1
  }

  it should "count its bytes as C does" in {
    table.bytes shouldBe 64
    LuaTable(Meter(Long.MaxValue, Long.MaxValue), 3, 3).bytes shouldBe 64 + 3 * 16 + 4 * 40
  }

  "A key given nil" should "still take a slot, as in C" in {
    val built = table
    Vector("a", "b").foreach(name => built.set(text(name), Nil))
    Vector("c", "d").foreach(name => built.set(text(name), Num(1)))
    val order = RandomLua.keys(built).collect { case name: LuaString => name.utf8 }
    Vector(s"string:${order.mkString(" ")}") shouldBe SavedChunks.results("nil takes a slot")
  }

  "Random tables and numbers" should "be those of Lua" in {
    val chunks = RandomLua(Random(SavedChunks.Seed))
    SavedChunks.random should have size SavedChunks.Random
    val different = SavedChunks.random.flatMap(CompareLua.difference(chunks.next(), _))
    withClue(different.take(10).mkString("\n", "\n", "\n"))(different.size shouldBe 0)
  }
