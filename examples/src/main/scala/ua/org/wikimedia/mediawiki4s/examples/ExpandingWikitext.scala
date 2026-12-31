package ua.org.wikimedia.mediawiki4s.examples

import java.time.Instant

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.api.LiveWiki
import ua.org.wikimedia.mediawiki4s.wikitext.html.Rendered

/** The snippets of the READMEs of `wikitext/expand`, `lua`, `language-names`, `math`, `html` and
  * `api`. Compiled, never run.
  */
object ExpandingWikitext:

  def categories(): Unit =
    import java.time.Instant
    import sttp.client4.DefaultSyncBackend
    import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}
    import ua.org.wikimedia.mediawiki4s.api.RetryPolicy
    import ua.org.wikimedia.mediawiki4s.title.PageTitle
    import ua.org.wikimedia.mediawiki4s.wikitext.api.LiveWiki
    import ua.org.wikimedia.mediawiki4s.wikitext.expand.Expander

    val wiki = Wiki("en.wikipedia.org")
    val commons = Wiki("commons.wikimedia.org") // has the tables that modules read
    // has the items of pages, which wait neither for the lag of its query service nor for long
    val ofItems = WikiConfig
      .forHost("www.wikidata.org")
      .copy(maxLag = None, retry = RetryPolicy(maxAttempts = 2))
    val wikidata = Wiki(ofItems, DefaultSyncBackend())
    val live = LiveWiki(wiki, commons, wikidata)
    val expander = Expander(live.site, live.source)

    val title = PageTitle("Example")
    val text = wiki.pages.text(title).fold("")(_.content)
    val page = expander.expand(title, text, Instant.now())
    println(page.categories.map(_.name)) // those that templates add too
    println(page.problems.map(_.kind)) // what could not be expanded, as NoFunction(invoke)

  def withModules(live: LiveWiki, title: PageTitle, text: String): Unit =
    import java.time.Instant
    import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Expander, Limits}
    import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

    val withLua = Expander(live.site, live.source, Limits.Default, LuaModules())
    val whole = withLua.expand(title, text, Instant.now())
    println(whole.problems.map(_.kind)) // as NoLuaLibrary(mw.wikibase)

  def withNames(): Unit =
    import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
    import ua.org.wikimedia.mediawiki4s.wikitext.languagenames.AllLanguageNames

    val named = LuaModules().naming(AllLanguageNames)
    println(named)

  def formulas(): Unit =
    import ua.org.wikimedia.mediawiki4s.wikitext.math.{Formula, FormulaError}

    Formula.mathMl("E = mc^2") match
      case Right(html)                              => println(html) // <math class="…
      case Left(FormulaError.UnknownFunction(name)) => println(s"no $name in formulas")
      case Left(error)                              => println(error)

    val onItsOwnLine = Formula.Options(layout = Formula.Layout.Block, id = Some("energy"))
    println(Formula.mathMl("\\frac{a}{b}", onItsOwnLine))

  def withItems(
      live: LiveWiki,
      title: PageTitle,
      text: String,
      at: Instant,
      entities: Vector[String]
  ): Unit =
    import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Expander, Limits}
    import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
    import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.{EntityTexts, Wikidata, WikidataSettings}

    val items = EntityTexts.of(entities, "enwiki") // each as wbgetentities writes it in JSON
    val wikidata = Wikidata(items, WikidataSettings.wikimedia("enwiki"))
    val lua = LuaModules().having(wikidata)
    val described = Expander(live.site, live.source, Limits.Default, lua).expand(title, text, at)
    println(described.used.entities) // the items that the page took, and what of each

  def html(wiki: Wiki[Identity], live: LiveWiki, title: PageTitle): Unit =
    import java.time.Instant
    import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Limits, PageState}
    import ua.org.wikimedia.mediawiki4s.wikitext.html.HtmlRenderer
    import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

    val limits = Limits.Default
    val renderer = HtmlRenderer(live.site, live.rules, live.source, limits, LuaModules())
    // the text and its revision by one reading: most citations ask whether a text is saved
    val saved = wiki.pages.text(title)
    val state = saved.fold(PageState.Unsaved)(page => PageState.Saved(page.revId))
    val shown = renderer.render(title, saved.fold("")(_.content), Instant.now(), state)
    println(shown.html)
    println(shown.problems.map(_.kind)) // what is shown as it is written, as NoTag(score)

  def plainText(shown: Rendered): Unit =
    import ua.org.wikimedia.mediawiki4s.wikitext.html.text.TextRules

    println(shown.plainText.text) // what the wiki's TextExtracts gives

    val article = shown.plainText(TextRules.Reading)
    println(article.introduction)
    article.sections.foreach(section => println(s"${section.heading}: ${section.text.length}"))

    val more = TextRules.Reading.withTables.withCaptions.without(".quotebox")
    println(shown.plainText(more).text)

  def api(live: LiveWiki): Unit =
    import java.time.Instant
    import ua.org.wikimedia.mediawiki4s.wikitext.api.WikitextApi
    import ua.org.wikimedia.mediawiki4s.wikitext.expand.Limits

    val api = WikitextApi(live, live.scripting, Limits.Default, () => Instant.now())
    val answer = api.answer(
      Vector(
        "action" -> "parse",
        "format" -> "json",
        "formatversion" -> "2",
        "contentmodel" -> "wikitext",
        "text" -> "== History ==\nSee [[Example]]."
      )
    )
    println(answer.json("parse")("text").str)
    println(answer.problems.map(_.kind)) // what is not as the wiki would show it
