package ua.org.wikimedia.mediawiki4s.wikitext.lua.value

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Arrays

import LuaString.*

/** A text of Lua, which is bytes. `bytes` must not be changed. */
private[mediawiki4s] final class LuaString(val bytes: Array[Byte]) extends Sized:

  // scalafix:off DisableSyntax.var
  /** 0 until it is made. One field, since machines on several threads may share a text. */
  private var made = 0
  // scalafix:on DisableSyntax.var

  def kind: String = "string"

  def length: Int = bytes.length

  /** The hash of `lstring.c`, by which a text has its place in a table: of a long text only every
    * second byte or fewer count.
    */
  def hash: Int =
    val known = made
    if known != 0 then known
    else
      val hash = hashOf(bytes)
      made = hash
      hash

  override def hashCode: Int = hash

  override def equals(other: Any): Boolean = other match
    case text: LuaString =>
      (text eq this) || (text.hash == hash && Arrays.equals(text.bytes, bytes))
    case _ => false

  /** Up to the first zero byte, where a text ends for C. */
  def untilZero: LuaString =
    val end = indexOf(0)
    if end < 0 then this else LuaString(Arrays.copyOf(bytes, end))

  // scalafix:off DisableSyntax.var
  /** Where `byte` is first, or -1. */
  def indexOf(byte: Int): Int =
    var index = 0
    while index < bytes.length && bytes(index) != byte do index += 1
    if index == bytes.length then -1 else index
  // scalafix:on DisableSyntax.var

  /** The text, with U+FFFD for what is not UTF-8. */
  def utf8: String = String(bytes, UTF_8)

  /** A character for each byte, see [[Raw]]. */
  def raw: String = Raw.of(bytes)

private[mediawiki4s] object LuaString:

  val Empty: LuaString = LuaString(Array.emptyByteArray)

  def of(text: String): LuaString = LuaString(text.getBytes(UTF_8))

  /** Of a message that is short. A machine makes others by `Machine.madeOf`, which counts them.
    */
  def ofRaw(raw: String): LuaString = LuaString(Raw.bytes(raw))

  private val StepShift = 5
  private val Left = 5
  private val Right = 2
  private val ByteMask = 0xff

  // scalafix:off DisableSyntax.var
  private def hashOf(bytes: Array[Byte]): Int =
    val step = (bytes.length >> StepShift) + 1
    var hash = bytes.length
    var end = bytes.length
    while end >= step do
      hash ^= (hash << Left) + (hash >>> Right) + (bytes(end - 1) & ByteMask)
      end -= step
    hash
  // scalafix:on DisableSyntax.var
