package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import SavedChunk.Answer

/** What a function does to much must count as much work, or a loop of such calls has no end in
  * time.
  */
class WorkSpec extends AnyFlatSpec, Matchers:

  /** `call` is of a text `s` of `n` characters or a table `t` of `n` values. */
  private def seconds(call: String, n: Int): Double =
    val lua = s"""local n = $n
                 |local s, t, b = ('1'):rep(n), {}, {}
                 |for i = 1, n do t[i] = i end
                 |local most = {unpack(t, 1, math.min(n, 5000))}
                 |local function none() end
                 |local before = os.clock()
                 |$call
                 |return os.clock() - before""".stripMargin
    RunLua.onDeepStack(RunLua(lua)) match
      case Answer.Results(Vector(only)) => only.stripPrefix("number:").toDouble
      case other                        => fail(s"$call: $other")

  private val Few = 10

  /** What reads or copies each character, or each value. */
  private val OfTexts = Vector(
    "local x = s .. 'a'",
    "local x = s + 1",
    "local x = -s",
    "local x = s < s .. 'a'",
    "for i = s, 0 do end",
    "local x = tonumber(s)",
    "local x = tonumber(s, 7)",
    "local x = s:upper()",
    "local x = s:lower()",
    "local x = s:reverse()",
    "local x = s:sub(2)",
    "local x = ('1'):rep(n)",
    "local x = s:find('2', 1, true)",
    "local x = s:find('2')",
    "local x = s:find('[2]')",
    "local x = ('a'):find('[' .. s .. ']')",
    "local x = ('a'):find('%f[' .. s .. ']')",
    "local x = s:find(s:sub(2) .. '2', 1, true)",
    "local x = s:find(s, 1, true)",
    "local x = ('a'):find(s)",
    "local x = ('a'):match(s)",
    "local x = ('a'):gmatch(s)",
    "local x = ('a'):gsub(s, '')",
    "local x = ('a'):gsub('b', s)",
    "local x = s:match('.*')",
    "local x = s:match('^.-2')",
    "local x = s:match('^%b12')",
    "local x = s:match(s .. '[1]?')",
    "local x = (s .. s):match('^(1*)%1$')",
    "local x = s:gmatch('.*')()",
    "local x = s:gsub('2', '')",
    "local x = ('a'):gsub('a', s)",
    "local x = ('a'):gsub('a', '%1' .. s)",
    "local x = ('a'):gsub('a', function() return s end)",
    "local x = ('a'):gsub('a', {a = s})",
    "local x = ('%s'):format(s)",
    "local x = ('%q'):format(s)",
    "local x = ('%s'):format(s:sub(2))",
    "local x = (s .. '%d'):format(1)",
    "local x = ('%%'):rep(n):format()",
    "local x = ('%d'):format(s)",
    "local x = os.date(s)",
    "local x = os.date(s, 1e300)",
    "local x = os.time({year = 2020, month = 1, day = s})",
    "local x = math.floor(s)",
    "pcall(error, s)",
    "pcall(assert, false, s)",
    "pcall(setfenv, s, {})",
    "local x = debug.traceback(s)",
    "local x = debug.traceback('a', s)",
    "local x = table.concat({s, s})",
    "b[s .. 'a'] = 1 local x = b[s .. 'a']",
    "local x = rawequal(s, s:sub(1, -2) .. '1')"
  )

  private val OfTables = Vector(
    "local x = table.concat(t)",
    "table.insert(t, 1, 0)",
    "table.remove(t, 1)",
    "table.sort(t)",
    "table.foreach(t, none)",
    "table.foreachi(t, none)",
    "local x = table.maxn(t)",
    "for k in pairs(t) do end",
    "for k in ipairs(t) do end"
  )

  private val OfArguments = Vector(
    "local x = {unpack(t, 1, n)}",
    "local x = select('#', unpack(most))",
    "local x = select(2, unpack(most))",
    "local x = (none(unpack(most)))",
    "local x, y = 1, unpack(most)",
    "setmetatable(b, {__call = none}) b(unpack(most))",
    "local x = string.char(unpack({('1'):byte(1, 1)}))  local y = {s:byte(1, 5000)}"
  )

  private def tooCheap(calls: Vector[String], n: Int, most: Int): Vector[String] =
    calls.filter: call =>
      (seconds(call, n) - seconds(call, Few)) * StepsOfSecond < n.toDouble / most

  private val StepsOfSecond = 100_000_000

  "A function that reads a long text" should "count its length" in {
    tooCheap(OfTexts, 200_000, Meter.BytesOfStep * 2) shouldBe Vector.empty
  }

  "A function that walks over a table" should "count its size" in {
    tooCheap(OfTables, 20_000, 2) shouldBe Vector.empty
  }

  "A call with many arguments" should "count them" in {
    tooCheap(OfArguments, 5000, Meter.BytesEach * 2) shouldBe Vector.empty
  }
