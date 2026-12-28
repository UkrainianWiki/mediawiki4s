package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import scala.util.Random

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{Bool, LuaString, Nil, Num, Value}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class TableCopySpec extends AnyFlatSpec with Matchers:

  import TableCopySpec.*

  "A copied table" should "have the order that setting its keys one by one gives" in {
    val random = Random(Seed)
    val machine = Machine(meter)
    for _ <- 1 to 300 do
      val original = table
      for _ <- 1 to 6 do
        change(original, random)
        for _ <- 1 to 2 do
          val copy = TableCopy.of(original, machine).get
          contents(copy) shouldBe contents(byKeys(original))
          copy.bytes shouldBe byKeys(original).bytes
          copy.length shouldBe byKeys(original).length
  }

  it should "have a key that took the place of one that was removed" in {
    val machine = Machine(meter)
    val original = table
    original.set(LuaString.of("removed"), Num(1))
    contents(TableCopy.of(original, machine).get) shouldBe Vector("'removed'" -> "1.0")
    original.set(LuaString.of("removed"), Nil)
    original.set(LuaString.of("new"), Num(2))
    contents(TableCopy.of(original, machine).get) shouldBe Vector("'new'" -> "2.0")
  }

  it should "leave the original and other copies as they are when it is written to" in {
    val random = Random(Seed)
    val machine = Machine(meter)
    for _ <- 1 to 300 do
      val original = table
      change(original, random)
      val one = TableCopy.of(original, machine).get
      val other = TableCopy.of(original, machine).get
      val twin = byKeys(original)
      val before = contents(original)
      val next = random.nextLong()
      change(one, Random(next))
      change(twin, Random(next))
      contents(one) shouldBe contents(twin)
      contents(other) shouldBe contents(byKeys(original))
      contents(original) shouldBe before
      contents(TableCopy.of(original, machine).get) shouldBe contents(other)
      val otherTwin = byKeys(original)
      change(other, Random(next + 1))
      change(otherTwin, Random(next + 1))
      contents(other) shouldBe contents(otherTwin)
  }

  it should "hold copies of the tables in it, each once" in {
    val machine = Machine(meter)
    val original = table
    val inner = table
    original.set(1, inner)
    original.set(2, inner)
    inner.set(LuaString.of("around"), original)
    for _ <- 1 to 2 do
      val copy = TableCopy.of(original, machine).get
      copy.get(1) should not be theSameInstanceAs(inner)
      copy.get(1) should be theSameInstanceAs copy.get(2)
      copy.get(1) match
        case held: LuaTable =>
          held.get(LuaString.of("around")) should be theSameInstanceAs copy
        case other => fail(s"$other")
  }

  it should "cost the same work each time" in {
    val counted = meter
    val machine = Machine(counted)
    val original = LuaTable(counted, 0, 0)
    change(original, Random(Seed))
    def work() =
      val before = counted.seconds
      TableCopy.of(original, machine): Unit
      ((counted.seconds - before) * 1e8).round
    val first = work()
    first should be > 0L
    work() shouldBe first
  }

private object TableCopySpec:
  private val Seed = 20261228

  private def meter = Meter(Long.MaxValue, Long.MaxValue)
  private def table = LuaTable(meter, 0, 0)

  /** Sets and takes away many keys or a few, more often those of a list and those that were there.
    */
  private def change(table: LuaTable, random: Random): Unit =
    for _ <- 1 to random.nextInt(if random.nextBoolean() then 40 else 4) do
      val key: Value = random.nextInt(4) match
        case 0 | 1 => Num(1 + random.nextInt(20))
        case 2     => LuaString.of(s"name ${random.nextInt(30)}")
        case _     => if random.nextBoolean() then Bool.True else Num(random.nextInt(9) + 0.5)
      table.set(key, if random.nextInt(3) == 0 then Nil else Num(random.nextInt(1000)))

  private def places(table: LuaTable) =
    Iterator.iterate(table.after(-1))(table.after).takeWhile(_ >= 0)

  private def contents(table: LuaTable): Vector[(String, String)] =
    places(table).map(at => shown(table.keyAt(at)) -> shown(table.valueAt(at))).toVector

  private def shown(value: Value): String = value match
    case number: Num     => number.value.toString
    case text: LuaString => s"'${text.utf8}'"
    case bool: Bool      => bool.value.toString
    case other           => other.kind

  private def byKeys(original: LuaTable): LuaTable =
    val made = table
    places(original).foreach(at => made.set(original.keyAt(at), original.valueAt(at)))
    made
