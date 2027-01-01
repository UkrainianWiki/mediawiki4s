package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaLimits
import ua.org.wikimedia.mediawiki4s.wikitext.lua.lib.Libraries
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Nil, Num, Value}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.suites.SuiteFiles

/** Runs the tests of Lua 5.1 itself. The lines that need what LuaSandbox does not have are left
  * out, each with its reason in `suites/lua-5.1.tsv`.
  */
class LuaSuiteSpec extends AnyFlatSpec with Matchers:
  import LuaSuiteSpec.*

  private lazy val files = SuiteFiles.load(SuiteFiles.Lua)

  Names.foreach: name =>
    val left = LeftOut.filter(_.file == name)

    s"Lua's own $name.lua" should "pass" in {
      failure(files(s"$name.lua"), left) shouldBe None
    }

    it should "need every line of the table that is about it" in {
      val unneeded =
        left.filter(one => failure(files(s"$name.lua"), left.filterNot(_ == one)).isEmpty)
      unneeded shouldBe empty
    }

  "The table" should "be about the files that run" in {
    LeftOut.map(_.file).toSet.diff(Names.toSet) shouldBe empty
  }

object LuaSuiteSpec:

  /** The others are about C, files or the program `lua`. */
  private val Names = Vector(
    "calls",
    "closure",
    "constructs",
    "errors",
    "events",
    "literals",
    "locals",
    "math",
    "nextvar",
    "pm",
    "sort",
    "strings",
    "vararg"
  )

  /** Lines that are not run, with the first and the last. */
  private final case class LeftLines(file: String, from: Int, to: Int, reason: String)

  private val LeftOut: Vector[LeftLines] =
    Using.resource(getClass.getResourceAsStream("/suites/lua-5.1.tsv")): in =>
      String(in.readAllBytes, UTF_8).linesIterator
        .drop(1)
        .map: line =>
          line.split("\t") match
            case Array(file, from, to, reason) => LeftLines(file, from.toInt, to.toInt, reason)
            case _                             => sys.error(line)
        .toVector

  /** How the file fails without `left`, if it does. */
  private def failure(file: Array[Byte], left: Vector[LeftLines]): Option[String] =
    val lines = LuaString(file).raw
      .split("\n", -1)
      .zipWithIndex
      .map: (line, index) =>
        if left.exists(one => index + 1 >= one.from && index + 1 <= one.to) then "" else line
    val machine = Machine(Meter(LuaLimits.Default))
    Libraries.open(machine, () => Instant.now())
    addMissing(machine)
    try
      RunLua.onDeepStack:
        Chunk.read(LuaString.ofRaw(lines.mkString("\n")), "=file") match
          case Left(error)  => Some(error.getMessage)
          case Right(chunk) =>
            machine.call(machine.load(chunk, machine.globals), Array.empty)
            None
    catch case failed: Exception => Some(failed.toString)

  /** What the tests use and LuaSandbox does not have. */
  private def addMissing(machine: Machine): Unit =
    def add(name: String)(body: Arguments => Array[Value]) =
      machine.globals.set(LuaString.of(name), LuaFunction.host(machine)(body))
    add("print")(_ => Array.empty)
    add("collectgarbage")(_ => Array(Num(0)))
    add("loadstring"): arguments =>
      val text = arguments.text(1)
      Chunk.read(
        text,
        if arguments.isGiven(2) then arguments.text(2).raw else text.raw
      ) match
        case Left(error)  => Array(Nil, error.value)
        case Right(chunk) => Array(machine.load(chunk, machine.globals))
