package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

class EditSpec extends AnyFlatSpec with Matchers:

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  /** The spec of the Java module notes each `source`. */
  protected def parse(source: String): Document = Wikitext.parse(source, syntax)

  /** `source` after `name` is set in its first call of `t`. */
  private def after(source: String, name: String, value: String): String =
    val page = parse(source)
    page.edited(Vector(page.templates("t").head.set(name, value)))

  private final case class Row(source: String, name: String, value: String, after: String)

  private def check(rows: Row*): Unit = rows.foreach: row =>
    withClue(s"${row.source} ${row.name}: "):
      after(row.source, row.name, row.value) shouldBe row.after
      parse(row.after).templates("t").head.value(row.name) shouldBe Some(row.value)

  behavior of "TemplateCall.set"

  it should "change the value and keep the blanks around it" in check(
    Row("{{t\n| a = 1\n| b = 2\n}}", "a", "9", "{{t\n| a = 9\n| b = 2\n}}"),
    Row("{{t\n| a = \n}}", "a", "9", "{{t\n| a = 9\n}}"),
    Row("{{t\n| a =\n}}", "a", "9", "{{t\n| a =9\n}}"),
    Row("{{t| a = 1 }}", "a", "", "{{t| a =  }}"),
    Row("{{t|a=\n1\n}}", "a", "9", "{{t|a=\n9\n}}"),
    Row("😀{{t|a=1}}😀", "a", "😀", "😀{{t|a=😀}}😀")
  )

  it should "change the last of the parameters with one name" in check(
    Row("{{t|a=1|a=2}}", "a", "9", "{{t|a=1|a=9}}"),
    Row("{{t|x|1=y}}", "1", "z", "{{t|x|1=z}}"),
    Row("{{t|1=y|x}}", "1", "z", "{{t|1=y|z}}")
  )

  it should "keep the comments at the ends of a value and drop those inside" in check(
    Row("{{t\n| a = <!-- note -->\n}}", "a", "9", "{{t\n| a = 9<!-- note -->\n}}"),
    Row("{{t|a=<!--c--> 1 <!--d-->}}", "a", "9", "{{t|a=<!--c--> 9 <!--d-->}}"),
    Row("{{t|a=1<!--c-->2}}", "a", "9", "{{t|a=9}}"),
    Row("{{t|a=\n<!--c-->\n}}", "a", "9", "{{t|a=9\n<!--c-->\n}}"),
    Row("{{t|<!--c-->x<!--d-->}}", "1", " z", "{{t|<!--c--> z<!--d-->}}"),
    Row("{{t|<!--c-->}}", "1", "z", "{{t|z<!--c-->}}"),
    Row("{{t|a=<noinclude>1</noinclude>}}", "a", "9", "{{t|a=<noinclude>9</noinclude>}}")
  )

  it should "add a parameter laid out as the last named one" in check(
    Row(
      "{{t\n| a    = 1\n| bb   = 2\n}}",
      "ccc",
      "3",
      "{{t\n| a    = 1\n| bb   = 2\n| ccc  = 3\n}}"
    ),
    Row("{{t\n| a = 1}}", "b", "2", "{{t\n| a = 1\n| b = 2}}"),
    Row("{{t\n| a = 1\n}}", "long", "2", "{{t\n| a = 1\n| long = 2\n}}"),
    Row("{{t\n| a = \n}}", "b", "2", "{{t\n| a = \n| b = 2\n}}"),
    Row("{{t\n  | a = 1\n}}", "b", "2", "{{t\n  | a = 1\n  | b = 2\n}}"),
    Row("{{t\n  | a = 1}}", "b", "2", "{{t\n  | a = 1\n  | b = 2}}"),
    Row("{{t\n  | a = 1\n  }}", "b", "2", "{{t\n  | a = 1\n  | b = 2\n  }}"),
    Row("{{t|a=1}}", "b", "2", "{{t|a=1|b=2}}"),
    Row("{{t|long=1}}", "b", "2", "{{t|long=1|b=2}}"),
    Row("{{t|a\t=1}}", "b", "2", "{{t|a\t=1|b\t=2}}"),
    Row("{{t}}", "b", "2", "{{t|b=2}}"),
    Row("{{t|x}}", "3", "2", "{{t|x|3=2}}"),
    Row("{{t\n| a = 1\n|x }}", "b", "2", "{{t\n| a = 1\n|x | b = 2\n}}")
  )

  it should "keep a parameter without a name as it is where it can" in check(
    Row("{{t|x|y}}", "1", "z", "{{t|z|y}}"),
    Row("{{t| x |y}}", "1", " z\n", "{{t| z\n|y}}"),
    Row("{{t|x}}", "1", "{{b|c=d}}", "{{t|{{b|c=d}}}}"),
    Row("{{t|x|y}}", "2", "", "{{t|x|}}")
  )

  it should "name a parameter whose value has a =, and those without a name after it" in check(
    Row("{{t|x|y}}", "1", "a=b", "{{t|1=a=b|2=y}}"),
    Row("{{t|x|y}}", "2", "a=b", "{{t|x|2=a=b}}"),
    Row("{{t|x|c=1|y|<!--c-->z}}", "1", "a=b", "{{t|1=a=b|c=1|2=y|3=<!--c-->z}}")
  )

  it should "refuse to name a parameter whose blanks would be lost" in {
    refusal("{{t|x| y}}", "1", "a=b")
    refusal("{{t|x}}", "1", " a=b")
  }

  it should "take calls, links and closed tags as values" in
    Vector(
      "[[b|c]]",
      "{{b|c}}",
      "{{b|c=d}}",
      "<ref>b</ref>",
      "<ref name=b />",
      "<nowiki>|}}</nowiki>",
      "a<br>b",
      "a < b > c",
      "a\n== b ==\nc",
      "=",
      "{",
      "a]]"
    ).foreach: value =>
      check(Row("{{t|a=1}}.", "a", value, s"{{t|a=$value}}."))

  it should "change nothing for the value that is there" in {
    after("{{t|a=1<!--c-->2}}", "a", "12") shouldBe "{{t|a=1<!--c-->2}}"
    after("{{t|a <nowiki>}}", "1", "a <nowiki>") shouldBe "{{t|a <nowiki>}}"
  }

  /** The message with which the value is refused. */
  private def refusal(source: String, name: String, value: String): String =
    val call = parse(source).templates("t").head
    withClue(s"$source $name $value: "):
      the[IllegalArgumentException].thrownBy(call.set(name, value)).getMessage

  it should "refuse a value that would not be read back, and name the parameter only" in
    Vector(
      "zz|b",
      "zz}}",
      "zz}",
      "{{zz",
      "[[zz",
      "-{zz",
      "<!--",
      "zz<!--b-->",
      "<nowiki>",
      "zz <ref name=b",
      "<ref",
      "</noinclude",
      "<includeonly>zz</includeonly>",
      " zz",
      "zz\n",
      "zz\n=b"
    ).foreach: value =>
      Vector("{{t|param=1}}", "{{t}}").foreach: source =>
        val message = refusal(source, "param", value)
        message should include("param")
        message should not include value.trim
        message should not include "zz"

  it should "refuse a name that would not be read back" in
    Vector("a=b", "a|b", " a", "a\n", "a}}", "{{a", "<!--a-->", "<ref").foreach: name =>
      refusal("{{t\n| c = 1}}", name, "2")

  it should "refuse a value that a line's start would make a heading of" in {
    refusal("{{t|a=\n1}}", "a", "== b ==")
    check(Row("{{t|a=1}}", "a", "== b ==", "{{t|a=== b ==}}"))
  }

  it should "refuse a call that is of no template" in
    Vector("{{#if:a|1=b}}", "{{PAGENAME}}", "{{lc:A}}", "{{a[b}}").foreach: source =>
      withClue(s"$source: "):
        an[IllegalArgumentException] should be thrownBy
          parse(source).templates.head.set("1", "c")

  it should "add a parameter whose name and value make a mark only without the = between them" in
    check(
      Row("<ref>{{t}}</ref>", "</ref", ">", "<ref>{{t|</ref=>}}</ref>"),
      Row("{{t}}", "<noinc", "lude>", "{{t|<noinc=lude>}}")
    )

  it should "refuse what would close a tag that is open before the value" in {
    refusal("<ref>{{t|a=1}}</ref>", "a", "<ref>b</ref>")
    refusal("<ref>{{t}}</ref>", "a", "</REF >")
    refusal("<pre> {{t|a=1}}", "a", "<pre>b</pre>")
    refusal("<pre </pre>{{t|a=1}}", "a", "</pre>")
    refusal("{{t|b=<pre>|a=1}}", "a", "<nowiki></pre></nowiki>")
    refusal("<INCLUDEONLY>{{t|a=1}}", "a", "</includeonly>")
    check(
      Row("<ref>b</ref>{{t|a=1}}", "a", "<ref>c</ref>", "<ref>b</ref>{{t|a=<ref>c</ref>}}"),
      Row("{{t|a=1}}<pre>", "a", "<pre>c</pre>", "{{t|a=<pre>c</pre>}}<pre>")
    )
  }

  it should "refuse to take away one half of a pair of marks" in
    Vector(
      "{{t|a=<noinclude>1</noinclude>2}} rest",
      "{{t|a=<onlyinclude>1</onlyinclude>2|b=3}} rest",
      "{{t|a=1<noinclude>2</noinclude>}}",
      "{{t|a=1<includeonly>2</includeonly>3}}"
    ).foreach: source =>
      refusal(source, "a", "9")

  it should "refuse every mark of transclusion in a value" in
    Vector(
      "<noinclude>",
      "1</noinclude>",
      "<onlyinclude>",
      "<includeonly>",
      "</includeonly>",
      "<noinclude>1</noinclude>",
      "<nowiki></onlyinclude></nowiki>",
      "<ref><NOINCLUDE /></ref>"
    ).foreach: value =>
      refusal("{{t|a=1}}", "a", value)
      refusal("{{t}}", "a", value)

  it should "refuse what would change the page where it is transcluded" in {
    refusal("<includeonly><pre></includeonly>{{t|a=1}}", "a", "<pre>b</pre>")
    refusal("<includeonly><pre></includeonly>{{t|a=b</pre>}}", "a", "1")
    refusal("<includeonly><!--</includeonly>{{t|a=1}}", "a", "b --> c")
    refusal("[[c|<noinclude>{{t|a=</noinclude>1<noinclude>}}</noinclude>", "a", "b]]")
    refusal("{{b|<noinclude>{{t|</noinclude>x}}", "c", "1")
    refusal("{{t|<includeonly>a=</includeonly>x|y}}", "1", "b=c")
    val closed = "<noinclude>{{c}}</noinclude><ref name=b /><ref>c</ref>"
    check(Row(s"$closed{{t|a=1}}", "a", "<ref>[[c]]</ref>", s"$closed{{t|a=<ref>[[c]]</ref>}}"))
  }

  it should "refuse a > that would end a tag before the value" in {
    refusal("<noinclude {{t|a=1}}", "a", "b > c")
    refusal("<poem><ref {{t|a=1}}</poem>", "a", "<br/>")
    check(Row("<ref >{{t|a=1}}", "a", "b > c", "<ref >{{t|a=b > c}}"))
  }

  it should "refuse a new line that would make a tag of the last value" in {
    refusal("{{t\n| a = <ref}} b></ref>", "b", "2")
  }

  it should "refuse where MediaWiki would open no further bracket" in {
    refusal("{{b|" * 4998 + "{{t|a=1}}", "a", "{{c}}")
    refusal("{{b|" * 4999 + "{{t}}", "a", "{{c}}")
    refusal("[[a" * 5000 + "{{t|a=1}}", "a", "[[c]]")
    val many = "{{b|[[c]]}}" * 6000
    check(Row(s"$many{{t|a=1}}", "a", "[[c]]", s"$many{{t|a=[[c]]}}"))
  }

  it should "refuse a new parameter whose | would be text in the last bracket that opens" in {
    val open = "{{b|" * 4999
    refusal(s"$open{{t}}", "a", "1") should include("too many brackets")
    // Others see no comment here.
    refusal(s"<noinclude><!--</noinclude>$open<noinclude>--></noinclude>{{t}}", "a", "1") should
      include("too many brackets")
    val fewer = "{{b|" * 4998
    check(
      Row(s"$fewer{{t}}", "a", "1", s"$fewer{{t|a=1}}"),
      Row(s"$fewer{{t|a=1}}", "a", "2", s"$fewer{{t|a=2}}")
    )
  }

  /** Pages with more brackets in text that is not read than MediaWiki opens. */
  private val fullPages = Vector(
    "a gallery" -> s"<gallery>\n${"File:A.jpg|[[b]]\n" * 5001}</gallery>",
    "a comment" -> s"<!--${"{{b}}" * 5100}-->",
    "a <nowiki>" -> s"<nowiki>${"[[b]]" * 5001}</nowiki>",
    "a formula" -> s"<math>${"{{b}}" * 5001}</math>"
  )

  it should "set a value without brackets however many the page has" in fullPages.foreach:
    (what, full) =>
      withClue(s"$what: "):
        check(
          Row(s"$full{{t|a=1}}", "a", "2", s"$full{{t|a=2}}"),
          Row(s"$full{{t|a=1}}", "b", "2", s"$full{{t|a=1|b=2}}"),
          Row(s"$full{{t|x}}", "1", "y", s"$full{{t|y}}"),
          Row(s"$full{{t|x}}", "1", "b=c", s"$full{{t|1=b=c}}"),
          Row(s"$full{{t|a=1<!--[[c]]-->}}", "a", "2", s"$full{{t|a=2<!--[[c]]-->}}"),
          Row(s"$full{{t|a=1}}", "a", "[2]", s"$full{{t|a=[2]}}")
        )

  it should "set a value without brackets beside as many that only others see" in {
    val full = s"<includeonly>${"{{b}}" * 5001}</includeonly>"
    check(Row(s"$full{{t|a=1}}", "a", "2", s"$full{{t|a=2}}"))
    refusal(s"$full{{t|a=1}}", "a", "[[c]]") should include("too many brackets")
  }

  it should "refuse a value or a new name with brackets on such a page" in fullPages.foreach:
    (what, full) =>
      withClue(s"$what: "):
        refusal(s"$full{{t|a=1}}", "a", "[[c]]") should include("too many brackets")
        refusal(s"$full{{t|a=1}}", "b", "{{c}}") should include("too many brackets")
        refusal(s"$full{{t|x}}", "1", "[[c]]") should include("too many brackets")
        refusal(s"$full{{t|a=1}}", "{{c}}", "2") should include("too many brackets")

  behavior of "TemplateCall.remove"

  /** `source` after `name` is removed from its first call of `t`. */
  private def without(source: String, name: String): String =
    val page = parse(source)
    page.edited(Vector(page.templates("t").head.remove(name)))

  private def checkRemoved(rows: (String, String, String)*): Unit = rows.foreach:
    (source, name, after) =>
      withClue(s"$source $name: "):
        without(source, name) shouldBe after
        parse(after).templates("t").head.value(name) shouldBe None

  it should "take the parameter from its | to the next one or the end" in checkRemoved(
    ("{{t\n| a = 1\n| b = 2\n}}", "a", "{{t\n| b = 2\n}}"),
    ("{{t\n| a = 1\n| b = 2\n}}", "b", "{{t\n| a = 1\n}}"),
    ("{{t\n| a = 1\n| b = 2}}", "b", "{{t\n| a = 1\n}}"),
    ("{{t|a=1}}", "a", "{{t}}"),
    ("{{t|a=1<!--c-->|<!--d-->b<!--e-->=2|c=3}}", "b", "{{t|a=1<!--c-->|c=3}}"),
    ("{{t|a={{t|a=1|b=2}}|b=3}}", "b", "{{t|a={{t|a=1|b=2}}}}"),
    ("{{t|a=[[b|c]]|b=<ref>|</ref>}}", "a", "{{t|b=<ref>|</ref>}}")
  )

  it should "take all arguments of the name" in checkRemoved(
    ("{{t|a=1|b=2|a=3}}", "a", "{{t|b=2}}"),
    ("{{t|a=1|a=2}}", "a", "{{t}}"),
    ("{{t|x|1=y|z}}", "1", "{{t|2=z}}")
  )

  it should "write the numbers of those without a name after one without a name" in checkRemoved(
    ("{{t|x|y|z}}", "1", "{{t|2=y|3=z}}"),
    ("{{t|x|y|z}}", "3", "{{t|x|y}}"),
    ("{{t|x|a=1|y}}", "a", "{{t|x|y}}"),
    ("{{t|1=x|y}}", "1", "{{t}}"),
    ("{{t|2=x|y}}", "2", "{{t|y}}")
  )

  it should "change nothing in a call that lacks the parameter" in {
    without("{{t|a=1}}", "b") shouldBe "{{t|a=1}}"
    without("{{t|a=<noinclude>1</noinclude>}}", "b") shouldBe "{{t|a=<noinclude>1</noinclude>}}"
  }

  /** The message with which the removal is refused. */
  private def notRemoved(source: String, name: String): String =
    val call = parse(source).templates.head
    withClue(s"$source $name: "):
      the[IllegalArgumentException].thrownBy(call.remove(name)).getMessage

  it should "refuse where one without a name would lose its blanks, and name the parameter only" in {
    notRemoved("{{t|x| yy }}", "1") shouldBe "parameter \"1\" cannot be removed: " +
      "one without a name after it needs a name, by which it would lose its blanks"
  }

  it should "refuse a call that is of no template" in
    Vector("{{#if:a|1=b}}", "{{lc:A|1=b}}", "{{a[b|1=c}}").foreach(notRemoved(_, "1"))

  it should "refuse what would change the page where it is transcluded" in {
    notRemoved("{{t|a=<noinclude>1</noinclude>}}", "a")
    notRemoved("{{t|a=1|b=<noinclude>1</noinclude>}}", "a")
    notRemoved("{{t|a=1<includeonly>|b=2</includeonly>}}", "a")
    notRemoved("<includeonly><pre></includeonly>{{t|a=b</pre>}}", "a")
    notRemoved("<noinclude>c</noinclude>{{t|a=<pre>}}", "a")
    checkRemoved(("<noinclude>c</noinclude>{{t|a=1}}", "a", "<noinclude>c</noinclude>{{t}}"))
  }

  it should "refuse, as set does, to take away the --> of a <!--> that ends a hidden comment" in
    Vector("<!-->", "<!--->").foreach: comment =>
      val page = parse(
        s"<includeonly><!--</includeonly>{{a|b=<nowiki>$comment</nowiki>|c=1}} {{d|e=2}}"
      )
      val call = page.templates.head
      withClue(s"$comment: "):
        an[IllegalArgumentException] should be thrownBy call.remove("b")
        an[IllegalArgumentException] should be thrownBy call.set("b", "v")
        an[IllegalArgumentException] should be thrownBy call.set("b", "[[x]]")

  it should "take away a parameter with the name of a tag, which its = keeps from being one" in {
    checkRemoved(
      ("<noinclude>c</noinclude>{{t|a={{u|<ref=1}}}}", "a", "<noinclude>c</noinclude>{{t}}")
    )
    notRemoved("<noinclude>c</noinclude>{{t|a={{u|<ref}}}}", "a")
  }

  it should "refuse where the end of the call would be read into what stands before it" in {
    notRemoved("{{t|a=1}|b=2}}", "b")
    notRemoved("{{t|a=1}|b=2|c=3}}", "b")
    notRemoved("{{t|a={{{x}}|b=2}}", "b")
    notRemoved("{{ {{t}}}|b=2}}", "b")
    checkRemoved(("{{t|a=1}|b=2|c=3}}", "c", "{{t|a=1}|b=2}}"))
  }

  it should "refuse to make a variable of a template" in {
    notRemoved("{{PAGENAME|a=1}}", "a")
    notRemoved("{{PAGENAME|a=1|b=2}}", "a")
  }

  behavior of "Document.edited"

  it should "set, add and remove parameters of one call" in {
    val page = parse("{{t\n| a = 1\n| b = 2\n| c = 3\n}}")
    val call = page.templates.head
    val edits = Vector(call.set("a", "9"), call.remove("b"), call.set("d", "4"))
    edits.permutations.foreach:
      page.edited(_) shouldBe "{{t\n| a = 9\n| c = 3\n| d = 4\n}}"
  }

  it should "put a new parameter in the place of a last one that is removed" in {
    def changed(source: String) =
      val page = parse(source)
      val call = page.templates.head
      page.edited(Vector(call.set("c", "3"), call.set("d", "4"), call.remove("b")))
    changed("{{t\n| a = 1\n| b = 2}}") shouldBe "{{t\n| a = 1\n| c = 3\n| d = 4}}"
    changed("{{t|x\n| b = 2}}") shouldBe "{{t|x\n| c = 3\n| d = 4}}"
    changed("{{t|x|b=2}}") shouldBe "{{t|x|c=3|d=4}}"
  }

  it should "remove several parameters of one call" in {
    val page = parse("{{t|a=1|b=2|x|c=3}}")
    val call = page.templates.head
    page.edited(Vector("c", "a", "b").map(call.remove)) shouldBe "{{t|x}}"
    page.edited(Vector("c", "a", "b", "1").map(call.remove)) shouldBe "{{t}}"
  }

  it should "refuse to set and remove one parameter" in {
    val page = parse("{{t|a=1|b={{t|a=2}}|a=|x|y}}")
    val outer = page.templates.head
    val inner = page.templates.last
    refused(page, outer.set("a", "3"), outer.remove("a"))
    refused(page, outer.set("a", ""), outer.remove("a"))
    refused(page, outer.remove("a"), outer.remove("a"))
    refused(page, outer.remove("b", Swallowed.Drop), inner.set("a", "3"))
    refused(page, outer.remove("b", Swallowed.Drop), inner.set("c", "3"))
    refused(page, outer.remove("1"), outer.set("2", "z"))
  }

  it should "add a parameter that is missing beside a removal of it" in {
    val page = parse("{{t}}")
    val call = page.templates.head
    page.edited(Vector(call.remove("a"), call.set("a", "1"))) shouldBe "{{t|a=1}}"
  }

  it should "give the source for no edits" in {
    parse("a{{t}}").edited(Nil) shouldBe "a{{t}}"
  }

  it should "make edits of several calls in any order" in {
    val page = parse("{{t|a=1}} b {{t|a=2|c={{t|a=3}}}} d")
    val edits = page.templates.zipWithIndex.map((call, n) => call.set("a", s"new $n"))
    val changed = "{{t|a=new 0}} b {{t|a=new 1|c={{t|a=new 2}}}} d"
    edits.permutations.foreach(page.edited(_) shouldBe changed)
  }

  it should "add several parameters to one call in the order given" in {
    val page = parse("{{t\n| a =}}")
    val call = page.templates.head
    page.edited(Vector(call.set("c", "3"), call.set("b", "2"), call.set("a", "1"))) shouldBe
      "{{t\n| a =1\n| c =3\n| b =2}}"
  }

  it should "refuse a parameter added twice to one call" in {
    val page = parse("{{t}}")
    val call = page.templates.head
    refused(page, call.set("b", "2"), call.set("c", "3"), call.set("b", "4"))
  }

  it should "refuse edits that overlap" in {
    val page = parse("{{t|a=|b={{t|a=2}}|x|<!--c-->y}}")
    val outer = page.templates.head
    val inner = page.templates.last
    refused(page, outer.set("a", "3"), outer.set("a", "4"))
    refused(page, outer.set("a", ""), outer.set("a", "4"))
    refused(page, outer.set("b", "3", Swallowed.Drop), inner.set("a", "4"))
    refused(page, inner.set("c", "3"), outer.set("b", "4", Swallowed.Drop))
    refused(page, outer.set("1", "a=b"), outer.set("2", " z"))
    refused(page, outer.set("1", "a=b"), outer.set("2", "a=b"))
  }

  it should "refuse an edit inside the name of a parameter that is set" in {
    val page = parse("{{t|{{x|a=1}}=2}}")
    val outer = page.templates.head
    refused(page, outer.set("{{x|a=1}}", "3"), page.templates.last.set("a", "4"))
    page.edited(Vector(outer.set("{{x|a=1}}", "3"))) shouldBe "{{t|{{x|a=1}}=3}}"
  }

  it should "refuse an edit of another document" in {
    val page = parse("some text {{t|a=1}} here")
    val other = parse("{{t|a=1}} some text here").templates.head
    val own = page.templates.head
    refused(page, other.set("a", "2"))
    refused(page, other.set("b", "2"))
    refused(page, other.remove("a"))
    refused(page, other.remove("b"))
    refused(page, own.set("b", "2"), other.set("a", "2"))
    val message = the[IllegalArgumentException].thrownBy(page.edited(Vector(other.set("a", "2"))))
    message.getMessage shouldBe
      "an edit is of another page: a text that is parsed again is another one"
  }

  it should "refuse an edit of the same text read once more" in {
    val source = "{{t|a=1|b={{t|a=2}}}}"
    val page = parse(source)
    val again = parse(source)
    again.templates.foreach(call => refused(page, call.set("a", "3")))
    again.edited(again.templates.map(_.set("a", "3"))) shouldBe "{{t|a=3|b={{t|a=3}}}}"
  }

  it should "refuse the edits of a page for what they made of it" in {
    val page = parse("{{t|a=1}} {{t|a=1}}")
    val edits = page.templates.map(_.set("a", "10"))
    val changed = parse(page.edited(edits))
    refused(changed, edits*)
    changed.edited(changed.templates.map(_.set("a", "2"))) shouldBe "{{t|a=2}} {{t|a=2}}"
  }

  it should "take the edits of its calls however these were found" in {
    val page = parse("{{t|a=1|b=[[c]] {{x|a=2}}}}")
    val before = page.templates("t").head.set("a", "3")
    page.links.size shouldBe 1
    val after = page.templates("x").head.set("a", "4")
    page.edited(Vector(before, after)) shouldBe "{{t|a=3|b=[[c]] {{x|a=4}}}}"
    page.edited(Vector(before)) shouldBe "{{t|a=3|b=[[c]] {{x|a=2}}}}"
  }

  behavior of "Edit"

  it should "print nothing of the page or of the new values" in {
    val call = parse("{{t|name=old|b}}").templates.head
    Vector(call.set("name", "old"), call.set("name", "new"), call.remove("1")).foreach:
      _.toString shouldBe "Edit(1 change)"
    call.remove("c").toString shouldBe "Edit(0 changes)"
  }

  private def refused(page: Document, edits: Edit*): Unit =
    an[IllegalArgumentException] should be thrownBy page.edited(edits)
