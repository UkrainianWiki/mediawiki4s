package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import java.util.Arrays

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.CharacterText.{before, codeAt, lengthAt}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.UstringPattern.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.Meter

import UstringMatcher.*

/** Looks for a pattern in a text as PCRE does. All places are those of bytes.
  *
  * @param origin
  *   where a `^` holds
  */
private[lua] final class UstringMatcher(
    pattern: UstringPattern,
    bytes: Array[Byte],
    origin: Int,
    meter: Meter
):
  private val items = pattern.items
  private val starts = new Array[Int](pattern.isPlace.size)
  private val ends = new Array[Int](pattern.isPlace.size)

  // It runs for each character of a text.
  // scalafix:off DisableSyntax.var
  /** The match that was found. */
  var start: Int = 0
  var end: Int = 0

  /** Where nothing may end, or -1. */
  private var forbidden = No

  def captureStart(capture: Int): Int = starts(capture)
  def captureEnd(capture: Int): Int = ends(capture)

  /** Finds the first match from `from` on. */
  def search(from: Int): Boolean =
    var at = from
    var found = matches(at)
    while !found && !isAnchored && at < bytes.length do
      at += lengthAt(bytes, at)
      found = matches(at)
    found

  /** Whether there is a match at `from`; with `isMore` one that is not empty. */
  def matches(from: Int, isMore: Boolean = false): Boolean =
    forbidden = if isMore then from else No
    val last = rest(0, from)
    if last >= 0 then
      start = from
      end = last
    last >= 0

  private def isAnchored: Boolean = items.headOption.contains(Item.Start)

  private def isEnd(at: Int): Boolean =
    at == bytes.length || at == bytes.length - 1 && bytes(at) == '\n'

  private def isIn(set: CharacterSet, at: Int): Boolean =
    at < bytes.length && set.has(codeAt(bytes, at))

  /** Where the items from `item` on end that begin at `at`, or -1. */
  @tailrec private def rest(item: Int, at: Int): Int =
    meter.steps(Meter.StepsOfMatch)
    if item == items.length then if at == forbidden then No else at
    else
      items(item) match
        case Item.One(set, repeat) if repeat != Repeat.Once => repeated(set, repeat, item + 1, at)
        case one                                            =>
          val next = after(one, at)
          if next < 0 then No else rest(item + 1, next)

  /** Where `item`, which can end at one place alone, ends that begins at `at`, or -1. */
  private def after(item: Item, at: Int): Int = item match
    case Item.One(set, _)       => if isIn(set, at) then at + lengthAt(bytes, at) else No
    case Item.Kept(set, repeat) => kept(set, repeat, at)
    case Item.Open(capture)     =>
      starts(capture) = at
      at
    case Item.Close(capture) =>
      ends(capture) = at
      at
    case Item.Again(capture)        => again(capture, at)
    case Item.Balanced(open, close) => balanced(open, close, at)
    case Item.Frontier(set, atEnds) => if isFrontier(set, atEnds, at) then at else No
    case Item.Start                 => if at == origin then at else No
    case Item.End                   => if isEnd(at) then at else No

  private def repeated(set: CharacterSet, repeat: Repeat, next: Int, at: Int): Int =
    repeat match
      case Repeat.Optional =>
        val more = if isIn(set, at) then rest(next, at + lengthAt(bytes, at)) else No
        if more >= 0 then more else rest(next, at)
      case Repeat.Fewest => fewest(set, next, at)
      case Repeat.Some   => if isIn(set, at) then most(set, next, at + lengthAt(bytes, at)) else No
      case _             => most(set, next, at)

  /** As many of `set` as there are, then one less until the rest matches. */
  private def most(set: CharacterSet, next: Int, at: Int): Int =
    var last = allOf(set, at)
    var found = rest(next, last)
    while found < 0 && last > at do
      last = before(bytes, last)
      found = rest(next, last)
    found

  private def kept(set: CharacterSet, repeat: Repeat, at: Int): Int =
    val last = if repeat == Repeat.Optional && isIn(set, at) then at + lengthAt(bytes, at)
    else if repeat == Repeat.Optional then at
    else allOf(set, at)
    if repeat == Repeat.Some && last == at then No else last

  /** The end of all of `set` from `at` on. */
  private def allOf(set: CharacterSet, at: Int): Int =
    var last = at
    while isIn(set, last) do last += lengthAt(bytes, last)
    meter.steps(last - at)
    last

  private def fewest(set: CharacterSet, next: Int, at: Int): Int =
    var last = at
    var found = rest(next, last)
    while found < 0 && isIn(set, last) do
      last += lengthAt(bytes, last)
      found = rest(next, last)
    found

  private def again(capture: Int, at: Int): Int =
    val length = ends(capture) - starts(capture)
    meter.steps(length / Meter.BytesOfStep)
    val isSame = Arrays.equals(
      bytes,
      starts(capture),
      ends(capture),
      bytes,
      at,
      (at + length).min(bytes.length)
    )
    if isSame then at + length else No

  private def balanced(open: Int, close: Int, from: Int): Int =
    if from >= bytes.length || codeAt(bytes, from) != open then No
    else
      var at = from + lengthAt(bytes, from)
      var depth = 1
      while depth > 0 && at < bytes.length do
        val code = codeAt(bytes, at)
        if code == close then depth -= 1
        else if code == open then depth += 1
        at += lengthAt(bytes, at)
      meter.steps(at - from)
      if depth == 0 then at else No

  private def isFrontier(set: CharacterSet, atEnds: Boolean, at: Int): Boolean =
    val isAfter = if at == 0 then atEnds else set.has(codeAt(bytes, before(bytes, at)))
    !isAfter && (isIn(set, at) || atEnds && isEnd(at))

private object UstringMatcher:
  private val No = -1
