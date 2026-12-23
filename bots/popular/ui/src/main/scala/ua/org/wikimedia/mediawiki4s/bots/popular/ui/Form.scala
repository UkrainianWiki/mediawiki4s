package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.StandardCharsets.UTF_8
import java.util.HexFormat

import scala.annotation.tailrec

/** Percent-encoded text, as a form's body and an address's path carry it. */
object Form:

  private val Escape: Byte = '%'
  private val Plus: Byte = '+'
  private val Space = ' '
  private val HexRadix = 16
  private val HighDigit = 1
  private val LowDigit = 2
  private val EscapeLength = 3

  /** The fields of an `application/x-www-form-urlencoded` body, in order; why it is not one. */
  def read(body: String): Either[String, Vector[(String, String)]] =
    val pairs = body.split('&').toVector.filter(_.nonEmpty).map { pair =>
      val (name, rest) = pair.span(_ != '=')
      for
        decodedName <- decoded(name.replace(Plus.toChar, Space))
        decodedValue <- decoded(rest.drop(1).replace(Plus.toChar, Space))
      yield decodedName -> decodedValue
    }
    pairs
      .collectFirst { case Left(reason) => s"the form $reason" }
      .toLeft(pairs.collect { case Right(field) => field })

  /** `text` with every `%XX` read as a byte, the bytes as UTF-8; a `+` stays a plus. What is wrong
    * with it otherwise, to follow the name of what was read.
    */
  private[ui] def decoded(text: String): Either[String, String] =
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
