package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.concurrent.FutureTask

import scala.collection.immutable.SeqMap

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.*

class TemplateCallSpec extends AnyFlatSpec with Matchers:

  private def namespace(
      id: Namespace,
      name: String,
      canonical: String,
      caseRule: NamespaceInfo.Case = NamespaceInfo.Case.FirstLetter
  ): NamespaceInfo =
    NamespaceInfo(id, name, Some(canonical), caseRule, content = false, subpages = true)

  private val namespaces = Vector(
    namespace(Namespace.Talk, "Обговорення", "Talk"),
    namespace(Namespace.User, "Користувач", "User"),
    namespace(Namespace.File, "Файл", "File"),
    namespace(Namespace.Template, "Шаблон", "Template"),
    namespace(Namespace.Special, "Спеціальна", "Special")
  )

  private val interwiki =
    Vector(SiteInfo.Interwiki("w", "https://example.org/$1", local = false, language = None))

  private val syntax = WikiSyntax.wikimedia(TitleCodec(namespaces, Vector.empty, interwiki))

  private def parse(source: String): Document = Wikitext.parse(source, syntax)

  /** The one call of `source` that is not inside another. */
  private def call(source: String): TemplateCall = parse(source).templates.head

  private def names(source: String, asked: String): Vector[String] =
    parse(source).templates(asked).map(_.name)

  behavior of "Document.templates"

  private val spellings = Vector(
    "{{ВЛП-рядок}}" -> "ВЛП-рядок",
    "{{ вЛП-рядок\n}}" -> "вЛП-рядок",
    "{{Шаблон:ВЛП-рядок}}" -> "Шаблон:ВЛП-рядок",
    "{{template:ВЛП-рядок}}" -> "template:ВЛП-рядок",
    "{{subst:ВЛП-рядок}}" -> "subst:ВЛП-рядок",
    "{{ SafeSubst: ВЛП-рядок }}" -> "SafeSubst: ВЛП-рядок",
    "{{msgnw:ВЛП-рядок}}" -> "msgnw:ВЛП-рядок",
    "{{subst:MSG:raw:ВЛП-рядок}}" -> "subst:MSG:raw:ВЛП-рядок",
    "{{ВЛП-рядок#a}}" -> "ВЛП-рядок#a",
    "{{ВЛП-рядок\u00a0}}" -> "ВЛП-рядок\u00a0",
    "{{ВЛП<!--c-->-рядок}}" -> "ВЛП-рядок",
    "{{ВЛП-рядок\u200e}}" -> "ВЛП-рядок\u200e"
  )

  Vector("ВЛП-рядок", "Шаблон:ВЛП-рядок", "Template:ВЛП-рядок", "вЛП-рядок").foreach: asked =>
    it should s"find every spelling of a call by $asked" in
      spellings.foreach: (source, name) =>
        withClue(s"$source: "):
          names(source, asked) shouldBe Vector(name)

  it should "read _ as a space" in {
    names("{{example row}}{{Example_row}}", "Example_row") shouldBe
      Vector("example row", "Example_row")
  }

  it should "give the case of the first letter only" in {
    names("{{влп-рядок}}", "ВЛП-рядок") shouldBe empty
  }

  it should "keep the case of the first letter where the template namespace keeps it" in {
    val sensitive = namespace(
      Namespace.Template,
      "Шаблон",
      "Template",
      NamespaceInfo.Case.CaseSensitive
    )
    val page = Wikitext.parse("{{a}}{{A}}", WikiSyntax.wikimedia(TitleCodec(Vector(sensitive))))
    page.templates("a").map(_.name) shouldBe Vector("a")
  }

  it should "leave out pages of other namespaces and what is no markup" in {
    Vector(
      "{{:ВЛП-рядок}}",
      "{{Користувач:ВЛП-рядок}}",
      "<!--{{ВЛП-рядок}}-->",
      "<nowiki>{{ВЛП-рядок}}</nowiki>",
      "{{{ВЛП-рядок}}}"
    ).foreach: source =>
      withClue(s"$source: "):
        names(source, "ВЛП-рядок") shouldBe empty
  }

  it should "find calls at any depth" in {
    names("<ref>{{a|1}}</ref>{{b|{{a|2}}}}[[c|{{a|3}}]]", "a") shouldBe Vector("a", "a", "a")
  }

  it should "give every call, functions and names no page can have included" in {
    parse("{{a|{{#if:b|c}}}}{{}}").templates.map(_.name) shouldBe Vector("a", "#if:b", "")
  }

  it should "find nothing by a name that is no template's" in {
    Vector("", "a[b", "#if:a", "w:a", "/a").foreach: asked =>
      withClue(s"$asked: "):
        parse("{{}}{{a[b}}{{#if:a}}{{w:a}}{{/a}}").templates(asked) shouldBe empty
  }

  it should "read a page for several threads at once" in {
    val source = "{{a|b={{c|[[d]]}}}}{{a_b}}[[{{a}}]]" * 100
    val alone = parse(source).templates.map(call => (call.title, call.node, call.values))
    val page = parse(source)
    val threads = Vector.fill(8)(
      FutureTask(() =>
        page.templates.map: call =>
          (call.title, call.node, call.values)
      )
    )
    threads.foreach(Thread(_).start())
    threads.foreach(_.get shouldBe alone)
  }

  behavior of "TemplateCall.node"

  it should "be the node among those of the document, with its links" in
    Vector(
      "{{a[[{{b}}]]}}",
      "{{a|b=[[c|{{d}}]]|[[e]]}}",
      "[[a|{{b|[[c]]}}]]",
      "<ref>{{a|[[b]]}}</ref>"
    ).foreach: source =>
      withClue(s"$source: "):
        val page = parse(source)
        page.templates.map(_.node) shouldBe
          page.all.collect { case node: Node.Template => node }.toVector

  it should "hold the links of the name" in {
    val outer = call("{{a[[{{b}}]]}}")
    outer.node.name.nodes.map(_.span) shouldBe Vector(Span(2, 3), Span(3, 12))
    outer.isCallable shouldBe false
    outer.name shouldBe "a[[{{b}}]]"
  }

  behavior of "TemplateCall.title"

  it should "be the page that is called" in {
    call("{{a}}").title shouldBe Some(PageTitle("Шаблон:A"))
    call("{{:a}}").title shouldBe Some(PageTitle("A"))
    call("{{user:a}}").title shouldBe Some(PageTitle("Користувач:A"))
    call("{{a:b}}").title shouldBe Some(PageTitle("Шаблон:A:b"))
    call("{{a&amp;b}}").title shouldBe Some(PageTitle("Шаблон:A&b"))
  }

  it should "have a ? for U+007F" in {
    call("{{a\u007f}}").title shouldBe Some(PageTitle("Шаблон:A?"))
  }

  it should "be the page before a #, whatever follows it" in
    Vector(
      "{{a#[b}}",
      "{{a#[[b]]}}",
      "{{a#<nowiki/>}}",
      "{{a#<ref>b</ref>|c}}",
      "{{a#[[{{b}}]]}}",
      "{{a&#35;[[b]]}}",
      "{{a&num;[[b]]}}",
      "{{a&#<!--b-->35;[[c]]}}",
      "{{a#\n== [[b]] ==\n}}",
      "{{a&#35;\n== [[b]] ==\n}}",
      "{{a#\n== b<nowiki/> ==\n}}",
      "{{a#\n== -{b\n== c ==\n}- ==\n}}"
    ).foreach: source =>
      withClue(s"$source: "):
        val outer = parse(source).templates.head
        outer.title shouldBe Some(PageTitle("Шаблон:A"))
        outer.isCallable shouldBe true

  it should "be the page before a # in a heading's line" in {
    call("{{\n==a#[[b]]==\n}}").title shouldBe Some(PageTitle("Шаблон:==a"))
  }

  it should "be None for a page of another wiki, which can be called" in {
    call("{{w:a}}").title shouldBe None
    call("{{w:a}}").isCallable shouldBe true
  }

  it should "read a character by its name" in {
    call("{{caf&eacute;}}").title shouldBe Some(PageTitle("Шаблон:Café"))
    call("{{a&NotEqualTilde;}}").title shouldBe Some(PageTitle("Шаблон:A\u2242\u0338"))
    call("{{a#caf&eacute;}}").title shouldBe Some(PageTitle("Шаблон:A"))
  }

  it should "be None for a name that no character has" in {
    call("{{caf&nosuch;}}").title shouldBe None
    call("{{caf&nosuch;}}").isCallable shouldBe false
  }

  it should "be None for a subpage name, which needs the page's own title" in
    Vector("{{/a}}", "{{../a}}", "{{../../}}").foreach: source =>
      withClue(s"$source: "):
        call(source).title shouldBe None
        call(source).isCallable shouldBe true
        call(source).isFunction shouldBe false

  behavior of "TemplateCall.isCallable"

  it should "be false for a plain name that no page can have" in
    Vector(
      "{{foo[bar}}",
      "{{}}",
      "{{a\nb}}",
      "{{a%20b}}",
      "{{a&lt;b}}",
      "{{[[a]]}}",
      "{{a<nowiki/>}}",
      "{{\n== [[a]] ==\n}}",
      "{{\n== a<nowiki/> ==\n}}",
      "{{\n== -{a\n== b ==\n}- ==\n}}",
      "{{a[[b#c]]}}",
      "{{a[#[[b]]}}",
      "{{a<nowiki/>#b}}",
      "{{a\n== [[b]] # ==\n}}",
      "{{a%23[[b]]}}",
      "{{a#\ufffd[[b]]}}",
      "{{a#[[b]]\ufffd}}",
      "{{/a[b}}",
      "{{talk:file:a}}",
      "{{Шаблон:}}"
    ).foreach: source =>
      withClue(s"$source: "):
        call(source).isCallable shouldBe false
        call(source).title shouldBe None

  it should "be true for a name with a template or a parameter in it" in
    Vector("{{a{{b}}}}", "{{a[{{{1}}}}}", "{{subst:{{b}}}}", "{{\n== {{b}} ==\n}}").foreach:
      source =>
        withClue(s"$source: "):
          call(source).isCallable shouldBe true
          call(source).title shouldBe None
          call(source).isFunction shouldBe false

  behavior of "TemplateCall.isFunction"

  it should "be true for a function or a variable of the wiki" in
    Vector(
      "{{#if:a|b}}",
      "{{#nosuch:x}}",
      "{{lc:A}}",
      "{{LC：A}}",
      "{{PAGENAME}}",
      "{{PAGENAME:a}}",
      "{{!}}",
      "{{subst:PAGENAME}}",
      "{{safesubst:#if:a}}",
      "{{msg:lc:A}}",
      "{{#if:{{{a|}}}|b}}",
      "{{lc:{{a}}}}",
      "{{DEFAULTSORT:{{PAGENAME}}}}"
    ).foreach: source =>
      withClue(s"$source: "):
        call(source).isFunction shouldBe true
        call(source).isCallable shouldBe true
        call(source).title shouldBe None

  it should "be false for a template" in
    Vector("{{pagename}}", "{{PAGENAME|a}}", "{{lc :A}}", "{{a:b}}", "{{if}}").foreach: source =>
      withClue(s"$source: "):
        call(source).isFunction shouldBe false
        call(source).title should not be None

  it should "be false for the word of a function that needs its #, without it" in {
    call("{{if:x}}").isFunction shouldBe false
    call("{{if:x}}").title shouldBe Some(PageTitle("Шаблон:If:x"))
    call("{{Special:A}}").isFunction shouldBe false
    call("{{Special:A}}").title shouldBe Some(PageTitle("Спеціальна:A"))
    names("{{special:a/b}}", "Special:A/b") shouldBe Vector("special:a/b")
    call("{{#special:A}}").isFunction shouldBe true
  }

  private def ofWords(source: String, functions: String*): Vector[TemplateCall] =
    ofWiki(source, functions.map(word => word -> Vector(word)).toMap, Map.empty)

  private def ofWiki(
      source: String,
      functions: Map[String, Vector[String]],
      others: Map[String, Vector[String]]
  ): Vector[TemplateCall] =
    def words(texts: Vector[String]) = texts.map(MarkupWords.Word(_, caseSensitive = false)).toSet
    val magicWords = MarkupWords(
      Set.empty,
      functions.view.mapValues(words).toMap,
      Map.empty,
      others.view.mapValues(words).toMap,
      Vector.empty,
      Set.empty
    )
    Wikitext.parse(source, WikiSyntax.of(TitleCodec(namespaces), magicWords)).templates

  it should "go by the wiki's own words" in {
    val calls = ofWords("{{#якщо:a|b}}{{#ЯКЩО:a|b}}{{якщо:a|b}}", "#якщо")
    calls.map(_.isFunction) shouldBe Vector(true, true, false)
    calls.flatMap(_.title) shouldBe Vector(PageTitle("Шаблон:Якщо:a"))
  }

  it should "go by the wiki's own words for how a page is put in" in {
    val others = Map(
      "subst" -> Vector("ПІДСТ:", "SUBST:"),
      "msgnw" -> Vector("НОВНУТР:"),
      "raw" -> Vector("СИРИЙ:")
    )
    Vector("{{ПІДСТ:А}}", "{{ підст: А }}", "{{subst:А}}", "{{новнутр:А}}", "{{НОВНУТР:Сирий:А}}")
      .foreach: source =>
        withClue(s"$source: "):
          ofWiki(source, Map.empty, others).flatMap(_.title) shouldBe Vector(PageTitle("Шаблон:А"))
    ofWiki("{{msgnw:А}}", Map.empty, others).flatMap(_.title) shouldBe
      Vector(PageTitle("Шаблон:Msgnw:А"))
  }

  it should "take the English words where the wiki's are not given" in {
    ofWiki("{{subst:А}}{{msg:А}}", Map.empty, Map.empty).flatMap(_.title) shouldBe
      Vector(PageTitle("Шаблон:А"), PageTitle("Шаблон:А"))
  }

  it should "be true for a function's word that is a namespace's name too" in {
    ofWords("{{спеціальна:A}}", "Спеціальна").map(_.isFunction) shouldBe Vector(true)
  }

  behavior of "TemplateCall.isCallable"

  it should "be false for a link or a tag with a call inside it" in
    Vector("{{[[{{a}}]]}}", "{{a<ref>{{b}}</ref>}}").foreach: source =>
      withClue(s"$source: "):
        call(source).isCallable shouldBe false

  it should "be true for a link or a tag with a call beside it" in
    Vector("{{{{a}}[[b]]}}", "{{a<ref/>{{{1}}}}}").foreach: source =>
      withClue(s"$source: "):
        call(source).isCallable shouldBe true

  behavior of "TemplateCall.values"

  private def values(source: String): Vector[(String, String)] = call(source).values.toVector

  it should "number the arguments without a name among themselves" in {
    values("{{t|a|x=1|b}}") shouldBe Vector("1" -> "a", "x" -> "1", "2" -> "b")
  }

  it should "give the last value of a name given twice, at the place of the first" in {
    call("{{t|x=1|x=2}}").value("x") shouldBe Some("2")
    call("{{t|a|1=b}}").value("1") shouldBe Some("b")
    call("{{t|1=b|a}}").value("1") shouldBe Some("a")
    values("{{t|x=1|y=2|x=3}}") shouldBe Vector("x" -> "3", "y" -> "2")
  }

  it should "tell an empty value from a missing one" in {
    call("{{t|x=}}").value("x") shouldBe Some("")
    call("{{t|x=}}").value("y") shouldBe None
    call("{{t|}}").value("1") shouldBe Some("")
    call("{{t}}").values shouldBe SeqMap.empty[String, String]
  }

  it should "cut the blanks of a named value and keep those of one without a name" in {
    values("{{t| a |x= b \n}}") shouldBe Vector("1" -> " a ", "x" -> "b")
    values("{{t| x\t= b }}") shouldBe Vector("x" -> "b")
  }

  it should "keep a no-break space in a name and in a value" in {
    values("{{t|\u00a0x = b\u00a0}}") shouldBe Vector("\u00a0x" -> "b\u00a0")
  }

  it should "leave out comments, at any depth" in {
    call("{{t|x=a<!--c-->b}}").value("x") shouldBe Some("ab")
    call("{{t|x<!--c-->=<!--d--> b }}").value("x") shouldBe Some("b")
    call("{{t|a\n<!--c-->\nb}}").value("1") shouldBe Some("a\nb")
    call("{{t|{{u|<!--c-->a}}}}").value("1") shouldBe Some("{{u|a}}")
    call("{{t|[[a<!--c-->|b<!--d-->]]}}").value("1") shouldBe Some("[[a|b]]")
    call("{{t|[<!--]]-->[a]<!--c-->]}}").value("1") shouldBe Some("[[a]]")
    call("{{t|[[File:a|b<!--c-->|[[d<!--e-->]]]]}}").value("1") shouldBe
      Some("[[File:a|b|[[d]]]]")
  }

  it should "leave out what a page that is viewed does not take as text" in {
    call("{{t|<noinclude>a</noinclude><includeonly>b</includeonly>c}}").value("1") shouldBe
      Some("ac")
  }

  it should "give the source as it is written, a tag with all that is in it" in {
    val value = "{{u|x}} {{{p|}}} <ref>r<!--c--></ref> <nowiki><!--n--></nowiki>"
    call(s"{{t|$value}}").value("1") shouldBe Some(value)
  }

  it should "give the arguments of a function after its name" in {
    val function = call("{{#if:a|b|c}}")
    function.name shouldBe "#if:a"
    function.values.toVector shouldBe Vector("1" -> "b", "2" -> "c")
  }
