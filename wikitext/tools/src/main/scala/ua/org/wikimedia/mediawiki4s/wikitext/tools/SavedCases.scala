package ua.org.wikimedia.mediawiki4s.wikitext.tools

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.{MarkupUse, WikiSyntax, Wikitext}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.HtmlCases
import ua.org.wikimedia.mediawiki4s.wikitext.lua.{LuaModules, SavedModules}

/** How many saved pages of a module's tests call the name `name` and no other: those that come out
  * as MediaWiki has them, those that do not and `told` so, the ids of the `silent` ones, and the
  * `problems` that were told.
  *
  * @param from
  *   which pages
  * @param kind
  *   as in `names.json`: `tag`, `call` or `switch`
  */
final case class SavedCount(
    from: String,
    kind: String,
    name: String,
    same: Int,
    told: Int,
    silent: Vector[String],
    problems: Vector[String]
):

  def toJson: ujson.Obj = ujson.Obj(
    "from" -> from,
    "kind" -> kind,
    "name" -> name,
    "same" -> same,
    "told" -> told,
    "silent" -> silent,
    "problems" -> problems
  )

/** The pages that the tests of our modules compare with MediaWiki's answers, as cases for the names
  * that they call. A page counts only when it calls one name, so that a wrong answer is never put
  * down to another.
  */
object SavedCases:

  /** A page that was compared. */
  final private case class Seen(
      id: String,
      uses: MarkupUse,
      isSame: Boolean,
      problems: Vector[Problem]
  )

  def all: Vector[SavedCount] =
    counted("expansions", Answers.saved) ++
      counted("expansions in English", Answers.savedInEnglish) ++
      modules ++
      Vector(
        "pages" -> HtmlCases.saved,
        "footnotes" -> HtmlCases.footnotes,
        "pictures" -> HtmlCases.pictures,
        "styles" -> HtmlCases.styles
      ).flatMap(counted(_, _))

  /** Those among the pages of `wiki`, which the name `from` stands for. */
  def counted(from: String, wiki: Answers): Vector[SavedCount] =
    val seen = wiki.pages.map: answer =>
      val compared = Compared.of(answer, wiki, LuaModules())
      val uses = usesOf(answer.page, compared.ours.used, wiki.site.syntax)
      Seen(
        answer.page.id,
        uses,
        compared.difference.isEmpty,
        compared.ours.problems
      )
    byName(from, seen)

  private def modules: Vector[SavedCount] =
    val wiki = SavedModules.answers
    val seen = wiki.pages.map: answer =>
      val ours = Compared.of(answer, wiki, LuaModules()).ours
      Seen(
        answer.page.id,
        usesOf(answer.page, ours.used, wiki.site.syntax),
        SavedModules.difference(answer).isEmpty,
        ours.problems
      )
    byName("modules", seen)

  private def counted(from: String, cases: HtmlCases): Vector[SavedCount] =
    val seen = cases.pages.map: one =>
      val ours = cases.ours(one.page, one.hasMagicLinks, one.references, one.styles)
      Seen(
        one.page.id,
        usesOf(one.page, ours.used, cases.wiki.site.syntax),
        cases.difference(one).isEmpty,
        ours.problems
      )
    byName(from, seen)

  /** What the text of `page` uses, and the templates that were put into it. */
  private def usesOf(page: PageCase, used: Used, syntax: WikiSyntax): MarkupUse =
    // MediaWiki's own have no other form, in Ukrainian and in English.
    val switches = syntax.words.others
      .collect:
        case (id, words) if words.exists(_.text.startsWith("__")) => id
      .toSet
    val pages = page.pages.map((name, text) => PageTitle(name) -> text)
    val templates = used.pages.keys.toVector
      .flatMap(pages.get)
      .map(text => Wikitext.parseTranscluded(text, syntax).markupUsed(switches))
    templates.foldLeft(Wikitext.parse(page.text, syntax).markupUsed(switches))(_ ++ _)

  private def byName(from: String, seen: Vector[Seen]): Vector[SavedCount] =
    val alone = for
      one <- seen
      (kind, name) <- only(one.uses)
    yield (kind, name) -> one
    alone
      .groupMap((called, _) => called)((_, one) => one)
      .toVector
      .sortBy((called, _) => called)
      .map:
        case ((kind, name), pages) =>
          val (same, others) = pages.partition(_.isSame)
          val (told, silent) = others.partition(_.problems.nonEmpty)
          val problems = told.flatMap(_.problems).map(OurAnswers.told).distinct.sorted
          SavedCount(from, kind, name, same.size, told.size, silent.map(_.id), problems)

  /** The one name of `uses`, `None` when there are others or none. */
  private def only(uses: MarkupUse): Option[(String, String)] =
    val names = uses.tags.map("tag" -> _) ++
      (uses.functions ++ uses.variables).map("call" -> _) ++
      uses.switches.map("switch" -> _)
    Option.when(names.size == 1)(names.head)
