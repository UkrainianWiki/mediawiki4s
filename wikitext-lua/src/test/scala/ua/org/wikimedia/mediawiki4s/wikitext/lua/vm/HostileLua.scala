package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

/** `HostileLua {number}`: runs one of the programs, for a JVM with little memory. */
object HostileLua:

  val Endless: Vector[String] = Vector(
    "while true do end",
    "while true do pcall(function() while true do end end) end",
    "local function f() pcall(f) end while true do f() end",
    "return ('a'):rep(30000):find(('a-'):rep(30) .. 'b')",
    """local t = setmetatable({}, {__index = function(t, k) return t[k + 1] end})
      |while true do pcall(function() return t[1] end) end""".stripMargin,
    "local t = {} for i = 1, 3e4 do t[i] = i end while true do table.concat(t) end",
    "local t = {} for i = 1, 7000 do t[i] = 7000 - i end while true do table.sort(t) end",
    "local s = ('x'):rep(1e7) while true do s:upper() end",
    "local s = ('x'):rep(1e7) while true do s:find('y', 1, true) end",
    "while true do ('%99.99f'):format(1e300) end",
    "local t = {} for i = 1, 2e5 do t[i] = {} end while true do ('x'):rep(1e7) end",
    "local s = ('1'):rep(1e7) while true do local x = s + 0 end",
    "local s = ('1'):rep(1e7) while true do tonumber(s, 7) end",
    "local a, b = ('x'):rep(1e7), ('x'):rep(1e7) while true do local x = a == b end",
    "local a, b = ('x'):rep(1e7), ('x'):rep(1e7) while true do local x = a < b end",
    "local a, b = ('x'):rep(1e7), ('x'):rep(1e7) local t = {[a] = 1} while true do local x = t[b] end",
    "local t = {} for i = 1, 5000 do t[i] = i end while true do select('#', unpack(t)) end",
    "local t = {} for i = 1, 5000 do t[i] = i end while true do local u = {unpack(t)} end",
    "local t = {} for i = 1, 5e5 do t[i] = i end while true do t.a = 1 t.a = nil t.b = 1 t.b = nil end",
    "local t = {} for i = 1, 5e5 do t[i] = i end for i = 1, 5e5 do t[i] = nil end while true do next(t) end",
    "local s = ('x'):rep(1e6) while true do ('%q'):format(s) end",
    s"local t = {} while true do ${"t.a = 1 ".repeat(5000)} end",
    s"local n = 0 while true do n = ${"n + ".repeat(5000)} 1 end",
    s"while ${"1 == 1 and ".repeat(5000)} true do end",
    "while true do os.date('%c%c%c%c%c%c%c%c', 1e9) end",
    "while true do pcall(error, 'x') end",
    "local function f(n) if n > 15000 then error('x') end return 1 + f(n + 1) end while true do pcall(f, 1) end",
    "while true do local s = 'a' .. 'b' .. 'c' .. 'd' end",
    "local function g(...) while true do local a, b = 1, ... end end g(unpack({}, 1, 7000))",
    "local function f(n) if n == 0 then return end return 1, f(n - 1) end while true do f(7000) end",
    """local t = {} for i = 1, 98 do t = setmetatable({}, {__index = t}) end
      |while true do local x = t.x end""".stripMargin,
    """local t = {} for i = 1, 98 do t = setmetatable({}, {__newindex = t}) end
      |while true do t.x = nil end""".stripMargin,
    """local t = {} for i = 1, 2 ^ 17 do t[i] = i end for k = 0, 13 do t[131073 * 2 ^ k] = 1 end
      |while true do local n = #t end""".stripMargin,
    "return ('b'):rep(1e6):find('[' .. ('a'):rep(1e6) .. ']')",
    "return ('a'):rep(1e7):find(('a'):rep(5e6) .. 'b', 1, true)",
    "return ('a'):rep(1e6):find(('a'):rep(1e5) .. '[b]')",
    "return ('a'):rep(3e4):find('(a*)%1b')",
    "return ('a'):rep(1e6):gsub('(a-)', ('%1'):rep(5e5))",
    "local a, b = ('x'):rep(3e4), {} while true do a:gsub('.', b) end",
    "local s = ('Слово  слово, '):rep(1.5e5) while true do s:gsub('%s+', ' ') end",
    "local s = ('%%'):rep(5e6) while true do s:format() end",
    "local s = ('x'):rep(1e7) while true do ('%s'):format(s) end",
    "local s = ('1'):rep(1e7) while true do for i = s, 0 do end end",
    "local s = ('1'):rep(1e7) while true do pcall(setfenv, s, {}) end",
    "local s = ('x'):rep(1e7) while true do pcall(error, s) end",
    "local s = ('x'):rep(1e7) while true do pcall(assert, false, s) end",
    "local t = {year = 2020, month = 1, day = 1} while true do os.time(t) end",
    "local s = ('z'):rep(60) while true do tonumber(s, 36) end",
    "local function f(n) if n == 0 then while true do debug.traceback() end end return 1 + f(n - 1) end f(15000)",
    "local function f(n) if n == 0 then while true do getfenv(14000) end end return 1 + f(n - 1) end f(15000)",
    // Lua's hash of a long text reads only every second character
    """local t, a = {}, ('a'):rep(33)
      |for i = 0, 2 ^ 14 - 1 do
      |  local k = {}
      |  for b = 0, 13 do k[#k + 1] = (math.floor(i / 2 ^ b) % 2 == 0) and 'ax' or 'ay' end
      |  t[table.concat(k) .. a] = 1
      |end
      |local k = ('az'):rep(14) .. a
      |while true do local x = t[k] end""".stripMargin,
    "while true do tonumber(('1'):rep(20000) .. 'q') end",
    "while true do tonumber('0x' .. ('1'):rep(20000) .. 'q') end",
    "local s = ('0'):rep(1e6) while true do pcall(string.format, '%' .. s .. 'd', 1) end",
    "local s = '\\0' .. ('x'):rep(1e7) while true do os.date(s, 0) end",
    "local s = ('x'):rep(1e7) while true do ('%.20s'):format(s) end"
  )

  val Large: Vector[String] = Vector(
    "return ('x'):rep(1e10)",
    "local s = 'x' while true do s = s .. s end",
    "local t = {} for i = 1, 1e9 do t[i] = {} end",
    """local function f(s, n) return n end
      |local function g(n) return f(('x'):rep(1e6) .. n, g(n + 1)) end
      |return g(1)""".stripMargin,
    "local t = {} setmetatable(t, t) for i = 1, 1e9 do t[{}] = t end",
    "return ('a'):rep(1e4):gsub('a', ('x'):rep(1e6))",
    "local s = ('x'):rep(1e6) return ('a'):rep(1e4):gsub('a', function() return s end)",
    """local t, s = {}, ('x'):rep(1e6) for i = 1, 5000 do t[i] = s end
      |return table.concat(t)""".stripMargin,
    """local t, s = {}, ('x'):rep(1e6) for i = 1, 5000 do t[i] = s end
      |return ('%s'):rep(5000):format(unpack(t))""".stripMargin,
    "return os.date(('%c'):rep(2e7))",
    "local t = {} for i = 1, 1e9 do t[i] = tostring(i) end",
    // What waits for a call, in each place that a program has for it
    waiting("return {('x'):rep(1e6), g(n + 1)}"),
    waiting("return {[('x'):rep(1e6)] = g(n + 1)}"),
    waiting("return ('x'):rep(1e6) == g(n + 1)"),
    waiting("return ('x'):rep(1e6) .. g(n + 1)"),
    waiting("return ('x'):rep(1e6) + g(n + 1)"),
    waiting("local a, b = ('x'):rep(1e6), g(n + 1)"),
    waiting("return (('x'):rep(1e6)):find(g(n + 1))"),
    waiting("local t = {} t[('x'):rep(1e6)] = g(n + 1)"),
    waiting("local t, u = {}, {} t[('x'):rep(1e6)], u[1] = g(n + 1)"),
    waiting("for i = ('1'):rep(1e6), g(n + 1) do end"),
    waiting("for s in function() return ('x'):rep(1e6) end do s = nil g(n + 1) end"),
    waiting("for _ in g, ('x'):rep(1e6) .. n do end"),
    waiting("local s = ('x'):rep(1e6); (function() return #s end)(g(n + 1))"),
    "local function g(s) s = nil return 1 + g(('x'):rep(1e6)) end return g()",
    "local function g(...) return 1 + g(...) end return g(unpack({}, 1, 7000))",
    """local function g(n)
      |  local t = setmetatable({}, {__index = function(t, k) return ('x'):rep(1e6) .. t[k + 1] end})
      |  return t[1]
      |end
      |return g(1)""".stripMargin,
    """local s = ('x'):rep(1e6)
      |local function g() return (s .. 'a'):gsub('a', function() return s .. g() end) end
      |return g()""".stripMargin,
    "local s, t = ('x'):rep(1e6), {} for i = 1, 1e9 do local _, e = pcall(error, s) t[i] = e end",
    "local s, t = ('x'):rep(1e6), {} for i = 1, 1e9 do local _, e = pcall(assert, false, s) t[i] = e end",
    "local s, t = ('x'):rep(1e6), {} for i = 1, 1e9 do t[i] = debug.traceback(s) end",
    "local s, t = ('x'):rep(1e6), {} for i = 1, 1e9 do t[i] = {s:match('((((((((((.*))))))))))')} end",
    "local s, t = ('x'):rep(1000), {} for i = 1, 1e9 do t[i] = s:match('^(.*)$') end",
    "local s, x = {}, ('x'):rep(1e6) for i = 1, 5000 do s[i] = x end return debug.traceback(unpack(s))",
    "return #string.gmatch(('x'):rep(3e7), '.*')()",
    "local t = {} for i = 1, 1.8e6 do t[i] = false end for i = 1, 1.8e6 do t[i] = ('%07d'):format(i) end return #t",
    "local t = {} for i = 1, 7998 do t[i] = i end local function f(n) if n == 0 then return 0 end return f(n - 1, unpack(t)) + 1 end return f(500)",
    "local s = ('x'):rep(1.6e7) return s:match(('(x'):rep(32) .. '.*' .. (')'):rep(32))"
  )

  val Wasteful: Vector[String] = Vector(
    "local n = 0 for i = 1, 3e5 do n = n + #(('x'):rep(1000) .. i) end return n",
    "local s for i = 1, 3000 do s = ('x'):rep(i):gsub('x', 'xx'):sub(1, i) end return #s"
  )

  /** A function that calls itself again and again in `body`. */
  private def waiting(body: String): String = s"local function g(n) $body end return g(1)"

  def main(args: Array[String]): Unit =
    val program = (Endless ++ Large ++ Wasteful)(args(0).toInt)
    val begun = System.nanoTime()
    val answer = RunLua.onDeepStack(RunLua(program)).toString.take(100)
    Console.out.println( // scalafix:ok DisableSyntax.println
      s"${args(0)} ${(System.nanoTime() - begun) / 1_000_000} ms $answer ${program.take(60)}"
    )

/** `LuaCosts {file}`: of the answers of `scripts/lua-truth.sh run` to chunks that give the seconds
  * they took, those of LuaSandbox, those that the [[Meter]] counts and those that Java takes.
  */
object LuaCosts:

  def main(args: Array[String]): Unit =
    Files
      .readAllLines(Path.of(args(0)))
      .asScala
      .map(SavedChunk.read)
      .foreach: chunk =>
        val begun = System.nanoTime()
        val counted = seconds(RunLua.onDeepStack(RunLua(chunk.lua)))
        val taken = (System.nanoTime() - begun) / 1e9
        Console.out.println( // scalafix:ok DisableSyntax.println
          f"${chunk.id}%-10s ${seconds(chunk.answer)}%7.2f $counted%7.2f $taken%7.2f"
        )

  private def seconds(answer: SavedChunk.Answer): Double = answer match
    case SavedChunk.Answer.Results(Vector(only)) => only.stripPrefix("number:").toDouble
    case _                                       => Double.NaN
