package ua.org.wikimedia.mediawiki4s.bots.ui

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.StandardCharsets.UTF_8
import java.util.HexFormat

import scala.annotation.tailrec

/** Percent-encoded text, as an address's path and a form's body carry it. */
object PercentText:

  private val Escape: Byte = '%'
  private val HexRadix = 16
  private val HighDigit = 1
  private val LowDigit = 2
  private val EscapeLength = 3

  /** `text` with every `%XX` read as a byte, the bytes as UTF-8; a `+` stays a plus. What is wrong
    * with it otherwise, to follow the name of what was read.
    */
  def decoded(text: String): Either[String, String] =
    val bytes = text.getBytes(UTF_8)
    val out = ByteArrayOutputStream(bytes.length)

    @tailrec
    def unescape(at: Int): Boolean =
      if at >= bytes.length then true
      else if bytes(at) != Escape then
        out.write(bytes(at).toInt)
        unescape(at + 1)
      else if at + EscapeLength <= bytes.length && isHex(bytes(at + HighDigit)) && isHex(
          bytes(at + LowDigit)
        )
      then
        out.write(hex(bytes(at + HighDigit)) * HexRadix + hex(bytes(at + LowDigit)))
        unescape(at + EscapeLength)
      else false

    if !unescape(0) then Left("has a malformed % escape")
    else
      // A new decoder reports bytes that are not UTF-8 instead of replacing them.
      try Right(UTF_8.newDecoder().decode(ByteBuffer.wrap(out.toByteArray)).toString)
      catch case _: CharacterCodingException => Left("is not UTF-8 text")

  private def isHex(digit: Byte): Boolean = HexFormat.isHexDigit(digit.toInt)

  private def hex(digit: Byte): Int = HexFormat.fromHexDigit(digit.toInt)
