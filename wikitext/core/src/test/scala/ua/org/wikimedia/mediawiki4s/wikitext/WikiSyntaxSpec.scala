package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{MarkupWords, Namespace, NamespaceInfo, TitleCodec}

class WikiSyntaxSpec extends AnyFlatSpec with Matchers:

  private val codec = TitleCodec(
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
  )

  private val words = MarkupWords(
    extensionTags = Set("example"),
    functions = Map("if" -> Set(MarkupWords.Word("#якщо", caseSensitive = false))),
    variables = Map("pagename" -> Set(MarkupWords.Word("НАЗВА", caseSensitive = true))),
    others = Map("default" -> Set(MarkupWords.Word("#решта", caseSensitive = false))),
    protocols = Vector("https://"),
    switches = Set.empty
  )

  "Span" should "give its part of the source" in {
    Span(2, 5).in("abcdefg") shouldBe "cde"
  }

  "WikiSyntax.of" should "keep the codec and the words as given" in {
    val syntax = WikiSyntax.of(codec, words)
    syntax.titles should be theSameInstanceAs codec
    syntax.words shouldBe words
  }

  it should "tell by its id what a word is, in any case only where the case does not matter" in {
    val syntax = WikiSyntax.of(codec, words)
    syntax.functionId("#ЯКЩО") shouldBe Some("if")
    syntax.functionId("якщо") shouldBe None
    syntax.variableId("НАЗВА") shouldBe Some("pagename")
    syntax.variableId("назва") shouldBe None
    syntax.isWord("default", "#Решта") shouldBe true
    syntax.isWord("default", "#default") shouldBe false
    syntax.isWord("url_path", "PATH") shouldBe true
  }

  it should "cut the longest word off the start of a text" in {
    val syntax = WikiSyntax.of(codec, words)
    syntax.afterWord("default", "#решта = a") shouldBe Some(" = a")
    syntax.afterWord("default", "решта") shouldBe None
    syntax.afterWord("safesubst", "SafeSubst:A") shouldBe Some("A")
  }

  "WikiSyntax.wikimedia" should "know its functions and variables by their ids" in {
    val syntax = WikiSyntax.wikimedia(codec)
    syntax.functionId("#IF") shouldBe Some("if")
    syntax.functionId("if") shouldBe None
    syntax.functionId("#lst") shouldBe Some("lst")
    syntax.functionId("#section") shouldBe Some("lst")
    syntax.functionId("#dateformat") shouldBe Some("formatdate")
    syntax.variableId("ARTICLEPAGENAME") shouldBe Some("subjectpagename")
    syntax.variableId("CURRENTMONTH2") shouldBe Some("currentmonth")
    syntax.variableId("pagename") shouldBe None
    syntax.words.functions should have size 113
    syntax.words.variables should have size 88
  }

  it should "have the extension tags of Wikimedia's wikis, and no others" in {
    WikiSyntax.wikimedia(codec).words.extensionTags shouldBe Set(
      "abschnitt",
      "article-guidance",
      "categorytree",
      "ce",
      "charinsert",
      "chem",
      "dynamicpagelist",
      "gallery",
      "graph",
      "hiero",
      "imagemap",
      "indicator",
      "inputbox",
      "langconvert",
      "languages",
      "mapframe",
      "maplink",
      "math",
      "nowiki",
      "page-collection",
      "pagelist",
      "pagequality",
      "pages",
      "phonos",
      "poem",
      "pre",
      "quiz",
      "ref",
      "references",
      "rss",
      "score",
      "section",
      "source",
      "syntaxhighlight",
      "templatedata",
      "templatestyles",
      "timeline"
    )
  }

  it should "name pages with the given codec" in {
    val titles = WikiSyntax.wikimedia(codec).titles
    titles.namespaceId("Template") shouldBe Some(Namespace.Template)
    titles.namespaceId("Шаблон") shouldBe Some(Namespace.Template)
  }

  it should "have the English words of functions as a call has them, without a closing colon" in {
    val functions = WikiSyntax.wikimedia(codec).words.functions.values.flatten.toSet
    functions should contain(MarkupWords.Word("#if", caseSensitive = false))
    functions should contain(MarkupWords.Word("#timef", caseSensitive = true))
    functions should contain(MarkupWords.Word("#special", caseSensitive = false))
    functions should contain(MarkupWords.Word("LC", caseSensitive = false))
    functions should contain(MarkupWords.Word("DEFAULTSORT", caseSensitive = true))
    functions should contain(MarkupWords.Word("#FORMAL", caseSensitive = true))
    functions.filter(_.text.endsWith(":")) shouldBe empty
    functions.map(_.text).intersect(Set("if", "timef", "special")) shouldBe empty
  }

  it should "have the English words of variables as the wiki gives them" in {
    val variables = WikiSyntax.wikimedia(codec).words.variables.values.flatten.toSet
    variables should contain(MarkupWords.Word("PAGENAME", caseSensitive = true))
    variables should contain(MarkupWords.Word("!", caseSensitive = true))
    variables should contain(MarkupWords.Word("#dir", caseSensitive = true))
    variables should contain(MarkupWords.Word("SERVER", caseSensitive = false))
  }

  it should "have the protocols a link may begin with" in {
    WikiSyntax.wikimedia(codec).words.protocols should contain allOf ("https://", "mailto:", "//")
  }

  "WikiSyntax.WikitextTags" should "be the extension tags whose content is wikitext" in {
    WikiSyntax.WikitextTags shouldBe
      Set("ref", "references", "poem", "indicator", "section", "abschnitt")
  }
