package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.FilePart
import ua.org.wikimedia.mediawiki4s.api.ParamValue

class RedactSpec extends AnyFlatSpec with Matchers:

  "Redact.line" should "show a request in order, its secrets, files and filled token hidden" in {
    val request = ApiRequest(
      "upload",
      Vector(
        "filename" -> ParamValue.Single("Example.png"),
        "ignorewarnings" -> ParamValue.Flag,
        "comment" -> ParamValue.Single("from the environment"),
        "lgpassword" -> ParamValue.Single("v4lue")
      ),
      Vector(FilePart("file", "Example.png", "image/png", Array.fill(3)(0))),
      post = true,
      write = true,
      token = Some("csrf")
    )
    Redact.line(request, Facts.default, Set("comment")) shouldBe
      "upload filename=Example.png ignorewarnings comment=<redacted> lgpassword=<redacted> " +
      "file=(3 bytes) token=<redacted>"
  }

  it should "show no token beside one the request already holds, and none without a type" in {
    val withToken =
      ApiRequest("edit", Vector("token" -> ParamValue.Single("t0ken")), token = Some("csrf"))
    Redact.line(withToken, Facts.default) shouldBe "edit token=<redacted>"
    Redact.line(ApiRequest("query"), Facts.default) shouldBe "query"
  }
