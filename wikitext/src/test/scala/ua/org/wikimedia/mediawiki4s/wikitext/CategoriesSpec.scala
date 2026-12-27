package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{
  CategoryName,
  Namespace,
  NamespaceInfo,
  SiteInfo,
  TitleCodec
}

/** The categories of a page. Each answer is MediaWiki 1.47's (`scripts/wikitext-truth.sh links`),
  * but where the parser cannot know what a template gives.
  */
class CategoriesSpec extends AnyFlatSpec with Matchers:

  private def namespace(id: Namespace, name: String, canonical: String) =
    NamespaceInfo(
      id,
      name,
      Some(canonical),
      NamespaceInfo.Case.FirstLetter,
      subpages = false,
      content = false
    )

  private val syntax = WikiSyntax.wikimedia(
    TitleCodec(
      Vector(
        namespace(Namespace.File, "Файл", "File"),
        namespace(Namespace.Category, "Категорія", "Category"),
        namespace(Namespace.CategoryTalk, "Обговорення категорії", "Category talk")
      ),
      Vector.empty,
      Vector(SiteInfo.Interwiki("w", url = "", local = false, language = None))
    )
  )

  /** The names and the sort keys. */
  private def categories(source: String): Vector[(String, Option[String])] =
    Wikitext.parse(source, syntax).categories.map(link => link.name.value -> link.sortKey)

  private def check(rows: (String, Vector[(String, Option[String])])*): Unit =
    rows.foreach((source, expected) => withClue(s"$source: ")(categories(source) shouldBe expected))

  private def checkNone(sources: String*): Unit = check(sources.map(_ -> Vector.empty)*)

  behavior of "Document.categories"

  it should "give the name and the sort key of each category, and its link" in {
    val page = Wikitext.parse("a[[Category:B|c]]", syntax)
    page.categories shouldBe Vector(CategoryLink(CategoryName("B"), Some("c"), page.links.head))
  }

  it should "know the namespace by every name of it" in check(
    "[[Category:A]]" -> Vector("A" -> None),
    "[[Категорія:A]]" -> Vector("A" -> None),
    "[[CATEGORY:A]]" -> Vector("A" -> None)
  )

  it should "write the name as the wiki does" in check(
    "[[_category_:_a_b]]" -> Vector("A b" -> None),
    "[[Category:example files]]" -> Vector("Example files" -> None),
    "[[Category: A |b]]" -> Vector("A" -> Some("b")),
    "[[Category:A#b|c]]" -> Vector("A" -> Some("c")),
    "[[Category:A<!--c-->b]]" -> Vector("Ab" -> None),
    "[[Category:A<includeonly>x</includeonly>]]" -> Vector("A" -> None),
    "[[Category:%41b]][[Category:&#65;c]]" -> Vector("Ab" -> None, "Ac" -> None)
  )

  it should "read U+007F in a name as ?" in check("[[Category:A\u007fb]]" -> Vector("A?b" -> None))

  it should "give the sort key as it is written, without comments" in check(
    "[[Category:A|b|c]]" -> Vector("A" -> Some("b|c")),
    "[[Category:A| ]]" -> Vector("A" -> Some(" ")),
    "[[Category:A| b ]]" -> Vector("A" -> Some(" b ")),
    "[[Category:A|b<!--c-->d]]" -> Vector("A" -> Some("bd")),
    "[[Category:A|{{b}}]]" -> Vector("A" -> Some("{{b}}"))
  )

  it should "find them at any depth, in the order of the text" in check(
    "{{t|a=[[Category:A]]|{{u|[[Category:B|c]]}}}}" -> Vector("A" -> None, "B" -> Some("c")),
    "<ref>[[Category:A|b]]</ref>" -> Vector("A" -> Some("b")),
    "== [[Category:A]] ==" -> Vector("A" -> None),
    "[[File:A.jpg|thumb|b [[Category:A|k]] c]]" -> Vector("A" -> Some("k"))
  )

  it should "give a category as many times as the page names it" in check(
    "[[Category:A|x]][[Category:B]][[Category:A]]" ->
      Vector("A" -> Some("x"), "B" -> None, "A" -> None)
  )

  it should "leave out links to a category and those of other wikis" in checkNone(
    "[[:Category:A]]",
    "[[ :Category:A]]",
    "[[%3ACategory:A]]",
    "[[w:Category:A]]",
    "[[Category talk:A]]",
    "[[/Category:A]]"
  )

  it should "leave out what is no link, as one with nothing after the |" in checkNone(
    "[[Category:A|]]",
    "[[Category:A|<!--c-->]]",
    "[[Category:]]",
    "[[Category:A|[[b]]]]",
    "<nowiki>[[Category:A]]</nowiki>",
    "<!--[[Category:A]]-->",
    "<includeonly>[[Category:A]]</includeonly>"
  )

  it should "leave out a name that cannot be told" in checkNone(
    "[[Category:A{{b}}]]",
    "[[Category:A{{{b|}}}]]",
    "[[Category:A&eacute;]]"
  )
