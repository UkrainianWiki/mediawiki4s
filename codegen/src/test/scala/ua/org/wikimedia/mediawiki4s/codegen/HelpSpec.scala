package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class HelpSpec extends AnyFlatSpec with Matchers:

  /** The module objects of one help pass, recorded from the container (`help/{format}.json`). */
  private def pass(format: String): Vector[ujson.Value] =
    val file = Path.of(getClass.getResource(s"/help/$format.json").toURI)
    ujson.read(Files.readString(file, StandardCharsets.UTF_8))("paraminfo")("modules").arr.toVector

  private val raws = pass("raw")
  private val wikitexts = pass("wikitext")

  private def find(modules: Vector[ujson.Value], path: String): ujson.Value =
    ujson.copy(modules.find(_("path").str == path).get)

  /** The two recorded replies of one path, copies that a test may change. */
  private def replyOf(path: String): HelpReply =
    HelpReply(find(raws, path), find(wikitexts, path))

  /** The help of a reply read against its own raw module object, so that every value of its type
    * lists may keep its text.
    */
  private def fromRaw(reply: HelpReply): (ModuleHelp, Vector[String]) =
    Help.fromReply(reply, reply.raw)

  private def parameter(module: ujson.Value, name: String): ujson.Value =
    module("parameters").arr.find(_("name").str == name).get

  /** The reply of `query+categorymembers` under another path, with `edit` applied to it. */
  private def changed(path: String)(edit: HelpReply => Unit): HelpReply =
    val reply = replyOf("query+categorymembers")
    reply.raw("path") = path
    reply.wikitext("path") = path
    edit(reply)
    reply

  /** A reply whose wikitext description of `param` has a stray line at the start of its value
    * block, so that no paragraph after the plain text starts with a value's line.
    */
  private def replyWithBlankLineIn(path: String, param: String): HelpReply =
    changed(path) { reply =>
      val text = parameter(reply.wikitext, param)
      text("description") = text("description").str.replaceFirst("\n\n;", "\n\nA stray line.\n;")
    }

  "fromReply" should "pair each value of cmprop with its own text" in {
    val (help, unpaired) = fromRaw(replyOf("query+categorymembers"))
    val prop = help.parameters.toMap.apply("prop")
    prop.values.map((value, _) => value) shouldBe
      Vector("ids", "sortkey", "sortkeyprefix", "timestamp", "title", "type")
    prop.values.toMap.apply("ids").messages.map(_.key) shouldBe
      Vector("apihelp-query+categorymembers-paramvalue-prop-ids")
    prop.values.toMap.apply("ids").text shouldBe "Adds the page ID."
    prop.description.get.text shouldBe "Which pieces of information to include:"
    prop.description.get.text should not include "paramvalue"
    prop.description.get.messages.map(_.key) shouldBe
      Vector("apihelp-query+categorymembers-param-prop")
    unpaired shouldBe empty
  }

  it should "keep the whole text and give no value text when the parts do not pair" in {
    val (help, unpaired) = fromRaw(replyWithBlankLineIn("query+samples", "prop"))
    help.parameters.toMap.apply("prop").values shouldBe empty
    help.parameters.toMap.apply("prop").description.get.text should include("\n\n")
    help.parameters.toMap.apply("prop").description.get.messages should have size 7
    unpaired shouldBe Vector("query+samples:prop")
  }

  it should "keep the whole text when a line of the value block is not a value's line" in {
    val reply = changed("query+samples") { reply =>
      val text = parameter(reply.wikitext, "prop")
      text("description") = text("description").str + "\nOne more line."
    }
    val (help, unpaired) = fromRaw(reply)
    help.parameters.toMap.apply("prop").values shouldBe empty
    help.parameters.toMap.apply("prop").description.get.text should endWith("One more line.")
    unpaired shouldBe Vector("query+samples:prop")
  }

  it should "keep the whole text when the value names differ from the raw ones" in {
    val reply = changed("query+samples") { reply =>
      val text = parameter(reply.wikitext, "prop")
      text("description") = text("description").str.replace(">ids</span>", ">id</span>")
    }
    val (help, unpaired) = fromRaw(reply)
    help.parameters.toMap.apply("prop").values shouldBe empty
    unpaired shouldBe Vector("query+samples:prop")
  }

  it should "keep the whole text when a value is not in the parameter's type" in {
    val reply = changed("query+samples") { reply =>
      parameter(reply.raw, "prop")("type") = ujson.Arr("ids", "title")
    }
    val (help, unpaired) = fromRaw(reply)
    help.parameters.toMap.apply("prop").values shouldBe empty
    unpaired shouldBe Vector("query+samples:prop")
  }

  it should "pair a plain parameter's one message with its whole text, whatever its paragraphs" in {
    val (help, unpaired) = fromRaw(replyOf("edit"))
    unpaired shouldBe empty
    val summary = help.parameters.toMap.apply("summary").description.get
    summary.text should startWith("Edit summary.\n\n")
    summary.messages.map(_.key) shouldBe Vector("apihelp-edit-param-summary")
  }

  it should "list a plain parameter of two messages whose text has three paragraphs" in {
    val reply = changed("query+samples") { reply =>
      val raw = parameter(reply.raw, "title")
      raw("description") = ujson.Arr(raw("description")(0), raw("description")(0))
      parameter(reply.wikitext, "title")("description") = "One.\n\nTwo.\n\nThree."
    }
    val (help, unpaired) = fromRaw(reply)
    help.parameters.toMap.apply("title").description.get.text shouldBe "One.\n\nTwo.\n\nThree."
    unpaired shouldBe Vector("query+samples:title")
  }

  it should "pair a module description of one message, whatever its paragraphs" in {
    val reply = changed("query+samples") { reply =>
      reply.raw("description") = ujson.Arr(reply.raw("description")(0))
      reply.wikitext("description") = "One.\n\nTwo."
    }
    val (help, unpaired) = fromRaw(reply)
    help.description.get.text shouldBe "One.\n\nTwo."
    help.description.get.messages should have size 1
    unpaired shouldBe empty
  }

  it should "pair an info item of one message, whatever its paragraphs" in {
    val reply = replyOf("query+revisions")
    parameter(reply.wikitext, "limit")("info")(0)("text") = "One.\n\nTwo."
    val (help, unpaired) = fromRaw(reply)
    help.parameters.toMap.apply("limit").info.map((_, entry) => entry.text) shouldBe
      Vector("One.\n\nTwo.")
    unpaired shouldBe empty
  }

  /** `query+samples` with `insert` put into the wikitext of `prop` right after `after`. */
  private def withPropText(after: String, insert: String): HelpReply =
    changed("query+samples") { reply =>
      val text = parameter(reply.wikitext, "prop")
      val description = text("description").str
      description should include(after)
      text("description") = description.replace(after, after + insert)
    }

  it should "pair a value's text that runs over several paragraphs, keeping them" in {
    val reply = withPropText("(hexadecimal string).", "\n\nMore on the sort key.\n")
    val (help, unpaired) = fromRaw(reply)
    val prop = help.parameters.toMap.apply("prop")
    prop.values.toMap.apply("sortkey").text shouldBe
      "Adds the sortkey used for sorting in the category (hexadecimal string).\n\n" +
      "More on the sort key."
    prop.values.toMap.apply("sortkeyprefix").text should startWith("Adds the sortkey prefix")
    prop.values.map((value, _) => value) shouldBe
      Vector("ids", "sortkey", "sortkeyprefix", "timestamp", "title", "type")
    prop.description.get.text shouldBe "Which pieces of information to include:"
    unpaired shouldBe empty
  }

  it should "pair a value's text whose last paragraph ends the block" in {
    val reply = changed("query+samples") { reply =>
      val text = parameter(reply.wikitext, "prop")
      text("description") = text("description").str + "\n\nThe last value's second paragraph."
    }
    val (help, unpaired) = fromRaw(reply)
    val prop = help.parameters.toMap.apply("prop")
    val continued = prop.values.map((_, entry) => entry.text).filter(_.contains("\n\n"))
    continued should have size 1
    continued.foreach(_ should endWith(".\n\nThe last value's second paragraph."))
    unpaired shouldBe empty
  }

  it should "pair one plain message whose text runs over paragraphs before the value block" in {
    // expandtemplates' prop: the plain message's own note is a second paragraph before the values.
    val reply = withPropText(
      "Which pieces of information to include:",
      "\n\nNote that if no values are selected, some are."
    )
    val (help, unpaired) = fromRaw(reply)
    val prop = help.parameters.toMap.apply("prop")
    prop.description.get.text shouldBe
      "Which pieces of information to include:\n\nNote that if no values are selected, some are."
    prop.description.get.messages.map(_.key) shouldBe
      Vector("apihelp-query+categorymembers-param-prop")
    prop.values.toMap.apply("ids").text shouldBe "Adds the page ID."
    prop.values should have size 6
    unpaired shouldBe empty
  }

  /** `query+samples` whose `prop` has a second plain message, `second` its wikitext. */
  private def withTwoPlainMessages(second: String): HelpReply =
    changed("query+samples") { reply =>
      val raw = parameter(reply.raw, "prop")
      raw("description").arr.insert(1, raw("description")(0))
      val text = parameter(reply.wikitext, "prop")
      val description = text("description").str
      val plainEnd = description.indexOf("\n\n")
      text("description") =
        description.take(plainEnd) + "\n\n" + second + description.drop(plainEnd)
    }

  it should "pair two plain messages in as many paragraphs before the value block" in {
    val (help, unpaired) = fromRaw(withTwoPlainMessages("The second message."))
    val prop = help.parameters.toMap.apply("prop")
    prop.description.get.text should endWith(":\n\nThe second message.")
    prop.description.get.messages should have size 2
    prop.values should have size 6
    unpaired shouldBe empty
  }

  it should "keep the whole text when the plain paragraphs are one short of the plain messages" in {
    // Two plain messages, one plain paragraph: the count takes the first value paragraph as the
    // second message's text, and the names of the rest of the block miss its value.
    val reply = changed("query+samples") { reply =>
      val raw = parameter(reply.raw, "prop")
      raw("description").arr.insert(1, raw("description")(0))
      val text = parameter(reply.wikitext, "prop")
      val description = text("description").str
      description should include("Adds the page ID.\n;")
      text("description") = description.replace("Adds the page ID.\n;", "Adds the page ID.\n\n;")
    }
    val (help, unpaired) = fromRaw(reply)
    help.parameters.toMap.apply("prop").values shouldBe empty
    help.parameters.toMap.apply("prop").description.get.text should include("Adds the page ID.")
    unpaired shouldBe Vector("query+samples:prop")
  }

  it should "keep the whole text when two plain messages have a paragraph more" in {
    val reply = withTwoPlainMessages("The second message.\n\nA stray paragraph.")
    val (help, unpaired) = fromRaw(reply)
    help.parameters.toMap.apply("prop").values shouldBe empty
    help.parameters.toMap.apply("prop").description.get.text should include("A stray paragraph.")
    unpaired shouldBe Vector("query+samples:prop")
  }

  it should "keep the whole text when a continuation paragraph holds a value's line" in {
    val reply = withPropText(
      "(hexadecimal string).",
      "\n\nMore on the sort key.\n;<span dir=\"ltr\" lang=\"en\">other</span>:Other.\n"
    )
    val (_, unpaired) = fromRaw(reply)
    unpaired shouldBe Vector("query+samples:prop")
  }

  it should "keep the whole text when a plain message follows the value messages" in {
    // opensearch's redirects: the paragraph after the block is a plain message's, not a value's.
    val reply = changed("query+samples") { reply =>
      val raw = parameter(reply.raw, "prop")
      raw("description").arr += ujson.Obj(
        "key" -> "apihelp-example-append",
        "params" -> ujson.Arr()
      )
      val text = parameter(reply.wikitext, "prop")
      text("description") = text("description").str + "\n\nFor historical reasons, more."
    }
    val (help, unpaired) = fromRaw(reply)
    help.parameters.toMap.apply("prop").values shouldBe empty
    unpaired shouldBe Vector("query+samples:prop")
  }

  /** A reply of `query+imageinfo` reduced from the 1.47 recording: four values of `prop`, the text
    * of `extmetadata` with the note of its own second paragraph.
    */
  private val imageInfoReply: HelpReply =
    val values = Vector("timestamp", "extmetadata", "archivename", "bitdepth")
    val params = ujson.Arr("ii", "prop", "imageinfo", "query+imageinfo")
    def line(value: String, text: String) = s";<span dir=\"ltr\" lang=\"en\">$value</span>:$text"
    val hidden = "If the file has been revision deleted, a <samp>filehidden</samp> property will " +
      "be returned."
    val raw = ujson.Obj(
      "path" -> "query+imageinfo",
      "parameters" -> ujson.Arr(
        ujson.Obj(
          "name" -> "prop",
          "type" -> ujson.Arr.from(values :+ "url"),
          "description" -> ujson.Arr.from(
            ujson.Obj("key" -> "apihelp-query+imageinfo-param-prop", "params" -> params) +:
              values.map(v =>
                ujson.Obj(
                  "key" -> s"apihelp-query+imageinfo-paramvalue-prop-$v",
                  "params" -> ujson.Arr.from(params.value :+ ujson.Str(v)),
                  "forvalue" -> v
                )
              )
          )
        )
      )
    )
    val text = Vector(
      "Which file information to get:",
      line("timestamp", "Adds timestamp for the uploaded version.") + "\n" +
        line(
          "extmetadata",
          "Lists formatted metadata combined from multiple sources. Results are HTML " +
            s"formatted. $hidden"
        ),
      "<strong>Note:</strong> This is an expensive property to request, and should be avoided " +
        "unless you need it. When using it, you should request only a few results at a time to " +
        "avoid too much load.",
      line(
        "archivename",
        s"Adds the filename of the archive version for non-latest versions. $hidden"
      ) + "\n" + line("bitdepth", s"Adds the bit depth of the version. $hidden")
    ).mkString("\n\n")
    val wikitext = ujson.Obj(
      "path" -> "query+imageinfo",
      "parameters" -> ujson.Arr(ujson.Obj("name" -> "prop", "description" -> text))
    )
    HelpReply(raw, wikitext)

  it should "pair the values of iiprop as MediaWiki 1.47 writes them, extmetadata's note kept" in {
    val (help, unpaired) = fromRaw(imageInfoReply)
    val prop = help.parameters.toMap.apply("prop")
    prop.values.map((value, _) => value) shouldBe
      Vector("timestamp", "extmetadata", "archivename", "bitdepth")
    val extmetadata = prop.values.toMap.apply("extmetadata")
    extmetadata.text should startWith("Lists formatted metadata combined from multiple sources.")
    extmetadata.text should include("will be returned.\n\n<strong>Note:</strong> This is an")
    extmetadata.text should endWith("avoid too much load.")
    extmetadata.messages.map(_.key) shouldBe
      Vector("apihelp-query+imageinfo-paramvalue-prop-extmetadata")
    prop.values.toMap.apply("archivename").text should startWith("Adds the filename")
    prop.values.toMap.apply("timestamp").text shouldBe "Adds timestamp for the uploaded version."
    prop.description.get.text shouldBe "Which file information to get:"
    unpaired shouldBe empty
  }

  it should "list the module when its description does not pair" in {
    val reply = changed("query+samples") { reply =>
      reply.wikitext("description") = "One.\n\nTwo.\n\nThree."
    }
    val (help, unpaired) = fromRaw(reply)
    help.description.get.text shouldBe "One.\n\nTwo.\n\nThree."
    help.description.get.messages should have size 2
    unpaired shouldBe Vector("query+samples")
  }

  it should "pair the values of rvprop and rvdir in the order of their type lists" in {
    val (help, unpaired) = fromRaw(replyOf("query+revisions"))
    val prop = help.parameters.toMap.apply("prop")
    prop.values.map((value, _) => value) shouldBe Vector(
      "comment",
      "content",
      "contentmodel",
      "flags",
      "ids",
      "parsedcomment",
      "roles",
      "sha1",
      "size",
      "slotsha1",
      "slotsize",
      "tags",
      "timestamp",
      "user",
      "userid",
      "parsetree"
    )
    prop.values.toMap.apply("parsetree").text should startWith(
      "<span class=\"apihelp-deprecated\">"
    )
    help.parameters.toMap.apply("dir").values.map((value, _) => value) shouldBe Vector(
      "newer",
      "older"
    )
    unpaired shouldBe empty
  }

  it should "keep a parameter's info texts with their messages" in {
    val (help, _) = fromRaw(replyOf("query+revisions"))
    val info = help.parameters.toMap.apply("limit").info
    info.map((name, _) => name) shouldBe Vector("singlepageonly")
    info.map((_, entry) => entry.text) shouldBe
      Vector("May only be used with a single page (mode #2).")
    info.flatMap((_, entry) => entry.messages).map(_.key) shouldBe
      Vector("apihelp-query+revisions-paraminfo-singlepageonly")
  }

  it should "refuse replies whose info items have other names, naming the parameter" in {
    val reply = replyOf("query+revisions")
    parameter(reply.wikitext, "limit")("info")(0)("name") = "other"
    val message = intercept[IllegalArgumentException](fromRaw(reply)).getMessage
    message should (include("\"limit\"") and include("info") and include("singlepageonly") and
      include("other"))
  }

  it should "refuse an info item without a name, naming the help file and the item" in {
    for side <- Vector("raw", "wikitext") do
      val reply = replyOf("query+revisions")
      val module = if side == "raw" then reply.raw else reply.wikitext
      parameter(module, "limit")("info")(0).obj.remove("name"): Unit
      val message = intercept[IllegalArgumentException](fromRaw(reply)).getMessage
      withClue(side) {
        message should (include("help/query+revisions.json") and include("\"limit\"") and
          include(s"info item 0 of the $side reply") and include("no name"))
      }
  }

  it should "give the parameters, templated ones included, in the module's order" in {
    val (help, _) = fromRaw(replyOf("query+revisions"))
    help.parameters.map((name, _) => name) shouldBe
      Vector(
        "prop",
        "slots",
        "limit",
        "expandtemplates",
        "generatexml",
        "parse",
        "section",
        "diffto",
        "difftotext",
        "difftotextpst",
        "contentformat",
        "startid",
        "endid",
        "start",
        "end",
        "dir",
        "user",
        "excludeuser",
        "tag",
        "continue",
        "contentformat-{slot}"
      )
  }

  it should "keep examples, help URLs and the licence" in {
    val (help, _) = fromRaw(replyOf("edit"))
    help.examples should not be empty
    help.examples.foreach(_.query should startWith("action=edit"))
    help.examples.foreach(_.description.messages should have size 1)
    help.licenseTag shouldBe Some("GPL-2.0-or-later")
    help.helpUrls should not be empty
    help.description.get.messages.map(_.key) shouldBe
      Vector("apihelp-edit-summary", "apihelp-edit-extended-description")
  }

  it should "list the module when its examples do not pair, keeping their text" in {
    val reply = changed("query+samples") { reply =>
      reply.raw("examples").arr.remove(0): Unit
    }
    val (help, unpaired) = fromRaw(reply)
    help.examples.map(_.description.text) should have size 2
    help.examples.flatMap(_.description.messages).map(_.key) shouldBe
      Vector("apihelp-query+categorymembers-example-generator")
    unpaired shouldBe Vector("query+samples")
  }

  it should "keep every raw message of examples in another order, each with its own query" in {
    val reply = changed("query+samples") { reply =>
      val reversed = reply.raw("examples").arr.reverse
      reply.raw("examples") = ujson.Arr.from(reversed)
    }
    val (help, unpaired) = fromRaw(reply)
    help.examples.map(e => e.query -> e.description.messages.map(_.key)) shouldBe Vector(
      "action=query&list=categorymembers&cmtitle=Category:Physics" ->
        Vector("apihelp-query+categorymembers-example-simple"),
      "action=query&generator=categorymembers&gcmtitle=Category:Physics&prop=info" ->
        Vector("apihelp-query+categorymembers-example-generator")
    )
    help.examples.head.description.text should startWith("Get first 10 pages")
    unpaired shouldBe Vector("query+samples")
  }

  "fromReply with the module as written" should "keep no value text for a string parameter" in {
    val reply = replyOf("query+categorymembers")
    val written = ujson.copy(reply.raw)
    parameter(written, "prop")("type") = "string"
    val (help, unpaired) = Help.fromReply(reply, written)
    val prop = help.parameters.toMap.apply("prop")
    prop.values shouldBe empty
    prop.description.map(_.text) shouldBe Some("Which pieces of information to include:")
    unpaired shouldBe empty
  }

  it should "keep only the values the written type lists" in {
    val reply = replyOf("query+categorymembers")
    val written = ujson.copy(reply.raw)
    parameter(written, "prop")("type") = ujson.Arr("ids", "title")
    val (help, _) = Help.fromReply(reply, written)
    help.parameters.toMap.apply("prop").values.map((value, _) => value) shouldBe
      Vector("ids", "title")
  }

  it should "keep neither text nor value messages of a string parameter that does not pair" in {
    val reply = replyWithBlankLineIn("query+samples", "prop")
    val written = ujson.copy(reply.raw)
    parameter(written, "prop")("type") = "string"
    val (help, unpaired) = Help.fromReply(reply, written)
    val prop = help.parameters.toMap.apply("prop")
    prop.values shouldBe empty
    prop.description.map(_.text) shouldBe Some("")
    prop.description.toVector.flatMap(_.messages).map(_.key) shouldBe
      Vector("apihelp-query+categorymembers-param-prop")
    unpaired shouldBe Vector("query+samples:prop")
  }

  it should "refuse two replies of different modules" in {
    val reply = HelpReply(find(raws, "edit"), find(wikitexts, "query+revisions"))
    intercept[IllegalArgumentException](fromRaw(reply)).getMessage should include("edit")
  }

  "toJson and fromJson" should "round-trip" in {
    val (help, _) = fromRaw(replyOf("query+revisions"))
    Help.fromJson(Help.toJson(help)) shouldBe help
    Help.fromJson(ujson.read(Snapshot.render(Help.toJson(help)))) shouldBe help
  }

  "toJson" should "write the stored layout" in {
    val (help, _) = fromRaw(replyOf("query+categorymembers"))
    val json = Help.toJson(help)
    json.value.keys.toVector.sorted shouldBe Vector(
      "description",
      "examples",
      "helpurls",
      "licenselink",
      "licensetag",
      "parameters",
      "path"
    )
    val prop = json("parameters").arr.find(_("name").str == "prop").get
    prop("values")(0)("value").str shouldBe "ids"
    prop("values")(0)("text")("text").str shouldBe "Adds the page ID."
    prop("description")("messages")(0)("key").str shouldBe
      "apihelp-query+categorymembers-param-prop"
  }

  private val filterConfig = SetConfig(
    name = "core",
    source = "stock-container",
    mediawiki = None,
    moduleSources = Vector("MediaWiki"),
    pkg = "example.generated",
    output = "out/main",
    testOutput = "out/test",
    registry = "ModuleRegistry"
  )

  private def moduleOf(path: String, prefix: String, params: (String, String)*): ujson.Obj =
    ujson.Obj(
      "path" -> path,
      "prefix" -> prefix,
      "parameters" -> ujson.Arr.from(
        params.map((name, kind) => ujson.Obj("name" -> name, "type" -> kind, "multi" -> true))
      )
    )

  private val usersModule = moduleOf("query+users", "us", "users" -> "user", "prop" -> "string")

  private def helpWithExamples(path: String, licence: String, queries: String*): ModuleHelp =
    ModuleHelp(
      path = path,
      licenseTag = Some(licence),
      licenseLink = Some("//example.org/License"),
      helpUrls = Vector("https://example.org/help"),
      description = Some(HelpEntry("Text.", Vector.empty)),
      examples = queries.toVector.map(q => HelpExample(q, HelpEntry("Does it.", Vector.empty))),
      parameters = Vector.empty
    )

  private def usersHelp(queries: String*): ModuleHelp =
    helpWithExamples("query+users", "GPL-2.0-or-later", queries*)

  "HelpFilter" should "drop an example that names an account outside the placeholders" in {
    val (kept, dropped) = HelpFilter(
      usersModule,
      usersHelp(
        "action=query&list=users&ususers=Example",
        "action=query&list=users&ususers=Example|SomeRealName"
      ),
      filterConfig
    )
    kept.examples.map(_.query) shouldBe Vector("action=query&list=users&ususers=Example")
    dropped shouldBe Vector("query+users#1")
  }

  it should "keep a documentation address and an article title" in {
    val queries = Vector(
      "action=query&list=users&ususers=192.0.2.1",
      "action=query&list=users&ususers=2001:db8::1|198.51.100.0/24",
      "action=query&titles=Albert_Einstein&list=users&ususers=Alice"
    )
    val (kept, dropped) = HelpFilter(usersModule, usersHelp(queries*), filterConfig)
    kept.examples.map(_.query) shouldBe queries
    dropped shouldBe empty
  }

  it should "drop an address outside the documentation ranges" in {
    val queries = Vector("ususers=192.0.3.1", "ususers=2001:db9::1", "ususers=203.0.113.9")
    val (kept, dropped) = HelpFilter(usersModule, usersHelp(queries*), filterConfig)
    kept.examples.map(_.query) shouldBe Vector("ususers=203.0.113.9")
    dropped shouldBe Vector("query+users#0", "query+users#1")
  }

  "isDocumentationAddress" should "take a range only when it lies inside a documentation block" in {
    val inside = Vector(
      "192.0.2.0/24",
      "198.51.100.128/25",
      "203.0.113.7/32",
      "192.0.2.1",
      "2001:db8::/32",
      "2001:db8:1::/48",
      "2001:db8::1/128",
      "2001:db8::1"
    )
    val outside = Vector(
      "192.0.2.0/8",
      "198.51.100.0/23",
      "192.0.2.0/0",
      "192.0.2.0/33",
      "2001:db8::/16",
      "2001:db8::/31",
      "2001:db8::/129",
      "192.0.3.0/24",
      "2001:db9::/32"
    )
    inside.foreach(a => withClue(a)(HelpFilter.isDocumentationAddress(a) shouldBe true))
    outside.foreach(a => withClue(a)(HelpFilter.isDocumentationAddress(a) shouldBe false))
  }

  "HelpFilter" should "read percent encoding, plus and the unit separator of a multi value" in {
    val queries = Vector(
      "ususers=Example%7CSome%20Name",
      "ususers=Bob&ususers=Some+Name",
      "ususers=%1FAlice%1FWikiSysop",
      "ususers=%1FAlice%1FZed",
      "ususers=%ZZ"
    )
    val (kept, dropped) = HelpFilter(usersModule, usersHelp(queries*), filterConfig)
    kept.examples.map(_.query) shouldBe Vector("ususers=%1FAlice%1FWikiSysop")
    dropped shouldBe Vector("query+users#0", "query+users#1", "query+users#3", "query+users#4")
  }

  it should "not check a parameter that is not a user of this module" in {
    val (kept, dropped) =
      HelpFilter(usersModule, usersHelp("ususers=Example&usprop=SomeRealName"), filterConfig)
    kept.examples should have size 1
    dropped shouldBe empty
  }

  it should "drop a listed example" in {
    val (kept, dropped) = HelpFilter(
      usersModule,
      usersHelp("ususers=Example", "ususers=Alice"),
      filterConfig.copy(excludedExamples = Vector("query+users#0", "query+other#1"))
    )
    kept.examples.map(_.query) shouldBe Vector("ususers=Alice")
    dropped shouldBe Vector("query+users#0")
  }

  it should "drop value text of an enumsAsString parameter" in {
    val reply = replyOf("query+categorymembers")
    val written = ujson.copy(reply.raw)
    parameter(written, "prop")("type") = "string"
    val (help, _) = Help.fromReply(reply, written)
    val (kept, dropped) =
      HelpFilter(written.obj, help, filterConfig.copy(enumsAsString = Vector("prop")))
    kept.parameters.toMap.apply("prop").values shouldBe empty
    kept.parameters.toMap.apply("prop").description should not be empty
    dropped shouldBe empty
  }

  it should "keep only the URLs of a module under an incompatible or missing licence" in {
    val module = moduleOf("query+x", "x")
    val (kept, dropped) =
      HelpFilter(module, helpWithExamples("query+x", "CC-BY-SA-4.0", "a=b"), filterConfig)
    kept.description shouldBe None
    kept.examples shouldBe empty
    kept.parameters shouldBe empty
    kept.helpUrls shouldBe Vector("https://example.org/help")
    kept.licenseTag shouldBe Some("CC-BY-SA-4.0")
    kept.licenseLink shouldBe Some("//example.org/License")
    dropped shouldBe Vector("query+x#licence")
    val none = helpWithExamples("query+x", "x").copy(licenseTag = None)
    val (_, droppedWithout) = HelpFilter(module, none, filterConfig)
    droppedWithout shouldBe Vector("query+x#licence")
  }

  it should "accept every compatible licence" in {
    HelpFilter.CompatibleLicences.foreach { tag =>
      val (kept, dropped) =
        HelpFilter(usersModule, helpWithExamples("query+users", tag), filterConfig)
      kept.description should not be empty
      dropped shouldBe empty
    }
  }

  "compatibleLicence" should "read compound SPDX expressions" in {
    val compatible = Vector(
      "MIT",
      "GPL-2.0-or-later OR CC-BY-SA-4.0",
      "CC-BY-SA-4.0 OR MIT",
      "MIT AND Apache-2.0",
      "(MIT OR CC-BY-SA-4.0) AND GPL-2.0-or-later",
      "GPL-2.0-or-later WITH Classpath-exception-2.0",
      "Apache-2.0 WITH LLVM-exception OR CC-BY-SA-4.0",
      "MIT AND (Apache-2.0 OR CC-BY-NC-4.0)",
      " ( MIT ) ",
      "DocumentRef-spdx-doc:LicenseRef-example OR MIT",
      "GPL-2.0+ OR MIT"
    )
    val incompatible = Vector(
      "CC-BY-SA-4.0",
      "MIT AND CC-BY-SA-4.0",
      "CC-BY-SA-4.0 OR CC-BY-NC-4.0",
      "(MIT OR CC-BY-SA-4.0) AND CC-BY-NC-4.0",
      "CC-BY-SA-4.0 WITH Classpath-exception-2.0",
      "MIT WITH",
      "MIT OR",
      "(MIT",
      "MIT)",
      "MIT MIT",
      "WITH MIT",
      "MIT AND AND Apache-2.0",
      "(MIT OR CC-BY-SA-4.0) WITH LLVM-exception",
      "MIT OR !",
      "MIT WITH !",
      "M!T OR MIT",
      "MIT OR :LicenseRef-x",
      "",
      "()"
    )
    compatible.foreach(t => withClue(t)(HelpFilter.compatibleLicence(t) shouldBe true))
    incompatible.foreach(t => withClue(t)(HelpFilter.compatibleLicence(t) shouldBe false))
  }

  it should "keep the text of a module under a compound compatible licence" in {
    val (kept, dropped) = HelpFilter(
      usersModule,
      helpWithExamples("query+users", "MIT OR CC-BY-SA-4.0"),
      filterConfig
    )
    kept.description should not be empty
    dropped shouldBe empty
  }

  private val optionsModule = moduleOf("options", "", "optionname" -> "string")

  private def optionsHelp(queries: String*): ModuleHelp =
    helpWithExamples("options", "GPL-2.0-or-later", queries*)

  it should "drop an example whose query names an account through a user page" in {
    val named = Vector(
      "action=options&optionname=nickname&optionvalue=[[User:SomeRealName|Some]]",
      "optionvalue=[[User_talk:SomeRealName]]",
      "optionvalue=User%20talk%3ASomeRealName",
      "optionvalue=user+talk:Some+Real+Name",
      "optionvalue=Special:Contributions/SomeRealName",
      "optionvalue=special:emailuser/SomeRealName",
      "optionvalue=USER:SomeRealName#top",
      "optionvalue=%5B%5BUser%3ASomeRealName%5D%5D&x=1",
      "optionvalue=[[User:SomeRealName/sub]]"
    )
    val placeholders = Vector(
      "optionvalue=[[User:Example|Example]]",
      "optionvalue=Special:Contributions/192.0.2.5",
      "optionvalue=User:Alice/sandbox",
      "optionvalue=User talk:WikiSysop&titles=Main_Page",
      "optionvalue=[[user:example]]",
      "titles=Users_of_the_wiki&optionname=Special:RecentChanges"
    )
    val (kept, dropped) =
      HelpFilter(optionsModule, optionsHelp(named ++ placeholders*), filterConfig)
    kept.examples.map(_.query) shouldBe placeholders
    dropped shouldBe named.indices.map(i => s"options#$i")
  }

  it should "drop an example whose description names an account through a user page" in {
    val help = optionsHelp("optionname=nickname", "optionname=gender").copy(
      examples = Vector(
        HelpExample("optionname=nickname", HelpEntry("Set it to [[User:SomeRealName]].", Vector())),
        HelpExample(
          "optionname=gender",
          HelpEntry("Set it.", Vector(HelpMessage("k", ujson.Arr("[[User talk:SomeRealName]]"))))
        ),
        HelpExample("optionname=x", HelpEntry("Set it for [[User:Example]].", Vector()))
      )
    )
    val (kept, dropped) = HelpFilter(optionsModule, help, filterConfig)
    kept.examples.map(_.query) shouldBe Vector("optionname=x")
    dropped shouldBe Vector("options#0", "options#1")
  }

  it should "find an account named through a contributions target, an alias or a template" in {
    val named = Vector(
      "Special:Contributions?target=SomeRealName",
      "index.php?title=Special:Contributions&target=SomeRealName",
      "title=Special:Contributions&limit=5&target=Some+Real+Name",
      "[[Special:Contribs/SomeRealName]]",
      "Special:DeletedContributions/SomeRealName",
      "special:block/SomeRealName",
      "Special:Block?wpTarget=SomeRealName",
      "[[Special:CentralAuth/SomeRealName|global]]",
      "{{user|SomeRealName}}",
      "{{ User link | SomeRealName }}",
      "{{u|SomeRealName}}",
      "{{ping|SomeRealName}}",
      "{{Template:Userlinks|1=SomeRealName}}",
      "[[User\u00a0talk:SomeRealName]]",
      "User\u2009talk:SomeRealName",
      "User\u3000:SomeRealName",
      "100% sure: User%3ASomeRealName",
      "50%: Special%3AContribs%2FSomeRealName"
    )
    val placeholders = Vector(
      "Special:Contributions?target=Example",
      "title=Special:Contributions&target=192.0.2.7",
      "Special:Block/198.51.100.0/24",
      "{{user|Alice}}",
      "{{u|1=WikiSysop}}",
      "[[User\u00a0talk:Example]]",
      "User:Example\u00a0",
      "{{user}}",
      "{{username}}",
      "{{userbox|border=1}}",
      "Special:ContributionsX/SomeRealName",
      "100% sure, no account"
    )
    named.foreach(t => withClue(t)(HelpFilter.namesAccount(t) shouldBe true))
    placeholders.foreach(t => withClue(t)(HelpFilter.namesAccount(t) shouldBe false))
  }

  it should "find an account named through entities, double escapes, bidi marks or more pages" in {
    val named = Vector(
      "[[User&#58;SomeRealName]]",
      "[[User&#x3A;SomeRealName]]",
      "[[User&nbsp;talk:SomeRealName]]",
      "title=Special:Contributions&amp;target=SomeRealName",
      "User&#37;3ASomeRealName",
      "User%26%2358%3BSomeRealName",
      "User%253ASomeRealName",
      "Special%25253AContribs%25252FSomeRealName",
      "User\u200e:SomeRealName",
      "[[User\u202b talk\u202c:SomeRealName]]",
      "User&#8206;:SomeRealName",
      "User%E2%80%8F:SomeRealName",
      "User\u180etalk:SomeRealName",
      "Special:Log/SomeRealName",
      "[[Special:UserRights/SomeRealName]]",
      "Special:ListFiles/SomeRealName",
      "special:unblock/SomeRealName",
      "index.php?target=SomeRealName&title=Special:Contributions",
      "target=Some+Real+Name&limit=5&title=Special:DeletedContributions",
      "{{ping|Example|SomeRealName}}",
      "{{reply to|Alice|Bob|SomeRealName}}",
      "{{ping|Example|2=SomeRealName}}",
      "{{subst:u|SomeRealName}}",
      "{{ safesubst: user links | SomeRealName }}",
      "{{SUBST:Template:ping|SomeRealName}}"
    )
    val placeholders = Vector(
      "[[User&#58;Example]]",
      "[[User&nbsp;talk:Alice]]",
      "title=Special:Contributions&amp;target=Example",
      "User%253AExample",
      "User\u200e:Example",
      "Special:Log/Example",
      "Special:Unblock/192.0.2.7",
      "index.php?target=Example&title=Special:Contributions",
      "target=SomeRealName&title=Special:ContributionsX",
      "target=SomeRealName\nSpecial:Contributions on another line",
      "{{ping|Example}}",
      "{{ping|Example|Bob}}",
      "{{subst:u|Example}}",
      "{{subst:userbox|border=1}}",
      "100%25 sure, no account"
    )
    named.foreach(t => withClue(t)(HelpFilter.namesAccount(t) shouldBe true))
    placeholders.foreach(t => withClue(t)(HelpFilter.namesAccount(t) shouldBe false))
  }

  it should "find an account named through any HTML5 entity, a user parameter or a log subpage" in {
    val named = Vector(
      "[[User&colon;SomeRealName]]",
      "[[User&ensp;talk:SomeRealName]]",
      "[[User&lowbar;talk:SomeRealName]]",
      "[[Special:Contributions&sol;SomeRealName]]",
      "[[User&ThickSpace;talk:SomeRealName]]",
      "[[User&emsp13;talk&Colon;SomeRealName]]",
      "User&percnt;3ASomeRealName",
      "[[Special:Log?user=SomeRealName]]",
      "Special:ListFiles?limit=5&user=SomeRealName",
      "Special:UserRights?user=SomeRealName",
      "Special:DeletedContributions?user=SomeRealName",
      "user=SomeRealName&title=Special:Log",
      "Special:Log/block/SomeRealName",
      "Special:Log/Block",
      "Special:Log/blocks",
      "Special:Log/ block",
      "Special:Log//SomeRealName",
      "Special:Log/SomeRealName/block",
      "Special:Log/Example/SomeRealName",
      "{{ping|{{!}}|SomeRealName}}",
      "{{ping|Example|{{!}}}}",
      "[[Help&spades;x]]",
      "{{ping|Example&spades;}}",
      "see https://example.org/wiki/Help&spades;x"
    )
    val placeholders = Vector(
      "[[User&colon;Example]]",
      "[[User&ensp;talk:Alice]]",
      "Special:Log/block",
      "Special:Log/delete",
      "Special:Log/abusefilter",
      "Special:Log/*",
      "Special:Log/all",
      "Special:Log/block/Example",
      "Special:Log?user=Example",
      "Special:Log?type=block&page=Main_Page",
      "Special:ListFiles?user=192.0.2.7",
      "a &spades; b in plain text",
      "[[Help:Contents|a &spades; b]]",
      "&lt;b&gt; and [[Help:A&amp;B]]",
      "{{!}} and {{ping|Example}}"
    )
    named.foreach(t => withClue(t)(HelpFilter.namesAccount(t) shouldBe true))
    placeholders.foreach(t => withClue(t)(HelpFilter.namesAccount(t) shouldBe false))
  }

  it should "take every log type of the core snapshot's letype as a type (MediaWiki 1.47)" in {
    val file = Path.of(getClass.getResource("/core/modules/query+logevents.json").toURI)
    val module = ujson.read(Files.readString(file, StandardCharsets.UTF_8))
    val parameter = module("parameters").arr
      .find(_("name").str == "type")
      .getOrElse(fail("query+logevents has no parameter named type (renamed in the snapshot?)"))
    val types = parameter("type").arr
    val core = types.map(_.str).filter(_.nonEmpty).toSet
    core should contain("interwiki")
    (core -- HelpFilter.LogTypes) shouldBe empty
  }

  it should "find an account behind a comment, and read a log type at the end of an address" in {
    val named = Vector(
      "[[User<!-- x -->:SomeRealName]]",
      "[[User:Example<!-- -->SomeRealName]]",
      "[[User:Example<!--SomeRealName]]",
      "[[Special:Log/block for SomeRealName]]",
      "see Special:Log/block/SomeRealName for details",
      "https://example.org/wiki/Special:Log/block/SomeRealName?limit=5",
      "https://example.org/wiki/Special:Log/block_SomeRealName",
      "https://example.org/wiki/Special:Log/Example_SomeRealName",
      "Special_:Log/block_SomeRealName",
      "listed at Special:Log/SomeRealName."
    )
    val placeholders = Vector(
      "[[User<!-- x -->:Example]]",
      "see Special:Log/block for details",
      "listed at Special:Log/delete.",
      "https://example.org/wiki/Special:Log/block?limit=5",
      "(Special:Log/move)",
      "<!-- a note --> [[User:Example]]"
    )
    named.foreach(t => withClue(t)(HelpFilter.namesAccount(t) shouldBe true))
    placeholders.foreach(t => withClue(t)(HelpFilter.namesAccount(t) shouldBe false))
  }

  it should "read a documentation range whole and an account after decoding it" in {
    val named = Vector(
      "Special:Block/198.51.100.0/23",
      "Special:Block?wpTarget=192.0.2.0/23",
      "wpTarget=192.0.2.0/16&title=Special:Block",
      "{{u|2001:db8::/31}}",
      "Special:Log/block/192.0.2.0/23",
      "{{ping|Some&#82;ealName}}",
      "[[User:Some&#x52;ealName]]",
      "[[User:Example&spades;]]"
    )
    val placeholders = Vector(
      "Special:Block/198.51.100.0/24",
      "Special:Contributions/192.0.2.0/28",
      "Special:Block?wpTarget=2001:db8::/48",
      "User:Example/sub",
      "{{ping|Ex&#97;mple}}",
      "[[User:Ex&#97;mple]]",
      "[[User:Ex%61mple]]"
    )
    named.foreach(t => withClue(t)(HelpFilter.namesAccount(t) shouldBe true))
    placeholders.foreach(t => withClue(t)(HelpFilter.namesAccount(t) shouldBe false))
  }

  it should "read a log subpage of spaces or a query as naming no account" in {
    for text <- Vector("see Special:Log/ ", "Special:Log/?", "Special:Log/", "Special:Log/ ?x")
    do withClue(text)(HelpFilter.namesAccount(text) shouldBe false)
    HelpFilter.namesAccount("Special:Log/?user=SomeRealName") shouldBe true
    HelpFilter.namesAccount("Special:Contributions/Example?target=SomeRealName") shouldBe true
  }

  it should "read a log page after an interwiki or language prefix or a space as inside the link" in {
    val named = Vector(
      "[[w:Special:Log/block SomeRealName]]",
      "[[:w:en:Special:Log/block SomeRealName]]",
      "[[ w : Special:Log/block SomeRealName|the log]]",
      "[[zh-min-nan:Special:Log/block SomeRealName]]",
      "[[_Special:Log/block SomeRealName]]",
      "[[w:_Special:Log/block SomeRealName]]",
      "[[\u00a0Special:Log/block SomeRealName]]",
      "[[w:\u00a0Special:Log/block SomeRealName]]",
      "[[w_:+Special:Log/block SomeRealName]]"
    )
    val placeholders = Vector(
      "[[w:Special:Log/block]]",
      "[[w:en:Special:Log/block|the log]]",
      "see w:Special:Log/block for details",
      "[[w:Example]] Special:Log/block for details",
      "[[w:Special:Log/block/Example]]"
    )
    named.foreach(t => withClue(t)(HelpFilter.namesAccount(t) shouldBe true))
    placeholders.foreach(t => withClue(t)(HelpFilter.namesAccount(t) shouldBe false))
  }

  it should "read a link opener before many log pages in about the time of plain text" in {
    val text = "x " * 50000 + "[[Special:Log/block]] " * 4000
    val plain = "x " * (text.length / 2)
    HelpFilter.namesAccount(plain) shouldBe false
    val (_, plainSeconds) = Timing.timed(HelpFilter.namesAccount(plain))
    val (named, seconds) = Timing.timed(HelpFilter.namesAccount(text))
    named shouldBe false
    withClue(s"$seconds s against $plainSeconds s for plain text: ") {
      seconds should be < Timing.bound(plainSeconds)
    }
  }

  it should "drop an example whose query holds an entity the filter does not know" in {
    val (kept, dropped) = HelpFilter(
      optionsModule,
      optionsHelp("optionvalue=Help&spades;x", "optionvalue=a&amp;b", "optionvalue=plain"),
      filterConfig
    )
    kept.examples.map(_.query) shouldBe Vector("optionvalue=a&amp;b", "optionvalue=plain")
    dropped shouldBe Vector("options#0")
  }

  it should "give the location of another text that names an account, without the name" in {
    def withParam(text: String) = optionsHelp().copy(
      parameters = Vector(
        "optionname" -> ParamHelp(
          description = Some(HelpEntry("The name.", Vector.empty)),
          info = Vector.empty,
          values = Vector("a" -> HelpEntry(text, Vector.empty))
        )
      )
    )
    val location = HelpFilter.accountLink(withParam("Ask [[User talk:SomeRealName|them]]."))
    location shouldBe Some("/parameters/0/values/0/text/text")
    location.get should not include "SomeRealName"
    HelpFilter.accountLink(withParam("Ask [[User talk:Example|them]].")) shouldBe None
    HelpFilter.accountLink(withParam("Pages in the user namespace.")) shouldBe None
    val described = optionsHelp().copy(description =
      Some(HelpEntry("Text.", Vector(HelpMessage("k", ujson.Arr("Special:EmailUser/Zed")))))
    )
    HelpFilter.accountLink(described) shouldBe Some("/description/messages/0/params/0")
  }

  it should "not record a licence link on a loopback host" in {
    val loopback = Vector(
      "http://localhost:8080/index.php/Licence",
      "//127.0.0.1/Licence",
      "http://127.8.0.1/x",
      "http://[::1]:8080/x"
    )
    loopback.foreach { link =>
      val (kept, _) =
        HelpFilter(optionsModule, optionsHelp().copy(licenseLink = Some(link)), filterConfig)
      withClue(link)(kept.licenseLink shouldBe None)
      kept.licenseTag shouldBe Some("GPL-2.0-or-later")
    }
    val (kept, _) = HelpFilter(optionsModule, optionsHelp(), filterConfig)
    kept.licenseLink shouldBe Some("//example.org/License")
    val (other, _) = HelpFilter(
      optionsModule,
      optionsHelp()
        .copy(licenseTag = Some("CC-BY-SA-4.0"), licenseLink = Some("http://localhost/x")),
      filterConfig
    )
    other.licenseLink shouldBe None
  }
