package ua.org.wikimedia.mediawiki4s.api

import java.util.concurrent.atomic.AtomicInteger

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.monad.IdentityMonad
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.DecodeError

class PagerSpec extends AnyFlatSpec with Matchers:

  private final class Counted(pages: Int, perPage: Int):
    val calls = AtomicInteger(0)
    val pager: Pager[Identity, Int] =
      Pager.fromStep[Identity, Int](IdentityMonad, ApiRuntime.identityRuntime) { continuation =>
        calls.incrementAndGet()
        val k = continuation.fold(0)(_.params("continue").toInt)
        val next =
          if k + 1 < pages then Some(Continuation(Map("continue" -> (k + 1).toString))) else None
        Batch((k * perPage until (k + 1) * perPage).toVector, next, Nil)
      }

  private def pager(pages: Int, perPage: Int) = Counted(pages, perPage)

  "all" should "collect every batch in order" in {
    val p = pager(3, 2)
    p.pager.all shouldBe Vector(0, 1, 2, 3, 4, 5)
    p.calls.get shouldBe 3
  }

  it should "survive a continuation of 20000 responses on Identity" in {
    pager(20000, 1).pager.all should have size 20000
  }

  "take" should "stop requesting once n items are held" in {
    val p = pager(10, 2)
    p.pager.take(3) shouldBe Vector(0, 1, 2)
    p.calls.get shouldBe 2
  }

  it should "make no request for n = 0" in {
    val p = pager(10, 2)
    p.pager.take(0) shouldBe empty
    p.calls.get shouldBe 0
  }

  "foldLeft" should "see every item" in {
    pager(20000, 1).pager.foldLeft(0L)(_ + _) shouldBe 199990000L
  }

  "map" should "transform items and keep the continuation" in {
    pager(3, 2).pager.map(_ * 10).all shouldBe Vector(0, 10, 20, 30, 40, 50)
  }

  "iterator" should "request batches lazily" in {
    val p = pager(10, 2)
    val it = p.pager.iterator
    p.calls.get shouldBe 0
    it.take(3).toList shouldBe List(0, 1, 2)
    p.calls.get shouldBe 2
  }

  "step" should "fail with DecodeError when the continuation does not advance" in {
    val stuck = Pager.fromStep[Identity, Int](IdentityMonad, ApiRuntime.identityRuntime) { _ =>
      Batch(Vector(1), Some(Continuation(Map("continue" -> "x"))), Nil)
    }
    a[DecodeError] should be thrownBy stuck.all
  }

  it should "not run the step function until asked" in {
    val lazyPager = Pager.fromStep[Identity, Int](IdentityMonad, ApiRuntime.identityRuntime) { _ =>
      throw new IllegalArgumentException("x")
    }
    an[IllegalArgumentException] should be thrownBy lazyPager.all
  }
