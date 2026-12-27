package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

/** What one page's Lua has made and used. More than `mostWork` steps end it, and each later module
  * of the page at once.
  */
private[mediawiki4s] final class Meter(mostWork: Long):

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
  def step(): Unit = steps(1)

  /** The work of `count` steps. */
  def steps(count: Long): Unit =
    done += count
    if done > mostWork then throw Meter.Stopped(Meter.Limit.Work)

  /** All steps so far. */
  def work: Long = done

  /** The work in seconds of LuaSandbox. */
  def seconds: Double = done.toDouble / Meter.StepsOfSecond

private[mediawiki4s] object Meter:

  /** So many bytes of a text that is copied or searched are the work of a step. */
  val BytesOfStep: Int = 64

  /** To write a number is the work of so many steps. */
  val StepsOfNumber: Int = 50

  /** So many steps LuaSandbox does in a second. */
  private val StepsOfSecond = 50_000_000

  enum Limit:
    case Work

    /** The stack of the computer's thread, not a limit of Lua. */
    case Depth

  /** Lua was stopped. No program can catch it, so this is no [[LuaError]]. */
  final class Stopped(val limit: Limit) extends RuntimeException(limit.toString)
