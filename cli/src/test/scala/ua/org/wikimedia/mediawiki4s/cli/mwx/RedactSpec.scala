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

  it should "cut a long value to its first 60 characters and its length" in {
    val long = "a" * 100
    Redact.line(
      ApiRequest("parse", Vector("text" -> ParamValue.Single(long))),
      Facts.default
    ) shouldBe
      s"parse text=${"a" * 60}…(100 chars)"
  }

  "Redact.value" should "hide a secret by name or by the docs, whatever its length" in {
    Redact.value("lgpassword", "v4lue", Facts.default) shouldBe "<redacted>"
    Redact.value("csrftoken", "t" * 100, Facts.default) shouldBe "<redacted>"
    Redact.value("retype", "v4lue", Facts.default) shouldBe "<redacted>"
  }

  it should "keep a value of 80 characters whole and cut a longer one" in {
    Redact.value("text", "b" * 80, Facts.default) shouldBe "b" * 80
    Redact.value("text", "b" * 81, Facts.default) shouldBe s"${"b" * 60}…(81 chars)"
  }

  it should "count and cut a value by characters, never inside one" in {
    val clef = "\uD834\uDD1E" // one character outside the BMP, two UTF-16 units
    Redact.value("text", clef * 81, Facts.default) shouldBe s"${clef * 60}…(81 chars)"
    Redact.value("text", clef * 80, Facts.default) shouldBe clef * 80
  }

  "Redact.hiddenIn" should "hide a name the docs mark sensitive in the request's layout" in {
    // Every recorded sensitive parameter is also a secret by name, so a name the layout does not
    // own shows the rule's other half: it is shown.
    val hidden = Redact.hiddenIn(Some("login"), Vector("lgname" -> "ExampleBot"), Facts.default)
    hidden("lgpassword") shouldBe true
    hidden("lgname") shouldBe false
    Redact.hiddenIn(Some("no-such-action"), Vector.empty, Facts.default)("lgtoken") shouldBe true
    Redact.hiddenIn(None, Vector.empty, Facts.default)("title") shouldBe false
  }

  "Redact.pairs" should "split a query at & and each piece at its first =, nothing decoded" in {
    Redact.pairs("a=1&b&c=x%3Dy=z&&d=") shouldBe Vector(
      "a" -> Some("1"),
      "b" -> None,
      "c" -> Some("x%3Dy=z"),
      "" -> None,
      "d" -> Some("")
    )
    Redact.pairs("") shouldBe Vector("" -> None)
  }

  "Redact.query" should "hide the value of a secret by name, its percent-encoded name too" in {
    Redact.query("action=login&lgpassword=p4ss&lg%70assword=p4ss&&lgname=A") shouldBe
      "action=login&lgpassword=<redacted>&lg%70assword=<redacted>&&lgname=A"
  }

  it should "read the names after the query's start as a replay does, showing the rest as written" in {
    Redact.query("?retype=p4ss&action=query") shouldBe "?retype=<redacted>&action=query"
    Redact.query("  ?retype=p4ss ") shouldBe "  ?retype=<redacted> "
    Redact.query("https://example.org/w/api.php?retype=p4ss&action=query") shouldBe
      "https://example.org/w/api.php?retype=<redacted>&action=query"
    Redact.query("HTTPS://example.org/w/api.php?lgpassword=p4ss#top") shouldBe
      "HTTPS://example.org/w/api.php?lgpassword=<redacted>#top"
    Redact.query("action=query&a=b#retype=p4ss") shouldBe "action=query&a=b#retype=<redacted>"
    Redact.query("https://example.org/w/api.php") shouldBe "https://example.org/w/api.php"
  }

  "Redact.className" should "name a failure by its simple name, an anonymous class by its full name" in {
    Redact.className(IllegalStateException("x")) shouldBe "IllegalStateException"
    val anonymous = new RuntimeException("x") {}
    Redact.className(anonymous) shouldBe anonymous.getClass.getName
    Redact.className(anonymous) should not be empty
  }

  "Redact.json" should "hide every value under a secret key at any depth, keeping keys and order" in {
    val body = ujson.read(
      """{"z":1,"query":{"tokens":{"csrftoken":"t1+\\","logintoken":"t2"},"pages":[{"title":"A"}]},""" +
        """"list":[{"centralauthtoken":"t3","n":2}],"a":"keep"}"""
    )
    ujson.write(Redact.json(body)) shouldBe
      """{"z":1,"query":{"tokens":{"csrftoken":"<redacted>","logintoken":"<redacted>"},""" +
      """"pages":[{"title":"A"}]},"list":[{"centralauthtoken":"<redacted>","n":2}],"a":"keep"}"""
  }

  it should "show the value of tokentype alone, no other name ending in type" in {
    val body = ujson.read(
      """{"tokentype":"csrf","passwordtype":"plain","TokenType":"login","csrftoken":"t1"}"""
    )
    ujson.write(Redact.json(body)) shouldBe
      """{"tokentype":"csrf","passwordtype":"<redacted>","TokenType":"<redacted>",""" +
      """"csrftoken":"<redacted>"}"""
    ujson.write(Redact.json(ujson.read("""{"tokentype":{"value":"t1"}}"""))) shouldBe
      """{"tokentype":{"value":"<redacted>"}}"""
  }

  it should "show the description of an input under a secret key, and nothing else of it" in {
    val fields = ujson.read(
      """{"fields":{"password":{"type":"password","label":"Password","help":"Your password.",""" +
        """"optional":false,"sensitive":true,"skippable":false},"retype":{"type":"password",""" +
        """"label":"Again","value":"","help":{"text":"h1"}}},"logintoken":"t2"}"""
    )
    ujson.write(Redact.json(fields)) shouldBe
      """{"fields":{"password":{"type":"password","label":"Password","help":"Your password.",""" +
      """"optional":false,"sensitive":true,"skippable":false},"retype":{"type":"password",""" +
      """"label":"Again","value":"<redacted>","help":{"text":"<redacted>"}}},""" +
      """"logintoken":"<redacted>"}"""
  }

  /** Bodies whose secrets sit in an object under a secret key, each with its secret value. */
  private val nestedSecrets = Vector(
    """{"tokens":{"csrf":"abc"}}""" -> "abc",
    """{"passwords":{"ExampleUser":"x7Secret"}}""" -> "x7Secret",
    """{"token":{"value":"abc"}}""" -> "abc",
    """{"tokens":[{"type":"csrf","value":"abc"}]}""" -> "abc",
    """{"resetpassword":{"status":"success","passwords":{"ExampleUser":"T3mpPass"}}}""" ->
      "T3mpPass",
    """{"passwords":{"note":["n0te"]}}""" -> "n0te",
    // Under a secret key a description key is one of AuthManager's, exactly as it spells it: a
    // name a person chose (a user name) that looks like one is data.
    """{"passwords":{"Help":"T3mpHelp"}}""" -> "T3mpHelp",
    """{"passwords":{"Prototype":"T3mpProto"}}""" -> "T3mpProto",
    """{"resetpassword":{"passwords":{"Prototype":"T3mpReset"}}}""" -> "T3mpReset",
    """{"tokens":{"Type":"abcType"}}""" -> "abcType",
    """{"tokens":{"Archetype":"abcArch"}}""" -> "abcArch",
    // A secret name ending in `type` names a kind only when it holds a scalar.
    """{"passwordtype":{"value":"T3mpKind"}}""" -> "T3mpKind",
    // Outside an AuthManager field descriptor (a `type` of its field types and a `label`) no key
    // under a secret key is a description.
    """{"password":{"type":"x7Kind","value":"s3cr"}}""" -> "x7Kind",
    """{"password":{"type":"password","value":"s3cr"}}""" -> "s3cr",
    """{"password":{"type":"password","help":"s3crHelp"}}""" -> "s3crHelp",
    """{"password":{"type":"secret","label":"s3crLabel"}}""" -> "s3crLabel",
    """{"tokens":{"label":"s3crTok"}}""" -> "s3crTok",
    """{"passwordtype":"s3crKind"}""" -> "s3crKind",
    """{"TokenType":"s3crType"}""" -> "s3crType"
  )

  it should "show an AuthManager field descriptor under a secret key, in every format" in {
    val descriptor =
      """{"fields":{"password":{"type":"password","label":"Y0ur password","help":"H3lp text",""" +
        """"optional":false,"sensitive":true,"skippable":false,"value":"s3cr"}},""" +
        """"tokentype":"cs7rf"}"""
    val redacted = Redact.json(ujson.read(descriptor))
    Output.values.foreach { output =>
      val io = RecordingIo(terminal = false, width = 10000)
      Formats.write(output, Iterator(redacted), io) shouldBe 1
      val text = io.outText.mkString("\n")
      withClue(s"${output.name}: $text: ") {
        text should include("cs7rf")
        // A table and a CSV show the row's scalar columns alone; JSON the nested object too.
        if Set(Output.Json, Output.Jsonl)(output) then
          Vector("Y0ur password", "H3lp text").foreach(shown => text should include(shown))
        text should not include "s3cr"
      }
    }
  }

  it should "hide every scalar at any depth under a secret key, in every format" in {
    nestedSecrets.foreach { (text, secret) =>
      val redacted = Redact.json(ujson.read(text))
      Output.values.foreach { output =>
        val io = RecordingIo(terminal = false, width = 10000)
        Formats.write(output, Iterator(redacted), io) shouldBe 1
        withClue(s"$text as ${output.name}: ${io.outText.mkString(" / ")}: ") {
          io.outText.mkString("\n") should not include secret
        }
      }
      ujson.write(redacted) should include(ApiRequest.Redacted)
    }
  }

  it should "hide every scalar under a secret key: a string, a number, a boolean" in {
    val body = ujson.read(
      """{"csrftoken":"t1","logintoken":"t2","centralauthtoken":"t3","password":"p1",""" +
        """"retype":"p2","lgpassword":7,"edittoken":true,"tokens":"t4","watchtoken":null}"""
    )
    ujson.write(Redact.json(body)) shouldBe
      """{"csrftoken":"<redacted>","logintoken":"<redacted>","centralauthtoken":"<redacted>",""" +
      """"password":"<redacted>","retype":"<redacted>","lgpassword":"<redacted>",""" +
      """"edittoken":"<redacted>","tokens":"<redacted>","watchtoken":null}"""
  }

  it should "hide the scalars of a list under a secret key, at any depth" in {
    val body = ujson.read(
      """{"tokens":["t1",2,{"label":"t6","csrftoken":"t3","other":"t5"},["t4"]],""" +
        """"titles":["A"]}"""
    )
    ujson.write(Redact.json(body)) shouldBe
      """{"tokens":["<redacted>","<redacted>",{"label":"<redacted>","csrftoken":"<redacted>",""" +
      """"other":"<redacted>"},["<redacted>"]],"titles":["A"]}"""
  }
