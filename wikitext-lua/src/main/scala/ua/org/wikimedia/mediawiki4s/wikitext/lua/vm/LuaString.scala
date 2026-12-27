package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Arrays

import LuaString.*

/** A text of Lua, which is bytes. `bytes` must not be changed. */
private[mediawiki4s] final class LuaString(val bytes: Array[Byte]) extends Value:

  // scalafix:off DisableSyntax.var
  private var made = 0
  private var isMade = false
  // scalafix:on DisableSyntax.var

  def kind: String = "string"

  def length: Int = bytes.length

  /** The hash of `lstring.c`, by which a text has its place in a table: of a long text only every
    * second byte or fewer count.
    */
  def hash: Int =
    if !isMade then
      made = hashOf(bytes)
      isMade = true
    made

  override def hashCode: Int = hash

  override def equals(other: Any): Boolean = other match
    case text: LuaString =>
      (text eq this) || (text.hash == hash && Arrays.equals(text.bytes, bytes))
    case _ => false

  /** The text, with U+FFFD for what is not UTF-8. */
  def utf8: String = String(bytes, UTF_8)

  /** A character for each byte, see [[Raw]]. */
  def raw: String = Raw.of(bytes)

private[mediawiki4s] object LuaString:

  val Empty: LuaString = LuaString(Array.emptyByteArray)

  def of(text: String): LuaString = LuaString(text.getBytes(UTF_8))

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
