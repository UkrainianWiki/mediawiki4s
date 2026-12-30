package ua.org.wikimedia.mediawiki4s.wikitext.lua

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.languagenames.AllLanguageNames
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.LanguageTable

/** The names of languages, with and without those that a caller gives. */
class LanguageNamingSpec extends AnyFlatSpec with Matchers:

  private val saved = SavedModules.answers

  private val module =
    """local p = {}
      |function p.one(frame) return mw.language.fetchLanguageName(frame.args[1], frame.args[2]) end
      |function p.all(frame) return mw.language.fetchLanguageNames(frame.args[1])['de'] end
      |return p""".stripMargin

  private def expand(text: String, lua: LuaModules): Expansion =
    Expander(saved.site, PageSource.of(Map(PageTitle("Модуль:M") -> module)), Limits.Default, lua)
      .expand(Expanding.Page, text, saved.at)

  /** Without Java's names too. */
  private val unnamed = LuaModules().naming(LanguageNames.None)

  private def kinds(text: String): Vector[Kind] = expand(text, unnamed).problems.map(_.kind)

  "Languages" should "have their names in themselves, in English and in Ukrainian anywhere" in {
    val text = "{{#language:de}} {{#language:de|de}} {{#language:de|en}} {{#language:de|uk}} " +
      "{{#invoke:M|one|fr}} {{#invoke:M|one|fr|uk}} {{#invoke:M|all|uk}}"
    val done = expand(text, LuaModules())
    done.problems shouldBe empty
    done.text shouldBe "Deutsch Deutsch German німецька français французька німецька"
  }

  they should "be told as missing in another language, by that one's code" in {
    expand("{{#language:de|fr}}", unnamed).text shouldBe "{{#language:de|fr}}"
    kinds("{{#language:de|fr}}") shouldBe Vector(Kind.NoLanguageNames("fr"))
    kinds("{{#invoke:M|one|de|fr}}") shouldBe Vector(Kind.NoLanguageNames("fr"))
    kinds("{{#invoke:M|all|fr}}") shouldBe Vector(Kind.NoLanguageNames("fr"))
  }

  they should "be told as missing by the language that stands in for one without names" in {
    kinds("{{#language:de|csb}}") shouldBe Vector(Kind.NoLanguageNames("pl"))
  }

  they should "be English in what is no language" in {
    expand("{{#language:de|xx-none}}", LuaModules()).text shouldBe "German"
  }

  they should "be those that the caller gives" in {
    val own = LuaModules().naming(language => Option.when(language == "pl")(Map("de" -> "A")))
    expand("{{#language:de|csb}} {{#language:fr|csb}}", own).text shouldBe "A French"
    val kept = own.without(Set("mw.wikibase")).having(LuaExtensionSpec.Example)
    expand("{{#language:de|csb}}", kept).text shouldBe "A"
  }

  /** A Java with these names, which tells of a language it does not know as Java does. */
  private def java(names: ((String, String), String)*): LanguageNaming =
    val all = names.toMap
    LanguageNaming.withoutNames(JavaNames: (asked, target) =>
      def named(in: String) = all.get(asked.toLanguageTag -> in)
      named(target.toLanguageTag).orElse(named("en")).getOrElse(asked.getLanguage))

  "Without names" should "a language have Java's" in {
    val naming = java(("de", "fr") -> "a", ("de", "pl") -> "b", ("de", "en") -> "c")
    naming.in("de", "fr") shouldBe Some("a")
    naming.in("de", "csb") shouldBe Some("b")
    naming.in("de", "uk") shouldBe Some("німецька")
    naming.in("de", "en") shouldBe Some("German")
    naming.in("fr", "fr") shouldBe Some("français")
  }

  it should "be a problem what Java has in English alone, or not at all" in {
    val naming = java(("de", "en") -> "c", ("ab", "en-GB") -> "d", ("ab", "en") -> "d")
    def missing(code: String, language: String) =
      the[Unsupported] thrownBy naming.in(code, language)
    missing("de", "fr").kind shouldBe Kind.NoLanguageNames("fr")
    missing("uk", "fr").kind shouldBe Kind.NoLanguageNames("fr")
    naming.in("ab", "en-gb") shouldBe Some("d")
  }

  it should "be a problem what has a code of several parts" in {
    val naming = java(("crh-Latn", "fr") -> "a", ("crh", "fr") -> "a", ("sr-Cyrl", "fr") -> "a")
    for code <- Vector("crh-latn", "sr-ec", "simple") do
      withClue(code)(
        (the[Unsupported] thrownBy naming.in(code, "fr")).kind shouldBe
          Kind.NoLanguageNames("fr")
      )
  }

  it should "be a problem to list all of a language, whatever Java has" in {
    (the[Unsupported] thrownBy java(("de", "fr") -> "a").all(Some("fr"))).kind shouldBe
      Kind.NoLanguageNames("fr")
  }

  "The files here" should "be those of the module of all names" in {
    for language <- Vector("en", "uk") do
      val here = LanguageNaming(LanguageNames.None).all(Some(language))
      LanguageNaming(AllLanguageNames).all(Some(language)) shouldBe here
      val names = AllLanguageNames.in(language).get.removed(language).removed("en-x-piglatin")
      here.toMap.filter((code, _) => names.contains(code)) shouldBe names
  }

  "The module of all names" should "have those of each language that the table tells of" in {
    LanguageTable.all.filter(_.hasNames).map(_.code).filter(AllLanguageNames.in(_).isEmpty) shouldBe
      empty
    LanguageTable.all.count(_.hasNames) should be > 200
  }
