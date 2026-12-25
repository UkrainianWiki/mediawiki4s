package ua.org.wikimedia.mediawiki4s.bots.ui

import java.net.URI

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class BrowserSpec extends AnyFlatSpec with Matchers:

  "Browser.guarded" should "tell a browser that cannot be opened, a linkage error too" in {
    val failures: Vector[Throwable] =
      Vector(UnsatisfiedLinkError("no awt"), IllegalStateException("headless"))
    for failure <- failures do
      val lines = Vector.newBuilder[String]
      Browser.guarded(_ => throw failure, line => (lines += line): Unit)(URI.create("http://x/"))
      lines.result() shouldBe Vector(
        s"the browser could not be opened (${failure.getClass.getSimpleName}): open the address"
      )
  }
