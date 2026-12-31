package ua.org.wikimedia.caller

import java.util.{List as JavaList, Optional}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** What a program in Java gets that sees only the public face. */
class FromJavaSpec extends AnyFlatSpec with Matchers:

  "a program in Java" should "name pages" in {
    FromJava.title("ex:a_page") shouldBe Optional.of("Example:A page")
    FromJava.title("a[b") shouldBe Optional.empty
  }

  it should "tell the kinds of nodes apart" in {
    FromJava.kinds("a<!--b-->{{c|{{{d}}}}}<ref/>[[e]]\n== f ==\n<noinclude>") shouldBe JavaList.of(
      "text a",
      "comment",
      "call of 1",
      "text c",
      "parameter",
      "text d",
      "tag ref",
      "link to e",
      "text e",
      "text \n",
      "heading 2",
      "text == f ==",
      "text \n",
      "ignored"
    )
  }

  it should "change a page" in {
    FromJava.dated("{{card|year = 1650}} {{Card}}", "1651") shouldBe
      "{{card|year = 1651}} {{Card|year=1651}}"
  }
