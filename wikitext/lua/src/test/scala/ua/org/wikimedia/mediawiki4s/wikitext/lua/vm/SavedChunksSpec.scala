package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.time.Instant
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaLimits
import ua.org.wikimedia.mediawiki4s.wikitext.lua.lib.Libraries
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.LuaString
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import SavedChunk.Answer

class SavedChunksSpec extends AnyFlatSpec with Matchers:

  private def failed(lua: String): String = RunLua.onDeepStack(RunLua(lua)) match
    case Answer.Error(value) => value.stripPrefix("string:")
    case other               => fail(other.toString)

  private def different(group: String): Vector[String] = RunLua.onDeepStack:
    for
      chunk <- SavedChunks.all
      if chunk.id.startsWith(group)
      ours = RunLua(chunk.lua)
      if ours != chunk.answer
    yield s"${chunk.id}: ${chunk.lua.take(300)}\n  ours: $ours\n  Lua's: ${chunk.answer}"

  // Every case has its group, also those named with a colon
  Vector("syntax", "run error", "run", "library").foreach: group =>
    s"The saved chunks named '$group …'" should "give what they give in MediaWiki" in {
      SavedChunks.all.count(_.id.startsWith(group)) should be > 80
      val all = different(group)
      withClue(all.mkString("\n", "\n", "\n"))(all.size shouldBe 0)
    }

  "An error" should "name the variable and the line" in {
    failed("local t\nlocal x = t.y") shouldBe "case:2: attempt to index local 't' (a nil value)"
  }

  "A number" should "be written the same in every language of the computer" in {
    val before = Locale.getDefault
    Locale.setDefault(Locale.of("tr"))
    try
      RunLua("return ('%E %G %X'):format(1/0, 1/0, 250)") shouldBe
        Answer.Results(Vector("string:INF INF FA"))
    finally Locale.setDefault(before)
  }

  "A trace" should "have the name of a chunk as it is" in {
    val chunk = Chunk.read(LuaString.of("return debug.traceback()"), "= test")
    val machine = Machine(Meter(LuaLimits.Default))
    Libraries.open(machine, () => Instant.EPOCH)
    val results = machine.call(
      machine.load(chunk.fold(throw _, identity), machine.globals),
      Array.empty
    )
    results.map { case text: LuaString => text.utf8; case other => other.kind }.mkString should
      include("\n\t test:1: in main chunk")
  }

  "A chunk of 10,000 nested parentheses" should "be refused as in Lua" in {
    failed("return " + "(" * 10_000 + "1" + ")" * 10_000) should
      include("chunk has too many syntax levels")
  }

  "A program that needs more stack than its thread has" should "stop, which no pcall catches" in {
    val lua = "local function f() return 1 + f() end return pcall(f)"
    RunLua(lua) shouldBe Answer.Stopped(Meter.Limit.Depth.toString)
  }
