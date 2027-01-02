package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.io.Source
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class LanguageTagsSpec extends AnyFlatSpec with Matchers:

  /** What `LanguageCode::bcp47` of MediaWiki 1.47 gives for each code of its `Names::NAMES`. */
  private val known =
    Using
      .resource(Source.fromResource("html/language-tags.tsv")(using "UTF-8"))(_.getLines().toVector)
      .map(_.split('\t'))
      .collect { case Array(code, tag) => code -> tag }

  "The tag of a language" should "be MediaWiki's" in {
    known.size should be > 500
    known.filterNot((code, tag) => LanguageTags.html(code) == tag) shouldBe empty
  }
