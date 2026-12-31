package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import org.scalatest.concurrent.TimeLimits.failAfter
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}

class CitationsSpec extends AnyFlatSpec with Matchers:

  private val Wiki = "uk.wikipedia"
  private def of(text: String): Citations = Citations.of(Wiki, text)
  private def works(text: String): Int = of(text).works

  "Citations" should "count each footnote with a text of its own once" in {
    of(
      """A.<ref>First source</ref> B.<ref name="two/x">Second
        |source</ref> C.<ref name="two/x" /> D.<REF>First  source</REF> E.<ref name=x></ref>""".stripMargin
    ) shouldBe Citations(works = 2, uses = 4, links = 0)
  }

  it should "count a footnote without a text only when the text has what it names" in {
    of("A.<ref name=x></ref>") shouldBe Citations.Nothing
    of("A.<ref name=x />") shouldBe Citations.Nothing
    of("A.<ref name=x/> B.<ref name='x'>First source</ref>").uses shouldBe 2
    of(
      """A.<ref name=x/><references><ref name="x">First source</ref></references>"""
    ).uses shouldBe 1
    of("A.<ref name=x/><ref name=x group=note>An explanation</ref>") shouldBe Citations.Nothing
  }

  it should "take what a list of a group holds for comments" in {
    of(
      """A.<ref group="note" name="n"/>
        |<references group="note"><ref name="n">An explanation</ref></references>""".stripMargin
    ) shouldBe Citations.Nothing
  }

  it should "take a footnote for one of a group by the attribute, not by a word in its name" in {
    of("""A.<ref name="a group = b">Example, A. A book. 2020.</ref>""").works shouldBe 1
    of("""A.<ref name="b" group="note">Example, A. A book. 2020.</ref>""").works shouldBe 0
    of("""A.<ref name=O'Neil group='note'>An explanation</ref>""") shouldBe Citations.Nothing
  }

  it should "take no comment, nowiki, group of notes or list of footnotes for a source" in {
    works(
      """<!-- <ref>Hidden</ref> --><nowiki><ref>Shown</ref></nowiki>
            |A.<ref group="note">An explanation</ref><references group="note" />""".stripMargin
    ) shouldBe 0
    works("A.<ref name=a /><references><ref name=a>First source</ref></references>") shouldBe 1
    works("A <ref>that is never closed") shouldBe 0
  }

  it should "count a short citation as a use of a source" in {
    of("A.{{sfn|Example|2001|p=5}} B.<ref>{{harvnb|Example|2001}}.</ref>") shouldBe
      Citations(works = 0, uses = 2, links = 0)
  }

  it should "count the entries of literature and sources, and links apart" in {
    val text =
      """Text of 1999 with https://example.org/a in it.
        |* A bullet that is no entry of a list of sources
        |== Література ==
        |* {{cite book
        | | title = First example
        | | year = 2001
        |}}
        |=== Книги ===
        |# Second example book, Example City
        |Third example, printed in 2003.
        |A line of words that describes nothing
        |== Посилання ==
        |* [https://example.org Example site]
        |== Літературна діяльність ==
        |* A poem of the person, printed in 1980
        |""".stripMargin
    of(text) shouldBe Citations(works = 3, uses = 0, links = 1)
  }

  it should "know a section by all the words of its heading, and a line shown as a heading" in {
    def under(heading: String) = of(s"$heading\n* Example book, Example City")
    for heading <- Vector(
        "== Джерела та література ==",
        "==Примітки==",
        "== Further reading ==",
        "'''Джерела:'''",
        "; Література",
        "== Works cited ==",
        "== Список використаної літератури =="
      )
    do withClue(heading)(under(heading) shouldBe Citations(1, 0, 0))
    under("== Зовнішні посилання ==") shouldBe Citations(0, 0, 1)
    under("== Література про місто ==") shouldBe Citations.Nothing
    under("== Works ==") shouldBe Citations.Nothing
  }

  it should "count a printed work among the links, and no page of a site" in {
    of(
      """== Посилання ==
        |* {{Книга|назва = Example book|рік = 2022}}
        |* Example A. Second book. – Київ : Example, 2023. – 280 с.
        |* Example B. Article // Example journal. — 2008. — Вип. 6. — С.&nbsp;26-28.
        |* [https://example.org/2023 Example page] // Example site, 2023
        |* {{cite web|url=https://example.org/b|title=Other page}}""".stripMargin
    ) shouldBe Citations(works = 3, uses = 0, links = 2)
  }

  it should "take no year for the pages of a printed work" in {
    Citations.of(
      Wiki,
      """== Посилання ==
        |* [https://example.org/a Example page] Приклад С. 2023
        |* [https://example.org/b Example page 2014 с. Приклад]""".stripMargin
    ) shouldBe Citations(works = 0, uses = 0, links = 2)
  }

  it should "read a section on after a part of it that has a heading of its own" in {
    works(
      """== Джерела ==
        |=== Література ===
        |* First example book, Example City
        |=== Архіви міста ===
        |* Second example book, Example City
        |== Галерея ==
        |* Third example, no source at all""".stripMargin
    ) shouldBe 2
  }

  it should "take nothing below the last section for an entry" in {
    works(
      """== Джерела ==
        |{{reflist|colwidth=30em}}
        |{{Учасники виставки 2015}}
        |{{Table
        || year = never closed 2015
        |[[Категорія:Народились 1950]] [[en:Example 1950]]
        |{{DEFAULTSORT:Example 1950}}""".stripMargin
    ) shouldBe 0
  }

  it should "read a long page with much broken markup" in {
    val many = 20000
    works(
      "{{a\n" * many + "== Джерела ==\n" + "* Example book\n" * many + "<ref " * many
    ) shouldBe 0
    works("== Джерела ==\n" + "* {{a|b}} Example book\n" * many) shouldBe 1
  }

  it should "read lines and tags made to be slow" in {
    val many = 10000
    val spaces = " " * many
    for (what, text) <- Vector(
        "a title" -> s";a${spaces}b;",
        "a bold title" -> s"'''a${spaces}b",
        "a heading" -> s"= a${spaces}b",
        "categories" -> ("== Джерела ==\n" + "[[Категорія:A]] " * many),
        "gaps" -> ("== Посилання ==\n* 1" + "&nbsp;" * many),
        "footnotes" -> ("<ref>" + "a" * 50) * many * 2,
        "nowiki" -> ("<nowiki>" + "a" * 50) * many * 2,
        "footnotes within footnotes" -> ("<ref>" * many + "</ref>" * many),
        "comments" -> "<!--" * many,
        "short citations" -> ("<ref>" + "{{sfn|A|2001}} " * many + "</ref>")
      )
    do withClue(what)(failAfter(Span(10, Seconds))(works(text) should be <= 1))
  }

  it should "know the wikis whose headings it knows" in {
    Vector("uk.wikipedia", "en.wikipedia", "simple.wikipedia", "de.wikipedia", "commons.wikimedia")
      .map(Citations.knows) shouldBe Vector(true, true, true, false, false)
    val text = "A.<ref>First source</ref>\n== Sources ==\n* Example book, Example City"
    Citations.of("en.wikipedia", text).works shouldBe 2
    Citations.of("fr.wikipedia", text).works shouldBe 1
  }

  "A SourceChange" should "tell a new source from one cited again, a link and nothing" in {
    val before = "A.<ref name=a>First source</ref>\n== Посилання ==\n"
    def after(text: String) = SourceChange.between(Wiki, Some(before), text)
    after(before + "* [https://example.org Example]") shouldBe
      SourceChange(begins = false, added = 0, cites = false, links = true)
    after("B.<ref name=a />" + before) shouldBe
      SourceChange(begins = false, added = 0, cites = true, links = false)
    after("B.<ref>Second</ref><ref>Third</ref>" + before) shouldBe
      SourceChange(begins = false, added = 2, cites = true, links = false)
    after("A.<ref name=a>Another in its place</ref>") shouldBe SourceChange.Nothing
    after("A.") shouldBe SourceChange.Nothing
  }

  it should "take no comment, empty footnote or footnote moved for a source cited" in {
    def change(before: String, after: String) = SourceChange.between(Wiki, Some(before), after)
    for added <- Vector(
        """<ref group="note">An explanation</ref>""",
        """<ref name="b" group=note />""",
        "<ref></ref>"
      )
    do withClue(added)(change("A.", s"A.$added") shouldBe SourceChange.Nothing)
    change(
      "A.<ref name=a>First source</ref>",
      "A.<ref name=a /><references><ref name=a>First source</ref></references>"
    ) shouldBe SourceChange.Nothing
    change("A.{{sfn|A|2001}}", "A.<ref>{{harvnb|A|2001}}</ref>") shouldBe SourceChange.Nothing
    works("A.<ref>{{harvnb|A|2001}}; {{harvnb|B|2002}}</ref>") shouldBe 0
  }

  it should "tell the sources of an article that it begins apart" in {
    val begun = SourceChange.between(Wiki, None, "A.<ref>First source</ref>")
    begun shouldBe SourceChange(begins = true, added = 1, cites = true, links = false)
    begun.hasSource shouldBe false
  }
