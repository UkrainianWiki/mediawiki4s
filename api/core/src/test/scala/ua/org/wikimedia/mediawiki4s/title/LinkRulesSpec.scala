package ua.org.wikimedia.mediawiki4s.title

import scala.io.Source
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.{DecodeError, Wiki, modules}
import ua.org.wikimedia.mediawiki4s.title.LinkRules.OtherWiki
import ua.org.wikimedia.mediawiki4s.testkit.{Reply, ScriptedBackend, Step, TestWiki}

class LinkRulesSpec extends AnyFlatSpec with Matchers:

  private def rules(trail: String, prefix: String = ""): LinkRules =
    LinkRules.English.copy(trail = trail, prefixCharset = prefix)

  /** Every pair of rules of MediaWiki's own languages, which `scripts/wikitext-truth.sh
    * save-link-rules` wrote with MediaWiki's answers.
    */
  private lazy val saved: Vector[ujson.Value] =
    Using.resource(Source.fromResource("siteinfo/link-rules.jsonl")(using "UTF-8")): in =>
      in.getLines().map(ujson.read(_)).toVector

  private def of(language: String): LinkRules =
    saved
      .find(_("languages").arr.exists(_.str == language))
      .map(line => rules(line("trail").str, line("prefix").str))
      .getOrElse(fail(s"no rules of $language"))

  "Ukrainian rules" should "take the quotation marks beside a link" in {
    val uk = of("uk")
    uk.trailOf("ом» і далі") shouldBe 3
    uk.prefixOf("місто «") shouldBe 1
    uk.prefixOf("місто") shouldBe 0
  }

  "The rules of every language" should "take what MediaWiki takes" in {
    saved.size should be > 150
    val differences =
      for
        line <- saved
        ours = rules(line("trail").str, line("prefix").str)
        (side, taken) <- Vector("after" -> ours.trailOf, "before" -> ours.prefixOf)
        answer <- line(side).arr
        text = answer(0).str
        if taken(text) != answer(1).num.toInt
      yield s"${line("languages")} $side ${ujson.write(text)}: ${taken(text)}, not ${answer(1)}"
    differences shouldBe empty
  }

  they should "take a long text without running out of stack" in {
    val long = "a" * 1_000_000
    saved.foreach: line =>
      val ours = rules(line("trail").str, line("prefix").str)
      ours.trailOf(long) should (be(0) or be(long.length))
      ours.prefixOf(long) should (be(0) or be(long.length))
  }

  "English rules" should "take letters after a link and nothing before it" in {
    LinkRules.English.trailOf("s and") shouldBe 1
    LinkRules.English.prefixOf("un") shouldBe 0
  }

  "A pattern of another form" should "be refused" in {
    for trail <- Vector(
        "/^([a-z]*)(.*)$/sD",
        "/^([a-z]+)(.*)$/iD",
        "/^((a+)+)(.*)$/sDu",
        "/^([^a]+)(.*)$/sDu",
        "/^(а+)(.*)$/sD",
        "/^([а-я]+)(.*)$/sD",
        "/([a-z]+)/"
      )
    do withClue(trail)(an[IllegalArgumentException] should be thrownBy rules(trail))
    an[IllegalArgumentException] should be thrownBy rules("", "a]b[")
    an[IllegalArgumentException] should be thrownBy rules("", "z-a")
  }

  private def asked(answer: String): LinkRules =
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "meta" -> "siteinfo", "siprop" -> "general|interwikimap")(
        Reply.json(answer)
      )
    )
    val rules = Wiki(TestWiki.config, backend).call(modules.SiteInfo.linkRules())
    backend.assertExhausted()
    rules

  "SiteInfo.linkRules" should "read what the wiki tells of links" in {
    asked("""{"batchcomplete":true,"query":{"general":{
      |"linkprefixcharset":"„«","linktrail":"/^([a-z»]+)(.*)$/sDu",
      |"magiclinks":{"ISBN":true,"PMID":false,"RFC":true},"nofollowlinks":true,
      |"nofollownsexceptions":[4],"nofollowdomainexceptions":["example.org"]},
      |"interwikimap":[{"prefix":"w","local":true,"localinterwiki":true,"url":"https://example.org/$1"},
      |{"prefix":"de","local":true,"language":"Deutsch","url":"https://de.example.org/$1"},
      |{"prefix":"mul","extralanglink":true,"url":"https://mul.example.org/$1"},
      |{"prefix":"rel","protorel":true,"url":"https://rel.example.org/$1"},
      |{"prefix":"c","url":"https://c.example.org/$1"}]}}""".stripMargin) shouldBe
      LinkRules(
        trail = "/^([a-z»]+)(.*)$/sDu",
        prefixCharset = "„«",
        otherWikis = Map(
          "w" -> OtherWiki("https://example.org/$1", true, isThisWiki = true, isLanguage = false),
          "de" -> OtherWiki("https://de.example.org/$1", true, isThisWiki = false, true),
          "mul" -> OtherWiki("https://mul.example.org/$1", false, isThisWiki = false, true),
          "rel" -> OtherWiki("//rel.example.org/$1", false, isThisWiki = false, false),
          "c" -> OtherWiki("https://c.example.org/$1", false, isThisWiki = false, false)
        ),
        magicLinks = Set("ISBN", "RFC"),
        noFollow = true,
        noFollowNamespaces = Set(Namespace.Project),
        noFollowDomains = Vector("example.org")
      )
  }

  it should "read a wiki that tells little" in {
    asked("""{"query":{"general":{"linktrail":""}}}""") shouldBe LinkRules(
      trail = "",
      prefixCharset = "",
      otherWikis = Map.empty,
      magicLinks = Set("ISBN", "PMID", "RFC"),
      noFollow = true,
      noFollowNamespaces = Set.empty,
      noFollowDomains = Vector.empty
    )
  }

  it should "fail for a trail of another form, never give a wrong one" in {
    a[DecodeError] should be thrownBy
      asked("""{"query":{"general":{"linktrail":"/^(.+)(.*)$/sDu"}}}""")
  }
