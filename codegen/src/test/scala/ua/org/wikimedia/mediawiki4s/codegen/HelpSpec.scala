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

  private def parameter(module: ujson.Value, name: String): ujson.Value =
    module("parameters").arr.find(_("name").str == name).get

  /** The reply of `query+categorymembers` under another path, with `edit` applied to it. */
  private def changed(path: String)(edit: HelpReply => Unit): HelpReply =
    val reply = replyOf("query+categorymembers")
    reply.raw("path") = path
    reply.wikitext("path") = path
    edit(reply)
    reply

  /** A reply whose wikitext description of `param` has one more paragraph than its raw messages. */
  private def replyWithBlankLineIn(path: String, param: String): HelpReply =
    changed(path) { reply =>
      val text = parameter(reply.wikitext, param)
      text("description") = text("description").str.replaceFirst(" ", "\n\n")
    }

  "fromReply" should "pair each value of cmprop with its own text" in {
    val (help, unpaired) = Help.fromReply(replyOf("query+categorymembers"))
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
    val (help, unpaired) = Help.fromReply(replyWithBlankLineIn("query+samples", "prop"))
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
    val (help, unpaired) = Help.fromReply(reply)
    help.parameters.toMap.apply("prop").values shouldBe empty
    help.parameters.toMap.apply("prop").description.get.text should endWith("One more line.")
    unpaired shouldBe Vector("query+samples:prop")
  }

  it should "keep the whole text when the value names differ from the raw ones" in {
    val reply = changed("query+samples") { reply =>
      val text = parameter(reply.wikitext, "prop")
      text("description") = text("description").str.replace(">ids</span>", ">id</span>")
    }
    val (help, unpaired) = Help.fromReply(reply)
    help.parameters.toMap.apply("prop").values shouldBe empty
    unpaired shouldBe Vector("query+samples:prop")
  }

  it should "keep the whole text when a value is not in the parameter's type" in {
    val reply = changed("query+samples") { reply =>
      parameter(reply.raw, "prop")("type") = ujson.Arr("ids", "title")
    }
    val (help, unpaired) = Help.fromReply(reply)
    help.parameters.toMap.apply("prop").values shouldBe empty
    unpaired shouldBe Vector("query+samples:prop")
  }

  it should "list a plain parameter whose message holds several paragraphs" in {
    val (help, unpaired) = Help.fromReply(replyOf("edit"))
    unpaired shouldBe Vector("edit:summary", "edit:appendtext")
    val summary = help.parameters.toMap.apply("summary").description.get
    summary.text should startWith("Edit summary.\n\n")
    summary.messages.map(_.key) shouldBe Vector("apihelp-edit-param-summary")
  }

  it should "list the module when its description does not pair" in {
    val reply = changed("query+samples") { reply =>
      reply.wikitext("description") = "One.\n\nTwo.\n\nThree."
    }
    val (help, unpaired) = Help.fromReply(reply)
    help.description.get.text shouldBe "One.\n\nTwo.\n\nThree."
    help.description.get.messages should have size 2
    unpaired shouldBe Vector("query+samples")
  }

  it should "pair the values of rvprop and rvdir in the order of their type lists" in {
    val (help, unpaired) = Help.fromReply(replyOf("query+revisions"))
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
    val (help, _) = Help.fromReply(replyOf("query+revisions"))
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
    val message = intercept[IllegalArgumentException](Help.fromReply(reply)).getMessage
    message should (include("\"limit\"") and include("info") and include("singlepageonly") and
      include("other"))
  }

  it should "give the parameters, templated ones included, in the module's order" in {
    val (help, _) = Help.fromReply(replyOf("query+revisions"))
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
    val (help, _) = Help.fromReply(replyOf("edit"))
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
    val (help, unpaired) = Help.fromReply(reply)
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
    val (help, unpaired) = Help.fromReply(reply)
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
    intercept[IllegalArgumentException](Help.fromReply(reply)).getMessage should include("edit")
  }

  "toJson and fromJson" should "round-trip" in {
    val (help, _) = Help.fromReply(replyOf("query+revisions"))
    Help.fromJson(Help.toJson(help)) shouldBe help
    Help.fromJson(ujson.read(Snapshot.render(Help.toJson(help)))) shouldBe help
  }

  "toJson" should "write the stored layout" in {
    val (help, _) = Help.fromReply(replyOf("query+categorymembers"))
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
