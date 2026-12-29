package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.Instant

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.lua.lib.Libraries
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*

/** The check of data, beside the function of Scribunto's own file. */
class DataCheckSpec extends AnyFlatSpec with Matchers:

  import DataCheckSpec.*

  "Data" should "be found in order when Scribunto's own function finds so" in {
    val lua = Lua()
    val random = Random(Seed)
    val answers = Vector.fill(3000):
      val data = lua.data(random, 0, Vector.empty)
      val own = lua.own(data)
      withClue(own)(lua.isPlain(data) shouldBe own.isEmpty)
      own
    // Each thing that may be wrong was there
    answers.distinct.length shouldBe Wrong + 1
  }

  it should "cost the work that it costs there" in {
    val lua = Lua()
    val random = Random(Seed)
    val compared = Vector.fill(3000)(lua.data(random, 0, Vector.empty)).filter(lua.own(_).isEmpty)
    compared.length should be > 300
    compared.foreach(data => lua.steps(lua.isPlain(data)) shouldBe lua.steps(lua.own(data)))
  }

  it should "be left to Lua when tables lie deep in one another" in {
    val lua = Lua()
    lua.isPlain(lua.nested(100)) shouldBe true
    lua.isPlain(lua.nested(101)) shouldBe false
    lua.own(lua.nested(101)) shouldBe None
  }

private object DataCheckSpec:
  private val Seed = 20261229

  /** A metatable, a table as a key and a function. */
  private val Wrong = 3

  private val Source =
    val file = Files.readString(
      Path.of(
        "wikitext/lua/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/lua/scribunto/mw.lua"
      ),
      UTF_8
    )
    val from = file.indexOf("local function validateData")
    file.substring(from, file.indexOf("\nend\n", from) + "\nend\n".length) + "return validateData"

  private final class Lua:
    private val meter = Meter(Long.MaxValue, Long.MaxValue)
    private val machine = Machine(meter)
    Libraries.open(machine, () => Instant.EPOCH)
    private val function =
      val chunk = Chunk.read(LuaString.of(Source), "=mw.lua").fold(throw _, identity)
      machine.call(machine.load(chunk, machine.globals), Array.empty)(0)

    /** What Scribunto's own finds wrong. */
    def own(data: Value): Option[String] = machine.first(call(function, data)) match
      case wrong: LuaString => Some(wrong.utf8)
      case _                => None

    def isPlain(data: Value): Boolean = DataCheck.isPlain(data, machine.globals, machine)

    private def call(function: Value, data: Value) = machine.invoke(function, Array(data))

    def steps(run: => Any): Long =
      val before = meter.count
      run: Unit
      meter.count - before

    def nested(depth: Int): Value =
      val table = LuaTable(meter, 0, 0)
      if depth > 1 then table.set(1, nested(depth - 1))
      table

    /** `around` are the tables that it is in. */
    def data(random: Random, depth: Int, around: Vector[LuaTable]): Value =
      random.nextInt(if depth == 0 then 3 else 9) match
        case 0 | 1 | 2 if depth < 4 =>
          val table = LuaTable(meter, 0, 0)
          for index <- 1 to random.nextInt(12) do
            val key: Value = random.nextInt(60) match
              case 0           => LuaTable(meter, 0, 0)
              case n if n < 30 => Num(index)
              case n if n < 58 => LuaString.of(s"name ${random.nextInt(40)}")
              case _           => Bool.True
            table.set(key, data(random, depth + 1, around :+ table))
          if random.nextInt(60) == 0 then table.metatable = Some(LuaTable(meter, 0, 0))
          table
        case 3 if around.nonEmpty        => around(random.nextInt(around.length))
        case 4 if random.nextInt(9) == 0 => function
        case 5                           => Bool.False
        case 6                           => Num(random.nextInt(9))
        case _                           => LuaString.of("text")
