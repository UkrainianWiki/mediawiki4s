package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.{Instant, ZoneId}

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title}

/** A page of a wiki, the wiki by its id as the register writes it. */
final case class PageKey(wiki: String, id: PageId):

  /** The wiki's project, as metrics name it: `wikipedia` for `xx.wikipedia`, and `commons` for
    * `commons.wikimedia`.
    */
  def project: String = PageKey.projectOf(wiki)

private object PageKey:
  private val Wikimedia = "wikimedia"
  private val Commons = "commons"

  /** Whether `wiki` is Commons, whose main namespace has galleries and no articles. */
  def isCommons(wiki: String): Boolean = projectOf(wiki) == Commons

  /** The project of a wiki, as [[PageKey.project]] has it. */
  def projectOf(wiki: String): String =
    val parts = wiki.split('.').toVector
    if parts.last == Wikimedia then parts.head else parts.last

/** A file of a wiki: its name without the namespace's prefix, since one name on two wikis is two
  * files, and one file read once with the wiki's local prefix and once with `File:` is one.
  */
final case class FileKey(wiki: String, title: String)

object FileKey:

  /** The key of the file whose page is `title` on `wiki`, by any prefix of the file namespace. */
  def of(wiki: String, title: PageTitle): FileKey =
    FileKey(wiki, Title.fromPrefixed(Namespace.File, title.value).text.value)

/** An article of an activity: whether it counts as created, else it is improved, and its edits in
  * the period. The edits are left out when nothing depends on them: for a created article that was
  * begun in the period.
  */
final case class Article(wiki: String, facts: ArticleFacts, created: Boolean, edits: Vector[Edit])

/** A file of an activity. */
final case class Photo(wiki: String, facts: FileFacts)

/** An edit with a hashtag, by its account: as the edit history files have it, or as the
  * contributions of the account do.
  */
final case class HashtagEdit(wiki: String, account: String, edit: TaggedEdit):

  /** Whether it makes its account an editor, and its page an article of the activity. */
  private[metrics] def isKept: Boolean = !edit.reverted && !edit.restores

/** What an activity's hashtags give: the edits, each once, those of names that are not people
  * included, and the articles of those that count which no other row lists. Nobody but the accounts
  * of the edits is an editor by them, so the articles have no edits here.
  */
final case class ByHashtag(edits: Vector[HashtagEdit], articles: Vector[Article]):

  /** Whom the edits make an editor, whatever the rules say. */
  private[metrics] def credits: Vector[Credit] =
    edits
      .filter(_.isKept)
      .map(of => Credit(Actor.Account(of.account), of.wiki, of.edit.page.title.value))

object ByHashtag:
  val Nothing: ByHashtag = ByHashtag(Vector.empty, Vector.empty)

/** What is known of the people of an activity, each by the name [[AccountName.normal]] gives.
  *
  * `accounts` are by wiki and name. `global` has the registration of the unified account, and
  * `editedBefore`, by name and days, whether the person had edited any wiki before the day so many
  * days before the first one, `None` where that is not known; each only when a rule asks for it.
  * `notPeople` are the names that count nowhere: bots, IP addresses and temporary accounts.
  */
final case class Evidence(
    accounts: Map[(String, String), AccountFacts],
    global: Map[String, Option[Instant]],
    editedBefore: Map[(String, Int), Option[Boolean]],
    notPeople: Set[String]
)

/** What was left out of an activity's counts, or needs a look. It never holds a name. */
enum Note:
  /** The row of this line gives nothing. */
  case NothingFound(line: Long)

  /** The category of this line has `n` subcategories, whose pages are not counted. */
  case Subcategories(line: Long, n: Int)

  /** Bots, by their group or by the list of names that are not people. */
  case Bots(n: Int)

  /** IP addresses and temporary accounts: the names among them, and each file or article that would
    * have counted for one whose name is not read. An article improved is among them only when one
    * edit alone would have counted, since the edits may be of several people, and one listed as
    * created only when it was begun in the period: who edited it later may be someone else. Where
    * the edits with a hashtag come without such names, each page that has one is among them.
    */
  case Unregistered(n: Int)

  /** Files and articles that would have counted for someone whose name the wiki hides, the articles
    * as in [[Unregistered]], and pages with such an edit that has a hashtag.
    */
  case Hidden(n: Int)
  case Redirects(n: Int)

  /** Articles that do not exist, such as one deleted whose talk page is still listed, and pages
    * that had an edit with a hashtag and are gone, each once.
    */
  case Missing(n: Int)

  /** Pages listed that are no article, file or person, by their namespace. */
  case OtherPages(n: Int)

  /** Pages of files, listed by a category, that give no file: a redirect, or a page without one. */
  case NoFile(n: Int)

  /** Articles begun after the period that no row lists as created or improved. */
  case CreatedAfter(n: Int)

  /** Articles listed as created that were begun before or after the period: they count. Many of
    * them may mean a wrong date in the register.
    */
  case CreatedOutsidePeriod(n: Int)

  /** Articles that count as improved, though nobody edited them in the period but by edits that
    * were reverted or that restore an earlier text.
    */
  case ImprovedUnedited(n: Int)

  /** Files without a date: they count, and make nobody an editor. */
  case UndatedFiles(n: Int)

  /** Files uploaded before or after the period: they count, and make nobody an editor. Many of them
    * may mean a wrong date in the register.
    */
  case FilesOutsidePeriod(n: Int)

  /** Editors who are not new because it cannot be known: they have no date of registration, or no
    * unified account that tells where they edited, or the activity has no wiki to look them up on.
    */
  case NewnessUnknown(n: Int)

  /** Editors and people who signed up whom the activity's wikis do not know; none of them is new.
    */
  case UnknownAccounts(n: Int)

  /** Editors whom the register names as such, those among them with works of their own too. */
  case NamedEditors(n: Int)

  /** People who signed up and are no editors, of an activity that has articles, files or edits with
    * a hashtag too.
    */
  case SignedUpOnly(n: Int)

  /** The hashtag tool lacks at least `n` of the edits that were found on the wiki by the row of
    * this line, account by account, or has them under an account's earlier name. Whoever it lacks
    * altogether, and who did not sign up, is not found.
    */
  case ToolLacks(line: Long, n: Int)

  /** Accounts that the hashtag tool names for the row of this line, maybe for the day before or
    * after the activity's, and the wiki does not have, as after a renaming: their edits are not
    * read.
    */
  case TaggersUnknown(line: Long, n: Int)

  /** Edits with a hashtag that were reverted, or that restore an earlier text: they are among the
    * edits, and make nobody an editor and no article.
    */
  case TaggedUndone(n: Int)

  /** Pages that were articles when an edit with a hashtag was read, and are in another namespace
    * now: they are no articles of the activity, and their edits count.
    */
  case TaggedElsewhere(n: Int)

  /** Articles whose edits were read from the wiki, since the edit history files lack the change in
    * size of one of them.
    */
  case Unsized(n: Int)

private object Note:

  /** The note on `n` of something; `None` for 0. */
  def told(n: Int)(note: Int => Note): Option[Note] = Option.when(n > 0)(note(n))

/** An activity's facts, before any rule. `signedUp` and `namedEditors`, whom the register names as
  * editors, have the names as [[AccountName.normal]] gives them, those that are not people
  * included.
  */
final case class Collected(
    activity: Activity,
    zone: ZoneId,
    articles: Vector[Article],
    photos: Vector[Photo],
    byHashtag: ByHashtag,
    signedUp: Set[String],
    namedEditors: Set[String],
    evidence: Evidence,
    notes: Vector[Note]
):

  /** The activity's days in `zone`. */
  val period: Period = Period.of(activity, zone)

/** Reads an activity's facts through `wikis`: its articles, files, tagged edits and sign-ups, then
  * the accounts of everyone whom a value of its rules, chosen or compared, or a decision may count.
  * The edits come from the edit history files where `wikis` has them, else from the wikis. The
  * names in `notPeople` are left out as bots are.
  */
final class Collector(
    wikis: Wikis,
    rules: RuleBook,
    decisions: Vector[Decision],
    notPeople: Set[String],
    zone: ZoneId
):
  import Collector.*

  private val excluded = notPeople.flatMap(AccountName.normal)

  def collect(activity: Activity): Collected = collect(gather(activity))

  /** Reads what the rows of `activity` list and finds the articles among it, and asks nothing of
    * their edits.
    */
  private[metrics] def gather(activity: Activity): Gathered =
    val withAuthors = rules.of(activity).photoPerson.all.contains(PhotoPerson.Author)
    val rows = activity.sources.map(read(_, withAuthors))
    Gathered(activity, Period.of(activity, zone), rows, listedPages(rows.flatMap(_.listings)))

  /** The facts of the activity whose rows gave `gathered`, by this collector or by one that differs
    * only in where it reads edits. The rows are not read again.
    */
  private[metrics] def collect(gathered: Gathered): Collected =
    import gathered.{activity, period, rows}
    val ruleSet = rules.of(activity)
    val found = articles(gathered.pages, period)
    val photos = rows.flatMap(_.photos).distinctBy(photo => (photo.wiki, photo.facts.title))
    val byHand = countedByHand(activity)
    def people(as: PeopleAs) = rows.filter(_.as == as).flatMap(_.people).toSet
    val signedUp = people(PeopleAs.SignedUp)
    val namedEditors = people(PeopleAs.Editors)
    val tags = gathered.tags.map((line, wiki, tag) =>
      tagged(line, wiki, tag, signedUp ++ namedEditors, period)
    )
    val gone = tags.flatMap(_.gone)
    // One found in a list and gone since is told as missing.
    val goneIds = gone.map((wiki, page) => (wiki, page.id)).toSet
    val listed = found.articles.filterNot(of => goneIds((of.wiki, of.facts.page.id)))
    val credits = Credits(listed, photos, period)
    val edits = tags.flatMap(_.edits).distinct
    val taggers = edits.map(_.account).toSet
    val mayEdit = Credits.accounts(credits.byAnyOf(ruleSet)) ++ byHand ++ taggers ++ namedEditors
    val evidence = evidenceOn(activity, ruleSet, mayEdit, rows)
    val (kept, undone) =
      edits.filterNot(of => evidence.notPeople(of.account)).partition(_.isKept)
    val more = articlesOf(kept, rows.flatMap(_.listings), found.pages, period)
    // Whom a compared value alone would count is not told as left out.
    val chosen = credits.byChosenOf(ruleSet)
    val named = Credits.accounts(chosen) ++ byHand ++ signedUp ++ taggers ++ namedEditors
    val goneBesides = goneOnly(gone, found.gone, gathered.missing)
    val notCounted = evidence.notPeople.intersect(named) ++ tags.flatMap(_.nameless)
    val notes = Vector(
      rows.flatMap(_.notes),
      tags.flatMap(_.notes),
      Note.told(undone.size)(Note.TaggedUndone(_)),
      Note.told(more.elsewhere)(Note.TaggedElsewhere(_)),
      Note.told(found.redirects + more.redirects)(Note.Redirects(_)),
      Note.told(found.missing + more.missing + goneBesides)(Note.Missing(_)),
      Note.told(rows.flatMap(_.others).distinct.size)(Note.OtherPages(_)),
      Note.told(withoutFile(rows))(Note.NoFile(_)),
      Note.told(found.after + more.after)(Note.CreatedAfter(_)),
      Note.told(credits.createdOutside)(Note.CreatedOutsidePeriod(_)),
      Note.told(credits.improvedUnedited)(Note.ImprovedUnedited(_)),
      Note.told(photos.count(_.facts.uploaded.isEmpty))(Note.UndatedFiles(_)),
      Note.told(photos.count(_.facts.uploaded.exists(at => !period.contains(at))))(
        Note.FilesOutsidePeriod(_)
      ),
      leftOut(notCounted, chosen ++ tags.flatMap(_.unnamed))
    ).flatten
    val byHashtag = ByHashtag(edits, more.articles)
    Collected(
      activity,
      zone,
      listed,
      photos,
      byHashtag,
      signedUp,
      namedEditors,
      evidence,
      notes
    )

  private def read(source: Source, withAuthors: Boolean): Row =
    def wiki = wikis(source.wiki)
    def page(ref: PageRef) = Title.fromPrefixed(ref.ns, ref.title.value).text.value
    def listings(pages: Vector[PageRef], listed: Listed) =
      pages
        .filter(ref => Articles(ref.ns))
        .map(ref => Listing(source.wiki, PageTitle(page(ref)), listed))
    def outside(pages: Vector[PageRef], expected: Set[Namespace]) =
      pages.filterNot(ref => expected(ref.ns)).map(source.wiki -> _)
    def nested(category: CategoryRead) =
      Note.told(category.subcategories)(Note.Subcategories(source.line, _)).toVector
    val row = source.reading match
      case Reading.Category(title, listed) =>
        val category = wiki.category(title)
        val filePages = category.pages.filter(_.ns == Namespace.File)
        val files =
          if filePages.isEmpty then Vector.empty else wiki.files(title, withAuthors)
        Row(
          listings = listings(category.pages, listed),
          photos = files.map(Photo(source.wiki, _)),
          filePages = filePages.map(ref => FileKey.of(source.wiki, ref.title)),
          others = outside(category.pages, Articles + Namespace.File),
          notes = nested(category)
        )
      case Reading.Template(title, listed) =>
        Row(listings = listings(wiki.template(title), listed))
      case Reading.PeopleCategory(title, as) =>
        val category = wiki.category(title)
        val users = category.pages.filter(ref => Users(ref.ns)).map(page(_).takeWhile(_ != '/'))
        Row(
          people = users.flatMap(AccountName.normal),
          as = as,
          others = outside(category.pages, Users),
          notes = nested(category)
        )
      case Reading.PeoplePage(title, as) =>
        Row(people = wiki.linkedUsers(title).flatMap(AccountName.normal), as = as)
      case Reading.Accounts(_, names, as) =>
        Row(people = names.flatMap(AccountName.normal), as = as)
      case Reading.Typed(_, _) => Row(apart = true)
      // Its edits are read once everyone whom the other rows name is known, by `tagged`.
      case Reading.Hashtag(_) => Row(apart = true)
      // Nothing reads a wlx cache yet, so its row is told as one that gives nothing.
      case Reading.Wlx(_, _) => Row()
    val on = row.copy(wiki = source.wiki)
    if on.isEmpty then on.copy(notes = on.notes :+ Note.NothingFound(source.line)) else on

  /** The edits with `tag`: everybody's where the wiki's reads know them all, else those that
    * [[taggedBy]] finds.
    */
  private def tagged(
      line: Long,
      wiki: String,
      tag: Hashtag,
      people: Set[String],
      period: Period
  ): Tagged =
    wikis(wiki)
      .allTagged(tag, period)
      .fold(taggedBy(line, wiki, tag, people, period)) { all =>
        val by = all.edits.map((actor, edit) => Credits.named(actor) -> edit)
        val edits = by.collect { case (Actor.Account(name), edit) => HashtagEdit(wiki, name, edit) }
        val (addresses, named) = edits.partition(of => AccountName.isUnregistered(of.account))
        Tagged(
          // As they come account by account from the wiki.
          named.sortBy(_.account),
          addresses.map(_.account).toSet,
          Option.when(named.isEmpty)(Note.NothingFound(line)).toVector,
          by.collect { case (nameless @ (Actor.Ip | Actor.Temporary | Actor.Hidden), edit) =>
            Credit(nameless, wiki, edit.page.title.value)
          },
          all.gone.map(wiki -> _)
        )
      }

  /** The edits with `tag` of `people`, whom the other rows name, and of those whom the hashtag tool
    * names.
    */
  private def taggedBy(
      line: Long,
      wiki: String,
      tag: Hashtag,
      people: Set[String],
      period: Period
  ): Tagged =
    val tool = wikis.hashtagTool(wiki, tag, period)
    val (unregistered, named) = tool.edits.keySet.partition(AccountName.isUnregistered)
    val asked = (named ++ people.filterNot(AccountName.isUnregistered)).toVector.sorted
    // Only of an account that the wiki has: it refuses a name that can be nobody's.
    val known = if asked.isEmpty then Map.empty else wikis(wiki).accounts(asked)
    val edits = for
      account <- asked
      if known.contains(account)
      edit <- wikis(wiki).tagged(account, tag, period)
    yield HashtagEdit(wiki, account, edit)
    // The tool answers for a day more at each end, so only the wiki tells who edited in the period.
    val nameless = unregistered.filter(wikis(wiki).tagged(_, tag, period).nonEmpty)
    // By account, so that what the tool has of one does not hide what it lacks of another. It keeps
    // no edits of bots.
    val lacking = edits
      .groupMapReduce(_.account)(_ => 1)(_ + _)
      .collect {
        case (account, found) if !known(account).bot =>
          math.max(0, found - tool.edits.getOrElse(account, 0))
      }
      .sum
    val notes = Vector(
      Option.when(edits.isEmpty)(Note.NothingFound(line)),
      Note.told(lacking)(Note.ToolLacks(line, _)),
      Note.told((named -- known.keySet).size)(Note.TaggersUnknown(line, _))
    ).flatten
    Tagged(edits, nameless, notes)

  /** The articles of `edits` that no row lists, created or improved as for `auto`; `known` are the
    * pages that the rows' titles led to. A page is told by its id where the edit has it, since
    * another page may have its title by now; its namespace and title are those of the answer.
    */
  private def articlesOf(
      edits: Vector[HashtagEdit],
      listings: Vector[Listing],
      known: Set[(String, PageId)],
      period: Period
  ): ArticlesFound =
    val listed = listings.map(of => (of.wiki, of.title)).toSet
    val tagged = edits.filter(of =>
      of.edit.page.ns == Namespace.Main && !PageKey.isCommons(of.wiki) &&
        !of.edit.pageId.fold(listed((of.wiki, of.edit.page.title)))(id => known((of.wiki, id)))
    )
    val found =
      for (wiki, onWiki) <- byKey(tagged)(_.wiki)
      yield
        val reads = pagesOf(wiki, onWiki.map(_.edit)).map(read =>
          read.copy(found = read.found.filterNot(page => known((wiki, page.id))))
        )
        val inPlace =
          reads.map(read => read.copy(found = read.found.filter(_.ns == Namespace.Main)))
        val elsewhere = reads.flatMap(_.found).filterNot(_.ns == Namespace.Main).distinctBy(_.id)
        articlesOn(wiki, inPlace.map(Set(Listed.Auto) -> _), period)
          .copy(elsewhere = elsewhere.size)
    ArticlesFound.of(found)

  /** The pages of `edits`: by their ids, and by their titles for the edits without one. */
  private def pagesOf(wiki: String, edits: Vector[TaggedEdit]): Vector[PagesRead] =
    val ids = edits.flatMap(_.pageId).distinct
    val titles = edits.filter(_.pageId.isEmpty).map(_.page.title).distinct
    Vector(
      Option.when(ids.nonEmpty)(wikis(wiki).pagesById(ids)),
      Option.when(titles.nonEmpty)(wikis(wiki).pages(titles))
    ).flatten

  /** The pages that the rows list, by wiki. */
  private def listedPages(listings: Vector[Listing]): Vector[ListedPages] =
    for (wiki, onWiki) <- byKey(listings)(_.wiki)
    yield
      // The titles listed the same ways are asked for together, so each title is asked once.
      val ways = onWiki.groupMap(_.title)(_.listed).view.mapValues(_.toSet).toMap
      val titles = onWiki.map(_.title).distinct
      val reads =
        for (listed, same) <- byKey(titles)(ways)
        yield listed -> wikis(wiki).pages(same)
      ListedPages(wiki, titles, reads)

  /** The articles of all the rows, each once, with the creators and the edits that a rule needs. */
  private def articles(listed: Vector[ListedPages], period: Period): ArticlesFound =
    val found =
      for ListedPages(wiki, _, reads) <- listed
      yield
        val on = articlesOn(wiki, reads, period)
        on.copy(articles = withEdits(wiki, withCreators(wiki, on.articles), period))
    ArticlesFound.of(found)

  /** The articles among the pages of one wiki, each read with the ways its pages are listed,
    * without their edits. A page moved between two of the reads is found by both its titles.
    */
  private def articlesOn(
      wiki: String,
      reads: Vector[(Set[Listed], PagesRead)],
      period: Period
  ): ArticlesFound =
    val found = for
      (listed, read) <- reads
      page <- read.found
    yield listed -> page
    val (redirects, pages) = found.partition((_, page) => page.redirect)
    val asked = askedAbout(reads.map((_, read) => read))
    val begun = if asked.isEmpty then Map.empty else wikis(wiki).begun(asked, period)
    // A page deleted since it was found has no beginning.
    val standing = for
      (listed, page) <- pages
      began <- begun.get(page.id)
    yield isCreated(began.at, listed, period).map(created =>
      Article(wiki, ArticleFacts(page, began.at, began.by), created, Vector.empty)
    )
    val counted = standing.flatten
    val each = byKey(counted)(_.facts.page.id)
      .map((_, same) => same.find(_.created).getOrElse(same.head))
    ArticlesFound(
      each,
      redirects.size,
      reads.map((_, read) => read.missing).sum + pages.size - standing.size,
      standing.size - counted.size,
      found.map((_, page) => (wiki, page.id)).toSet,
      asked.map(_.id).filterNot(begun.contains).map((wiki, _)).toSet,
      elsewhere = 0
    )

  /** `articles` of one wiki with the creators of those created, also where their beginning was read
    * without them.
    */
  private def withCreators(wiki: String, articles: Vector[Article]): Vector[Article] =
    val lacking = articles.filter(article => article.created && article.facts.creator.isEmpty)
    if lacking.isEmpty then articles
    else
      val creators = wikis(wiki).creators(lacking.map(_.facts.page))
      articles.map { article =>
        val facts = article.facts
        article.copy(facts =
          facts.copy(creator = facts.creator.orElse(creators.get(facts.page.id)))
        )
      }

  /** `articles` of one wiki with their edits, but for those created in the period. */
  private def withEdits(
      wiki: String,
      articles: Vector[Article],
      period: Period
  ): Vector[Article] =
    val asked =
      articles.filter(article => !article.created || !period.contains(article.facts.created))
    if asked.isEmpty then articles
    else
      val edits = wikis(wiki).edits(asked.map(_.facts.page), period)
      articles.map(article =>
        article.copy(edits = edits.getOrElse(article.facts.page.id, Vector.empty))
      )

  /** The accounts that a person counts by hand as editors of `activity`. */
  private def countedByHand(activity: Activity): Set[String] =
    decisions
      .filter(decision =>
        decision.activity == activity.id && decision.verdict.contains(Verdict.Count) &&
          decision.rule != RuleName.New
      )
      .flatMap(decision => AccountName.normal(decision.account))
      .toSet

  /** What is known of `mayEdit` and of those the rows name. Everyone is looked up on each of the
    * activity's wikis, and who signed up on another one there too.
    */
  private def evidenceOn(
      activity: Activity,
      rules: RuleSet,
      mayEdit: Set[String],
      rows: Vector[Row]
  ): Evidence =
    val everyone = mayEdit ++ rows.flatMap(_.people)
    val nameless = everyone.filter(AccountName.isUnregistered)
    val asked = everyone -- nameless -- excluded
    val elsewhere = rows
      .filter(row => row.wiki.nonEmpty && !activity.wikis.contains(row.wiki))
      .groupMapReduce(_.wiki)(_.people.toSet.intersect(asked))(_ ++ _)
    val accounts = for
      (wiki, names) <- activity.wikis.map(_ -> asked) ++ elsewhere
      if names.nonEmpty
      (name, facts) <- wikis(wiki).accounts(names.toVector.sorted)
    yield (wiki, name) -> facts
    val bots = accounts.collect { case ((_, name), facts) if facts.bot => name }
    val notPeople = nameless ++ everyone.intersect(excluded) ++ bots
    val editors = (mayEdit -- notPeople).toVector.sorted
    // Without a wiki nobody is known to be new or not, by any value of the rule.
    val news = if activity.wikis.isEmpty then Vector.empty else rules.newEditor.all
    val global =
      if news.exists { case NewRule.Global(_) => true; case _ => false } then
        editors.map(name => name -> wikis.registeredGlobally(name))
      else Vector.empty
    val editedBefore = for
      days <- news.collect { case NewRule.NoEditsBefore(days) => days }
      first = Period.daysBefore(activity, days, zone)
      name <- editors
    yield (name, days) -> wikis.editedAnywhereBefore(name, first)
    Evidence(accounts.toMap, global.toMap, editedBefore.toMap, notPeople)

private object Collector:

  private val Articles = Set(Namespace.Main, Namespace.Talk)
  private val Users = Set(Namespace.User, Namespace.UserTalk)

  /** What the rows of `activity` gave, before anything is asked of edits. */
  final class Gathered private[Collector] (
      val activity: Activity,
      private[Collector] val period: Period,
      private[Collector] val rows: Vector[Row],
      private[Collector] val pages: Vector[ListedPages]
  ):

    /** The hashtags, each with its row's line and wiki. */
    private[Collector] def tags: Vector[(Long, String, Hashtag)] =
      activity.sources.collect { case Source(line, wiki, Reading.Hashtag(tag)) =>
        (line, wiki, tag)
      }

    /** The articles listed that do not exist, by wiki and title. */
    private[Collector] def missing: Set[(String, PageTitle)] =
      pages.flatMap { of =>
        val found = of.reads.flatMap((_, read) => read.found).map(_.title).toSet
        of.titles.filterNot(found).map(of.wiki -> _)
      }.toSet

    /** What counting the activity asks of each wiki's edits: every page whose edits or beginning it
      * may ask for, and the hashtags. A wiki of whose edits it asks nothing is left out.
      */
    def wanted: Map[String, Wanted] =
      val listed =
        pages.map(of => of.wiki -> askedAbout(of.reads.map((_, read) => read)).map(_.id).toSet)
      val byWiki = listed.toMap
      val tagged = tags.groupMap((_, wiki, _) => wiki)((_, _, tag) => tag)
      val all = for
        wiki <- byWiki.keySet ++ tagged.keySet
        ids = byWiki.getOrElse(wiki, Set.empty)
        words = tagged.getOrElse(wiki, Vector.empty).toSet
        if ids.nonEmpty || words.nonEmpty
      yield wiki -> Wanted(period, ids, words)
      all.toMap

  /** The pages of `titles`, listed on one wiki, as they were found, by the ways they are listed. */
  private final case class ListedPages(
      wiki: String,
      titles: Vector[PageTitle],
      reads: Vector[(Set[Listed], PagesRead)]
  )

  /** The pages of `reads` whose beginning, and then maybe edits, are asked for: not a redirect's.
    */
  private def askedAbout(reads: Vector[PagesRead]): Vector[PageFacts] =
    reads.flatMap(_.found).filterNot(_.redirect).distinctBy(_.id)

  /** How many of the tagged pages that are `gone`, by wiki, the rows do not tell of already: by the
    * id of a page `toldGone` once it was found, or by a title that they list and that is `missing`.
    */
  private def goneOnly(
      gone: Vector[(String, GonePage)],
      toldGone: Set[(String, PageId)],
      missing: Set[(String, PageTitle)]
  ): Int =
    val untold = gone.filterNot { (wiki, page) =>
      val article = page.title.filter(_.ns == Namespace.Main).map(_.text.value)
      toldGone((wiki, page.id)) || article.exists(title => missing((wiki, PageTitle(title))))
    }
    untold.map((wiki, page) => (wiki, page.id)).distinct.size

  /** An article that a row lists, by its own title. */
  private final case class Listing(wiki: String, title: PageTitle, listed: Listed)

  /** A file by its title without the namespace's prefix, so that a title from a list of pages and
    * one from a list of files are in one form.
    */
  /** How many pages of files the rows list that are the page of no file they give. */
  private def withoutFile(rows: Vector[Row]): Int =
    val files = rows.flatMap(_.photos).map(photo => FileKey.of(photo.wiki, photo.facts.title))
    (rows.flatMap(_.filePages).toSet -- files).size

  /** What one row of the register gives. `filePages` are the pages in the namespace of files that
    * it lists, and `others` those that are no article, file or person. Its `people` count `as` the
    * register says. A row read `apart` is told elsewhere when it gives nothing.
    */
  private final case class Row(
      wiki: String = "",
      listings: Vector[Listing] = Vector.empty,
      photos: Vector[Photo] = Vector.empty,
      filePages: Vector[FileKey] = Vector.empty,
      people: Vector[String] = Vector.empty,
      as: PeopleAs = PeopleAs.SignedUp,
      others: Vector[(String, PageRef)] = Vector.empty,
      apart: Boolean = false,
      notes: Vector[Note] = Vector.empty
  ):
    def isEmpty: Boolean = listings.isEmpty && photos.isEmpty && people.isEmpty && !apart

  /** The articles that count, and how many of those listed are redirects, do not exist or were
    * begun after the period. `pages` are all that were found, by wiki and id, those that do not
    * count included, `gone` those of them without a beginning, which are among the missing, and
    * `elsewhere` how many tagged pages are in another namespace by now.
    */
  private final case class ArticlesFound(
      articles: Vector[Article],
      redirects: Int,
      missing: Int,
      after: Int,
      pages: Set[(String, PageId)],
      gone: Set[(String, PageId)],
      elsewhere: Int
  )

  private object ArticlesFound:

    /** Those of all the wikis. */
    def of(found: Vector[ArticlesFound]): ArticlesFound =
      ArticlesFound(
        found.flatMap(_.articles),
        found.map(_.redirects).sum,
        found.map(_.missing).sum,
        found.map(_.after).sum,
        found.flatMap(_.pages).toSet,
        found.flatMap(_.gone).toSet,
        found.map(_.elsewhere).sum
      )

  /** What the row of a hashtag gives: `nameless` are the addresses and temporary accounts that made
    * such edits, `unnamed` the edits by someone whose name is not read, and `gone` the pages, by
    * wiki, whose edits are left out.
    */
  private final case class Tagged(
      edits: Vector[HashtagEdit],
      nameless: Set[String],
      notes: Vector[Note],
      unnamed: Vector[Credit] = Vector.empty,
      gone: Vector[(String, GonePage)] = Vector.empty
  )

  /** The groups of `all`, in the order of their first members. */
  private def byKey[A, K](all: Vector[A])(key: A => K): Vector[(K, Vector[A])] =
    val groups = all.groupBy(key)
    all.map(key).distinct.map(of => of -> groups(of))

  /** Whether an article begun `at` and listed in the ways `listed` counts as created, else as
    * improved; `None` when it counts as neither. Created by one row wins.
    */
  private def isCreated(at: Instant, listed: Set[Listed], period: Period): Option[Boolean] =
    if listed(Listed.Created) || listed(Listed.Auto) && period.contains(at) then Some(true)
    else Option.when(listed(Listed.Improved) || at.isBefore(period.from))(false)

  /** How many were left out: the names in `notPeople`, each once, and the works of `credits` by
    * someone without a name.
    */
  private def leftOut(notPeople: Set[String], credits: Vector[Credit]): Vector[Note] =
    val (addresses, bots) = notPeople.partition(AccountName.isUnregistered)
    def works(by: Actor*) =
      credits
        .filter(credit => by.contains(credit.by))
        .distinctBy(credit => (credit.wiki, credit.title))
        .size
    Vector(
      Note.told(bots.size)(Note.Bots(_)),
      Note.told(addresses.size + works(Actor.Ip, Actor.Temporary))(Note.Unregistered(_)),
      Note.told(works(Actor.Hidden))(Note.Hidden(_))
    ).flatten
