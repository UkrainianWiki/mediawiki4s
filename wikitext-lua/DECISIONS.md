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
  depend on the computer. A caller that wants all calls runs it on a thread with a stack of its own, 1 GB being more than enough.
- **An error in the handler of an `xpcall`** ends the program, as in LuaSandbox, and no `pcall` around catches it.
