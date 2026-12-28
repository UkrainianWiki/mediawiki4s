package ua.org.wikimedia.mediawiki4s.wikitext.lua

/** Bodies of functions of modules that would take all the time or memory there is by what they ask
  * of the host. `s` is a text of 2 MB, `u` another one.
  */
object HostileModules:

  private def forever(call: String): String = s"while true do pcall(function() $call end) end"

  /** What gives a text that is as long and never was there before. */
  private val Other = "local o = s:sub(1, -8) .. ('%07d'):format(n) n = n + 1 "

  val Endless: Vector[String] = Vector(
    "mw.ustring.isutf8(s)",
    "mw.ustring.len(s) mw.ustring.len(u)",
    "mw.ustring.sub(s, 1, 1) mw.ustring.sub(u, 1, 1)",
    "mw.ustring.sub(s .. '\\208', 1, 1)",
    "mw.ustring.toNFC(s)",
    "mw.ustring.toNFC(s .. '\\208')",
    "mw.ustring.toNFKD(s)",
    "mw.ustring.upper(s)",
    "mw.ustring.codepoint(s, 1, 5000)",
    "mw.ustring.byteoffset(s, 1, 2e6)",
    "mw.ustring.find(s, 'y', 1, true)",
    "mw.ustring.find('a', s)",
    "mw.ustring.find('a', s .. '\\208')",
    "mw.ustring.find('a', s, 1, true)",
    "mw.ustring.find(s, '[' .. s:sub(1, 9000) .. ']y')",
    "mw.ustring.find(s, '[^' .. s:sub(1, 9000) .. 'z]')",
    "mw.ustring.gmatch(s, '.*')()",
    "mw.ustring.gsub('a', 'a', s)",
    "mw.ustring.gsub('a', 'a', function() error((':1: '):rep(5e5) .. '\\n\\nx', 0) end)",
    "mw.text.jsonDecode((',]'):rep(1e6) .. '\"', 2)",
    "mw.text.jsonDecode((',' .. (' '):rep(20)):rep(1e5) .. '\"', 2)",
    "mw.text.jsonDecode('[' .. ('1,'):rep(1e6) .. '1]')",
    "mw.text.jsonDecode(('['):rep(1e6))",
    "mw.text.jsonEncode(s)",
    "mw.text.jsonEncode(t)",
    "mw.text.jsonEncode({t, 0 / 0})",
    "mw.text.killMarkers('\\127' .. s)",
    "mw.text.unstrip('\\127' .. s)",
    "mw.text.unstripNoWiki(marks)",
    "mw.text.killMarkers(marks)",
    "mw.text.trim(s)",
    "mw.text.decode(s, true)",
    "mw.text.nowiki(s)",
    "mw.uri.anchorEncode(s)",
    "mw.uri.anchorEncode(('[['):rep(1e6))",
    "mw.uri.anchorEncode(('[[a|'):rep(5e5))",
    "mw.uri.anchorEncode(('\\'\\''):rep(1e6))",
    "mw.uri.anchorEncode(('http:'):rep(4e5))",
    "mw.uri.anchorEncode(('&amp;'):rep(4e5))",
    "mw.uri.fullUrl(s)",
    "mw.uri.fullUrl('A', s)",
    "mw.uri.fullUrl('A', {a = s})",
    "mw.uri.fullUrl('A', t)",
    "mw.hash.hashValue('md2', s)",
    "mw.hash.hashValue('sha3-512', s)",
    "mw.hash.hashValue(s, 'a')",
    "mw.hash.listAlgorithms()",
    "mw.svg.new():setContent(s):toString()",
    "mw.svg.new():setAttribute('a', ('&'):rep(2e6)):toString()",
    "mw.svg.new():setImgAttribute('class', ('a '):rep(1e6)):toImage()",
    "mw.svg.new():setImgAttribute('id', (' '):rep(2e6)):toImage()",
    "mw.svg.new():setImgAttribute('style', s):toImage()",
    "mw.svg.new():setImgAttribute('style', ('attr('):rep(2000)):toImage()",
    "mw.svg.new():setImgAttribute('style', ('attr('):rep(1000) .. (' '):rep(5000)):toImage()",
    "mw.svg.new():setImgAttribute('style', ('ї'):rep(2000) .. ('attr('):rep(1500)):toImage()",
    "mw.ustring.find(('a'):rep(2097152), ('a'):rep(9999) .. 'b', 1, true)",
    "mw.ext.ParserFunctions.expr(('1+'):rep(1e6) .. '1')",
    "mw.ext.ParserFunctions.expr(('('):rep(1e6))",
    Other + "frame:preprocess(o)",
    Other + "frame:preprocess(('{{'):rep(1e5) .. o:sub(-8))",
    Other + "frame:callParserFunction('lc', o)",
    Other + "frame:callParserFunction(o)",
    Other + "frame:expandTemplate{title = o}",
    Other + "frame:expandTemplate{title = 'A', args = {o}}",
    "frame:expandTemplate{title = 'A', args = t}",
    Other + "require(o)",
    Other + "mw.loadData(o)",
    "error((':1: '):rep(5e5) .. '\\n\\nx', 0)",
    "mw.html.create('div'):attr('a', s):css('b', s)",
    "mw.message.newRawMessage(s):plain()",
    "mw.message.newRawMessage('$1', s):plain()",
    "mw.message.newRawMessage(('$1'):rep(3e3), ('x'):rep(3e3)):plain()",
    "mw.message.newRawMessage('$' .. ('1'):rep(1e6), 'x'):plain()",
    "mw.message.newRawMessage(('$1 '):rep(5e5), 'x'):plain()",
    "mw.message.newRawMessage(s):isBlank()",
    "mw.message.new(s):exists()",
    "mw.title.new(s)",
    "mw.title.makeTitle('', s)",
    "mw.title.makeTitle('', 'A', s)",
    "mw.title.new('A'):fullUrl(s)",
    "mw.title.new('A'):fullUrl(t)",
    "mw.title.newBatch({s}):getTitles()",
    "mw.title.newBatch(t):getTitles()",
    "mw.title.new('A'):getContent()",
    "return mw.title.new('A').isRedirect",
    "mw.language.isValidCode(s)",
    "mw.language.fetchLanguageName(s)",
    "mw.language.fetchLanguageNames('uk', 'all')",
    "mw.language.getFallbacksFor(s)",
    "mw.language.new('uk'):uc(s)",
    "mw.language.new('uk'):lcfirst(s)",
    "mw.language.new('uk'):caseFold(s)",
    "mw.language.new('uk'):parseFormattedNumber(s)",
    "mw.language.new('uk'):formatDate(s)",
    "mw.language.new('uk'):formatDate(('F'):rep(1000), '2020-01-01')",
    "mw.language.new('uk'):formatDate('Y', s)",
    "mw.language.new('uk'):plural(1, s)",
    "mw.language.new('uk'):plural(1, t)",
    "mw.language.new('uk'):grammar('genitive', s)",
    "return mw.site.namespaces[s]"
  ).map(forever) :+ "error((':1: '):rep(5e5) .. '\\n\\nx', 0)"

  /** Calls with short arguments, a hundred thousand of which take far longer than 0.2 s. */
  val Short: Vector[String] = Vector(
    "l:formatNum(123456789.123)",
    "l:parseFormattedNumber('123 456,5')",
    "l:formatDate('F', '2020-01-01')",
    "l:plural(i, 'a', 'b')",
    "l:grammar('genitive', 'Вікіпедія')",
    "mw.message.numParam(5) mw.message.newRawMessage('$1', mw.message.numParam(1234567)):plain()",
    "mw.title.new('A' .. i)"
  )

  /** A table that gives a value again and again, but none when it is asked for the first time: the
    * Lua of `mw.text.jsonEncode` goes through a table before the host does.
    */
  private def pairs(next: String): String =
    s"""(function()
       |  local asked = 0
       |  return setmetatable({}, {__pairs = function()
       |    asked = asked + 1
       |    local i = asked == 1 and isLater and 0 / 0 or 0
       |    return function() i = i + 1 if i == i then return i, $next end end
       |  end})
       |end)()""".stripMargin

  private val Texts = pairs("('x'):rep(1e6) .. i")
  private val Small = pairs("i")
  private val Tables = pairs("{}")

  val Large: Vector[String] = Vector(
    "mw.message.newRawMessage(('$1'):rep(2e5), ('x'):rep(2e5)):plain()",
    "local i = mw.svg.new() for n = 1, 20 do i:setAttribute('a' .. n, ('&'):rep(1e6)) end i:toString()",
    "for i = 1, 1200 do frame:preprocess(('x'):rep(2e6) .. i) end",
    "for i = 1, 90 do frame:newChild{args = {('x'):rep(2e6) .. i}} end",
    s"mw.ustring.gsub('a', 'a', $Texts)",
    s"mw.ustring.gsub('a', 'a', $Small)",
    s"mw.ustring.gsub('a', 'a', $Tables)",
    s"isLater = true mw.text.jsonEncode($Texts)",
    s"isLater = true mw.text.jsonEncode({{$Small}})",
    s"mw.uri.fullUrl('A', $Texts)",
    s"frame:newChild{args = $Texts}",
    s"frame:expandTemplate{title = 'A', args = $Texts}",
    s"isLater = true for i = 1, 1e9 do local t = $Texts mw.text.jsonEncode(t) end",
    """local function deep(n)
      |  local s = ('x'):rep(1e6) .. n
      |  local t = setmetatable({}, {__pairs = function()
      |    local isDone
      |    return function()
      |      if isDone then deep(n + 1) return nil end
      |      isDone = true
      |      return 1, ('y'):rep(1e6) .. n
      |    end
      |  end})
      |  s = nil
      |  mw.text.jsonEncode(t)
      |end
      |deep(1)""".stripMargin
  )
