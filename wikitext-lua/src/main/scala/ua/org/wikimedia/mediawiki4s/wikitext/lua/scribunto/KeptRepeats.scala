package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.UstringPattern.*

import CharacterSet.{Category, Single}

/** The repeats that give nothing back, though the rest of the pattern would match if they did.
  *
  * PCRE lets a repeat keep all it took where the next item can take none of it. Of two different
  * classes that leave out a category each it takes this to be so (`compare_opcodes` of 10.42, whose
  * table asks only whether both are the same), and so `%D+%C` never matches at the end of a text
  * without digits. MediaWiki 1.47 gives it so.
  */
private[lua] object KeptRepeats:

  def mark(items: Array[Item]): Array[Item] =
    val calls = items.exists:
      case Item.Balanced(open, close) => open != close
      case _                          => false
    items.zipWithIndex.map:
      case (Item.One(set, repeat), index) if repeat != Repeat.Once && isOfOthers(set) =>
        val isGreedy = repeat != Repeat.Fewest
        if keeps(items, index + 1, set, isGreedy, calls) then Item.Kept(set, repeat)
        else Item.One(set, repeat)
      case (item, _) => item

  /** Whether `set` leaves out a category. PCRE compares the others rightly, so that keeping changes
    * nothing.
    */
  private def isOfOthers(set: CharacterSet): Boolean = Category.of(set).exists(_.isOthers)

  /** Whether a repeat of `set` keeps all before the items from `next` on.
    *
    * @param calls
    *   whether the pattern has a part that calls itself, after which no end of a group is passed
    */
  @tailrec private def keeps(
      items: Array[Item],
      next: Int,
      set: CharacterSet,
      isGreedy: Boolean,
      calls: Boolean
  ): Boolean =
    if next == items.length then isGreedy
    else
      items(next) match
        case Item.Open(_)  => keeps(items, next + 1, set, isGreedy, calls)
        case Item.Close(_) => isGreedy && !calls && keeps(items, next + 1, set, isGreedy, calls)
        case Item.Balanced(sign, _)  => !set.has(sign)
        case Item.One(other, repeat) =>
          isApart(set, other) &&
          (repeat == Repeat.Once || repeat == Repeat.Some ||
            keeps(items, next + 1, set, isGreedy, calls))
        case _ => false

  /** Whether PCRE takes `set`, which leaves out a category, to share nothing with `other`. */
  private def isApart(set: CharacterSet, other: CharacterSet): Boolean = other match
    case single: Single => !set.has(single.only)
    case _              =>
      (Category.of(set), Category.of(other)) match
        case (Some(left), Some(right)) if right.isOthers =>
          left.isGeneral == right.isGeneral && left.letter != right.letter
        case (Some(left), Some(right)) =>
          left.letter == right.letter || left.letter == 'a' && "lu".contains(right.letter)
        case _ => false
