package ua.org.wikimedia.mediawiki4s.record

import java.util.Locale

/** A SHA-1 held as 40 lower-case hexadecimal characters, whatever the source's encoding. */
opaque type Sha1 = String

object Sha1:
  private val HexLength = 40
  private val Base36Length = 31
  private val HexRadix = 16
  private val Base36Radix = 36

  /** The Action API's form: exactly 40 hexadecimal characters, in either case. */
  def fromHex(value: String): Option[Sha1] =
    Option.when(value.length == HexLength && value.forall(isHexDigit))(
      value.toLowerCase(Locale.ROOT)
    )

  /** The form of XML dumps and the database: 1 to 31 characters of `0-9a-z`; a value above 160 bits
    * is `None`.
    */
  def fromBase36(value: String): Option[Sha1] =
    Option
      .when(value.nonEmpty && value.length <= Base36Length && value.forall(isBase36Digit)) {
        BigInt(value, Base36Radix).toString(HexRadix)
      }
      .filter(_.length <= HexLength)
      .map(hex => "0" * (HexLength - hex.length) + hex)

  extension (sha1: Sha1)
    def hex: String = sha1

    /** 31 characters, zero-padded. */
    def base36: String =
      val digits = BigInt(sha1, HexRadix).toString(Base36Radix)
      "0" * (Base36Length - digits.length) + digits

  private def isHexDigit(c: Char): Boolean =
    (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')

  private def isBase36Digit(c: Char): Boolean = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z')
