# Decisions and known gaps of `mediawiki4s-wikitext-lua`

What the module does where MediaWiki leaves a choice, where it does otherwise than MediaWiki 1.47, and what it does not have. A new decision or gap goes
here. How it is checked against MediaWiki is in [CONTRIBUTING.md](../CONTRIBUTING.md#the-wikitext-parser).

## Values

- `pairs` and `#` go by the layout of a table in Lua 5.1's C source, so a list in a page has the order that MediaWiki gives it. A **table or a function as
  a key** goes by its address there, which changes from run to run; here it goes by when it was made.
- **The sign of a NaN**: MediaWiki writes `0/0` as `-nan` and `-(0/0)` as `nan`, as the C library does on its computers. So does the module.
- A number as text ends at a zero byte: `tonumber("10\0 20")` is 10, as in C.
