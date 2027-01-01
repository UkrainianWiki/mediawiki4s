package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.categories.LinkId

class LinkSetSpec extends AnyFlatSpec with Matchers:

  /** More links than two words of bits hold, and not a whole number of words. */
  private val Links = 150

  private def set(links: Int*): LinkSet = LinkSet.of(Links, links.map(LinkId(_)))

  private def held(links: LinkSet): Vector[Int] =
    val found = mutable.ArrayBuffer.empty[Int]
    links.foreach(link => found += link.value)
    found.toVector

  "A set of links" should "hold what it was made of, in order" in {
    val some = set(149, 0, 63, 64, 63)
    held(some) shouldBe Vector(0, 63, 64, 149)
    some.size shouldBe 4
    (0 until Links).filter(at => some.contains(LinkId(at))) shouldBe Vector(0, 63, 64, 149)
  }

  it should "be empty when nothing is in it" in {
    held(LinkSet.empty(Links)) shouldBe Vector.empty
    LinkSet.empty(Links).size shouldBe 0
    LinkSet.empty(0).size shouldBe 0
  }

  it should "hold every link of a graph of any size, and no other" in {
    Vector(0, 1, 63, 64, 65, 128, 129).foreach { links =>
      val every = LinkSet.all(links)
      held(every) shouldBe (0 until links).toVector
      every shouldBe LinkSet.of(links, (0 until links).map(LinkId(_)))
      every.size shouldBe links
    }
  }

  it should "tell which links only one of two holds, and whether one of them is of a kind" in {
    val a = set(1, 64, 100)
    held(a.apart(set(64, 101))) shouldBe Vector(1, 100, 101)
    held(a.apart(a)) shouldBe empty
    a.exists(_.value == 100) shouldBe true
    a.exists(_.value == 99) shouldBe false
  }

  it should "join, meet and subtract without a change to either" in {
    val a = set(1, 64, 100)
    val b = set(64, 101)
    held(a & b) shouldBe Vector(64)
    held(a | b) shouldBe Vector(1, 64, 100, 101)
    held(a - b) shouldBe Vector(1, 100)
    (a | b).size shouldBe 4
    held(a) shouldBe Vector(1, 64, 100)
    held(b) shouldBe Vector(64, 101)
  }

  it should "equal a set of the same links" in {
    (set(1, 100) | set(64)) shouldBe set(1, 64, 100)
    (set(1, 100) | set(64)).hashCode shouldBe set(1, 64, 100).hashCode
    set(1) should not be set(2)
    LinkSet.empty(Links) should not be LinkSet.empty(Links + 1)
  }

  it should "refuse a set of another graph and a link of none" in {
    intercept[IllegalArgumentException](set(1) | LinkSet.empty(Links + 1))
    intercept[IllegalArgumentException](set(Links))
    intercept[IllegalArgumentException](set(-1))
  }
