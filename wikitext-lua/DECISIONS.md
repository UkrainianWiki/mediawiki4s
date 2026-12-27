# Decisions and known gaps of `mediawiki4s-wikitext-lua`

What the module does where MediaWiki leaves a choice, where it does otherwise than MediaWiki 1.47, and what it does not have. A new decision or gap goes
here. How it is checked against MediaWiki is in [CONTRIBUTING.md](../CONTRIBUTING.md#the-wikitext-parser).

## Values

- `pairs` and `#` go by the layout of a table in Lua 5.1's C source, so a list in a page has the order that MediaWiki gives it. A **table or a function as
  a key** goes by its address there, which changes from run to run; here it goes by when it was made.
- **The sign of a NaN**: MediaWiki writes `0/0` as `-nan` and `-(0/0)` as `nan`, as the C library does on its computers. So does the module.
- A number as text ends at a zero byte: `tonumber("10\0 20")` is 10, as in C.

## The language

- **What the errors say** is Lua's own, with its line (the one that the reader had reached when it wrote the instruction, often the end of an expression)
  and its name of the value (`local 'x'`, `field '?'`, or none). One name is by chance in Lua: that of a value after `in` that cannot be called, for which
  it shows whatever its register held before. Here such a message has no name.
- **Lua's limits are kept**: 200 calls in one another by way of C ("C stack overflow"), 16,384 of Lua's own ("stack overflow"), 200 levels of syntax,
  200 variables and 60 variables of functions around in a function. A program can catch the first two, as there.
- **The stack of the computer's thread** may end before Lua's 16,384 calls. The program is then stopped, and no `pcall` catches it: what it gave would else
  depend on the computer. On a thread as Java makes it that is after about 900 calls in one another. A caller that wants all of Lua's runs it on a thread
  with a stack of its own, 1 GB being more than enough; the entry point for a page is to do so by itself.
- After a first "stack overflow" LuaSandbox lets the next one come only after about 20,000 calls; here it is 16,384 each time.
- **A function that needs over 250 registers** is refused there ("function or expression too complex"), as with 200 variables and a call with 60 arguments.
  Here it runs.
- **An error in the handler of an `xpcall`** ends the program, as in LuaSandbox, and no `pcall` around catches it.

## The libraries

- `math.sin`, `exp`, `log`, `pow` and their like are Java's, whose last bit may be another than that of the C library. A number as text has 14 digits,
  which hide it but for one that is nearly a half of the last digit.
- `math.random` gives the numbers of MediaWiki, those of glibc's `rand_r`.
- `os.time` and `os.date` know only UTC, whatever the wiki's own zone is.
- `loadstring`, `load`, `coroutine`, `io` and what else LuaSandbox does not give is not there. What Lua's own tests ask of it is left out of the suite,
  each place with its reason in `src/test/resources/suites/lua-5.1.tsv`.

## The limits of work and memory

- **Work is counted, not timed**: a step is what LuaSandbox does in about 10 ns, so 1,000,000,000 of them stand for Wikimedia's 10 s. The same page gives the
  same on a slow computer. The count is an estimate: a module near the limit may be stopped here and not in MediaWiki, or the other way round. A loop with
  nothing in it is stopped in less than half the time that LuaSandbox gives it.
- What takes Java much longer than C (an error that is caught, `string.format`, a number read from a text) counts for more, so that a program does not run
  long past the 10 s. That is no promise of a time: on one computer 51 endless programs, each written against one kind of work, ended within 20 s
  (`HostileLua`). What reads or copies much must count by its size, which `WorkSpec` asks of each function of the libraries.
- **Memory is what a program still uses**, found by walking all that it can reach whenever it has taken another quarter of the limit; the walk counts as work.
  C counts what the garbage collector has not taken away yet as well, so a wasteful program may go on here and be stopped there.
- Equal texts count each time they are made; C keeps one of them. So `t[i] = s .. 'y'` for a long `s`, forty times, may pass the limit here alone.
- The texts that stand in a chunk itself do not count: machines share them, and they are no more than the page of the module.
- The arguments of a call count until it ends, also when the function no longer uses them. What only a weak table holds counts, and a weak table never loses
  a value: in Lua too nobody can tell when it would.
- Nothing catches a passed limit, neither `pcall` nor `xpcall`, and each later module of the page is stopped at once.
- The limits cost about a tenth of the time (ten small programs, JDK 21, December 2026: 12 % in the mean, `string.format` up to a half).

## Not there yet

- Scribunto: `mw`, `require`, `#invoke`. Until then only `LuaLimits` is public, and `mediawiki4s-wikitext-expand` leaves `#invoke` as it is written.
