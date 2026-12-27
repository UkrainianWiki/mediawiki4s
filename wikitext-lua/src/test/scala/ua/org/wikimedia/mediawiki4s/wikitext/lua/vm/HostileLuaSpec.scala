package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.time.Instant

import org.scalatest.Assertion
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaLimits

import RunLua.{MemoryStopped, WorkStopped}
import SavedChunk.Answer

/** Programs that would take all the time or memory there is. `HostileLua` runs each in a small JVM.
  */
class HostileLuaSpec extends AnyFlatSpec, Matchers:

  private def stopped(programs: Vector[String], limits: LuaLimits, by: Answer): Assertion =
    programs.map { program =>
      program -> RunLua.onDeepStack(RunLua(LuaString.of(program), limits))
    } shouldBe programs.map(_ -> by)

  "An endless module" should "be stopped" in {
    // A tenth of the time that a page has, for each
    val limits = LuaLimits.Default.copy(work = LuaLimits.Default.work / 10)
    stopped(HostileLua.Endless, limits, WorkStopped)
  }

  "A module that fills the memory" should "be stopped" in
    stopped(HostileLua.Large, LuaLimits.Default, MemoryStopped)

  "A module that makes much and keeps little" should "go on" in {
    HostileLua.Wasteful.map(program => RunLua.onDeepStack(RunLua(program))) shouldBe
      Vector(Answer.Results(Vector("number:301688895")), Answer.Results(Vector("number:3000")))
  }

  "Lua that was stopped" should "stay so for the rest of the page" in {
    val machine = Machine(Meter(1_000_000, 1 << 20))
    Libraries.open(machine, () => Instant.EPOCH)
    def limit(lua: String) =
      val chunk = SyntaxReader.read(LuaString.of(lua), "=case").fold(throw _, identity)
      intercept[Meter.Stopped](
        machine.call(machine.load(chunk, machine.globals), Array.empty)
      ).limit
    limit("return ('x'):rep(2e6)") shouldBe Meter.Limit.Memory
    limit("return 1") shouldBe Meter.Limit.Memory
  }
