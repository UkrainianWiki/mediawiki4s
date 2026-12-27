# Lua Modules Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `{{#invoke:…}}` in an expanded page gives what MediaWiki 1.47 with Scribunto gives, without a wiki.

**Architecture:** A new published module, `mediawiki4s-wikitext-lua`, in two layers. Below, Lua 5.1 in Scala (package `lua.vm`): a parser, a tree of small objects that run themselves, Lua's own table layout, and meters for work and memory. Above, Scribunto (package `lua`): its Lua files used as they are, and in Scala the functions that they ask PHP for. `wikitext-expand` gets a port, so that it needs no Lua.

**Tech Stack:** Scala 3, ScalaTest. No new library, and no JSON library in the main code.

**Spec:** [the renderer's design](../specs/2026-12-26-wikitext-html-design.md#lua), its step 3.

## Global Constraints

- MediaWiki 1.47 decides every disagreement: its LuaSandbox (Lua 5.1) for the language, Scribunto at `REL1_47`, commit `dd9f03d3c410917c1c43b79efa830d8a4eb5135c`, for the library.
- Nothing is wrong in silence: a result is MediaWiki's, or the outermost call stays as it is written and a `Problem` tells why. **No module can catch that**: `Unsupported` and a passed limit go through `pcall` and `xpcall`.
- `expand` throws for no page. A module gets no files, no network, no system functions, no Java classes and no clock but the expansion's own time.
- A page's modules share one limit of work and one of memory. The same page gives the same result on a slow computer.
- Each `#invoke` starts with fresh globals and the same random numbers.
- The longest list of the trial, warm, is expanded in at most 350 ms on the computer where the trial's expander took 174 ms with the throw-away Lua and 527 ms with Cobalt.
- The module depends on `wikitext-expand` alone. Public are only `LuaModules`, `LuaLimits` and what the port needs; everything else is `private[mediawiki4s]` or narrower.
- CONTRIBUTING.md's code style; warnings are fatal. `nil` is an object of ours, never `null`. Where speed needs `var` and `while`, a file turns that one rule off with the reason beside it.
- Decisions and gaps go in `wikitext-lua/DECISIONS.md`, with only a pointer elsewhere. No wiki's page or module in the repository; Lua's and Scribunto's tests are downloaded at a pin, checked by SHA-256 and kept in the cache.
- Three pull requests: Tasks 1–4, Tasks 5–7, Tasks 8–9. Never merge without the owner's word.

## Not in this plan

- **Wikidata and the data pages of Commons** (`mw.wikibase`, `mw.ext.data`): step 6. A module that reads them is a problem, never told that the wiki lacks them (Task 5).
- **A file's size, a page's categories and protection, the numbers of a wiki's pages**: a problem, `NoLuaFunction`. Files come with step 5.
- `coroutine`, `loadstring`, `io` and their like, which LuaSandbox does not give either.
- Keeping results between expansions, and running modules at the same time.

## Review Focus

1. A module that asks `if mw.wikibase then … else …`, or hides a missing function with `pcall`: a problem, not the other branch (Task 5).
2. Memory held where nobody looks: recursion with a 1 MB text in each level's arguments, a table in its own metatable, a million small tables (Task 4).
3. Text that is not UTF-8, which `string.sub` makes of Ukrainian words: it must come out of `#invoke` as MediaWiki has it, and `mw.ustring` must refuse it with the same error (Task 6).
4. A module that calls `frame:preprocess` with `#invoke` of itself, and templates and modules calling one another: the depth of both is bounded, no `StackOverflowError` (Task 5).
5. Data shared by `mw.loadData` between calls: a module must not be able to change it, and it is loaded once a page (Task 5).

## File Structure

`V` is `wikitext-lua/src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext/lua/vm`, `L` its parent, `T` the same under `src/test/scala`, `R` is `wikitext-lua/src/test/resources`, `X` is the expansion module's package.

| file | what it holds |
| --- | --- |
| `V/Value.scala`, `V/LuaString.scala`, `V/LuaTable.scala` | values; a text as bytes with Lua's hash; a table with the layout of `ltable.c` |
| `V/Tokens.scala`, `V/Syntax.scala`, `V/SyntaxReader.scala` | source to tree, with the errors of `llex.c` and `lparser.c` |
| `V/Compiler.scala`, `V/Expressions.scala`, `V/Statements.scala`, `V/Machine.scala` | tree to objects that run; calls, metatables, errors, the stack |
| `V/Meter.scala` | work and memory |
| `V/BaseLibrary.scala`, `V/StringLibrary.scala`, `V/Patterns.scala`, `V/Formats.scala`, `V/TableLibrary.scala`, `V/MathLibrary.scala`, `V/OsLibrary.scala`, `V/NumberText.scala` | Lua's libraries, as LuaSandbox leaves them |
| `X/Scripting.scala` | the port: what the expander asks of modules and gives them |
| `L/LuaModules.scala`, `L/LuaLimits.scala`, `L/ScriptRun.scala`, `L/Frames.scala` | the entry point; one page's Lua; the frames `mw.lua` asks about |
| `L/{Ustring,TextFunctions,Json,Html,Uri,Hash,Svg,TitleFunctions,SiteFunctions,LanguageFunctions,MessageFunctions}.scala` | Scribunto's PHP half, a file for each of its libraries |
| `wikitext-lua/src/main/resources/…/scribunto/` | Scribunto's 15 Lua files with `bit32`, `luabit` and `strict`, its `COPYING`, and a `NOTICE.md` with the commit; written by `scripts/scribunto-files.sh` alone |
| `docker/wikitext/Truth.php`, `scripts/wikitext-truth.sh` | the mode `lua`; Scribunto in the mode `expand` |

---

## Pull request 1: Lua

### Task 1: Values, tables and numbers as text

**Files:** create `V/{Value,LuaString,LuaTable,NumberText}.scala`, the project `wikitextLua` in `build.sbt` (published; in the root's list, `compatCheck` and the smoke test). Modify `docker/wikitext/Truth.php`, `scripts/wikitext-truth.sh`: `lua {in.jsonl} {out.jsonl}`, from `{"id","lua"}` to the same with `"results"`, each as `{type}:{text}`, or `"error"`, run by LuaSandbox in the container. Test: `T/{LuaTableSpec,NumberTextSpec}.scala`, `R/lua/{cases,lua-5.1}.jsonl`.

**Interfaces — produces:**

- `sealed trait Value`: `Nil`, `Bool`, `Num(Double)`, `LuaString`, `LuaTable`, `LuaFunction`. `LuaString(bytes)`, `LuaString.of(text)`, `.utf8: String`.
- `LuaTable`: `get(key)`, `get(name: LuaString)`, `get(index: Int)`, `set(key, value)`, `length: Int`, `next(key): Option[(Value, Value)]`, `place(key)` with `keyAt`/`valueAt` for a loop without allocating, `metatable`, `copy(seen)`, `bytes: Long`.
- `NumberText.written(Double): String` (`%.14g`), `NumberText.read(LuaString): Option[Double]` (`strtod` with `lua_str2number`'s rules: `0x10`, `0x1p4`, `nan`, `inf`, blanks around).

The table is `ltable.c` step by step: main positions, the free pointer from the end, `rehash` with `computesizes`, and a slot made even when `nil` is assigned to a new key. The hash of a text has the step `(length >> 5) + 1`. The place of a **table or function as a key** goes by its address in C, so MediaWiki's own order changes there; ours goes by when it was made, and `DECISIONS.md` says so.

- [ ] **Step 1: Write the failing test.** 1,000 of the random tables of the experiment, made anew by `RandomTables(seed)`, with LuaSandbox's order and length, saved by `scripts/wikitext-truth.sh save-lua`; and by hand:

```scala
"A number" should "be written as Lua 5.1 does" in {
  Vector(1.0 / 3, 1e14, 1e15, 100.0, -0.0, 0.1).map(written) shouldBe
    Vector("0.33333333333333", "1e+14", "1e+15", "100", "-0", "0.1")
  written(Double.NaN) should (be("nan") or be("-nan"))
}

"A key given nil" should "still take a slot, as in C" in { keysAfterNil shouldBe savedKeysAfterNil }
```

- [ ] **Step 2: Run it.** `sbt "wikitextLua/testOnly *LuaTableSpec *NumberTextSpec"`. Expected: does not compile; with stubs both fail.
- [ ] **Step 3: Implement.** The sign of a NaN is the platform's in C (`0/0` is `-nan` there): written so for the results of `0/0`, `inf-inf` and `inf*0`, listed as a decision.
- [ ] **Step 4: Run it again, and compare 100,000 fresh random tables.** Expected: `0 differ`.
- [ ] **Step 5: Commit.** `Lua tables in the order of Lua 5.1`

### Task 2: The language

**Files:** create `V/{Tokens,Syntax,SyntaxReader,Compiler,Expressions,Statements,Machine}.scala`. Test: `T/{SyntaxSpec,LanguageSpec,RandomPrograms}.scala`, cases `syntax-…`, `run-…`.

**Interfaces — consumes** Task 1. **Produces:**

- `SyntaxReader.read(source: LuaString, chunk: String): Either[LuaError, Chunk]`.
- `Machine(meter: Meter)`: `globals`, `load(chunk: Chunk, environment: LuaTable): LuaFunction`, `call(function: Value, arguments: Array[Value]): Array[Value]`; `LuaFunction.call(arguments)`, `LuaFunction.host(name)(body)`.
- `LuaError(value: Value, traceback: …)`, the only thing that Lua code can catch.
- `Meter.step()` and `Meter.steps(n)`, still without a limit.

What the throw-away version showed to be fast, and is kept: a variable is a numbered slot, in a cell only when an inner function keeps it; one class for each frequent shape of expression; conditions that give no value object; short argument lists without a loop. A chunk is read once a page source and loaded many times. The limits of C hold: 200 local variables, 60 upvalues, 200 levels of C calls (`pcall`, `gsub`, metamethods), 20,000 of Lua's. The machine must reach those on the caller's thread or stop with Lua's `stack overflow`: a `StackOverflowError` is taken as that.

- [ ] **Step 1: Write the failing test.** The 113 chunks of the experiment as cases with LuaSandbox's answers, and:

```scala
"An error" should "name the variable and the line" in {
  failed("local t\nlocal x = t.y") shouldBe "p:2: attempt to index local 't' (a nil value)"
  failed("foo.bar()") shouldBe "p:1: attempt to index global 'foo' (a nil value)"
  failed("x = = 1") shouldBe "p:1: unexpected symbol near '='"
}

"A chunk of 10,000 nested parentheses" should "be refused as in Lua" in {
  failed("return " + "(" * 10_000 + "1" + ")" * 10_000) should include("chunk has too many syntax levels")
}
```

- [ ] **Step 2: Run it.** Expected: does not compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Save LuaSandbox's answers and run again.** Expected: all pass.
- [ ] **Step 5: Compare 50,000 programs of `RandomPrograms(seed)`** (loops, closures, metatables, varargs, errors in `pcall`, tables walked by `pairs`). Expected: `0 differ`.
- [ ] **Step 6: Commit.** `Lua 5.1 in Scala: the language`

### Task 3: Lua's libraries, and Lua's own tests

**Files:** create `V/{BaseLibrary,StringLibrary,Patterns,Formats,TableLibrary,MathLibrary,OsLibrary}.scala`. Test: `T/{LibrarySpec,LuaSuiteSpec}.scala`, cases `string-…`, `format-…`, `sort-…`, `math-…`, `os-…`, `R/suites/lua-5.1.tsv`.

**Interfaces — consumes** Task 2. **Produces:** `Libraries.sandboxed(machine, now: () => Instant, zone: ZoneId): Unit`, the globals that LuaSandbox leaves; `Patterns[Text]`, the matcher of `lstrlib.c` over a text of bytes, or of code points for Task 6, with `find`, `gsub` and `gmatch` over it.

- `math.random` is glibc's `rand_r`, begun from 0 (`mw.lua` begins it from 1 before each outermost `#invoke`): after `randomseed(1)`, `random(100)` is 23; without a seed the first two are 1 and 80.
- `table.sort` is `auxsort` step by step, so that a comparison that contradicts itself gives the same order or the same error.
- `string.format` writes numbers as C's `printf`; `%.0f` of 0.5 is `0`. `string.rep` and `..` ask the meter before they make a text.
- `os.time`, `os.date` (`*t`, `!`, and the letters of C's `strftime`), `os.difftime`; `os.clock` tells the work done, in seconds of the limit, so that a page stays the same.

`LuaSuiteSpec` runs Lua's own suite, [lua5.1-tests](https://www.lua.org/tests/) (SHA-256 `49e4ca6561f82ea605908c5041ab5fad66ed9930fa0686675bd51b02767f18ad`), downloaded by a `SuiteFiles` moved to be shared: `calls`, `closure`, `constructs`, `errors`, `events`, `literals`, `locals`, `math`, `nextvar`, `pm`, `sort`, `strings`, `vararg`. The spec adds `loadstring` and a `collectgarbage` that does nothing. Each file is run statement by statement; one that fails has a line in the table with its reason (`coroutine`, `io`, weak tables). `api`, `code`, `db`, `files`, `gc`, `main`, `checktable`, `verybig`, `big` and `attrib` are about C, files or the program `lua` and are not run.

- [ ] **Step 1: Write the failing tests:** the suite with an empty table, and about 150 cases with LuaSandbox's answers.
- [ ] **Step 2: Run them.** `sbt "wikitextLua/testOnly *LibrarySpec *LuaSuiteSpec"`. Expected: fail on the first missing function.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run them again.** Expected: pass, and no line of the table that is not needed.
- [ ] **Step 5: Compare 100,000 random calls** of `string.format`, `find`, `gsub`, `tonumber` and `table.sort`. Expected: `0 differ`.
- [ ] **Step 6: Commit.** `Lua's libraries, checked with Lua's own tests`

### Task 4: Work and memory

**Files:** create `V/Meter.scala`; modify the files that make texts and tables. Test: `T/HostileLuaSpec.scala`.

**Interfaces — produces:** `Meter(work: Long, bytes: Long)`; `Meter.step()`, `take(bytes: Long)`, `Meter.Stopped(limit)`, no `LuaError`, with `limit` `luaWork` or `luaMemory`; after it every later `#invoke` of the page gives the same.

*Work* is counted at each call, pass of a loop, step of a pattern and comparison of a sort, and by the length of what a library function goes through. The default is what an empty loop does in 10 s of LuaSandbox on the computer that builds this, measured once and written down, `LuaLimits.Default`.

*Memory* is counted in the bytes that C would take (a text its length and 25, a table 64 with 16 a place and 40 a node, a function 40 and 8 a variable). Bytes taken are added up; when as many as a quarter of the limit were taken since the last time, everything that can be reached is measured: globals, what the host keeps, the slots of every running function, and the arguments that are ready while a later one is computed, which are held where the measuring finds them. More than the limit ends the page's Lua. One text larger than the limit is refused before it is made.

- [ ] **Step 1: Write the failing test.** On a JVM of 512 MB, each within 20 s:

```scala
private val endless = Vector(
  "while true do end",
  "while true do pcall(function() while true do end end) end",
  "local function f() pcall(f) end while true do f() end",
  "return ('a'):rep(30000):find(('a-'):rep(30) .. 'b')",
  "local t = setmetatable({}, {__index = function(t, k) return t[k + 1] end}) while true do pcall(function() return t[1] end) end"
)
private val large = Vector(
  "return ('x'):rep(1e10)",
  "local s = 'x' while true do s = s .. s end",
  "local t = {} for i = 1, 1e9 do t[i] = {} end",
  "local function f(s, n) return n end local function g(n) return f(('x'):rep(1e6) .. n, g(n + 1)) end return g(1)",
  "local t = {} setmetatable(t, t) for i = 1, 1e9 do t[{}] = t end"
)

"An endless module" should "be stopped" in { endless.map(stoppedBy).distinct shouldBe Vector("luaWork") }
"A module that fills the memory" should "be stopped" in { large.map(stoppedBy).distinct shouldBe Vector("luaMemory") }
"A module that makes much and keeps little" should "go on" in {
  run("local n = 0 for i = 1, 3e5 do n = n + #(('x'):rep(1000) .. i) end return n") should not be empty
}
```

- [ ] **Step 2: Run it** with each program under a time limit of its own. Expected: they do not end or the memory runs out.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run it again,** and time the programs of Task 2 with and without the meter. Expected: pass; the meter costs less than a tenth.
- [ ] **Step 5: Commit, and open pull request 1.** `Limits of work and memory for Lua`

---

## Pull request 2: Scribunto's core

### Task 5: The port, `#invoke` and frames

**Files:** create `X/Scripting.scala`, `L/{LuaModules,LuaLimits,ScriptRun,Frames}.scala`, `scripts/scribunto-files.sh`, the resources, `wikitext-lua/DECISIONS.md`. Modify `X/{Expander,Run,Frame,Functions,Problem,Notices}.scala`, `docker/wikitext/Truth.php`, `scripts/wikitext-truth.sh`. Test: `T/{InvokeSpec,SavedModulesSpec}.scala`, `R/modules/{cases,mediawiki-1.47}.jsonl`.

**Interfaces — produces:**

- `Expander(wiki, source, limits, scripting: Scripting)`; the constructors of today give `Scripting.None`, with which `#invoke` stays `NoFunction("invoke")`.
- `trait Scripting`, whose members are `private[mediawiki4s]`: `begin(page: ScriptPage): Scripts`, called at the first `#invoke` of a page; `Scripts.invoke(module: String, function: String, frame: ScriptFrame): String`.
- `ScriptPage`: the site, the page's title, `now`, `source text of a page`, `exists`, `expensive()`, `notice`, `note`. `ScriptFrame`: `title`, `parent`, `argument(name)`, `arguments`, `child(title, arguments)`, `preprocess(text)`, `template(title, arguments)`, `function(name, arguments)`.
- `LuaModules(limits: LuaLimits = …)` as overloads, no default arguments; `LuaModules.without(libraries: Set[String])`; `LuaLimits(work: Long, bytes: Long)`.
- `Kind.NoLuaFunction(name)` (`mw.title.getCategories`), `Kind.NoLuaLibrary(name)` (`mw.wikibase`); `OverLimit("luaWork")` and `OverLimit("luaMemory")`.

How it behaves, by `ScribuntoHooks`, `LuaEngine.php` and `mw.lua`:

- An error of a module is MediaWiki's notice in the wiki's language, with `class="error"`, which `#iferror` goes by, and no problem. A passed limit is that notice **and** a problem. The keys of Scribunto's messages join `ExpansionSite.MessageKeys`.
- `mw.wikibase` and `mw.ext.data` are a problem as soon as they are read, since the module cannot know whether the wiki has them; `without` names those that it lacks, and then they are `nil`. `mw.ext.ParserFunctions.expr` is there.
- The globals are copied for each `#invoke` in Scala, by `LuaTable.copy`; the Lua files and modules are read once a page source and kept as chunks, those of the wiki by their text.
- A module's page is asked of `PageSource` and counts in `Used.pages`; `require`, `mw.loadData` and `mw.loadJsonData` too.
- The word `#invoke` in the wiki's language, `Модуль:` with or without its prefix, and blanks as MediaWiki has them.

- [ ] **Step 1: Write the failing test.** About 120 cases, pages with modules in `pages`, `loaddata-…` among them (a module that writes into the shared table, walks it with `pairs`, or loads data that hold a function), and:

```scala
private val branch = "local p = {} function p.f() return mw.wikibase and 'a' or 'b' end return p"
private val hidden =
  "local p = {} function p.f() local ok = pcall(function() return mw.title.new('A').categories end) return tostring(ok) end return p"

"What is missing here" should "not be hidden by a module" in {
  expand("{{#invoke:M|f}}", branch).problems.map(_.kind) shouldBe Vector(Kind.NoLuaLibrary("mw.wikibase"))
  expand("{{#invoke:M|f}}", hidden).text shouldBe "{{#invoke:M|f}}"
  expand("{{#invoke:M|f}}", branch, without = Set("mw.wikibase")).text shouldBe "b"
}

"A module that calls itself through the page" should "end" in {
  val loop = "local p = {} function p.f(frame) return frame:preprocess('{{#invoke:M|f}}') end return p"
  expand("{{#invoke:M|f}}", loop).text should include("error")
}
```

- [ ] **Step 2: Run it.** Expected: does not compile; `#invoke` is `NoFunction`.
- [ ] **Step 3: Implement.** `scripts/scribunto-files.sh` fetches the archive of the pinned commit and checks its SHA-256.
- [ ] **Step 4: Write MediaWiki's answers and run again.** The files of the expansion module, saved again with Scribunto in the wiki, must not change. Expected: all pass.
- [ ] **Step 5: Commit.** `Lua modules in expanded pages`

### Task 6: `mw.ustring` and `mw.text`

**Files:** create `L/{Ustring,TextFunctions,Json}.scala`. Test: `T/{ScribuntoSuiteSpec,UstringSpec}.scala`, `R/suites/scribunto.tsv`, cases `ustring-…`, `text-…`.

**Interfaces — consumes** `Patterns` over code points, `Escaping` and the names of characters of `wikitext-expand`. **Produces** the functions that `mw.ustring.lua` and `mw.text.lua` ask for by name, `Json.read` and `Json.written` with PHP's rules (`JSON_PRESERVE_KEYS`, `JSON_TRY_FIXING`, `JSON_PRETTY`).

A text of ASCII alone is matched as bytes. `%a`, `%d`, `%l`, `%p`, `%s`, `%u`, `%w` and `%x` are the classes of `UstringLibrary.php`, compared for every code point; Java 21 has Unicode 15, and characters newer than one side are listed as a decision. The Lua files under `ustring/` (15,264 lines, most of them tables) are not taken: `mw.ustring.lua` asks for `ustring`, which is made here from the same functions, so `require('ustring')` works too.

`ScribuntoSuiteSpec` runs Scribunto's own `*Tests.lua`, about 4,500 lines in 15 files, at the pinned commit; a test that fails has a line with its reason or its task, and a line that is not needed fails. Here `Ustring`, `UstringLibraryNormalization`, `Text`, `Common` and `LibraryUtil`.

- [ ] **Step 1: Write the failing tests:** those files, and cases with text that is cut within a character, patterns that Lua refuses, 32 and 33 captures, `%b()`, `%f[%w]`.
- [ ] **Step 2: Run them.** Expected: fail with `NoLuaFunction`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run them again, and compare 50,000 random calls** of `find`, `match`, `gsub` and `gmatch` on Ukrainian and mixed text. Expected: pass, `0 differ`.
- [ ] **Step 5: Commit.** `mw.ustring and mw.text`

### Task 7: `mw.html`, `mw.uri`, `mw.hash`, `mw.svg`

**Files:** create `L/{Html,Uri,Hash,Svg}.scala`. Test: `ScribuntoSuiteSpec` with `Html`, `Uri`, `Hash` and `Svg`, cases `uri-…`.

`Uri` goes by the functions of `X/Urls.scala` and `X/Anchors.scala`. `mw.hash` has the algorithms that Java has (`md5`, `sha1`, `sha224` to `sha512`, `sha3-…`) and `crc32b`; `listAlgorithms` and any other are a problem.

- [ ] **Step 1: Take the lines of these files out of the table and run it.** Expected: fail.
- [ ] **Step 2: Implement.**
- [ ] **Step 3: Run it again.** Expected: pass.
- [ ] **Step 4: Commit, and open pull request 2.** `mw.html, mw.uri, mw.hash and mw.svg`

---

## Pull request 3: What modules ask about the wiki

### Task 8: `mw.title`, `mw.site`, `mw.language`, `mw.message`

**Files:** create `L/{TitleFunctions,SiteFunctions,LanguageFunctions,MessageFunctions}.scala`; modify `X/PageSource.scala`. Test: `ScribuntoSuiteSpec` with the last four files, cases `title-…`, `site-…`, `language-…`, `message-…`, some of them in English.

**Interfaces — consumes** `Titles`, `Numbers`, `LanguageRules`, `DateFormat`, `Notices` of the expansion module, opened to `private[mediawiki4s]`. **Produces** `PageSource.ids(titles: Vector[PageTitle]): Map[PageTitle, PageId]`, empty unless a source says otherwise.

- `exists` is `PageSource.exist` and counts as expensive once a title; `getContent` and `redirectTarget` are its text. The table that `newTitle` gives to `mw.title.lua` has a metatable by which `id`, `isRedirect` and `contentModel` are asked for only when they are read: an id that the source does not know is `PageNotKnown`, not `nil`. The model goes by the title: `Scribunto` in the namespace of modules, `css`, `json`, `javascript`, else `wikitext`.
- `mw.site.namespaces` and the site's name and addresses come from `ExpansionSite`; `stats`, `pagesInCategory` and `interwikiMap` are a problem.
- `mw.language` in Ukrainian and English writes numbers, plurals, cases and dates by the functions of step 2; `fetchLanguageName` needs MediaWiki's table of names: a file made by the script for the names in Ukrainian, English and each language's own, about 400 each. Other languages are `NoLanguage`.
- `mw.message.new` takes the text from `ExpansionSite.messages`, else `MessageNotKnown`; `newRawMessage` needs none.

- [ ] **Step 1: Take the lines of these files out of the table, add about 80 cases, and run them.** Expected: fail with `NoLuaFunction`.
- [ ] **Step 2: Implement.**
- [ ] **Step 3: Write MediaWiki's answers and run again.** Expected: pass; what stays in the table has its reason.
- [ ] **Step 4: Commit.** `mw.title, mw.site, mw.language and mw.message`

### Task 9: Real pages, speed and the documents

**Files:** create `docs/research/2026-12-27-wikitext-lua.md`; modify `CLAUDE.md`, `README.md`, `CONTRIBUTING.md`, `docs/compatibility.md`, `examples`, `smoke/`. The experiment stays in the cache.

- [ ] **Step 1: Compare the 23,563 pages of step 2** (21,913 articles and 1,650 lists of the Ukrainian Wikipedia, with its 1,964 modules) with MediaWiki 1.47 and Scribunto in the container. Neither side has Wikidata, so `without` names both libraries, and the modules of `Cite web` are compared as well. Expected: 0 differ, but for reasons that are named; how many wait, and for what, goes in the note.
- [ ] **Step 2: Count what is missing on the real wiki,** where Wikidata is there: the same pages without `without`, by kind of problem.
- [ ] **Step 3: Time** the longest list, first and warm, and 1,000 articles, on one thread. Expected: at most 350 ms for the warm list; else find out why before going on.
- [ ] **Step 4: Read the highest work and memory of any page** and set them beside the limits. Expected: under a tenth, but for pages that MediaWiki stops too.
- [ ] **Step 5: Write the note, the example `LuaModules` in the README, and the entries of the documents.** The whole build's tests, scalafix, scalafmt and `compatCheck` pass.
- [ ] **Step 6: Commit, and open pull request 3.** `Lua modules on real pages`
