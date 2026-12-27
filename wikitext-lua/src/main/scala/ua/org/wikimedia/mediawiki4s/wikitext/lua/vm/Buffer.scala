package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.io.ByteArrayOutputStream

/** A text that a function of the host is making, whose bytes count while it grows. */
private[vm] final class Buffer(machine: Machine):
  private val made = ByteArrayOutputStream()

  machine.hold(this)

  def length: Int = made.size

  /** Counts the work of one part, of so many characters. */
  def step(length: Int): Unit = machine.meter.steps(length.toLong * Meter.StepsOfReading)

  def write(byte: Int): Unit =
    machine.meter.take(1)
    made.write(byte)

  def write(bytes: Array[Byte], from: Int, count: Int): Unit =
    machine.meter.take(count)
    made.write(bytes, from, count)

  def write(text: LuaString): Unit = write(text.bytes, 0, text.length)

  /** A character for each byte. */
  def write(raw: String): Unit = write(Raw.bytes(raw), 0, raw.length)

  def text: LuaString =
    machine.meter.steps(made.size / Meter.BytesOfStep)
    if made.size == 0 then LuaString.Empty else LuaString(made.toByteArray)
