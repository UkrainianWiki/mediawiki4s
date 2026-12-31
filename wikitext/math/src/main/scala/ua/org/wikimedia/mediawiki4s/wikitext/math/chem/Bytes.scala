package ua.org.wikimedia.mediawiki4s.wikitext.math.chem

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}

/** Texts whose characters are the bytes of a text in UTF-8. mhchem in MediaWiki reads bytes and not
  * letters in most places, so it parts what is not ASCII, and here the same happens.
  */
private[math] object Bytes:

  def of(text: String): String = String(text.getBytes(UTF_8), ISO_8859_1)

  /** The text of `bytes`, or `None` when it has parts of letters. */
  def text(bytes: String): Option[String] =
    try Some(UTF_8.newDecoder.decode(ByteBuffer.wrap(bytes.getBytes(ISO_8859_1))).toString)
    catch case _: CharacterCodingException => None

  /** Whether `byte` is not the first one of a letter. */
  def isWithinLetter(byte: Char): Boolean = byte >= '\u0080' && byte < '\u00c0'

  /** `\s` */
  def isBlank(byte: Char): Boolean = byte == ' ' || (byte >= '\t' && byte <= '\r')
