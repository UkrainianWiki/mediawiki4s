package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Duration, Instant, ZoneId}

import scala.annotation.tailrec
import scala.concurrent.duration.DurationInt

import sttp.client4.Backend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.model.{CategoryInfo as CategoryCounts, Protection}
import ua.org.wikimedia.mediawiki4s.modules.generated.{AllMessagesParams, InfoParams, QueryParams}
import ua.org.wikimedia.mediawiki4s.modules.{Templates, *}
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, PageResult, QueryBatch, QueryBuilder}
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle, SiteInfo, TitleText}
import ua.org.wikimedia.mediawiki4s.wikisource.ProofreadPagesInIndex
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.{PageRules, ReferenceRules, StyleRules}
import ua.org.wikimedia.mediawiki4s.wikitext.languagenames.AllLanguageNames
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.{Wikidata, WikidataSettings}
import ua.org.wikimedia.mediawiki4s.{ApiError, DecodeError, Wiki, WikiError}

/** A wiki that is asked through its API while pages are rendered, with the settings of Wikimedia's
  * wikis for footnotes, styles and maps.
  *
  * What it tells of templates, links and files is kept for [[LiveWiki.KeptFor]], so a template that
  * was changed shows as it was until then; a page that a request names is asked for anew. The
  * wiki's description of itself is asked for once, when it is first needed. A request that fails
  * throws the `WikiError` of `core`, but one to Wikidata only leaves a problem in the page.
  *
  * Several threads may use one.
  */
final class LiveWiki private (
    wiki: Wiki[Identity],
    commons: Wiki[Identity],
    wikidata: Wiki[Identity],
    uploads: Option[Backend[Identity]],
    clock: () => Instant
) extends ServedWiki:

  import LiveWiki.*

  lazy val site: ExpansionSite =
    val info = wiki.site.info
    ExpansionSite(
      info.general,
      WikiSyntax.of(wiki.site.titleCodec, wiki.site.markupWords),
      usualMessages.collect { case (key, MessageAnswer.Found(text)) => key -> text },
      ZoneId.of(info.general.timezone),
      Some(info.interwikiMap),
      Some(wiki.site.specialPages),
      ownDigits = ExpansionSite.ownDigitsOn(info.general.wikiid),
      files = Some(wiki.site.fileRules),
      scanJoins = ScanJoins.on(info.general.wikiid)
    )

  lazy val rules: PageRules =
    PageRules(
      wiki.site.linkRules,
      ReferenceRules.Wikimedia,
      wiki.site.fileRules,
      StyleRules.Wikimedia,
      MapsOfWikis.of(
        wiki.site.info.general.server,
        wiki.site.titleCodec,
        wiki.site.specialPages,
        wiki.site.markupWords.extensionTags
      )
    )

  /** The items and properties of Wikidata that the wiki's pages take. */
  val entities: LiveEntities =
    LiveEntities(wiki, wikidata, wiki.site.info.general.wikiid, clock)

  /** Runs the modules of the wiki's pages. They get [[entities]] on a wiki that shows what Wikidata
    * has, and find no `mw.wikibase` on another. Use one for all pages.
    */
  lazy val scripting: LuaModules =
    val info = wiki.site.info
    val modules = LuaModules().naming(AllLanguageNames)
    if info.extensions.exists(_.name.contains(WikibaseClient)) then
      modules.having(Wikidata(entities, WikidataSettings.wikimedia(info.general.wikiid)))
    else modules.without(Set(WikibaseLibrary))

  /** Those that errors, links and footnotes show, which nearly every page may need. */
  private lazy val usualMessages: Map[String, MessageAnswer] = toldOf(WikitextApi.MessageKeys)

  private def toldOf(keys: Vector[String]): Map[String, MessageAnswer] =
    val told = for
      some <- keys.grouped(MessagesAtOnce)
      asked = QueryParams().meta("allmessages").toParams ++
        AllMessagesParams().messages(some*).toParams
      message <- wiki.request(QueryParams.meta.request(asked)).body("query")("allmessages").arr
      text = message.obj.get("content").map(text => MessageAnswer.Found(text.str))
      answer <- text.orElse(message.obj.get("missing").map(_ => MessageAnswer.Missing))
    yield message("name").str -> answer
    told.toMap

  private val texts = Kept[PageTitle, Option[SavedPage]](clock)(savedOf(wiki, _))
  private val tables = Kept[TitleText, PageAnswer](clock): titles =>
    val pages = titles.map(title => PageTitle(s"$Data:$title") -> title).toMap
    val found = answers(savedOf(commons, pages.keys.toVector))
    pages.flatMap((page, title) => found.get(page).map(title -> _))
  private val messages = Kept[String, MessageAnswer](clock)(toldOf)
  private val states = Kept[PageTitle, State](clock)(statesOf)
  private lazy val drawn =
    for
      backend <- uploads
      place <- rules.files.repositories.get(HereRepository)
      address <- LiveTimelines.addressOf(place.url)
    yield LiveTimelines(
      address,
      backend,
      wiki.config.userAgent,
      TimelinesWithin,
      TimelineWithin,
      clock
    )

  private val pictures = Kept[FileName, FileAnswer](clock)(filesOf)
  private val guarded = Kept[PageTitle, Vector[OwnProtection]](clock)(protectionsOf)
  private val categories = Kept[PageTitle, CategorySize](clock)(categorySizesOf)

  private val works =
    Kept[PageTitle, ScansOf](clock, MostScans, _.scans.size + 1L): indexes =>
      indexes.flatMap(index => scansOf(index).map(index -> _)).toMap

  /** What the wiki counts, on a shelf for one. */
  private val counted =
    val shelf = Kept.Shelf[SiteInfo.Numbers](1, _ => NumbersKeptFor)
    Kept.onShelves[Unit, SiteInfo.Numbers](clock, _ => shelf)(_ => Map(() -> wiki.site.numbers))

  val source: PageSource = new PageSource:
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
      answers(texts(titles))
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] =
      val told = texts.here(titles).view.mapValues(_.isDefined).toMap
      told ++ states(titles.filterNot(told.contains)).view.mapValues(_.id.isDefined)
    override def ids(titles: Vector[PageTitle]): Map[PageTitle, PageId] =
      states(titles).collect { case (title, State(_, Some(id), _, _, _, _)) => title -> id }
    override def models(titles: Vector[PageTitle]): Map[PageTitle, String] =
      texts(titles).collect { case (title, Some(page)) => title -> page.model }
    override def sizes(titles: Vector[PageTitle]): Map[PageTitle, Long] =
      val told = answers(texts.here(titles)).view.mapValues(_.size).toMap
      told ++ states(titles.filterNot(told.contains)).view.mapValues(_.size)
    override def protections(
        titles: Vector[PageTitle]
    ): Map[PageTitle, Vector[OwnProtection]] = guarded(titles)
    override def categorySizes(titles: Vector[PageTitle]): Map[PageTitle, CategorySize] =
      categories(titles)
    override def disambiguations(titles: Vector[PageTitle]): Map[PageTitle, Boolean] =
      for
        (title, state) <- states(titles)
        told <- state.isDisambiguation
      yield title -> told
    override def scans(index: PageTitle): Option[ScansOf] = works(Vector(index)).get(index)
    override def expectCalled(calls: Vector[(PageTitle, Vector[PageTitle])]): Unit =
      try
        askByPages(calls)
        askLeft(calls.flatMap((_, called) => called))
      catch case _: WikiError => ()
    override def scanLanguages(titles: Vector[PageTitle]): Map[PageTitle, String] =
      for
        (title, state) <- states(titles)
        language <- state.language
      yield title -> language
    override def scanLevels(titles: Vector[PageTitle]): Map[PageTitle, Option[Int]] =
      for
        (title, state) <- states(titles)
        told <- state.scanLevel
      yield title -> told
    override def revisions(titles: Vector[PageTitle]): Map[PageTitle, LastRevision] =
      for
        case (title, Some(page)) <- texts(titles)
        made <- page.made
      yield title -> made
    override def numbers: Option[SiteInfo.Numbers] = counted(Vector(())).get(())
    override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
      states(titles).view.mapValues(_.shown).toMap
    override def linkedFrom(
        page: PageTitle,
        titles: Vector[PageTitle]
    ): Map[PageTitle, LinkedPage] =
      if states.lacks(titles).size > FewRequests * wiki.multiValueLimit then keepLinksOf(page)
      linked(titles)
    override def files(names: Vector[FileName]): Map[FileName, FileAnswer] = pictures(names)
    override def filesExist(names: Vector[FileName]): Map[FileName, Boolean] =
      pictures(names).view.mapValues(_ != FileAnswer.Missing).toMap
    override def data(titles: Vector[TitleText]): Map[TitleText, PageAnswer] = tables(titles)
    override def timelines(asked: Vector[TimelineAsked]): Map[String, TimelineFile] =
      drawn.fold(Map.empty)(_(asked))
    override def messages(keys: Vector[String]): Map[String, MessageAnswer] =
      val (absent, left) = keys.filter(mayBeAsked).partition(isAbsent)
      val told =
        try LiveWiki.this.messages(left)
        catch case _: ApiError => Map.empty
      told ++ absent.map(_ -> MessageAnswer.Missing)

  /** Whether the wiki is known not to have the message `key` without asking for it again: it said
    * so of a usual one, and no message has a longer name than a page may have.
    */
  private def isAbsent(key: String): Boolean =
    key.getBytes(UTF_8).length > LongestTitle || WikitextApi.MessageKeys.contains(key) &&
      usualMessages.get(key).contains(MessageAnswer.Missing)

  def saved(page: PageAsked): Option[SavedPage] = page match
    case PageAsked.Title(title)       => newest(wiki.query.titles(Vector(title)))
    case PageAsked.Id(id)             => newest(wiki.query.pageIds(Vector(id)))
    case PageAsked.Revision(revision) =>
      wiki.query
        .revIds(Vector(revision))
        .prop(Revisions(TextFields))
        .prop(Info())
        .batches
        .all
        .flatMap(_.pages)
        .collect { case PageResult.Found(id, _, title, page, _) =>
          savedIn(id, title, page.revisions)
            .map(one => one.copy(isNewest = page.info.lastrevid == one.revision))
        }
        .flatten
        .headOption

  private def newest(asked: Asked): Option[SavedPage] =
    val found = savedPages(asked)
    // A module that reads the page finds the same text.
    texts.keep(found.toMap)
    found.collectFirst { case (_, Some(page)) => page }

  /** Asks for the templates that the wiki knows `page` to have, then for those of `called` that are
    * not among them, with their own, and for what the page takes from Wikidata. What cannot be had
    * is left for whoever needs it.
    */
  override def expect(page: PageTitle, called: Vector[PageTitle]): Unit =
    try ask(page, called)
    catch case _: WikiError => ()
    entities.expect(page)

  private def ask(page: PageTitle, called: Vector[PageTitle]): Unit =
    if called.nonEmpty then
      if texts.lacks(called).nonEmpty then keepTemplatesOf(Vector(page))
      askLeft(called)

  /** Asks for those of `called` that are not kept, with their templates. */
  private def askLeft(called: Vector[PageTitle]): Unit =
    val left = texts.lacks(called)
    if left.nonEmpty then
      val found = texts(left).collect { case (title, Some(_)) => title }.toVector
      if found.nonEmpty then keepTemplatesOf(found)

  /** Asks for the templates of those pages that call one that is not kept, as many pages at a time
    * as a question takes: the later ones may call only what the earlier ones brought.
    */
  @tailrec private def askByPages(calls: Vector[(PageTitle, Vector[PageTitle])]): Unit =
    val lacking = texts.lacks(calls.flatMap((_, called) => called)).toSet
    val (now, later) =
      calls.filter((_, called) => called.exists(lacking)).splitAt(wiki.multiValueLimit)
    if now.nonEmpty then
      keepTemplatesOf(now.map((page, _) => page))
      askByPages(later)

  private def keepTemplatesOf(pages: Vector[PageTitle]): Unit =
    pages
      .grouped(wiki.multiValueLimit)
      .foreach(some =>
        // The query module `modules.Templates`, which the import names: `wikitext.expand` has a
        // `Templates` too, and both come in by a wildcard.
        texts.keep(savedPages(wiki.query.generator(OfPages(Templates.generator(), some))).toMap)
      )

  /** What the pages are that the saved `page` has links to: the wiki gives ten times as many of
    * them in an answer as it takes names. Without them each link is asked for by its name.
    */
  private def keepLinksOf(page: PageTitle): Unit =
    try
      wiki.query
        .generator(OfPages(Links.generator(), Vector(page)))
        .prop(Info(OfState))
        .batches
        .all
        .foreach(batch => states.keep(statesIn(batch)))
    catch case _: WikiError => ()

  private def statesOf(titles: Vector[PageTitle]): Map[PageTitle, State] =
    val found = for
      batch <- wiki.query.titles(titles).prop(Info(OfState)).batches.all
      known = statesIn(batch)
      title <- titles
      state <- known.get(batch.titles.resolve(title))
    yield title -> state
    found.toMap

  /** `None` on a wiki without ProofreadPage, and for a work with too many scans for one answer, of
    * which the wiki gives no second one.
    */
  private def scansOf(index: PageTitle): Option[ScansOf] =
    val fields = ProofreadPagesInIndex.title ++ ProofreadPagesInIndex.pageNumber
    try
      val rows = wiki.pager(ProofreadPagesInIndex(index, fields)).all
      Some(ScansOf.of(index, rows.map(row => Scan(row.title, row.formattedPageNumber))))
    catch case _: ModuleUnavailable | _: DecodeError => None

  /** With what the pages are. Of a page that is not there the query tells nothing more, so whether
    * it is protected from being made is asked by itself.
    */
  private def protectionsOf(titles: Vector[PageTitle]): Map[PageTitle, Vector[OwnProtection]] =
    val found = for
      batch <- wiki.query.titles(titles).prop(Info(OfState ++ Info.protection)).batches.all
      known = batch.pages.collect { case PageResult.Found(_, _, title, page, _) =>
        title -> page.info.protection.flatMap(ownOf)
      }.toMap
      missing = batch.pages.collect { case PageResult.Missing(Some(title), _) => title }.toVector
      there = batch.pages.collect { case PageResult.Found(id, _, title, page, _) =>
        val info = page.info
        title -> stateOf(id, info.redirect, info.length, info.linkclasses, info.pagelanguage)
      }
      // A file of another repository has no page here, and a link to it is as to one that is there.
      elsewhere = batch.pages.collect { case PageResult.Known(_, title, _, _) => title }
      _ = states.keep(
        (there ++ missing.map(_ -> NotThere) ++ elsewhere.map(_ -> Elsewhere)).toMap
      )
      without = missing ++ elsewhere
      all = known ++ (if without.isEmpty then Map.empty else protectionsOfMissing(without))
      title <- titles
      own <- all.get(batch.titles.resolve(title))
    yield title -> own
    found.toMap

  private def protectionsOfMissing(
      titles: Vector[PageTitle]
  ): Map[PageTitle, Vector[OwnProtection]] =
    val asked = QueryParams().pages(PageSelection.Titles(titles)).prop("info").toParams ++
      InfoParams().prop(InfoParams.Prop.Protection).toParams
    val pages = wiki.request(QueryParams.meta.request(asked)).body("query")("pages").arr
    pages
      .map: page =>
        val all = page("protection").arr.map(upickle.default.read[Protection](_))
        PageTitle(page("title").str) -> all.toVector.flatMap(ownOf)
      .toMap

  /** No pages in a category that the wiki does not know. */
  private def categorySizesOf(titles: Vector[PageTitle]): Map[PageTitle, CategorySize] =
    val asked = for
      title <- titles
      category <- wiki.site.titleCodec.asCategory(title)
    yield title -> category
    val told = asked
      .map((_, category) => category)
      .distinct
      .grouped(wiki.multiValueLimit)
      .flatMap(some => wiki.pager(CategoryInfo.byNames(some)).all)
      .toMap
    asked
      .map: (title, category) =>
        title -> told
          .get(category)
          .fold(CategorySize.Empty)(sizeOf)
      .toMap

  /** A wiki's counts can be wrong, even below 0, and the API tells them as they are. MediaWiki's
    * own pages raise them (`Category::initialize`).
    */
  private def sizeOf(told: CategoryCounts): CategorySize =
    val subcategories = told.subcats.max(0)
    val files = told.files.max(0)
    CategorySize(told.size.max(subcategories + files), subcategories, files)

  private def filesOf(names: Vector[FileName]): Map[FileName, FileAnswer] =
    val found = for
      batch <- wiki.query.titles(names).prop(ImageInfo.facts()).batches.all
      known = batch.pages.collect {
        case PageResult.Found(_, _, title, page, _) => title -> page.imageinfo
        case PageResult.Known(_, title, page, _)    => title -> page.imageinfo
        case PageResult.Missing(Some(title), _)     => title -> None
      }.toMap
      name <- names
      facts <- known.get(batch.titles.resolve(name.title))
    yield name -> facts.fold(FileAnswer.Missing)(FileAnswer.Found(_))
    found.toMap

object LiveWiki:

  /** How long what a wiki told of templates, links, files and Wikidata's items is used again; what
    * was told of properties is for [[LiveEntities.PropertiesKeptFor]].
    */
  val KeptFor: Duration = Duration.ofMinutes(5)

  /** How long what a wiki counts is used again. */
  val NumbersKeptFor: Duration = Duration.ofHours(1)

  /** The wiki that `wiki` asks. `commons` has the tables that modules read (`mw.ext.data`),
    * `wikidata` the items; give its `WikiConfig` no `maxLag`, which there also tells how far the
    * query service is behind, for which no read has to wait. Nobody looks for the pictures of
    * `<timeline>`s.
    */
  def apply(
      wiki: Wiki[Identity],
      commons: Wiki[Identity],
      wikidata: Wiki[Identity]
  ): LiveWiki = at(wiki, commons, wikidata, None, () => Instant.now())

  /** The same, and the pictures of `<timeline>`s are looked for by `uploads` at
    * `upload.wikimedia.org`, for a wiki whose files lie there.
    */
  def apply(
      wiki: Wiki[Identity],
      commons: Wiki[Identity],
      wikidata: Wiki[Identity],
      uploads: Backend[Identity]
  ): LiveWiki = at(wiki, commons, wikidata, Some(uploads), () => Instant.now())

  private[api] def at(
      wiki: Wiki[Identity],
      commons: Wiki[Identity],
      wikidata: Wiki[Identity],
      uploads: Option[Backend[Identity]],
      clock: () => Instant
  ): LiveWiki = new LiveWiki(wiki, commons, wikidata, uploads, clock)

  /** Where the wiki's own files lie, by its name in `FileRules.repositories`. */
  private val HereRepository = "local"

  /** How long a page waits for all its timelines. */
  private val TimelinesWithin = 10.seconds

  /** How long one question about a timeline waits for its answer. */
  private val TimelineWithin = 5.seconds

  /** The extension with which a wiki shows what Wikidata has. */
  private val WikibaseClient = "WikibaseClient"
  private val WikibaseLibrary = "mw.wikibase"

  /** The most messages that a request without a login may ask for. */
  private val MessagesAtOnce = 50

  /** The most bytes of a page's title without its namespace. */
  private val LongestTitle = 255

  /** A `*` asks for all messages of the wiki, and U+001F stands between two keys. */
  private def mayBeAsked(key: String): Boolean = key != "*" && !key.contains('\u001f')

  private val Data = "Data"
  private val MainSlot = "main"
  private val TextFields =
    Revisions.ids ++ Revisions.slots ++ Revisions.timestamp ++ Revisions.user

  /** How many scans of works are kept, those of a hundred long ones. */
  private val MostScans = 100_000

  /** What a page is to a link, its number when it is there, the bytes of its text, whether it is of
    * disambiguation, and how far it is proofread if it is a scan: `None` when the wiki does not
    * tell. `language` is that of a page that is there.
    */
  final private case class State(
      shown: LinkedPage,
      id: Option[PageId],
      size: Long,
      isDisambiguation: Option[Boolean],
      scanLevel: Option[Option[Int]],
      language: Option[String]
  )

  private val NotThere = State(LinkedPage.Missing, None, 0L, Some(false), Some(None), None)

  /** A file of another repository, which has no page here. */
  private val Elsewhere = State(LinkedPage.Page, None, 0L, Some(false), Some(None), None)

  /** What is asked of each page for its [[State]]. */
  private val OfState = Info.default ++ Info.linkclasses

  private def stateOf(
      id: PageId,
      isRedirect: Boolean,
      length: Int,
      classes: Option[Vector[String]],
      language: String
  ): State =
    State(
      shown(isRedirect),
      Some(id),
      length.toLong,
      classes.map(_.contains(OfDisambiguation)),
      classes.map(_.collectFirst { case OfScan(level) => level.toInt }),
      Some(language)
    )

  /** The class of links to scans, by how far they are proofread. */
  private val OfScan = "prp-pagequality-([0-4])".r

  /** The class of links to pages of disambiguation, and to redirects to them. */
  private val OfDisambiguation = "mw-disambig"

  /** The most requests by names for which the links of a page are not asked for together. */
  private val FewRequests = 2

  private type Asked = QueryBuilder[Identity, EmptyTuple, EmptyTuple, EmptyTuple]
  private type Informed = (info: OfState.Row)

  private def shown(isRedirect: Boolean): LinkedPage =
    if isRedirect then LinkedPage.Redirect else LinkedPage.Page

  private def statesIn(batch: QueryBatch[Informed, ?]): Map[PageTitle, State] =
    batch.pages.collect {
      case PageResult.Found(id, _, title, page, _) =>
        val info = page.info
        title -> stateOf(id, info.redirect, info.length, info.linkclasses, info.pagelanguage)
      case PageResult.Known(_, title, _, _)   => title -> Elsewhere
      case PageResult.Missing(Some(title), _) => title -> NotThere
    }.toMap

  /** `None` for one that the page has from another, which is protected with all that it shows. */
  private def ownOf(one: Protection): Option[OwnProtection] =
    Option.when(one.source.isEmpty):
      OwnProtection(
        one.`type`,
        one.level,
        Option.when(one.expiry != Endless)(Instant.parse(one.expiry))
      )

  private val Endless = "infinity"

  /** What `generator` gives of `pages`. */
  final private class OfPages(generator: GeneratorModule, pages: Vector[PageTitle])
      extends GeneratorModule:
    def generatorParams: Vector[(String, ParamValue)] =
      generator.generatorParams :+ "titles" -> ParamValue.Multi(pages.map(_.value))

  /** Each page of `asked` with its text, `None` for one that is not there. One whose text may not
    * be read is left out.
    */
  private def savedPages(asked: Asked): Vector[(PageTitle, Option[SavedPage])] =
    asked
      .prop(Revisions(TextFields))
      .batches
      .all
      .flatMap: batch =>
        val pages = batch.pages.flatMap(textOf).toMap
        // the wiki may write a title otherwise in its answer
        pages.toVector ++ batch.titles.normalized.keys
          .flatMap(title => pages.get(batch.titles.resolve(title)).map(title -> _))

  private def textOf(
      page: PageResult[(revisions: Vector[TextFields.Row]), ?]
  ): Option[(PageTitle, Option[SavedPage])] = page match
    case PageResult.Missing(title, _)             => title.map(_ -> None)
    case PageResult.Known(_, title, _, _)         => Some(title -> None)
    case PageResult.Found(id, _, title, found, _) =>
      savedIn(id, title, found.revisions).map(one => title -> Some(one))
    case _ => None

  private def savedIn(
      id: PageId,
      title: PageTitle,
      revisions: Vector[TextFields.Row]
  ): Option[SavedPage] =
    for
      revision <- revisions.headOption
      slot <- revision.slots.get(MainSlot)
      text <- slot.content
      model = slot.contentmodel.getOrElse(ContentModels.Wikitext)
      made = LastRevision(revision.timestamp, revision.user)
    yield SavedPage(id, revision.revid, title, model, text, made = Some(made))

  private def answers(pages: Map[PageTitle, Option[SavedPage]]): Map[PageTitle, PageAnswer] =
    pages.view
      .mapValues(_.fold(PageAnswer.Missing)(one => PageAnswer.Found(one.text, Some(one.revision))))
      .toMap

  private def savedOf(
      wiki: Wiki[Identity],
      titles: Vector[PageTitle]
  ): Map[PageTitle, Option[SavedPage]] = savedPages(wiki.query.titles(titles)).toMap
