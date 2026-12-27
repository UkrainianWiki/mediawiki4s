package ua.org.wikimedia.mediawiki4s.wikitext.lua

/** How much the Lua of one page may do, all its modules together. Past a limit the module that runs
  * is stopped, and each later one at once.
  *
  * @param work
  *   how many steps, each what MediaWiki's Lua does in about 10 ns: a pass of a loop, a call, 64
  *   bytes of a text that is copied. No clock is asked, so a slow computer stops no page earlier.
  * @param bytes
  *   how much memory, counted as Lua in C would take it. Java may take twice as much.
  */
final case class LuaLimits(work: Long, bytes: Long)

object LuaLimits:

  /** Wikimedia's: 10 s, in which its Lua does about so many steps, and 50 MB. */
  val Default: LuaLimits = LuaLimits(work = 1_000_000_000L, bytes = 52_428_800L)
