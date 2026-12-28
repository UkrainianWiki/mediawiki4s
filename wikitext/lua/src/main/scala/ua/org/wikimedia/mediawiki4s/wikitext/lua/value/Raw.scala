package ua.org.wikimedia.mediawiki4s.wikitext.lua.value

import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}

/** Bytes as a `String` with a character for each, in which messages are put together: a name in
  * them need not be UTF-8.
  */
private[lua] object Raw:
  val Empty: String = ""

  def of(bytes: Array[Byte]): String = String(bytes, ISO_8859_1)
  def of(bytes: Array[Byte], from: Int, until: Int): String =
    String(bytes, from, until - from, ISO_8859_1)

  def ofText(text: String): String = of(text.getBytes(UTF_8))

  def bytes(raw: String): Array[Byte] = raw.getBytes(ISO_8859_1)

  /** Up to the first zero byte, where a text ends for C. */
  def cString(raw: String): String =
    val end = raw.indexOf(0)
    if end < 0 then raw else raw.substring(0, end)

/** The name of a chunk, `=Module:Name` or `@mw.lua`, as messages show it. */
private[lua] final class ChunkName(name: String):
  import ChunkName.*

  private val raw = Raw.ofText(name)

  /** In a message of a program that runs, and in a trace. */
  val inErrors: String = short(InErrors)
  val inSyntaxErrors: String = short(InSyntaxErrors)

  /** `luaO_chunkid`: cut at `size` bytes, the zero byte at the end among them. */
  private def short(size: Int): String = raw.headOption match
    case Some('=') => raw.slice(1, size)
    case Some('@') =>
      val rest = raw.drop(1)
      val room = size - DotsAround
      if rest.length > room then s"...${rest.takeRight(room)}" else rest
    case _ => s"""[string "$raw"]"""

private[lua] object ChunkName:
  private val InErrors = 60
  private val InSyntaxErrors = 80
  private val DotsAround = " '...' ".length + 1
