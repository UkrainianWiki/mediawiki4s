package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.nio.charset.StandardCharsets.UTF_8

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class HttpQuestionSpec extends AnyFlatSpec with Matchers:

  "A form" should "give its parameters in their order, one given twice too" in:
    HttpQuestion.form("b=%D0%90+1&a=&c&b=2%2B") shouldBe
      Some(Vector("b" -> "А 1", "a" -> "", "c" -> "", "b" -> "2+"))
    HttpQuestion.form("") shouldBe Some(Vector.empty)

  it should "keep a percent sign that stands for itself, as PHP does" in:
    HttpQuestion.form("a=100%&b=%zz%4&c=%25%D0%90") shouldBe
      Some(Vector("a" -> "100%", "b" -> "%zz%4", "c" -> "%А"))

  it should "be read with letters that are not encoded" in:
    HttpQuestion.form("a=Київ|Львів") shouldBe Some(Vector("a" -> "Київ|Львів"))

  it should "not be read when it has more parameters than PHP takes" in:
    HttpQuestion.form(Vector.fill(1000)("a").mkString("&")).map(_.size) shouldBe Some(1000)
    HttpQuestion.form(Vector.fill(1001)("a").mkString("&")) shouldBe None
    val part = "--x\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\nb\r\n"
    several("x", part * 1000 + "--x--").map(_.size) shouldBe Some(1000)
    several("x", part * 1001 + "--x--") shouldBe None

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

  it should "leave out files, which are no parameters" in:
    val file =
      "--x\r\nContent-Disposition: form-data; name=\"text\"; filename=\"a.txt\"\r\n\r\nb\r\n"
    several(
      "x",
      file + "--x\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\nc\r\n--x--"
    ) shouldBe
      Some(Vector("a" -> "c"))

  "A body" should "not be read when it is of another type" in:
    HttpQuestion.body("application/json", "{}".getBytes(UTF_8)) shouldBe None
