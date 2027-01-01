package ua.org.wikimedia.mediawiki4s.wikitext.javaapi

import java.nio.charset.StandardCharsets.UTF_8

import scala.jdk.CollectionConverters.*
import scala.jdk.OptionConverters.*
import scala.util.Using

import org.scalatest.Assertion
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.{Document, Generated, Wikitext}

/** Each text gives the same to a program in Java as to one in Scala. */
class SameAsScalaSpec extends AnyFlatSpec with Matchers:

  private val wiki = Wiki.english

  private def saved(file: String): Vector[String] =
    Using.resource(getClass.getResourceAsStream(file)): in =>
      String(in.readAllBytes(), UTF_8).split('\n').toVector.drop(1).map(ujson.read(_)("text").str)

  private lazy val viewed = saved("/trees/mediawiki-1.47.jsonl")
  private lazy val transcluded = saved("/trees/mediawiki-1.47-transcluded.jsonl")

  private def same(texts: Vector[String])(ours: String => Page, theirs: String => Document) =
    texts.foreach: text =>
      withClue(s"$text: "):
        val (page, document) = (ours(text), theirs(text))
        Faces.of(page) shouldBe Faces.of(document)
        val pieces = Faces.listsAndTables(page)
        pieces.distinct shouldBe pieces
        document.templates.foreach: call =>
          sameCall(page, document, call.name, call.values.keys.toVector)
    texts.size should be > 0

  /** The calls of the same name, and what each has for these names and for one that it lacks. */
  private def sameCall(
      page: Page,
      document: Document,
      name: String,
      keys: Vector[String]
  ): Assertion =
    val (ours, theirs) = (page.templates(name).asScala, document.templates(name))
    ours.map(Faces.of) shouldBe theirs.map(Faces.of)
    ours.map(call => (keys :+ "none").map(call.value(_).toScala)) shouldBe
      theirs.map(call => (keys :+ "none").map(call.value))

  "the pages of the saved trees" should "read the same as they are viewed" in {
    viewed.size should be >= 3_000
    same(viewed ++ transcluded)(wiki.parse, Wikitext.parse(_, wiki.syntax))
  }

  it should "read the same as they are transcluded" in {
    transcluded.size should be >= 900
    same(viewed ++ transcluded)(wiki.parseTranscluded, Wikitext.parseTranscluded(_, wiki.syntax))
  }

  "pages with files and categories" should "read the same" in
    same(
      Vector(
        "[[File:a.jpg|thumb|[[b]] {{c|[[d]]}}]] [[category:e_f|k {{g}}]] [[:Category:h]]",
        "[[Category:a|]] [[Category:b]] [[Category:b]] [[c<!--x-->&amp;%41#d]] {{File:e|f}}",
        "== [[a]] ==\n{{b|\n== c ==\n}}\n=== {{d}} ===\n<ref name=x>[[e]]</ref><ref />",
        "{| class=\"x\"\n! a !! [[b]]\n|-\n| {{c|d}} || e\n|}\n* f\n# [https://example.org g]",
        "== a ==\n{|\n|+ b\n! c !! d\n|-\n| rowspan=2 | e || {{f}}\n{|\n| g\n|}\n|-\n| h\n|}",
        "{|\n| a || rowspan=2 colspan=2 | b\n{{c}}\n|-\n| d\n|}\n{|\n! a\n! a\n|-\n<tr>\n| b\n|}",
        "{|\n! a !! b\n|-\n| 1 || 2\n|-\n| 3\n|}\n* a\n*# [[b]]\n** c\n; d : e\n:: f\n\n*** g",
        "<ul><li>a\n* b\n{|\n| <ol><li>c\n|}</li><ul></ul></ul>\n* d <dl><dt>e<dd>f</dl> g"
      )
    )(wiki.parse, Wikitext.parse(_, wiki.syntax))

  "made-up pages of other wikis" should "read the same" in
    MadeUpSites.all.zipWithIndex.foreach: (site, n) =>
      val own = Wiki.ofSiteInfo(ujson.write(site.old))
      same(Generated.texts(seed = n, count = 200))(own.parse, Wikitext.parse(_, own.syntax))
