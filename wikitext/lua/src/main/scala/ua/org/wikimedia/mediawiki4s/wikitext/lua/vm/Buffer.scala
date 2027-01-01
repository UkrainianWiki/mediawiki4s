package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.util.Arrays

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Raw}

import Buffer.*

/** A text that a function of the host is making, whose bytes count while it grows. */
private[lua] final class Buffer(machine: Machine):
  private val meter = machine.meter

  // scalafix:off DisableSyntax.var
  private var made = new Array[Byte](FirstBytes)
  private var size = 0
  // scalafix:on DisableSyntax.var

  machine.hold(this)

  def length: Int = size

  /** Counts the work of one part, of so many characters. */
  def step(length: Int): Unit = meter.steps(length.toLong * Meter.StepsOfReading)

  private def grow(count: Int): Unit =
    meter.take(count)
    val wanted = size.toLong + count
    if wanted > made.length then
      made = Arrays.copyOf(made, wanted.max(made.length.toLong << 1).min(MostBytes).toInt)

  def write(byte: Int): Unit =
    grow(1)
    made(size) = byte.toByte
    size += 1

  def write(bytes: Array[Byte], from: Int, count: Int): Unit =
    meter.steps(1 + count / Meter.BytesOfStep)
    grow(count)
    System.arraycopy(bytes, from, made, size, count)
    size += count

  def write(text: LuaString): Unit = write(text.bytes, 0, text.length)

  /** A character for each byte. */
  def write(raw: String): Unit = write(Raw.bytes(raw), 0, raw.length)

  def text: LuaString =
    meter.steps(size / Meter.BytesOfStep)
    if size == 0 then LuaString.Empty
    else
      meter.take(Live.TextBytes)
      LuaString(Arrays.copyOf(made, size))

private[lua] object Buffer:
  private val FirstBytes = 32

  /** The longest array that Java has for sure. */
  private val MostBytes = Int.MaxValue - 8L
