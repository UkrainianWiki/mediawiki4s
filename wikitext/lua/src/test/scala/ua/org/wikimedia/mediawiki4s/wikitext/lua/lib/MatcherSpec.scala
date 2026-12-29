package ua.org.wikimedia.mediawiki4s.wikitext.lua.lib

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaError, LuaString}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, Machine, Meter}

/** A search passes places where no match can begin without trying each; nobody may notice. */
class MatcherSpec extends AnyFlatSpec with Matchers:

  import MatcherSpec.*

  "A search" should "find what trying each place finds, for the same work" in {
    val random = Random(Seed)
    def one(letters: String) = letters(random.nextInt(letters.length)).toString
    def many(most: Int)(part: => String) = Vector.fill(random.nextInt(most + 1))(part).mkString
    def item() = random.nextInt(6) match
      case 0 => s"%b${one("ab{}\u0000")}${one("ab{}")}"
      case 1 => s"%${one("abdswDSWf1.{")}"
      case 2 => s"[${one("^ab{")}${one("ab}")}]"
      case _ => one("aab{}.$^()[]%\u0000")
    val different = Iterator
      .continually((many(12)(one("aab{} \u0000")), many(4)(item() + one("     *+-?").trim)))
      .take(300_000)
      .flatMap: (text, pattern) =>
        val from = random.nextInt(text.length + 1)
        val mayAnchor = random.nextBoolean()
        val searched = outcome(text, pattern, mayAnchor)(_.search(from))
        val tried = outcome(text, pattern, mayAnchor)(tryEach(_, from, text.length))
        Option.when(searched != tried)((text, pattern, from, mayAnchor, searched, tried))
    different.take(5).toVector shouldBe Vector.empty
  }

private object MatcherSpec:
  private val Seed = 20261229

  private def tryEach(matcher: Matcher, from: Int, length: Int): Option[(Int, Int)] =
    val last = if matcher.isAnchored then from else length
    Iterator
      .range(from, last + 1)
      .map(start => start -> matcher.matchAt(start))
      .find((_, end) => end >= 0)

  /** What `find` gives or the error, with the work of it. */
  private def outcome(text: String, pattern: String, mayAnchor: Boolean)(
      find: Matcher => Option[(Int, Int)]
  ): (Either[String, Option[(Int, Int)]], Double) =
    val meter = Meter(Long.MaxValue, Long.MaxValue)
    val arguments = Arguments(Machine(meter), Array.empty)
    def characters(text: String) = ByteCharacters(LuaString.of(text).bytes)
    val found =
      try Right(find(Matcher(characters(text), characters(pattern), arguments, mayAnchor)))
      catch case error: LuaError => Left(error.getMessage)
    (found, meter.seconds)
