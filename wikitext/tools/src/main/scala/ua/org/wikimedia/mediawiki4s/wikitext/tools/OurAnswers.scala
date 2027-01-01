package ua.org.wikimedia.mediawiki4s.wikitext.tools

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.title.{FirstLetter, MarkupWords, Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.*
import ua.org.wikimedia.mediawiki4s.wikitext.languagenames.AllLanguageNames
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
import ua.org.wikimedia.mediawiki4s.wikitext.math.Formula
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.{SavedWikidata, Wikidata}

/** What our modules give for the cases of `parser-features/`, on the wiki of `answers`, the
  * container that MediaWiki answered from. Its files are where that wiki has them.
  *
  * @param elsewhere
  *   the words of names that this wiki lacks and others have, for the cases of these names
  */
final class OurAnswers(wiki: Answers, elsewhere: MarkupWords):

  private val rules =
    PageRules(
      wiki.links,
      ReferenceRules.Default,
      HtmlCases.Files,
      StyleRules.Default,
      Some(HtmlCases.Maps),
      // That of the container, a plain MediaWiki.
      Formula.Mode.Native
    )

  /** The wiki, were it to have every name. */
  private val withAll: ExpansionSite =
    val syntax = wiki.site.syntax
    val all = WikiWords.joined(Vector(elsewhere, syntax.words))
    wiki.site.copy(syntax = WikiSyntax.of(syntax.titles, all))

  /** That wiki for a case of the tag `name`: in the language whose wikis alone have the name. */
  private def withTag(name: String): ExpansionSite =
    val general = withAll.general
    LabeledSections.languages
      .find(LabeledSections.tags(_).contains(name))
      .filterNot(_ => LabeledSections.tags(general.lang).contains(name))
      .fold(withAll)(language => withAll.copy(general = general.copy(lang = language)))

  /** Our answer to `line`, a case with MediaWiki's: whether it is the `same`, and what was `given`
    * where it is not; only our problems for a name that MediaWiki does not have, and that a switch
    * of that kind `stays` in the text. A case that throws has `failed` in place of all that.
    */
  def of(line: ujson.Value): ujson.Obj =
    val answer = ujson.Obj("id" -> line("id"))
    try
      val isJudged = line("judged").bool
      val site = if isJudged then wiki.site else withTag(line("name").str)
      val (given_, problems) = answered(PageCase.of(line), line("as").str, site)
      if isJudged then
        val isSame = given_ == line("given")
        answer("same") = isSame
        if !isSame then answer("given") = given_
      else if line("kind").str == "switch" && given_("html").str.contains(line("text").str) then
        answer("stays") = true
      answer("problems") = ujson.Arr.from(problems.map(OurAnswers.told).distinct)
    catch case NonFatal(thrown) => answer("failed") = thrown.toString
    answer

  /** Our answer to `line`, a probe of the short table: its page whole, as `text` or `html`, with
    * the problems that we tell. One that throws has `failed`.
    */
  def ofProbe(line: ujson.Value): ujson.Obj =
    val answer = ujson.Obj("id" -> line("id"))
    try
      val as = line("as").str
      val (given_, problems) = answered(PageCase.of(line), as, wiki.site)
      answer(as) = given_(as)
      answer("problems") = ujson.Arr.from(problems.map(OurAnswers.told).distinct)
    catch case NonFatal(thrown) => answer("failed") = thrown.toString
    answer

  /** The wiki's own messages: the pages of the namespace MediaWiki that the case has. */
  private def messagesOf(page: PageCase): Map[String, String] =
    for
      (name, text) <- page.pages
      title <- wiki.site.syntax.titles.read(name).toOption
      if title.ns == Namespace.MediaWiki
    yield FirstLetter.uncapitalised(title.text.value.replace(' ', '_'), "") -> text

  private def answered(
      page: PageCase,
      as: String,
      ofWiki: ExpansionSite
  ): (ujson.Obj, Vector[Problem]) =
    val site = ofWiki
      .copy(messages = ofWiki.messages ++ messagesOf(page), files = Some(HtmlCases.Files))
    val source = page.source(site.syntax)
    val title = PageTitle(page.title)
    def renderer = HtmlRenderer(site, rules, source, Limits.Default, OurAnswers.Modules)
    as match
      case "text" =>
        val expander = Expander(site, source, Limits.Default, OurAnswers.Modules)
        val made = expander.expand(title, page.text, wiki.at, PageState.Unsaved)
        val given_ = ujson.Obj(
          "text" -> made.text,
          "defaultSort" -> orNull(made.defaultSort),
          "displayTitle" -> orNull(made.displayTitle)
        )
        (given_, made.problems)
      case "html" =>
        val made = renderer.render(title, page.text, wiki.at, PageState.Unsaved)
        (ujson.Obj("html" -> made.html), made.problems)
      case "view" =>
        val shown = renderer
        val made = shown.render(title, page.text, wiki.at, PageState.Unsaved)
        val html = shown.viewed(made, PageView.Default.copy(wrapper = None))
        val shownTitle = made.displayTitle.getOrElse(Escaping.htmlWithApostrophe(page.title))
        val given_ = ujson.Obj(
          "html" -> html,
          "title" -> shownTitle,
          "switches" -> made.switches.toVector.sorted
        )
        (given_, made.problems)
      case other => throw IllegalArgumentException(s"no such view of a page: $other")

  private def orNull(text: Option[String]): ujson.Value = text.fold(ujson.Null)(ujson.Str(_))

object OurAnswers:

  /** All our modules, with the made-up items of their tests. */
  val Modules: LuaModules =
    LuaModules()
      .having(Wikidata(SavedWikidata.source, SavedWikidata.Settings))
      .naming(AllLanguageNames)

  /** A problem by its kind and what it is about: `NoFunction:property`. */
  def told(problem: Problem): String =
    (problem.kind.productPrefix +: problem.kind.productIterator.toVector).mkString(":")
