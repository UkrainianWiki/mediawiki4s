package ua.org.wikimedia.caller

import java.util.Optional

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** What a program in Java gets that sees only the public face. */
class FromJavaSpec extends AnyFlatSpec with Matchers:

  "a program in Java" should "name pages" in {
    FromJava.title("ex:a_page") shouldBe Optional.of("Example:A page")
    FromJava.title("a[b") shouldBe Optional.empty
  }
