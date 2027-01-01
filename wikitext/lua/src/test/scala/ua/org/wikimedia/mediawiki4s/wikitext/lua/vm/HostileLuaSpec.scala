package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.time.{Duration, Instant}

import scala.util.{Success, Try}

import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaLimits
import ua.org.wikimedia.mediawiki4s.wikitext.lua.lib.Libraries

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Num, Value}
import org.scalatest.Assertion
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import RunLua.{MemoryStopped, WorkStopped}
import SavedChunk.Answer

/** Programs that would take all the time or memory there is. `HostileLua` runs each in a small JVM.
  */
class HostileLuaSpec extends AnyFlatSpec, Matchers:

  /** Far more than any needs, which is about a second alone and was 15 beside the whole build's
    * tests, while one that is not stopped never ends.
    */
  private val Most = Duration.ofMinutes(1)

  private def stopped(programs: Vector[String], limits: LuaLimits, by: Answer): Assertion =
    programs.map { program =>
      program -> RunLua.onDeepStack(RunLua(LuaString.of(program), limits))
    } shouldBe programs.map(_ -> by)

  "An endless module" should "be stopped" in {
    // With a twentieth of the work that a page has each takes 2 s at most on a quiet computer
    val limits = LuaLimits.Default.copy(work = LuaLimits.Default.work / 20)
    val goOn = HostileLua.Endless
      .map: program =>
        program -> Try(RunLua.onDeepStack(Most)(RunLua(LuaString.of(program), limits)))
      .filter((_, outcome) => outcome != Success(WorkStopped))
    goOn shouldBe Vector.empty
  }

  "A module that fills the memory" should "be stopped" in
    stopped(HostileLua.Large, LuaLimits.Default, MemoryStopped)

  "A module that makes much and keeps little" should "go on" in {
    HostileLua.Wasteful.map(program => RunLua.onDeepStack(RunLua(program))) shouldBe
      Vector(Answer.Results(Vector("number:301688895")), Answer.Results(Vector("number:3000")))
  }

  "A table that is being made" should "count while it grows" in {
    val fields = (1 to 512).map(n => s"k$n = 1").mkString(", ")
    val lua = s"local function f(...) return {$fields, ...} end local t = {} " +
      "for i = 1, 1000 do t[i] = i end return #f(unpack(t))"
    // Without the table there is less than 80,000 bytes, with it more than 90,000
    val limits = LuaLimits.Default.copy(bytes = 90_000)
    RunLua(LuaString.of(lua), limits) shouldBe MemoryStopped
  }

  "The arguments of a call" should "count with what they hold" in {
    val machine = Machine(Meter(LuaLimits.Default.copy(bytes = 10_000)))
    val chunk = Chunk.read(LuaString.of("return 1"), "=case").fold(throw _, identity)
    // Neither the text nor the list of the arguments is over the limit alone
    val text: Value = LuaString.of("x" * 8000)
    intercept[Meter.Stopped](
      machine.call(machine.load(chunk, machine.globals), text +: Array.fill[Value](200)(Num(1)))
    ).limit shouldBe Meter.Limit.Memory
  }

  "A text of a chunk" should "count once also where two machines measure at once" in {
    val chunk = Chunk
      .read(LuaString.of("return 'a text'"), "=case")
      .fold(throw _, identity)
    def made() =
      val machine = Machine(Meter(LuaLimits.Default))
      machine.call(machine.load(chunk, machine.globals), Array.empty)(0)
    val (one, other) = (made(), made())
    val (first, second, alone) = (Live(), Live(), Live())
    alone.add(one)
    first.add(one)
    second.add(other)
    first.add(one)
    first.measured() shouldBe alone.measured()
  }

  "Lua that was stopped" should "stay so for the rest of the page" in {
    val machine = Machine(Meter(1_000_000, 1 << 20))
    Libraries.open(machine, () => Instant.EPOCH)
    def limit(lua: String) =
      val chunk = Chunk.read(LuaString.of(lua), "=case").fold(throw _, identity)
      intercept[Meter.Stopped](
        machine.call(machine.load(chunk, machine.globals), Array.empty)
      ).limit
    limit("return ('x'):rep(2e6)") shouldBe Meter.Limit.Memory
    limit("return 1") shouldBe Meter.Limit.Memory
  }
