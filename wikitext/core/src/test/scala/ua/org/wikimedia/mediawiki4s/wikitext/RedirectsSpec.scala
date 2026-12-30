package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{
  MarkupWords,
  Namespace,
  NamespaceInfo,
  PageTitle,
  SiteInfo,
  TitleCodec
}

/** The answers are those of `WikitextContentHandler::extractRedirectTargetAndText` of 1.47. */
class RedirectsSpec extends AnyFlatSpec with Matchers:

  private val words = Set("#REDIRECT", "#ПЕРЕНАПРАВЛЕННЯ").map(MarkupWords.Word(_, false))

  private val syntax = WikiSyntax.of(
    TitleCodec(
      Vector(
        NamespaceInfo(
          Namespace.Template,
          "Шаблон",
          Some("Template"),
          NamespaceInfo.Case.FirstLetter,
          content = false,
          subpages = true
        )
      )
    ),
    MarkupWords(Set.empty, Map.empty, Map.empty, Map("redirect" -> words), Vector.empty, Set.empty)
  )

  "Wikitext.redirect" should "give the page that a redirect names" in {
    Vector(
      "#REDIRECT [[a]]" -> "A",
      "\n #перенаправлення: [[:Template:B|x]] text" -> "Шаблон:B",
      "#redirect[[A%20b#c]]" -> "A b",
      "#REDIRECT\n[[a_b]]" -> "A b",
      "#REDIRECT [[a|b|c]] [[d]]" -> "A",
      "#REDIRECT [[a]]]" -> "A",
      "#REDIRECT [[a|b\u2028c]]" -> "A"
    ).foreach: (source, target) =>
      withClue(s"$source: ")(
        Wikitext.redirect(source, syntax) shouldBe Some(PageTitle(target))
      )
  }

  it should "give nothing for the prefix of a wiki alone" in {
    val other = SiteInfo.Interwiki("w", "https://example.org/$1", local = false, language = None)
    val titles = TitleCodec(Vector.empty, interwiki = Vector(other))
    val withOther = WikiSyntax.of(titles, syntax.words)
    Wikitext.redirect("#REDIRECT [[w:]]", withOther) shouldBe None
    Wikitext.redirect("#REDIRECT [[w:A]]", withOther) shouldBe Some(PageTitle("w:A"))
  }

  it should "give nothing for any other text" in {
    Vector(
      "",
      "#REDIRECT",
      "#REDIRECT x [[a]]",
      "x #REDIRECT [[a]]",
      "#REDIRECT [[<]]",
      "#REDIRECT [[a\n]]",
      "#REDIRECT [[]]",
      "#REDIRECT [[a|b\n]]",
      "#REDIRECT [[a]"
    ).foreach: source =>
      withClue(s"$source: ")(Wikitext.redirect(source, syntax) shouldBe None)
  }

  it should "read a link that nothing closes once" in {
    val started = System.nanoTime
    Wikitext.redirect("#REDIRECT [[A" + "|" * 200_000, syntax) shouldBe None
    (System.nanoTime - started) / 1_000_000 should be < 5_000L
  }
