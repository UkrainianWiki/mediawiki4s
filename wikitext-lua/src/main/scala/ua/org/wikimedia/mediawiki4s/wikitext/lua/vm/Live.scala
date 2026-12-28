package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicInteger

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Sized, Value}

/** Something of the host that holds what counts as the memory of the program. */
private[lua] trait Holder:
  private[lua] def addTo(live: Live): Unit

/** Adds up what can be reached, each value once, in the bytes that C would take. */
private[lua] final class Live:
  import Live.*

  private val mark = marks.incrementAndGet()
  private val waiting = ArrayDeque[Sized]()

  // scalafix:off DisableSyntax.var
  private var bytes = 0L
  private var values = 0L

  def add(value: Value): Unit = value match
    case sized: Sized if sized.found != mark && sized.found != Sized.OfChunk =>
      sized.found = mark
      waiting.add(sized): Unit
    case _ => ()

  /** What a running program holds. A part of it may not be there yet. */
  def add(all: Array[Value]): Unit =
    bytes += ValueBytes * all.length
    var index = 0
    while index < all.length do
      add(all(index))
      index += 1

  def add(count: Long): Unit = bytes += count

  /** Follows everything that was added. */
  def measured(): Found =
    while !waiting.isEmpty do
      val value = waiting.removeLast()
      values += 1
      value match
        case text: LuaString       => bytes += TextBytes + text.length
        case table: LuaTable       => table.addTo(this)
        case cell: Cell            => add(cell.value)
        case function: LuaFunction => function.addTo(this)
        case _                     => ()
    Found(bytes, values)
  // scalafix:on DisableSyntax.var

private[lua] object Live:
  final case class Found(bytes: Long, values: Long)

  /** What a text takes beside its bytes. */
  val TextBytes: Int = 25

  /** What a value takes where it is held. */
  val ValueBytes: Long = 16

  private val marks = AtomicInteger()
