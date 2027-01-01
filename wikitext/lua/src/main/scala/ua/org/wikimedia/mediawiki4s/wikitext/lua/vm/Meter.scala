package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaLimits

import Meter.*

/** What one page's Lua has made and used. More than `mostWork` steps end it, or more than
  * `mostBytes` that are still in use, and then each later module of the page at once.
  */
private[mediawiki4s] final class Meter(mostWork: Long, mostBytes: Long):

  def this(limits: LuaLimits) = this(limits.work, limits.bytes)

  /** What is in use is measured each time that so much more was taken. */
  private val pause = mostBytes >> PauseShift

  // scalafix:off DisableSyntax.var
  private var ids = 0
  private var taken = 0L
  private var done = 0L
  private var stopped: Option[Limit] = None

  /** Finds everything that is in use. */
  private[vm] var inUse: Live => Unit = _ => ()
  // scalafix:on DisableSyntax.var

  /** A number for a new table or function. */
  def newId(): Int =
    ids += 1
    ids

  /** `bytes` are about to be used. */
  def take(bytes: Long): Unit =
    taken += bytes
    if taken > pause then measure(bytes)

  private def measure(bytes: Long): Unit =
    if bytes > mostBytes then stop(Limit.Memory)
    taken = 0
    val live = Live()
    inUse(live)
    val found = live.measured()
    if found.bytes + bytes > mostBytes then stop(Limit.Memory)
    // Else a program could have much measured again and again
    steps(found.values)

  /** A call or a pass of a loop. */
  def step(): Unit = steps(1)

  /** The work of `count` steps. */
  def steps(count: Long): Unit =
    done += count
    if done > mostWork then stop(Limit.Work)

  private def stop(limit: Limit): Nothing =
    stopped = Some(limit)
    throw Stopped(limit)

  /** Throws when a limit was passed before. */
  def check(): Unit = stopped.foreach(stop)

  /** The steps so far. */
  private[vm] def count: Long = done

  /** The work in seconds of LuaSandbox. */
  def seconds: Double = done.toDouble / StepsOfSecond

private[mediawiki4s] object Meter:

  /** A step is what LuaSandbox does in about 10 ns. What takes Java much longer than that counts
    * for more here, so that every program ends in time. So many bytes of a text that is copied are
    * one.
    */
  val BytesOfStep: Int = 32

  /** So many bytes or values that are looked at one by one. */
  val BytesEach: Int = 4

  /** So many bytes that are searched for a text. */
  val BytesSearched: Int = 32

  /** To write a number. */
  val StepsOfNumber: Int = 50

  /** To read a number, beside its length. */
  val StepsOfReading: Int = 15

  /** For each byte of a text that the host takes apart: wikitext, an address, JSON. */
  val StepsOfParsing: Int = 15

  /** To join texts, and for each of them. */
  val StepsOfJoin: Int = 2

  /** For each match that `gsub` replaces, beside what it is replaced by. */
  val StepsOfMatch: Int = 3

  /** To look for the place of a key and then in the next table for it. */
  val StepsOfSetting: Int = 3

  /** To read a table of the parts of a time. */
  val StepsOfTime: Int = 30

  /** To write a number, a date or a form of a word as a language has it. */
  val StepsOfWords: Int = 300

  /** To call a function of the host, beside what it does. */
  val StepsOfHost: Int = 8

  /** To run what may fail. */
  val StepsOfGuard: Int = 12

  /** To make a table, or a place in one for a key. */
  val StepsOfTable: Int = 8

  /** For each call that an error ends. */
  val StepsOfError: Int = 25

  /** 75 to 100 million passes of a loop that adds one, and 45 million calls, were measured of
    * LuaSandbox 4.1.4 in the image of MediaWiki 1.47, in December 2026.
    */
  private val StepsOfSecond = 100_000_000

  private val PauseShift = 2

  enum Limit:
    case Work
    case Memory

    /** The stack of the computer's thread, not a limit of Lua. */
    case Depth

  /** Lua was stopped. No program can catch it, so this is no [[LuaError]]. */
  final class Stopped(val limit: Limit) extends RuntimeException(limit.toString)
