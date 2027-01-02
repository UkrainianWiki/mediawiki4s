package ua.org.wikimedia.mediawiki4s.wikitext.tools

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.HtmlCases
import ua.org.wikimedia.mediawiki4s.wikitext.lua.{LuaModules, SavedModules}
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.SavedWikidata
import ua.org.wikimedia.mediawiki4s.wikitext.{MarkupUse, WikiSyntax, Wikitext}

/** How many saved pages of a module's tests call the name `name` and no other: those that come out
  * as MediaWiki has them, those that do not and `told` so, the ids of the `silent` ones, and the
  * `problems` that were told. A page for which we tell that we lack the name is `told`, even when
  * MediaWiki leaves the call as we do.
  *
  * @param from
  *   which pages
  * @param kind
  *   as in `names.json`: `tag`, `call` or `switch`; `library` for one of Lua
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

/** The other pages: those that call several names or none.
  *
  * @param pages
  *   how many pages there are in all, those counted for a name too
  * @param silent
  *   the ids of those that differ from MediaWiki's while no problem is told
  */
final case class LeftOut(from: String, pages: Int, same: Int, told: Int, silent: Vector[String]):

  def toJson: ujson.Obj = ujson.Obj(
    "from" -> from,
    "pages" -> pages,
    "same" -> same,
    "told" -> told,
    "silent" -> silent
  )

/** A page that counts for a name.
  *
  * @param ownText
  *   our text of the page, where it is not to the character MediaWiki's
  * @param isLacking
  *   whether we tell that we lack the name
  */
final case class SavedPage(
    from: String,
    id: String,
    kind: String,
    name: String,
    ownText: Option[String],
    isLacking: Boolean
):

  def toJson: ujson.Obj =
    val told = Vector("from" -> from, "id" -> id, "kind" -> kind, "name" -> name)
      .map((key, text) => key -> ujson.Str(text))
    ujson.Obj.from(
      told ++ ownText.map(text => "text" -> ujson.Str(text)) ++
        Option.when(isLacking)("lacks" -> ujson.Bool(true))
    )

/** The saved pages of one kind: what they tell of each name, and those that tell of none.
  *
  * @param pages
  *   the pages that count, in the order in which they are saved
  */
final case class Saved(counts: Vector[SavedCount], others: LeftOut, pages: Vector[SavedPage])

/** The pages that the tests of our modules compare with MediaWiki's answers, as cases for the names
  * that they call. A page counts only when it calls one name, so that a wrong answer is never put
  * down to another.
  */
object SavedCases:

  /** The library of Lua that reads the items of Wikidata. */
  private val ItemLibrary = "mw.wikibase"

  /** The functions that put in the parts that a tag names, and the names of that tag. */
  private val OfParts = Set("lst", "lstx")
  private val NamesOfParts = LabeledSections.languages.flatMap(LabeledSections.tags)

  /** A page that was compared, `ownText` ours where its characters are others. */
  final private case class Seen(
      id: String,
      ownText: Option[String],
      uses: MarkupUse,
      isSame: Boolean,
      problems: Vector[Problem]
  )

  def all: Vector[Saved] =
    Vector(
      of("expansions", Answers.saved),
      of("expansions in English", Answers.savedInEnglish),
      withModules("coordinates", Answers.savedCoordinates),
      withModules("coordinates in English", Answers.savedCoordinatesInEnglish),
      of("silent functions", Answers.savedSilent),
      of("messages", Answers.savedMessages),
      of("addresses of files", Answers.savedFileAddresses),
      of("dates in another order", Answers.savedDateForms),
      of("protections", Answers.savedProtections),
      of("last revisions", Answers.savedRevisions),
      of("numbers of the wiki", Answers.savedNumbers),
      of("sizes of categories", Answers.savedCategories),
      of("parts of pages", Answers.savedSections),
      withModules("modules", SavedModules.answers),
      withModules("messages of modules", Answers.savedIn("/modules/messages.jsonl")),
      withModules("pages of data", Answers.savedIn("/modules/json.jsonl")),
      withModules("styles by modules", SavedModules.styles),
      withModules("facts by modules", SavedModules.facts),
      withModules("sizes of categories by modules", SavedModules.categories),
      withModules("functions called by modules", SavedModules.calls),
      items
    ) ++ Vector(
      "pages" -> HtmlCases.saved,
      "footnotes" -> HtmlCases.footnotes,
      "labels of footnotes" -> HtmlCases.groupLabels,
      "pictures" -> HtmlCases.pictures,
      "pictures by modules" -> HtmlCases.moduleFiles,
      "nowiki read by modules" -> HtmlCases.moduleNowiki,
      "styles" -> HtmlCases.styles,
      "maps" -> HtmlCases.maps,
      "maps in English" -> HtmlCases.englishMaps,
      "maps in groups" -> HtmlCases.groupedMaps,
      "maps without groups" -> HtmlCases.ungroupedMaps,
      "indicators" -> HtmlCases.indicators,
      "silent functions and switches" -> HtmlCases.silent,
      "parts of pages and their tags" -> HtmlCases.sections,
      "parts of German pages and their tags" -> HtmlCases.germanSections,
      "parts of Hebrew pages and their tags" -> HtmlCases.hebrewSections,
      "scans" -> HtmlCases.scans,
      "scans in English" -> HtmlCases.englishScans,
      "scans in Persian" -> HtmlCases.persianScans,
      "scans in Bengali" -> HtmlCases.bengaliScans,
      "scans in Serbian" -> HtmlCases.serbianScans,
      "scans in Japanese" -> HtmlCases.japaneseScans,
      "scans in Chinese" -> HtmlCases.chineseScans
    ).map(of(_, _))

  /** Those among the pages of `wiki`, which the name `from` stands for. */
  def of(from: String, wiki: Answers): Saved =
    val seen = wiki.pages.map: answer =>
      val compared = Compared.of(answer, wiki, LuaModules())
      val uses = usesOf(answer.page, compared.ours.used, wiki.site.syntax)
      Seen(
        answer.page.id,
        ownText(answer, compared.ours),
        uses,
        compared.difference.isEmpty,
        compared.ours.problems
      )
    byName(from, seen)

  /** Those among the pages of `wiki`, as the tests of the modules of Lua compare them. */
  private def withModules(from: String, wiki: Answers): Saved =
    val seen = wiki.pages.map: answer =>
      val ours = Compared.of(answer, wiki, LuaModules()).ours
      Seen(
        answer.page.id,
        ownText(answer, ours),
        usesOf(answer.page, ours.used, wiki.site.syntax),
        SavedModules.difference(answer, wiki).isEmpty,
        ours.problems
      )
    byName(from, seen)

  /** The pages that read items of Wikidata. Those that call a module and nothing else are about its
    * library `mw.wikibase`, and count for it.
    */
  def items: Saved =
    val wiki = SavedWikidata.answers
    val seen = wiki.pages.map: answer =>
      val ours = SavedWikidata.compared(answer).ours
      Seen(
        answer.page.id,
        ownText(answer, ours),
        usesOf(answer.page, ours.used, wiki.site.syntax),
        SavedWikidata.difference(answer).isEmpty,
        ours.problems
      )
    val saved = byName("items", seen)
    saved.copy(
      counts = saved.counts.map: count =>
        if count.name == "invoke" then count.copy(kind = "library", name = ItemLibrary)
        else count,
      pages = saved.pages.map: page =>
        if page.name == "invoke" then page.copy(kind = "library", name = ItemLibrary) else page
    )

  private def ownText(answer: Answer, ours: Expansion): Option[String] =
    Option.unless(ours.text == answer.expanded)(ours.text)

  private def of(from: String, cases: HtmlCases): Saved =
    val seen = cases.pages.map: one =>
      val ours = cases
        .ours(one.page, one.hasMagicLinks, one.references, one.styles, one.maps, one.revision)
      Seen(
        one.page.id,
        None,
        usesOf(one.page, ours.used, cases.wiki.site.syntax),
        cases.difference(one).isEmpty,
        ours.problems
      )
    byName(from, seen)

  /** What the text of `page` uses, and the templates that were put into it. Of a page that puts in
    * a part of another, the tags that name parts are left out: they belong to that function.
    */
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
    val uses = templates.foldLeft(Wikitext.parse(page.text, syntax).markupUsed(switches))(_ ++ _)
    if uses.functions.exists(OfParts) then uses.copy(tags = uses.tags.filterNot(NamesOfParts))
    else uses

  private def byName(from: String, seen: Vector[Seen]): Saved =
    val (others, alone) = seen.partitionMap: one =>
      only(one.uses).map(_ -> one).toRight(one)
    val counts = alone
      .groupMap((called, _) => called)((_, one) => one)
      .toVector
      .sortBy((called, _) => called)
      .map:
        case ((kind, name), pages) =>
          val (same, told, silent) =
            split(pages, page => page.isSame && !page.problems.exists(isLackIn(_, name)))
          val problems = told.flatMap(_.problems).map(OurAnswers.told).distinct.sorted
          SavedCount(from, kind, name, same.size, told.size, silent.map(_.id), problems)
    val pages = alone.map:
      case ((kind, name), one) =>
        SavedPage(from, one.id, kind, name, one.ownText, one.problems.exists(isLackIn(_, name)))
    val (same, told, silent) = split(others, _.isSame)
    Saved(counts, LeftOut(from, seen.size, same.size, told.size, silent.map(_.id)), pages)

  /** Those of `pages` that are right, those that differ and tell a problem, and the silent ones. */
  private def split(
      pages: Vector[Seen],
      isRight: Seen => Boolean
  ): (Vector[Seen], Vector[Seen], Vector[Seen]) =
    val (same, others) = pages.partition(isRight)
    val (told, silent) = others.partition(_.problems.nonEmpty)
    (same, told, silent)

  /** Whether `problem` tells that we lack `name` itself, whose call MediaWiki may leave as we do,
    * or a part of what it shows, which the tests leave out of MediaWiki's answer.
    */
  private def isLackIn(problem: Problem, name: String): Boolean = problem.kind match
    case Problem.Kind.NoFunction(lacked) => lacked == name
    case Problem.Kind.NoVariable(lacked) => lacked == name
    case Problem.Kind.NoTag(lacked)      => lacked == name
    case Problem.Kind.MapErrors | Problem.Kind.TimelineNotSeen | Problem.Kind.TimelineNotDrawn =>
      true
    case _ => false

  /** The one name of `uses`, `None` when there are others or none. */
  private def only(uses: MarkupUse): Option[(String, String)] =
    val names = uses.tags.map("tag" -> _) ++
      (uses.functions ++ uses.variables).map("call" -> _) ++
      uses.switches.map("switch" -> _)
    Option.when(names.size == 1)(names.head)
