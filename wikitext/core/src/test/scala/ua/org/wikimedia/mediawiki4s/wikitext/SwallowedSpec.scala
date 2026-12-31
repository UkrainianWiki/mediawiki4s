package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}

/** Changes that would take away other calls of the same template. */
class SwallowedSpec extends AnyFlatSpec with Matchers:

  private val template = NamespaceInfo(
    Namespace.Template,
    "Шаблон",
    Some("Template"),
    NamespaceInfo.Case.FirstLetter,
    content = false,
    subpages = true
  )

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector(template)))

  /** The spec of the Java module notes each `source`. */
  protected def parse(source: String): Document = Wikitext.parse(source, syntax)

  private def after(source: String, edit: TemplateCall => Edit): String =
    val page = parse(source)
    page.edited(Vector(edit(page.templates.head)))

  private def refused(source: String, edit: TemplateCall => Edit): Unit =
    withClue(s"$source: "):
      val message = the[IllegalArgumentException].thrownBy(edit(parse(source).templates.head))
      message.getMessage should include("other calls of the same template")
      message.getMessage should include("\"a\"")
      message.getMessage should not include "Row"

  /** The first call of a page, whose parameter `a` has this value and `c` stands after it. */
  private def row(value: String): String = s"{{Row|a=$value|c=3}} {{Row|a=4}}"

  /** Values with another row in them. */
  private val swallowing = Vector(
    "in the value" -> "x {{Row|a=2}}",
    "in what the value holds" -> "{{b|{{c|d=[[e|{{Row}}]]}}}}",
    "in a tag that lacks its slash" -> "<ref name=\"x\">|b=1}}\n{{Row|a=2}}\n{{Row|a=<ref>s</ref>",
    "in a tag of another" -> "<ref><poem>{{Row|a=2}}</poem></ref>",
    "in a tag that holds no wikitext" -> "<gallery>\nFile:A.jpg|{{Row|a=2}}\n</gallery>",
    "in <nowiki>" -> "<nowiki>{{Row|a=2}}</nowiki>",
    "in such a tag in another" -> "<ref>s <math>{{Row|a=2}}</math></ref>",
    "in an opening tag" -> "<ref name=\"x\" {{Row|a=2}} />",
    "in an opening tag that lacks its >, open" ->
      "<ref name=\"x\"/\n|b=1}}\n{{Row|a=<ref name=\"y\"/>",
    "in an opening tag that lacks its >, with content" ->
      "<ref name=\"x\"\n|b=1}}\n{{Row|a=<ref name=\"y\">s</ref>",
    "in an opening tag in a tag" -> "<ref>s <ref name=\"x\" {{Row|a=2}} /></ref>",
    "after a comment that does not end" -> "<nowiki><!-- {{Row|a=2}}</nowiki>",
    "that begins in <ref> and ends after it" -> "<ref name=\"x\">|b=1}}\n{{Row|a=<ref>s</ref>",
    "that begins in <poem> and ends after it" -> "<poem>|b=1}}\n{{Row|a=<poem>s</poem>",
    "that begins in a tag in a tag" ->
      "<poem><ref name=\"x\">|b=1}}\n{{Row|a=<ref>s</ref></poem>",
    "that begins there, with a comment after its name" ->
      "<ref name=\"x\">|b=1}}\n{{Row<!--d-->\n|a=<ref>s</ref>",
    "that begins there, with a comment in its name" ->
      "<ref name=\"x\">|b=1}}\n{{ R<!--d-->ow\n|a=<ref>s</ref>",
    "that begins there after another template" ->
      "<ref name=\"x\">|b=1}}\n{{b|d}}{{Row|a=<ref>s</ref>",
    "that begins there with a brace too many" -> "<ref name=\"x\">|b=1}}\n{{{Row|a=<ref>s</ref>",
    "that begins in a tag without an end, which is text" ->
      "<ref name=\"x\"\n|b=1}}\n{{Row|a=<!--d-->",
    "that begins in such a tag in a call" -> "{{b|<ref name=\"x\"\n|b=1}}\n{{Row|a=<!--d-->}}",
    "whose name an opening tag ends after" -> "<ref name=\"x\"\n|b=1}}\n{{Row<!--d-->|a=<ref>s</ref>",
    "whose name such a tag ends after, without wikitext" ->
      "<math id=\"x\"\n|b=1}}\n{{Row<!--d-->|a=<math>s</math>",
    "whose name is all of it that the value has" -> "<ref name=\"x\"\n}}\n{{Row<!--d-->",
    "whose name ends a value in the value" -> "{{b|<ref name=\"x\"\n}}\n{{Row<!--d-->\n|b=2}}",
    "whose name ends a call in the value" -> "{{b|<ref name=\"x\"\n}}\n{{Row<!--d-->}}",
    "whose name has a comment with a tag after it" ->
      "<ref name=\"x\"\n}}\n{{Row <!-- <b>2</b> -->",
    "whose name has such a comment, in a tag with content" ->
      "<ref name=\"x\"\n|b=1}}\n{{Row <!-- <b>2</b> -->|a=<ref>s</ref>",
    "whose name has such a comment, in a tag without wikitext" ->
      "<math id=\"x\"\n|b=1}}\n{{Row <!-- <b>2</b> -->|a=<math>s</math>",
    "whose name has a comment that closes the tag" ->
      "<ref name=\"x\"\n}}\n{{Row <!-- 2<br/> -->",
    "after a mark of a comment in an opening tag" ->
      "<ref name=\"<!--\">|b=1}}\n{{Row|a=--><ref>s</ref>",
    "that a link which does not end keeps open" -> "<ref>{{Row|a=[[b }}</ref>",
    "with a comment in its name" -> "<nowiki>{{<!--b-->Row<!--c-->\n|a=2}}</nowiki>"
  )

  /** Values without one, though a name like it stands there. */
  private val harmless = Vector(
    "another template" -> "<ref name=\"x\">{{Cite web|url=b}}</ref> {{Rows|a=2}}",
    "another one in tags" -> "<nowiki>{{Rows|a=2}}{{row/b}}</nowiki><ref {{Cite web|b}} />",
    "a row in a comment" -> "1<!--{{Row|a=2}}-->2",
    "a row in a comment in a tag" -> "<ref>1<!--{{Row|a=2}}--></ref>",
    "a row in a comment in a tag without wikitext" -> "<gallery><!--{{Row|a=2}}--></gallery>",
    "a row in a comment in an opening tag" -> "<ref name=\"<!--{{Row|a=2}}-->s</ref>",
    "a parameter of its name" -> "{{{Row|x}}}<ref>{{{Row|x}}}</ref>",
    "such a parameter in other tags" ->
      "<nowiki>{{{Row|x}}} {{{{{Row|x}}}|y}}</nowiki><ref name=\"{{{Row|x}}}\">s</ref>",
    "such a parameter in a tag without an end" -> "s <ref name=\"{{{Row|x}}}\"> t",
    "a name in a tag without an end" -> "s <ref name={{Row > t",
    "a name before another part" -> "{{b|<nowiki>{{Row</nowiki>|c}} {{b|<ref>{{Row</ref>}}",
    "a name without an end" -> "<ref>s {{Row</ref><ref>{{Row s</ref>",
    "a beginning in a comment" -> "<ref name=\"x\">1<!--}}\n{{Row|a=-->2</ref>",
    "a beginning in a comment in a tag without an end" -> "s <ref name=x <!--{{Row|a=2}}--> t",
    "braces that a comment parts" ->
      "<ref>{<!--b-->{Row|a</ref><nowiki>{<!--b-->{Row|a}}</nowiki>",
    "its name in links, headings and arguments" ->
      "<ref>[[Row|{{b|Row}}]]\n== {{b|Row|c}} ==\n{{b|Row=1|{{b|Row}}=2}}</ref>",
    "its name after a call in another name" -> "<nowiki>{{b{{c}}|Row|d}} {{c {{b}}Row|d}}</nowiki>",
    "the word" -> "Row <nowiki>{{Row</nowiki> [[Row]]"
  )

  behavior of "TemplateCall.set"

  swallowing.foreach: (where, value) =>
    it should s"take away a row $where only when asked to" in {
      refused(row(value), _.set("a", "9"))
      refused(row(value), _.set("a", "9", Swallowed.Refuse))
      after(row(value), _.set("a", "9", Swallowed.Drop)) shouldBe row("9")
    }

  harmless.foreach: (what, value) =>
    it should s"replace $what" in {
      after(row(value), _.set("a", "9")) shouldBe row("9")
    }

  it should "find a row whose name is written otherwise" in
    Vector(
      "row",
      " Row \n",
      "Шаблон:row",
      "шаблон: Row",
      "Template:_Row",
      "template:row",
      "msg:Row"
    )
      .flatMap(name => Vector(s"{{$name|a=2}}", s"<nowiki>{{$name|a=2}}</nowiki>", s"{{$name}}"))
      .foreach: written =>
        refused(row(written), _.set("a", "9"))
        after(row(written), _.set("a", "9", Swallowed.Drop)) shouldBe row("9")

  it should "tell names apart as the wiki does" in {
    after("{{Big_row|a=<ref>{{big Row}}{{big}}</ref>}}", _.set("a", "9")) shouldBe "{{Big_row|a=9}}"
    refused("{{Big_row|a=<ref {{big__row}} />}}", _.set("a", "9"))
  }

  it should "not take a function in a tag for a template of that name" in {
    val source = "{{Template:lc:A|a=<nowiki>{{lc:A}}</nowiki>}}"
    after(source, _.set("a", "9")) shouldBe "{{Template:lc:A|a=9}}"
    refused("{{Template:lc:A|a=<nowiki>{{Template:lc:A}}</nowiki>}}", _.set("a", "9"))
  }

  it should "leave the page as it is for the value that is there" in
    swallowing.foreach: (where, value) =>
      withClue(s"$where: "):
        val page = parse(row(value))
        val call = page.templates.head
        page.edited(Vector(call.set("a", call.value("a").get))) shouldBe page.source

  it should "set another parameter of a broken row, and another row" in
    swallowing.foreach: (where, value) =>
      withClue(s"$where: "):
        after(row(value), _.set("c", "9")) shouldBe s"{{Row|a=$value|c=9}} {{Row|a=4}}"
        after(row(value), _.set("d", "9")) shouldBe s"{{Row|a=$value|c=3|d=9}} {{Row|a=4}}"
        val page = parse(row(value))
        page.edited(Vector(page.templates("Row").last.set("a", "9"))) shouldBe
          s"{{Row|a=$value|c=3}} {{Row|a=9}}"

  it should "look only at what it takes away" in {
    after("{{Row|a={{Row|b}}|a=1}}", _.set("a", "9")) shouldBe "{{Row|a={{Row|b}}|a=9}}"
    after("{{Row|{{Row|b}}=1}}", _.set("{{Row|b}}", "9")) shouldBe "{{Row|{{Row|b}}=9}}"
    after("{{Row|a=1<!--{{Row|b}}-->}}", _.set("a", "9")) shouldBe "{{Row|a=9<!--{{Row|b}}-->}}"
    refused("{{Row|a= \n<ref name=x\n}}\n{{Row|c=<!--d-->\n}}", _.set("a", "9"))
    after("{{Row|x|y {{Row|b}}|a=1}}", _.set("a", "9")) shouldBe "{{Row|x|y {{Row|b}}|a=9}}"
  }

  it should "refuse all else that it refuses also when it may take rows away" in {
    val call = parse(row("{{Row}}")).templates.head
    an[IllegalArgumentException] should be thrownBy call.set("a", "b|c", Swallowed.Drop)
    an[IllegalArgumentException] should be thrownBy call.set("a", "<ref>", Swallowed.Drop)
    val cut = parse("{{Row|a={{Row}}<noinclude>1</noinclude>}}").templates.head
    an[IllegalArgumentException] should be thrownBy cut.set("a", "9", Swallowed.Drop)
    an[IllegalArgumentException] should be thrownBy cut.remove("a", Swallowed.Drop)
  }

  /** Broken pages in which only the name of the second row is in the value of the first. */
  private val merging = Vector(
    "{{Row\n|n=1\n|a=<ref name=\"x\"\n}}\n{{Row <!-- No. 2 -->\n|n=2\n|c=3\n}}\n{{Row\n|n=3\n}}",
    "{{Row|a={{b|<ref name=\"x\"\n}}\n{{Row<!--d-->\n|b=2}}|c=3}}",
    "{{Row|a=<ref name=\"x\"\n}}\n{{Row<!--d-->}}"
  )

  it should "not merge a row with the next one" in merging.foreach(refused(_, _.set("a", "9")))

  behavior of "TemplateCall.remove"

  it should "not merge a row with the next one" in merging.foreach(refused(_, _.remove("a")))

  swallowing.foreach: (where, value) =>
    it should s"take away a row $where only when asked to" in {
      refused(row(value), _.remove("a"))
      refused(row(value), _.remove("a", Swallowed.Refuse))
      after(row(value), _.remove("a", Swallowed.Drop)) shouldBe "{{Row|c=3}} {{Row|a=4}}"
    }

  harmless.foreach: (what, value) =>
    it should s"remove $what" in {
      after(row(value), _.remove("a")) shouldBe "{{Row|c=3}} {{Row|a=4}}"
    }

  it should "look at every argument of the name, and at the name" in {
    refused("{{Row|a={{Row|b}}|a=1}}", _.remove("a"))
    refused("{{Row|a=1|a=<ref {{Row|b}} />}}", _.remove("a"))
    an[IllegalArgumentException] should be thrownBy
      parse("{{Row|{{Row|b}}=1}}").templates.head.remove("{{Row|b}}")
    after("{{Row|{{Row|b}}=1}}", _.remove("{{Row|b}}", Swallowed.Drop)) shouldBe "{{Row}}"
  }

  it should "remove another parameter of a broken row" in
    swallowing.foreach: (where, value) =>
      withClue(s"$where: "):
        after(row(value), _.remove("c")) shouldBe s"{{Row|a=$value}} {{Row|a=4}}"
        after(row(value), _.remove("d")) shouldBe row(value)
