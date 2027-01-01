package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{
  MarkupWords,
  Namespace,
  NamespaceInfo,
  SiteInfo,
  TitleCodec
}

/** The links to the web that a page's source has. */
class WebLinkReaderSpec extends AnyFlatSpec with Matchers:

  private val titles = TitleCodec(
    Vector(Namespace.File -> "File", Namespace.Category -> "Category").map((id, name) =>
      NamespaceInfo(id, name, Some(name), NamespaceInfo.Case.FirstLetter)
    )
  )
  private val syntax = WikiSyntax.wikimedia(titles)

  private val A = "https://a.example"
  private val B = "https://b.example"

  /** The source of each link and of its parts: `span`, or `span -> label` for one with words. */
  private def found(text: String): Vector[String] = links(text).map(_.head)

  private def links(text: String): Vector[Vector[String]] =
    val page = Wikitext.parse(text, syntax)
    page.webLinks.map: link =>
      link.isBare shouldBe link.span == link.address
      Vector(page.text(link.span), page.text(link.address)) ++ link.label.map(page.text)

  private def targets(text: String): Vector[String] =
    Wikitext.parse(text, syntax).webLinks.map(_.target)

  "A link in brackets" should "have its address and its label" in {
    links(s"x [$A b c] y") shouldBe Vector(Vector(s"[$A b c]", A, "b c"))
    links(s"[$A]") shouldBe Vector(Vector(s"[$A]", A))
    links(s"[$A  \t b ]") shouldBe Vector(Vector(s"[$A  \t b ]", A, "b"))
    links(s"[$A\u3000b]") shouldBe Vector(Vector(s"[$A\u3000b]", A, "b"))
    links(s"[$A <!--x-->]") shouldBe Vector(Vector(s"[$A <!--x-->]", A))
    links("[//a.example b]") shouldBe Vector(Vector("[//a.example b]", "//a.example", "b"))
    links(s"[[$A b]]") shouldBe Vector(Vector(s"[$A b]", A, "b"))
    links(s"[$A [b] c]") shouldBe Vector(Vector(s"[$A [b]", A, "[b"))
    links(s"[$A b $B c]") shouldBe Vector(Vector(s"[$A b $B c]", A, s"b $B c"))
  }

  it should "go to its own bracket, over links and tags" in {
    links(s"[$A [[b]] c]") shouldBe Vector(Vector(s"[$A [[b]] c]", A, "[[b]] c"))
    links(s"[$A <nowiki>b]</nowiki> c]").map(_.last) shouldBe Vector("<nowiki>b]</nowiki> c")
    links(s"[$A {{t|]}}]").map(_.last) shouldBe Vector("{{t|]}}")
  }

  it should "begin its label with the code of an angle" in {
    links(s"[$A/a&lt;b c]") shouldBe Vector(Vector(s"[$A/a&lt;b c]", s"$A/a", "&lt;b c"))
    links(s"[$A/''b'' c]") shouldBe Vector(Vector(s"[$A/''b'' c]", s"$A/", "''b'' c"))
  }

  it should "stand on one line, with its address right behind the bracket" in {
    found(s"[$A b\nc]") shouldBe Vector(A)
    found(s"[$A\nb]") shouldBe Vector(A)
    found(s"[ $A b]") shouldBe Vector(A)
    found("[https:// b] [https://]") shouldBe empty
  }

  it should "show the words of its label" in {
    val words =
      Wikitext.parse(s"[$A ''b'' [[c|d]] &amp; {{e}}] [$A] $A", syntax).webLinks.map(_.words)
    words shouldBe Vector(Some("b d & {{e}}"), None, None)
  }

  "A bare address" should "end before the marks of a sentence, codes, tags, links and quotes" in {
    found(s"$A/b. ($A/a) $A/a_(b)") shouldBe Vector(s"$A/b", s"$A/a", s"$A/a_(b)")
    found(s"$A/a&lt;b $A&nbsp;b") shouldBe Vector(s"$A/a", A)
    found(s"$A/a<br>b $A/b[[c]] $A/c<ref>d</ref>") shouldBe Vector(s"$A/a", s"$A/b", s"$A/c")
    found(s"$A/''b'' $A/'c") shouldBe Vector(s"$A/", s"$A/'c")
    found(s"$A|b") shouldBe Vector(s"$A|b")
  }

  it should "have the apostrophe of a bold mark that means italic" in {
    found(s"''b $A/a''' c") shouldBe Vector(s"$A/a'")
    found(s"'''b''' $A/a''' c") shouldBe Vector(s"$A/a")
    found(s"''b\n$A/a''' c") shouldBe Vector(s"$A/a")
  }

  it should "have it also in a file, in a cell and over cells in HTML" in {
    found(s"[[File:a.jpg|thumb|''b\n$A/a''' c'']]") shouldBe Vector(s"$A/a")
    found(s"[[File:a.jpg|thumb|''x|''b $A/a''' c''d]]") shouldBe Vector(s"$A/a'")
    found(s"[[File:a.jpg|thumb|a [[b|''c]] $A/a''' ''d '']]") shouldBe Vector(s"$A/a'")
    found(s"{|\n| '''bb $A/x'''c''d '''e\n|}") shouldBe Vector(s"$A/x")
    found(s"<table><tr><td>''a</td><td>b $A/x''' c</td></tr></table>") shouldBe Vector(s"$A/x'")
  }

  it should "begin with a protocol by name and behind no letter" in {
    found(s"//a.example x$A 1$A _$A https://") shouldBe empty
    found(s"HTTPS://a.example mailto:a@example.org") shouldBe
      Vector("HTTPS://a.example", "mailto:a@example.org")
    found(s"[[b]]$A [[File:c.jpg]]$A") shouldBe Vector(A)
    found(s"[[b]]$A;$B") shouldBe Vector(B)
  }

  it should "begin with a protocol of the wiki" in {
    val words = syntax.words.copy(protocols = Vector("https://"))
    Wikitext
      .parse("geo:1,2 https://a.example", WikiSyntax.of(titles, words))
      .webLinks
      .map(_.target) shouldBe Vector("https://a.example")
  }

  it should "begin with no protocol where the wiki has none" in {
    def of(protocols: String*) =
      val wiki = WikiSyntax.of(titles, syntax.words.copy(protocols = protocols.toVector))
      Wikitext.parse(s"a: [//b.example c] [$A] $A", wiki).webLinks.map(_.target)
    of() shouldBe empty
    of("//") shouldBe Vector("//b.example")
  }

  it should "go on behind an angle that is no tag" in {
    found(s"$A/1<$B> c $B") shouldBe Vector(s"$A/1", B)
    found(s"$A/1>$B") shouldBe Vector(s"$A/1")
    found(s"$A/1</ref>$B") shouldBe Vector(s"$A/1")
    found(s"$A/1<b>$B</b>$A/2") shouldBe Vector(s"$A/1", B, s"$A/2")
  }

  it should "stand right behind a category" in {
    found(s"Text.[[Category:B]]$A") shouldBe Vector(A)
    found(s"[[:Category:B]]$A") shouldBe empty
  }

  "The links to the web" should "be those at any depth, in the order of the text" in {
    found(s"[$A {{t|$B}}] <ref>$A/c</ref>\n== $A/d ==\n* $A/e") shouldBe
      Vector(s"[$A {{t|$B}}]", B, s"$A/c", s"$A/d", s"$A/e")
    found(s"{{cite web|url=$A|title=b}} {{{1|$B}}}") shouldBe Vector(A, B)
    found(s"{{#if:x|$A?b=c}}") shouldBe Vector(s"$A?b=c")
    found(s"{{lc:$A/1}} {{#if:<ref>[$B c]</ref>|a}}") shouldBe Vector(s"$A/1", s"[$B c]")
  }

  it should "not be in what shows no link" in {
    found(s"<nowiki>$A</nowiki> <!--$A--> <span title=\"$A\">b</span>") shouldBe empty
    found(s"[[b|$A]] [[File:c.jpg|link=$A]] [[File:c.jpg|alt=$A]]") shouldBe empty
    found(s"{{t|$A?b=c}} {{t{{{$A}}}}}") shouldBe empty
  }

  it should "be in a footnote where no other link is" in {
    found(s"[[b|$A <ref>$B/1</ref> {{t|$A<ref>$B/2</ref>}}]]") shouldBe Vector(s"$B/1", s"$B/2")
    found(s"[[File:c.jpg|a [[b|$A<ref>$B/1</ref>]]|alt=$A<ref>$B/2</ref>]]") shouldBe
      Vector(s"$B/1", s"$B/2")
  }

  it should "be found with a comment in the only mark of an address" in {
    targets("[/<!--c-->/a.example b]") shouldBe Vector("//a.example")
  }

  it should "be in the caption of a file" in {
    found(s"[[File:c.jpg|thumb|$A b [$B c]]]") shouldBe Vector(A, s"[$B c]")
  }

  it should "be read in a file before the text is parted" in {
    links(s"[[File:c.jpg|thumb|a [$A|b c] d]]") shouldBe Vector(Vector(s"[$A|b c]", s"$A|b", "c"))
    links(s"[[File:c.jpg|[$A b|c] $B|d]]").map(_.head) shouldBe Vector(s"[$A b|c]", B)
    found(s"[[File:c.jpg|link=[$A b]|c [$B|d]]") shouldBe Vector(B)
    found(s"[[File:c.jpg|[$A {{t|$B}}|c]]]") shouldBe Vector(s"[$A {{t|$B}}|c]", B)
  }

  it should "not go over the end of a heading" in {
    found(s"==$A/a==") shouldBe Vector(s"$A/a")
    found(s"==$A/a=== <!--c--> \n=$B=") shouldBe Vector(s"$A/a=", B)
    found(s"==[$A b==\n$B/c==") shouldBe Vector(A, s"$B/c==")
    found(s"{{t|\n==$A==\n}}") shouldBe Vector(A)
  }

  it should "not go over the border of a cell, nor be among its attributes" in {
    found(s"{|\n| $A/a || b\n|}") shouldBe Vector(s"$A/a")
    found(s"{|\n| $A/a||b\n|}") shouldBe Vector(s"$A/a")
    found(s"{|\n| [$A b || c]\n|}") shouldBe Vector(A)
    found(s"{| class=$A\n|- id=$A\n| title=$A | $B\n|+ $A/c\n|}") shouldBe Vector(B, s"$A/c")
    found(s"<table><tr><td>[$A b<td>c]</table>") shouldBe Vector(A)
    found(s"<ref>\n{|\n| $A/a||b\n|}</ref>|c $B|d") shouldBe Vector(s"$A/a", s"$B|d")
  }

  "The target of a link" should "be its address as MediaWiki links it" in {
    targets("[https://exam<!--x-->ple.org/a|b b]") shouldBe Vector("https://example.org/a%7Cb")
    targets(s"$A/a&amp;b") shouldBe Vector(s"$A/a&b")
    found("https://exam<!--x-->ple.org") shouldBe Vector("https://exam<!--x-->ple.org")
  }

  it should "keep a call as it is written" in {
    targets(s"[$A/{{t|a b}}/c d]") shouldBe Vector(s"$A/{{t|a b}}/c")
    targets(s"$A{{dead link}} $B/{{{1|}}}") shouldBe Vector(s"$A{{dead link}}", s"$B/{{{1|}}}")
  }

  it should "be read in a page that is transcluded" in {
    val text = s"<noinclude>$A</noinclude><includeonly>$B</includeonly>"
    Wikitext.parseTranscluded(text, syntax).webLinks.map(_.target) shouldBe Vector(B)
  }

  it should "be told from other links by the wiki's own names" in {
    val file = NamespaceInfo(Namespace.File, "Файл", Some("File"), NamespaceInfo.Case.FirstLetter)
    val titles =
      TitleCodec(Vector(file), Vector(SiteInfo.NamespaceAlias(Namespace.File, "Зображення")))
    val options = Map("img_link" -> Set(MarkupWords.Word("посилання=$1", caseSensitive = true)))
    val words = MarkupWords(Set.empty, Map.empty, Map.empty, options, Vector("https://"), Set.empty)
    val wiki = WikiSyntax.of(titles, words)
    def read(text: String, syntax: WikiSyntax) =
      val page = Wikitext.parse(text, syntax)
      page.webLinks.map(link => page.text(link.span))

    for name <- Vector("Файл", "файл", "Зображення", "File") do
      withClue(name):
        read(s"[[$name:c.jpg|[$A b] c]]", wiki) shouldBe Vector(s"[$A b]")
        read(s"[[$name:c.jpg|посилання=$A|$B]]", wiki) shouldBe Vector(B)
    // Without such a namespace it is a link to a page, and its words hold no other link.
    read(s"[[Файл:c.jpg|[$A b] c]]", syntax) shouldBe empty
  }
