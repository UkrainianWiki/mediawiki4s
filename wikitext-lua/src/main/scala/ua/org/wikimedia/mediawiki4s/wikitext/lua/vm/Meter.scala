package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

/** What one page's Lua has made and used. */
private[mediawiki4s] final class Meter:

  // scalafix:off DisableSyntax.var
  private var ids = 0
  private var taken = 0L
  private var done = 0L
  // scalafix:on DisableSyntax.var

  /** A number for a new table or function. */
  def newId(): Int =
    ids += 1
    ids

  /** `bytes` are about to be used. */
  def take(bytes: Long): Unit = taken += bytes

  /** All bytes that were taken so far, those of what is gone too. */
  def bytes: Long = taken

  /** A call or a pass of a loop. */
  def step(): Unit = done += 1

  /** The work of `count` steps. */
  def steps(count: Long): Unit = done += count

  /** All steps so far. */
  def work: Long = done

private[mediawiki4s] object Meter:

  enum Limit:
    /** The stack of the computer's thread, not a limit of Lua. */
    case Depth

  /** Lua was stopped. No program can catch it, so this is no [[LuaError]]. */
  final class Stopped(val limit: Limit) extends RuntimeException(limit.toString)
