package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.LuaString
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.Meter

import CharacterText.*

/** A text whose characters are counted, while it stays as it is: bytes of UTF-8. A place in it is
  * the number of bytes before it. What asks for one character after another, as `mw.text.gsplit`
  * does, is not counted from the start each time.
  */
private[lua] final class CharacterText(val text: LuaString, meter: Meter):

  val bytes: Array[Byte] = text.bytes

  // scalafix:off DisableSyntax.var
  private var lastPlace = 0
  private var lastCount = 0
  private var whole = -1

  /** How many characters there are. */
  def length: Int =
    if whole < 0 then whole = countAt(bytes.length)
    whole

  /** How many characters are before `place`. */
  def countAt(place: Int): Int =
    if place < lastPlace then toStart()
    meter.steps((place - lastPlace) / Meter.BytesOfStep)
    while lastPlace < place do
      lastPlace += lengthAt(bytes, lastPlace)
      lastCount += 1
    lastCount

  /** The place after `count` characters, of which there must be as many. */
  def placeAt(count: Int): Int =
    if count < lastCount then toStart()
    meter.steps((count - lastCount) / Meter.BytesOfStep)
    while lastCount < count do
      lastPlace += lengthAt(bytes, lastPlace)
      lastCount += 1
    lastPlace
  // scalafix:on DisableSyntax.var

  private def toStart(): Unit =
    lastPlace = 0
    lastCount = 0

private[lua] object CharacterText:

  // The bytes of UTF-8 by what they begin with, and what of them belongs to the character
  // scalafix:off NoMagicNumber
  private val OfTwo = 0xc0
  private val OfThree = 0xe0
  private val OfFour = 0xf0
  private val ByteMask = 0xff
  private val TailMask = 0x3f
  private val TailBits = 6

  /** How many bytes the character has that begins at `place`. */
  def lengthAt(bytes: Array[Byte], place: Int): Int =
    val head = bytes(place)
    if head >= 0 then 1
    else if (head & ByteMask) < OfThree then 2
    else if (head & ByteMask) < OfFour then 3
    else 4

  /** Where the character begins that ends before `place`. */
  // scalafix:off DisableSyntax.var
  def before(bytes: Array[Byte], place: Int): Int =
    var at = place - 1
    while isTail(bytes(at)) do at -= 1
    at
  // scalafix:on DisableSyntax.var

  def isTail(byte: Byte): Boolean = (byte & OfTwo) == 0x80

  /** The character that begins at `place`. */
  def codeAt(bytes: Array[Byte], place: Int): Int =
    def tail(index: Int) = bytes(place + index) & TailMask
    val head = bytes(place)
    lengthAt(bytes, place) match
      case 1 => head
      case 2 => (head & 0x1f) << TailBits | tail(1)
      case 3 => ((head & 0x0f) << TailBits | tail(1)) << TailBits | tail(2)
      case _ =>
        (((head & 0x07) << TailBits | tail(1)) << TailBits | tail(2)) << TailBits | tail(3)
