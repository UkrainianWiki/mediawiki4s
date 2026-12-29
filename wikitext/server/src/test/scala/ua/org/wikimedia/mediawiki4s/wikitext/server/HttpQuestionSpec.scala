package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.nio.charset.StandardCharsets.UTF_8

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class HttpQuestionSpec extends AnyFlatSpec with Matchers:

  "A form" should "give its parameters in their order, one given twice too" in:
    HttpQuestion.form("b=%D0%90+1&a=&c&b=2%2B") shouldBe
      Some(Vector("b" -> "А 1", "a" -> "", "c" -> "", "b" -> "2+"))
    HttpQuestion.form("") shouldBe Some(Vector.empty)
    HttpQuestion.form("a=%zz") shouldBe None

  private def several(boundary: String, text: String) =
    HttpQuestion.body(s"multipart/form-data; boundary=$boundary", text.getBytes(UTF_8))

  "A form of several parts" should "give the text of each" in:
    val text = Vector(
      "--x",
      "Content-Disposition: form-data; name=\"text\"",
      "Content-Type: text/plain; charset=utf-8",
      "",
      "Привіт\r\n-- x is no end",
      "--x",
      "content-disposition: form-data; name=\"title\"",
      "",
      "",
      "--x--",
      ""
    ).mkString("\r\n")
    val read = Some(Vector("text" -> "Привіт\r\n-- x is no end", "title" -> ""))
    several("x", text) shouldBe read
    several("\"x\"", text) shouldBe read

  it should "not be read when it is cut or has a part without a name" in:
    several("x", "--x\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\nb") shouldBe None
    several("x", "--x\r\nContent-Type: text/plain\r\n\r\nb\r\n--x--") shouldBe None
    several("x", "") shouldBe None

  "A body" should "not be read when it is of another type" in:
    HttpQuestion.body("application/json", "{}".getBytes(UTF_8)) shouldBe None
