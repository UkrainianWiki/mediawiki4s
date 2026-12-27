package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{
  MarkupWords,
  Namespace,
  NamespaceInfo,
  PageTitle,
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
    MarkupWords(Set.empty, Map.empty, Map.empty, Map("redirect" -> words), Vector.empty)
  )

  "Wikitext.redirect" should "give the page that a redirect names" in {
    Vector(
      "#REDIRECT [[a]]" -> "A",
      "\n #перенаправлення: [[:Template:B|x]] text" -> "Шаблон:B",
      "#redirect[[A%20b#c]]" -> "A b",
      "#REDIRECT\n[[a_b]]" -> "A b"
    ).foreach: (source, target) =>
      withClue(s"$source: ")(
        Wikitext.redirect(source, syntax) shouldBe Some(PageTitle(target))
      )
  }

  it should "give nothing for any other text" in {
    Vector(
      "",
      "#REDIRECT",
      "#REDIRECT x [[a]]",
      "x #REDIRECT [[a]]",
      "#REDIRECT [[<]]",
      "#REDIRECT [[a\n]]",
      "#REDIRECT [[]]"
    ).foreach: source =>
      withClue(s"$source: ")(Wikitext.redirect(source, syntax) shouldBe None)
  }
