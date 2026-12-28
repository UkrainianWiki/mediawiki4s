package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.nio.charset.{CharacterCodingException, CodingErrorAction}
import java.nio.{ByteBuffer, CharBuffer}
import java.text.Normalizer

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.LuaString

/** Texts of Lua, which are any bytes, as the page gets them (`UtfNormal\Validator`). */
private[lua] object Utf8:

  private val Replacement = '\ufffd'

  /** `text` in NFC, with U+FFFD for what is not UTF-8 or no character of a page. */
  def cleaned(text: LuaString): String =
    if isPlain(text.bytes) then String(text.bytes, ISO_8859_1)
    else
      val whole = valid(text).getOrElse(replaced(text.bytes))
      Normalizer.normalize(whole.map(char => if isUnfit(char) then Replacement else char), NFC)

  /** `text` as it is when it is UTF-8, else [[cleaned]]. */
  def repaired(text: LuaString): String = valid(text).getOrElse(cleaned(text))

  private val NFC = Normalizer.Form.NFC

  /** Only characters that nothing changes. */
  private def isPlain(bytes: Array[Byte]): Boolean =
    bytes.forall(byte => byte >= ' ' || byte == '\n' || byte == '\t' || byte == '\r')

  private def isUnfit(char: Char): Boolean =
    (char < ' ' && char != '\n' && char != '\t' && char != '\r') ||
      char == '\ufffe' || char == '\uffff'

  def isValid(text: LuaString): Boolean =
    text.bytes.forall(_ >= 0) || valid(text).isDefined

  /** What of `text` is UTF-8, up to the first byte that is not. */
  def validPart(text: LuaString): String =
    val in = ByteBuffer.wrap(text.bytes)
    val out = CharBuffer.allocate(text.length)
    val decoder = UTF_8.newDecoder
      .onMalformedInput(CodingErrorAction.REPORT)
      .onUnmappableCharacter(CodingErrorAction.REPORT)
    decoder.decode(in, out, true): Unit
    out.flip().toString

  /** `text` when it is UTF-8. */
  def valid(text: LuaString): Option[String] =
    val decoder = UTF_8.newDecoder
      .onMalformedInput(CodingErrorAction.REPORT)
      .onUnmappableCharacter(CodingErrorAction.REPORT)
    try Some(decoder.decode(ByteBuffer.wrap(text.bytes)).toString)
    catch case _: CharacterCodingException => None

  /** `text` with `?` for what is not UTF-8 (`mb_strtoupper`). */
  def questioned(text: LuaString): String =
    // Java takes the three bytes of a surrogate as one wrong character, PHP as three
    val apart = Surrogate.replaceAllIn(text.raw, "\u00ff")
    UTF_8.newDecoder
      .onMalformedInput(CodingErrorAction.REPLACE)
      .replaceWith("?")
      .decode(ByteBuffer.wrap(LuaString.ofRaw(apart).bytes))
      .toString

  private val Surrogate = "\u00ed(?=[\u00a0-\u00bf])".r

  /** One U+FFFD for each sequence that is cut short or stands for no character, and for each byte
    * that begins none.
    */
  private def replaced(bytes: Array[Byte]): String =
    val out = StringBuilder()
    @tailrec def from(at: Int): Unit =
      if at < bytes.length then
        val length = lengthAt(bytes(at) & Byte)
        val tails = bytes.iterator.slice(at + 1, at + length).takeWhile(isTail).size
        val end = at + 1 + tails
        val character =
          Option.when(tails == length - 1)(LuaString(bytes.slice(at, end))).flatMap(valid)
        out ++= character.getOrElse(Replacement.toString)
        from(end)
    from(0)
    out.toString

  private val Byte = 0xff

  private def isTail(byte: Byte): Boolean = byte < TailsUntil

  /** As a signed byte: 80 to BF. */
  private val TailsUntil = -0x40

  /** How many bytes a sequence has that begins with `head`, 1 for what begins none. */
  private def lengthAt(head: Int): Int = Heads.lastIndexWhere(head >= _) match
    case 0 | Unknown => 1
    case found       => found + 1

  /** From which byte on a sequence is one longer; from the last on none begins. */
  private val Heads = Vector(0, 0xc0, 0xe0, 0xf0, 0xf8, 0xfc, 0xfe)
  private val Unknown = Heads.size - 1
