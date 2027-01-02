package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import java.time.{Instant, ZoneId}

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{ActivityStep, StepCounter}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** A page of a wiki, the wiki by its id as the register writes it. */
final case class PageKey(wiki: String, id: PageId):

  /** The wiki's project, as metrics name it: `wikipedia` for `xx.wikipedia`, and `commons` for
    * `commons.wikimedia`.
    */
  def project: String = PageKey.projectOf(wiki)

private[metrics] object PageKey:
  private val Wikimedia = "wikimedia"
  private val Commons = "commons"

  /** The project whose pages count when they are proofread. */
  val Wikisource: String = "wikisource"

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

  private[metrics] def key: (String, RevisionId) = (wiki, edit.revision)

  /** Whether it is of an article. */
  private[metrics] def isOfArticle: Boolean =
    edit.page.ns == Namespace.Main && !PageKey.isCommons(wiki)

/** What an activity's hashtags give: the edits, each once, those of names that are not people
  * included, and the articles of those that count which no other row lists. Nobody but the accounts
  * of the edits is an editor by them, so the articles have no edits here.
  *
  * `sources` has what the edits did to the sources of their articles, by wiki and edit, for those
  * that a row asks about and that are kept, `None` where a text cannot be read.
  */
final case class ByHashtag(
    edits: Vector[HashtagEdit],
    articles: Vector[Article],
    sources: Map[(String, RevisionId), Option[SourceChange]]
):

  /** Whom the edits make an editor by `rule`. An edit of which nobody asked or could tell whether
    * it added a source does.
    */
  private[metrics] def credits(rule: TaggedRule): Vector[Credit] =
    def counts(of: HashtagEdit) = rule match
      case TaggedRule.Tag    => true
      case TaggedRule.Source => sources.get(of.key).flatten.forall(_.givesSource)
    edits
      .filter(of => of.isKept && counts(of))
      .map(of => Credit(Actor.Account(of.account), of.wiki, of.edit.page.title.value))

object ByHashtag:
  val Nothing: ByHashtag = ByHashtag(Vector.empty, Vector.empty, Map.empty)

/** What is known of the people of an activity, each by the name [[AccountName.normal]] gives.
  *
  * `accounts` are by wiki and name. `global` has the registration of the unified account, and
  * `editedBefore`, by name and days, whether the person had edited any wiki before the day so many
  * days before the first one, `None` where that is not known; each only when a rule asks for it.
  * `notPeople` are the names that count nowhere: bots, IP addresses and temporary accounts;
  * `nameless` are the addresses and the temporary accounts among them.
  */
final case class Evidence(
    accounts: Map[(String, String), AccountFacts],
    global: Map[String, Option[Instant]],
    editedBefore: Map[(String, Int), Option[Boolean]],
    notPeople: Set[String],
    nameless: Set[String]
)

/** On how many pages the editors that the register names made an edit in the activity's days: by
  * name, for each wiki whose rows name them. The pages are `None` where nobody could look, and the
  * wiki is then empty for a row without one; a wiki that lacks the account is left out.
  */
final case class NamedEdits(pages: Map[String, Vector[(String, Option[EditedPages])]]):

  /** Whether an edit that stands was found, or was looked for on each of the wikis. */
  private def isChecked(on: Vector[(String, Option[EditedPages])]): Boolean =
    on.exists((_, found) => found.exists(_.standing > 0)) || on.forall((_, found) => found.nonEmpty)

  /** Those of whom it is known whether they made an edit. */
  private[metrics] def checked: Set[String] =
    pages.collect { case (name, on) if isChecked(on) => name }.toSet

  private[metrics] def unchecked: Set[String] = pages.keySet -- checked

  /** Those without an edit on any of the wikis, by their names, each with the wikis. */
  private[metrics] def without: Vector[(String, Vector[String])] =
    withNoneStanding(_ == EditedPages.Nothing)

  /** Those whose only edits on the wikis were deleted since, as [[without]]. */
  private[metrics] def onlyDeleted: Vector[(String, Vector[String])] =
    withNoneStanding(_.standing == 0).filterNot(without.contains)

  private def withNoneStanding(is: EditedPages => Boolean): Vector[(String, Vector[String])] =
    pages.toVector
      .filter((_, on) => on.forall((_, found) => found.exists(is)))
      .map((name, on) => name -> on.map((wiki, _) => wiki))
      .sortBy((name, _) => name)

object NamedEdits:
  val Nothing: NamedEdits = NamedEdits(Map.empty)

  /** What became of the edits of somebody who has no other. */
  private[metrics] val Deleted = "were deleted since, mostly with their page"

  /** What bounds the word that somebody made no edit. */
  private[metrics] val AsFar =
    "as far as the history files show (they leave out hidden names)"

  /** The same of an edit on a page of some works, which are told by the pages' titles. */
  private[metrics] val AsFarOnWorks =
    "as far as the history files show (they leave out hidden names and may lack a page's title)"

/** The scanned pages that one account brought to a level on `wiki` in the activity's days, among
  * those of the works that the register names.
  */
final case class Proofreader(wiki: String, account: String, read: ProofreadRead):
  private[metrics] def proofread: Set[PageKey] = read.proofread.map(PageKey(wiki, _))
  private[metrics] def validated: Set[PageKey] = read.validated.map(PageKey(wiki, _))
  private[metrics] def validatedUnknown: Set[PageKey] =
    read.validatedUnknown.map(PageKey(wiki, _))
  private[metrics] def problematic: Set[PageKey] = read.problematic.map(PageKey(wiki, _))

/** What is known of the pages proofread for an activity.
  *
  * @param by
  *   what each account raised that may be an editor of the activity or signed up for it
  * @param byBots
  *   the same of those who are bots on the wiki of the works alone: they may be editors, and their
  *   pages do not count
  * @param outside
  *   the editors named who edited no page of the works, by name, without those of `byBots`
  * @param onlyDeleted
  *   the editors named whose only edits on pages of the works were deleted since, as `outside`,
  *   which has none of them
  * @param on
  *   the wikis of the works
  * @param unread
  *   whether pages of some wiki are not known, as its edit history files are not read
  * @param unavailable
  *   whether a row asks for the pages of a wiki that has no proofreading
  * @param beforeLevels
  *   whether the activity began before the edits told the levels of pages
  */
final case class Proofreading(
    by: Vector[Proofreader],
    byBots: Vector[Proofreader],
    outside: Vector[String],
    onlyDeleted: Vector[String],
    on: Vector[String],
    unread: Boolean,
    unavailable: Boolean,
    beforeLevels: Boolean
):

  /** Whether the pages proofread are not known, for any of the reasons. */
  private[metrics] def isUnknown: Boolean = unread || unavailable || beforeLevels

  /** The accounts that raised a page. */
  private[metrics] def raisedBy: Set[String] =
    (by ++ byBots)
      .filter(of => (of.proofread ++ of.validated ++ of.validatedUnknown).nonEmpty)
      .map(_.account)
      .toSet

object Proofreading:

  /** Since when edits tell the levels of pages: the change-tags were turned on for all Wikisources
    * then, and no earlier edit has them.
    */
  private[metrics] val LevelsSince: Instant = Instant.parse("2021-12-02T12:15:17Z")

  val Nothing: Proofreading =
    Proofreading(
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      unread = false,
      unavailable = false,
      beforeLevels = false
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

  /** Articles of an activity divided among years that are no work of the days counted: begun on its
    * days of another year, or improved by nobody on the days counted. They do not count here.
    */
  case ArticlesOfOtherYears(n: Int)

  /** Files of an activity divided among years that are dated in another of them. */
  case FilesOfOtherYears(n: Int)

  /** Decisions that count somebody and are not applied, as they have no edit on the days counted of
    * an activity divided among years and no work that counts here.
    */
  case DecisionsOfOtherDays(n: Int)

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

  /** Editors named who made no edit, on a page of any namespace, on the wiki of the row that names
    * them. They count: a person looks at them.
    */
  case NamedWithoutEdit(n: Int)

  /** Editors named whose only edits there were deleted since. They count, as those of
    * [[NamedWithoutEdit]], of whom they are none.
    */
  case NamedOnlyDeleted(n: Int)

  /** Editors named of whom nobody looked whether they made an edit, as the edit history files were
    * not read for the wiki of their row: `all` of the named, or `n` of them.
    */
  case NamedUnchecked(n: Int, all: Boolean)

  /** Editors named who edited no page of the works whose pages the activity counts, those of
    * [[NamedWithoutEdit]] among them. They count: a person looks at them.
    */
  case NamedOutsideWorks(n: Int)

  /** Editors named whose only edits of pages of the works were deleted since. They count, and are
    * none of [[NamedOutsideWorks]].
    */
  case NamedWorksDeleted(n: Int)

  /** The pages proofread of some wiki are not known, since its edit history files are not read. */
  case NotProofread

  /** The row of this line asks for the pages proofread on `wiki`, which has no proofreading: the
    * extension ProofreadPage is not installed there.
    */
  case NoProofreading(line: Long, wiki: String)

  /** The pages proofread are not known, since the activity began before the edits told levels. */
  case BeforeLevels

  /** Pages counted as proofread whose earlier edits tell no level: they may have been so before. */
  case LevelUnknown(n: Int)

  /** Pages saved as validated and not counted as such by any editor, since no level is known
    * before: it was their first edit, or their earlier edits tell none.
    */
  case ValidatedUnknown(n: Int)

  /** Pages that editors brought to problematic and that are so at the end of the days counted: they
    * are not proofread.
    */
  case LeftProblematic(n: Int)

  /** Pages raised to proofread and to validated only by people who signed up and are no editors:
    * they do not count.
    */
  case RaisedBySignedUp(proofread: Int, validated: Int)

  /** Editors who are bots on the wiki of the works and on none of the activity's wikis, and the
    * `pages` that only they proofread or validated, which do not count.
    */
  case WorksBots(n: Int, pages: Int)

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

  /** Edits with a hashtag of which it is not known whether they added a source, as a text of the
    * article is hidden or was deleted.
    */
  case SourcesUnread(n: Int)

  /** Articles begun with a tagged edit, and the sources they had then: neither is in the figures of
    * the sources added.
    */
  case SourcesOfNew(articles: Int, sources: Int)

  /** Edits, among those that added a source, that only cite one that the article had already. */
  case SourcesCitedAgain(n: Int)

  /** Edits that added an external link and no source: they are not among those that added one. */
  case OnlyLinks(n: Int)

  /** Wikis in whose language the headings of literature and sources are not known, so that only
    * footnotes are found there.
    */
  case OnlyFootnotes(wikis: Vector[String])

  /** Pages that were articles when an edit with a hashtag was read, and are in another namespace
    * now: they are no articles of the activity, and their edits count.
    */
  case TaggedElsewhere(n: Int)

  /** It is not known which objects of the contest of this line were pictured for the first time,
    * for `why`.
    */
  case FirstUnknown(line: Long, why: ContestGap)

  /** The objects of the contest of this line are not known, for `why`. */
  case ObjectsUnknown(line: Long, why: ContestGap)

  /** The page of the contest of this line has nothing of `year` yet, as the contest is not over:
    * its objects are not known.
    */
  case ObjectsNotYet(line: Long, year: Int)

  /** The page that tells the objects of the contest of this line, a `link` to the revision that was
    * read, and when that was saved.
    */
  case ObjectsFrom(line: Long, link: String, at: Instant)

  /** The objects of the contest of this line count in `year` and not here, as the activity is
    * divided among years.
    */
  case ObjectsOfOtherYear(line: Long, year: Int)

  /** Articles whose edits were read from the wiki, since the edit history files lack the change in
    * size of one of them.
    */
  case Unsized(n: Int)

private[metrics] object Note:

  /** The note on `n` of something; `None` for 0. */
  def told(n: Int)(note: Int => Note): Option[Note] = Option.when(n > 0)(note(n))

/** How many objects an activity's contests pictured, and how many of them for the `first` time, a
  * number for each contest; each `None` where that of some contest is not known. `beforeEnd` is
  * when the oldest revision read of a contest's page was saved, of those saved before its contest
  * was over.
  */
final case class Pictured(
    objects: Option[Set[ContestNumber]],
    first: Option[Set[ContestNumber]],
    beforeEnd: Option[Instant]
):
  def isOfBeforeEnd: Boolean = beforeEnd.nonEmpty

object Pictured:

  /** That of an activity without a contest. */
  val Nothing: Pictured = Pictured(Some(Set.empty), Some(Set.empty), None)

/** An activity's facts, before any rule. `signedUp` and `namedEditors`, whom the register names as
  * editors, have the names as [[AccountName.normal]] gives them, those that are not people
  * included. Of an activity divided among years `atWork` are the accounts with an edit on the days
  * counted, or with a file or a created article that counts here, whatever its date. They are
  * looked for only when a decision counts somebody: it holds for them alone, and for everybody
  * where `atWork` is `None`, as when the pages proofread are not known.
  */
final case class Collected(
    activity: Activity,
    zone: ZoneId,
    articles: Vector[Article],
    photos: Vector[Photo],
    byHashtag: ByHashtag,
    signedUp: Set[String],
    namedEditors: Set[String],
    namedEdits: NamedEdits,
    proofreading: Proofreading,
    evidence: Evidence,
    atWork: Option[Set[String]],
    pictured: Pictured,
    notes: Vector[Note]
):

  /** The activity's days in `zone`. */
  val period: Period = Period.of(activity, zone)

/** Reads an activity's facts through `wikis`: its articles, files, tagged edits and sign-ups, then
  * the accounts of everyone whom a value of its rules, chosen or compared, or a decision may count.
  * The edits come from the edit history files where `wikis` has them, else from the wikis. The
  * names in `notPeople` are left out as bots are. The pages of its contests are read as of
  * `contestsAt`, when the run began, by which a contest is over or not; `None` leaves them unread,
  * and nothing is told of them. How far the reads are is told through `steps`.
  */
final class Collector private[metrics] (
    wikis: Wikis,
    rules: RuleBook,
    decisions: Vector[Decision],
    notPeople: Set[String],
    contestsAt: Option[Instant],
    zone: ZoneId,
    steps: StepCounter
):
  import Collector.*

  def this(
      wikis: Wikis,
      rules: RuleBook,
      decisions: Vector[Decision],
      notPeople: Set[String],
      contestsAt: Option[Instant],
      zone: ZoneId
  ) = this(wikis, rules, decisions, notPeople, contestsAt, zone, StepCounter.silent)

  private val excluded = notPeople.flatMap(AccountName.normal)

  /** Whether a name is an IP address or a temporary account's on one of `on`, which are asked how
    * they name those when there is a name to tell.
    */
  private def unregistered(on: Iterable[String]): String => Boolean =
    lazy val temporary = on.toVector.distinct.map(wikis(_).temporaryNames)
    name => AccountName.isAddress(name) || temporary.exists(_.matches(UserName(name)))

  def collect(activity: Activity): Collected = collect(gather(activity, _ => false))

  /** Reads what the rows of `activity` list and finds the articles among it, and asks nothing of
    * edits. The editors named are looked up here only on the wikis that are `inFiles`, whose edit
    * history files tell what they edited. The works of a `proofread` row are looked up only there
    * too.
    */
  private[metrics] def gather(activity: Activity, inFiles: String => Boolean): Gathered =
    val withAuthors =
      rules.of(activity).photoPerson.all.contains(PhotoPerson.Author) || asksWhoWorked(activity)
    val rows = activity.sources.map(read(_, withAuthors, inFiles))
    val named = namedAccounts(rows, inFiles)
    val works = for
      (wiki, own) <- byKey(rows.filter(_.works.nonEmpty))(_.wiki)
      all <- own.flatMap(_.works).reduceOption(_ ++ _)
      if !all.isEmpty
    yield wiki -> all
    Gathered(
      activity,
      Period.of(activity, zone),
      rows,
      listedPages(rows.flatMap(_.listings)),
      named,
      works,
      works.map((wiki, _) => wiki -> namedAsEditors(wiki, rows, named)),
      activity.proofreadWikis.exists(wiki => !inFiles(wiki)),
      contestsOf(activity)
    )

  /** The facts of the activity whose rows gave `gathered`, by this collector or by one that differs
    * only in where it reads edits. The rows are not read again.
    */
  private[metrics] def collect(gathered: Gathered): Collected =
    import gathered.{activity, period, rows}
    val ruleSet = rules.of(activity)
    val days = CountedDays.of(activity, zone)
    val byHand = countedByHand(activity)
    // The articles of a hashtag are found after the others, and who worked is asked at the end.
    if gathered.tags.nonEmpty then steps.leaveOpen(ActivityStep.Beginnings)
    if days.isDivided && byHand.nonEmpty then steps.leaveOpen(ActivityStep.Edits)
    val found = articles(gathered.pages, days)
    val (elsewhere, photos) = rows
      .flatMap(_.photos)
      .distinctBy(photo => (photo.wiki, photo.facts.title))
      .partition(_.facts.uploaded.exists(days.isOfOtherYear))
    def people(as: PeopleAs) = rows.filter(_.as == as).flatMap(_.people).toSet
    val signedUp = people(PeopleAs.SignedUp)
    val namedEditors = people(PeopleAs.Editors)
    val tags = gathered.tags.map((line, wiki, tag, _) =>
      steps.doing(ActivityStep.Tagged, None)(
        tagged(line, wiki, tag, signedUp ++ namedEditors, period)
      )
    )
    val gone = tags.flatMap(_.gone)
    // One found in a list and gone since is told as missing.
    val goneIds = gone.map((wiki, page) => (wiki, page.id)).toSet
    val listed = found.articles.filterNot(of => goneIds((of.wiki, of.facts.page.id)))
    val credits = Credits(listed, photos, period)
    val edits = tags.flatMap(_.edits).distinctBy(_.key)
    val taggers = edits.map(_.account).toSet
    val mayEdit = Credits.accounts(credits.byAnyOf(ruleSet)) ++ byHand ++ taggers ++ namedEditors
    val evidence = evidenceOn(activity, ruleSet, mayEdit, rows)
    val (kept, undone) =
      edits.filterNot(of => evidence.notPeople(of.account)).partition(_.isKept)
    val asked = gathered.tags
      .zip(tags)
      .collect { case ((_, _, _, true), of) => of.edits.map(_.key) }
      .flatten
      .toSet
    val sources = sourcesOf(activity, kept.filter(of => asked(of.key)))
    val more = articlesOf(kept, rows.flatMap(_.listings), found.pages, days)
    // Whom a compared value alone would count is not told as left out.
    val chosen = credits.byChosenOf(ruleSet)
    val named = Credits.accounts(chosen) ++ byHand ++ signedUp ++ taggers ++ namedEditors
    val goneBesides = goneOnly(gone, found.gone, gathered.missing)
    val tagging = tags.flatMap(_.nameless).toSet
    val notCounted = evidence.notPeople.intersect(named) ++ tagging
    val notes = Vector(
      rows.flatMap(_.notes),
      tags.flatMap(_.notes),
      Note.told(undone.size)(Note.TaggedUndone(_)),
      ofSources(activity, sources.values.toVector),
      Note.told(more.elsewhere)(Note.TaggedElsewhere(_)),
      Note.told(found.redirects + more.redirects)(Note.Redirects(_)),
      Note.told(found.missing + more.missing + goneBesides)(Note.Missing(_)),
      Note.told(rows.flatMap(_.others).distinct.size)(Note.OtherPages(_)),
      Note.told(withoutFile(rows))(Note.NoFile(_)),
      Note.told(found.after + more.after)(Note.CreatedAfter(_)),
      Note.told(found.ofOtherYears + more.ofOtherYears)(Note.ArticlesOfOtherYears(_)),
      Note.told(elsewhere.size)(Note.FilesOfOtherYears(_)),
      Note.told(credits.createdOutside)(Note.CreatedOutsidePeriod(_)),
      Note.told(credits.improvedUnedited)(Note.ImprovedUnedited(_)),
      Note.told(photos.count(_.facts.uploaded.isEmpty))(Note.UndatedFiles(_)),
      Note.told(photos.count(_.facts.uploaded.exists(at => !period.contains(at))))(
        Note.FilesOutsidePeriod(_)
      ),
      leftOut(notCounted, evidence.nameless ++ tagging, chosen ++ tags.flatMap(_.unnamed)),
      ofObjects(gathered)
    ).flatten
    val byHashtag = ByHashtag(edits, more.articles, sources)
    val proofread =
      proofreading(gathered, mayEdit ++ signedUp, namedEditors, evidence)
    val atWork = Option.when(days.isDivided && !proofread.isUnknown) {
      if byHand.isEmpty then Set.empty
      else
        editorsOf(gathered.pages, period) ++ creatorsOf(listed ++ more.articles) ++
          namesOnFiles(photos) ++ taggers ++ namedEditors ++ proofread.raisedBy
    }
    Collected(
      activity,
      zone,
      listed,
      photos,
      byHashtag,
      signedUp,
      namedEditors,
      namedEdits(gathered, evidence),
      proofread,
      evidence,
      atWork,
      gathered.pictured,
      notes
    )

  /** What each of `edits` did to the sources of its article; one of another page added none. */
  private def sourcesOf(
      activity: Activity,
      edits: Vector[HashtagEdit]
  ): Map[(String, RevisionId), Option[SourceChange]] =
    val (ofArticles, others) = edits.partition(_.isOfArticle)
    val read = activity.sourcesWikis.flatMap { wiki =>
      val onWiki = ofArticles.filter(_.wiki == wiki)
      val changes = steps.doing(ActivityStep.Sources, Some(onWiki.size))(
        if onWiki.isEmpty then Map.empty
        else wikis(wiki).sourceChanges(onWiki.map(_.edit.revision))
      )
      onWiki.map(of => of.key -> changes.get(of.edit.revision))
    }
    (read ++ others.map(_.key -> Some(SourceChange.Nothing))).toMap

  /** What is told of the sources that the edits added, beside the figures. */
  private def ofSources(
      activity: Activity,
      changes: Vector[Option[SourceChange]]
  ): Vector[Note] =
    val known = changes.flatten
    val begun = known.filter(_.begins)
    val unread = activity.sourcesWikis.filterNot(Citations.knows)
    Vector(
      Note.told(changes.count(_.isEmpty))(Note.SourcesUnread(_)),
      Option.when(begun.nonEmpty)(Note.SourcesOfNew(begun.size, begun.map(_.added).sum)),
      Note.told(known.count(of => of.hasSource && of.added == 0))(Note.SourcesCitedAgain(_)),
      Note.told(known.count(of => !of.begins && !of.hasSource && of.links))(Note.OnlyLinks(_)),
      Option.when(unread.nonEmpty)(Note.OnlyFootnotes(unread))
    ).flatten

  /** The contests whose objects count for `activity`, each with its page. */
  private def contestsOf(activity: Activity): Vector[ContestRead] =
    if contestsAt.isEmpty || !activity.countsObjects then Vector.empty
    else
      activity.sources.collect { case Source(line, wiki, Reading.Wlx(title)) =>
        ContestRead(line, wiki, activity.end.getYear, wikis(wiki).pageText(title))
      }

  /** What is told of the contests, by the lines of their rows. */
  private def ofObjects(gathered: Gathered): Vector[Note] =
    val activity = gathered.activity
    val isOver = contestsAt.exists(gathered.period.isOverBy)
    if activity.countsObjects then gathered.contests.flatMap(_.notes(isOver))
    else
      activity.sources.collect { case Source(line, _, Reading.Wlx(_)) =>
        Note.ObjectsOfOtherYear(line, activity.end.getYear)
      }

  /** What `read` lists; how much that is, only the read itself may know. */
  private def listing[A](read: => A): A = steps.doing(ActivityStep.Lists, None)(read)

  private def read(source: Source, withAuthors: Boolean, inFiles: String => Boolean): Row =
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
        val category = listing(wiki.category(title))
        val filePages = category.pages.filter(_.ns == Namespace.File)
        val files =
          if filePages.isEmpty then
            steps.skipped(ActivityStep.Files)
            Vector.empty
          else steps.doing(ActivityStep.Files, Some(filePages.size))(wiki.files(title, withAuthors))
        Row(
          listings = listings(category.pages, listed),
          photos = files.map(Photo(source.wiki, _)),
          filePages = filePages.map(ref => FileKey.of(source.wiki, ref.title)),
          others = outside(category.pages, Articles + Namespace.File),
          notes = nested(category)
        )
      case Reading.Template(title, listed) =>
        Row(listings = listings(listing(wiki.template(title)), listed))
      case Reading.PeopleCategory(title, as) =>
        val category = listing(wiki.category(title))
        val users = category.pages.filter(ref => Users(ref.ns)).map(page(_).takeWhile(_ != '/'))
        Row(
          people = users.flatMap(AccountName.normal),
          as = as,
          others = outside(category.pages, Users),
          notes = nested(category)
        )
      case Reading.PeoplePage(title, as) =>
        Row(people = listing(wiki.linkedUsers(title)).flatMap(AccountName.normal), as = as)
      case Reading.Accounts(_, names, as) =>
        Row(people = names.flatMap(AccountName.normal), as = as)
      case Reading.Typed(_, _) => Row(apart = true)
      // Its edits are read once everyone whom the other rows name is known, by `tagged`.
      case Reading.Hashtag(_, _) => Row(apart = true)
      // Nothing but the files tells of its pages, so without them its page is not read either.
      case Reading.Proofread(_) if !inFiles(source.wiki) => Row(apart = true)
      case Reading.Proofread(page)                       =>
        wiki.works(page) match
          case Some(works) => Row(works = Some(WantedWorks(works, all = page.isEmpty)))
          case None        =>
            Row(apart = true, notes = Vector(Note.NoProofreading(source.line, source.wiki)))
      // Its page is read by `contestsOf`.
      case Reading.Wlx(_) => Row(apart = true)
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
    val isUnregistered = unregistered(Vector(wiki))
    wikis(wiki)
      .allTagged(tag, period)
      .fold(taggedBy(line, wiki, tag, people, period)) { all =>
        val by = all.edits.map((actor, edit) => Credits.named(actor) -> edit)
        val edits = by.collect { case (Actor.Account(name), edit) => HashtagEdit(wiki, name, edit) }
        val (addresses, named) = edits.partition(of => isUnregistered(of.account))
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
    val isUnregistered = unregistered(Vector(wiki))
    val (withoutAccount, named) = tool.edits.keySet.partition(isUnregistered)
    val asked = (named ++ people.filterNot(isUnregistered)).toVector.sorted
    // Only of an account that the wiki has: it refuses a name that can be nobody's.
    val known = if asked.isEmpty then Map.empty else wikis(wiki).accounts(asked)
    val accounts = asked.filter(known.contains)
    steps.about(ActivityStep.Tagged, accounts.size)
    def taggedOf(account: String) =
      val made = wikis(wiki).tagged(account, tag, period)
      steps.more(ActivityStep.Tagged, 1)
      made
    val edits = for
      account <- accounts
      edit <- taggedOf(account)
    yield HashtagEdit(wiki, account, edit)
    // The tool answers for a day more at each end, so only the wiki tells who edited in the period.
    val nameless = withoutAccount.filter(wikis(wiki).tagged(_, tag, period).nonEmpty)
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
      days: CountedDays
  ): ArticlesFound =
    val listed = listings.map(of => (of.wiki, of.title)).toSet
    val tagged = edits.filter(of =>
      of.isOfArticle && !of.edit.pageId.fold(listed((of.wiki, of.edit.page.title)))(id =>
        known((of.wiki, id))
      )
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
        articlesOn(wiki, inPlace.map(Set(Listed.Auto) -> _), days)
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

  /** The articles of all the rows, each once, with the creators and the edits that a rule needs. Of
    * an activity divided among years an article improved is only there with an edit of the days
    * counted.
    */
  private def articles(listed: Vector[ListedPages], days: CountedDays): ArticlesFound =
    val sizes = listed.map(of => askedAbout(of.reads.map((_, read) => read)).size)
    steps.expecting(ActivityStep.Beginnings, sizes.map(Some(_)))
    // Not those created in the period, which are known only then.
    steps.expecting(ActivityStep.Edits, sizes.map(_ => None))
    val found =
      for ListedPages(wiki, _, reads) <- listed
      yield
        val on = articlesOn(wiki, reads, days)
        val all = withEdits(wiki, withCreators(wiki, on.articles), days.period)
        val (here, elsewhere) =
          all.partition(of => !days.isDivided || of.created || of.edits.exists(_.isKept))
        on.copy(articles = here, ofOtherYears = on.ofOtherYears + elsewhere.size)
    ArticlesFound.of(found)

  /** The accounts with an edit in `period` on a page that is `listed`, whatever it counts as and
    * also when the edit was reverted.
    */
  private def editorsOf(listed: Vector[ListedPages], period: Period): Set[String] =
    val editors = for
      ListedPages(wiki, _, reads) <- listed
      pages = askedAbout(reads.map((_, read) => read))
      if pages.nonEmpty
      edits <- editsOf(wiki, pages, period).values
      edit <- edits
    yield edit.actor
    accountsOf(editors)

  /** The accounts that began those of `articles` that count as created, whenever they did. */
  private def creatorsOf(articles: Vector[Article]): Set[String] =
    accountsOf(articles.filter(_.created).flatMap(_.facts.creator))

  /** The accounts that uploaded one of `photos`, or are named as its author, whatever its date. */
  private def namesOnFiles(photos: Vector[Photo]): Set[String] =
    val files = photos.map(_.facts)
    accountsOf(files.map(_.uploader)) ++ files.flatMap(_.author).flatMap(AccountName.normal)

  private def accountsOf(actors: Vector[Actor]): Set[String] =
    actors.map(Credits.named).collect { case Actor.Account(name) => name }.toSet

  /** The articles among the pages of one wiki, each read with the ways its pages are listed,
    * without their edits. A page moved between two of the reads is found by both its titles.
    */
  private def articlesOn(
      wiki: String,
      reads: Vector[(Set[Listed], PagesRead)],
      days: CountedDays
  ): ArticlesFound =
    val found = for
      (listed, read) <- reads
      page <- read.found
    yield listed -> page
    val (redirects, pages) = found.partition((_, page) => page.redirect)
    val asked = askedAbout(reads.map((_, read) => read))
    val begun =
      if asked.isEmpty then
        steps.skipped(ActivityStep.Beginnings)
        Map.empty
      else
        steps.doing(ActivityStep.Beginnings, Some(asked.size))(
          wikis(wiki).begun(asked, days.period)
        )
    // A page deleted since it was found has no beginning.
    val standing = for
      (listed, page) <- pages
      began <- begun.get(page.id)
    yield Article(wiki, ArticleFacts(page, began.at, began.by), created = false, Vector.empty) ->
      Place.of(began.at, listed, days)
    val counted = standing.collect {
      case (article, Place.Created)  => article.copy(created = true)
      case (article, Place.Improved) => article
    }
    val each = byKey(counted)(_.facts.page.id)
      .map((_, same) => same.find(_.created).getOrElse(same.head))
    ArticlesFound(
      each,
      redirects.size,
      reads.map((_, read) => read.missing).sum + pages.size - standing.size,
      standing.count((_, place) => place == Place.After),
      standing.count((_, place) => place == Place.OtherYear),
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

  private def editsOf(
      wiki: String,
      pages: Vector[PageFacts],
      period: Period
  ): Map[PageId, Vector[Edit]] =
    steps.doing(ActivityStep.Edits, Some(pages.size))(wikis(wiki).edits(pages, period))

  /** `articles` of one wiki with their edits, but for those created in the period. */
  private def withEdits(
      wiki: String,
      articles: Vector[Article],
      period: Period
  ): Vector[Article] =
    val asked =
      articles.filter(article => !article.created || !period.contains(article.facts.created))
    if asked.isEmpty then
      steps.skipped(ActivityStep.Edits)
      articles
    else
      val edits = editsOf(wiki, asked.map(_.facts.page), period)
      articles.map(article =>
        article.copy(edits = edits.getOrElse(article.facts.page.id, Vector.empty))
      )

  /** The ids of the editors that `rows` name on the wikis that are `inFiles`, by the row's wiki and
    * by name; without those that the wiki lacks and those that are not people.
    */
  private def namedAccounts(
      rows: Vector[Row],
      inFiles: String => Boolean
  ): Vector[(String, Map[String, UserId])] =
    for
      (wiki, naming) <- byKey(rows.filter(_.as == PeopleAs.Editors))(_.wiki)
      if wiki.nonEmpty && inFiles(wiki)
      names = naming.flatMap(_.people).toSet.filterNot(unregistered(Vector(wiki))) -- excluded
      if names.nonEmpty
      known = wikis(wiki).accounts(names.toVector.sorted).filterNot((_, facts) => facts.bot)
    yield wiki -> known.map((name, facts) => name -> facts.id)

  /** The editors that any of `rows` names on `wiki`, which has works; `named` are those looked up
    * already on the wikis of their rows, whose bots are told as no people.
    */
  private def namedAsEditors(
      wiki: String,
      rows: Vector[Row],
      named: Vector[(String, Map[String, UserId])]
  ): Workers =
    val naming = rows.filter(row => row.as == PeopleAs.Editors && row.people.nonEmpty)
    if naming.forall(_.wiki == wiki) then
      Workers(named.collectFirst { case (`wiki`, ids) => ids }.getOrElse(Map.empty), Map.empty)
    else
      val names =
        naming.flatMap(_.people).toSet.filterNot(unregistered(Vector(wiki))) -- excluded
      if names.isEmpty then Workers.None
      else Workers.of(wikis(wiki).accounts(names.toVector.sorted))

  /** What each of `people` proofread of the works, and which of the editors `named` edited none of
    * their pages. Those who are bots on the wiki of the works are kept apart.
    */
  private def proofreading(
      gathered: Gathered,
      people: Set[String],
      named: Set[String],
      evidence: Evidence
  ): Proofreading =
    import gathered.{activity, period, works}
    val asked = people -- evidence.notPeople
    def workers(wiki: String): Workers =
      gathered.workers.collectFirst { case (`wiki`, of) => of }.getOrElse(Workers.None)
    val raised = for
      (wiki, wanted) <- works
      known = asked.flatMap(name => evidence.accounts.get((wiki, name)).map(name -> _)).toMap
      // The editors named were looked up there when the works were read.
      lacking =
        if activity.wikis.contains(wiki) then Set.empty else asked -- known.keySet -- named
      more = if lacking.isEmpty then Map.empty else wikis(wiki).accounts(lacking.toVector.sorted)
      all = Workers.of(known ++ more) ++ workers(wiki).among(asked)
      (name, id) <- (all.people ++ all.bots).toVector.sortBy((name, _) => name)
      read <- wikis(wiki).proofread(wanted.read, wanted.all, Set(id), period)
    yield Proofreader(wiki, name, read) -> all.bots.contains(name)
    def raisedBy(bots: Boolean) = raised.collect { case (of, `bots`) => of }
    val byBots = raisedBy(bots = true)
    val onWorks = for
      (wiki, wanted) <- works
      ids = workers(wiki).people
      if ids.nonEmpty
      editors <- wikis(wiki).editedWorks(wanted.read, wanted.all, ids.values.toSet, period).toVector
    yield
      def names(of: Set[UserId]) = ids.collect { case (name, id) if of(id) => name }.toSet
      names(editors.standing) -> names(editors.onlyDeleted)
    val inWorks = onWorks.flatMap((standing, _) => standing)
    val onDeleted = onWorks.flatMap((_, deleted) => deleted).toSet
    // A name that no wiki has is told among the unknown accounts, but where no wiki was asked.
    val known =
      if activity.peopleWikis.isEmpty then named
      else evidence.accounts.keysIterator.map((_, name) => name).toSet
    val outside =
      if works.isEmpty || gathered.unread || gathered.unavailable then Set.empty
      else (named -- evidence.notPeople).intersect(known) -- inWorks -- byBots.map(_.account)
    val (onlyDeleted, without) = outside.toVector.sorted.partition(onDeleted)
    Proofreading(
      raisedBy(bots = false),
      byBots,
      without,
      onlyDeleted,
      works.map((wiki, _) => wiki),
      gathered.unread,
      gathered.unavailable,
      activity.proofreadWikis.nonEmpty && period.from.isBefore(Proofreading.LevelsSince)
    )

  /** What the editors named did on the wikis of their rows. `evidence` tells whom a wiki has where
    * they were not looked up before.
    */
  private def namedEdits(gathered: Gathered, evidence: Evidence): NamedEdits =
    val onWikis = for
      (wiki, ids) <- gathered.named
      if ids.nonEmpty
      pages = wikis(wiki).editedPages(ids.values.toSet, gathered.period)
      (name, id) <- ids
    yield name -> (wiki, pages.flatMap(_.get(id)))
    val lookedUp = gathered.named.map((wiki, _) => wiki).toSet
    val unchecked = for
      row <- gathered.rows
      if row.as == PeopleAs.Editors && !lookedUp(row.wiki)
      name <- row.people
      if row.wiki.isEmpty || evidence.accounts.contains((row.wiki, name))
    yield name -> (row.wiki, None)
    NamedEdits((onWikis ++ unchecked.distinct).groupMap((name, _) => name)((_, on) => on))

  /** Whether a decision on `activity` holds only for those who did something that counts here, the
    * authors of its files among them, whatever its rules ask.
    */
  private def asksWhoWorked(activity: Activity): Boolean =
    CountedDays.of(activity, zone).isDivided && countedByHand(activity).nonEmpty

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
    val naming = rows.filter(row => row.wiki.nonEmpty && row.people.nonEmpty).map(_.wiki)
    // Names of no wiki are told by the wiki of a row that has no people of its own.
    val telling = Some(activity.wikis ++ naming)
      .filter(_.nonEmpty)
      .getOrElse(activity.sources.map(_.wiki).filter(_.nonEmpty))
    val nameless = everyone.filter(unregistered(telling))
    val asked = everyone -- nameless -- excluded
    val elsewhere = rows
      .filter(row => row.wiki.nonEmpty && !activity.wikis.contains(row.wiki))
      .groupMapReduce(_.wiki)(_.people.toSet.intersect(asked))(_ ++ _)
    val onWikis =
      (activity.wikis.map(_ -> asked) ++ elsewhere).filter((_, names) => names.nonEmpty)
    // Without a wiki nobody is known to be new or not, by any value of the rule.
    val news = if activity.wikis.isEmpty then Vector.empty else rules.newEditor.all
    val asksGlobal = news.exists { case NewRule.Global(_) => true; case _ => false }
    val daysBefore = news.collect { case NewRule.NoEditsBefore(days) => days }
    // Those who turn out to be bots are not asked about any more, so this is the most there can be.
    val ofEach = daysBefore.size + (if asksGlobal then 1 else 0)
    val questions = onWikis.map((_, names) => names.size).sum + mayEdit.size * ofEach
    steps.doing(ActivityStep.Accounts, Some(questions)) {
      val before = onWikis.scanLeft(0) { case (sum, (_, names)) => sum + names.size }
      val accounts = for
        ((wiki, names), upTo) <- onWikis.zip(before.tail)
        (name, facts) <- askedOf(wiki, names, upTo)
      yield (wiki, name) -> facts
      val bots = accounts.collect { case ((_, name), facts) if facts.bot => name }
      val notPeople = nameless ++ everyone.intersect(excluded) ++ bots
      val editors = (mayEdit -- notPeople).toVector.sorted
      val global =
        if asksGlobal then editors.map(name => name -> answered(wikis.registeredGlobally(name)))
        else Vector.empty
      val editedBefore = for
        days <- daysBefore
        first = Period.daysBefore(activity, days, zone)
        name <- editors
      yield (name, days) -> answered(wikis.editedAnywhereBefore(name, first))
      Evidence(accounts.toMap, global.toMap, editedBefore.toMap, notPeople, nameless)
    }

  /** The accounts of `names` on `wiki`; with them so many questions `upTo` here are answered. */
  private def askedOf(wiki: String, names: Set[String], upTo: Int): Map[String, AccountFacts] =
    val found = wikis(wiki).accounts(names.toVector.sorted)
    steps.reached(ActivityStep.Accounts, upTo)
    found

  /** The answer of `ask` to one question about an account. */
  private def answered[A](ask: => A): A =
    val answer = ask
    steps.more(ActivityStep.Accounts, 1)
    answer

private[metrics] object Collector:

  private val Articles = Set(Namespace.Main, Namespace.Talk)
  private val Users = Set(Namespace.User, Namespace.UserTalk)

  /** Accounts of a wiki that has works, by name: people, and apart the wiki's bots. */
  private final case class Workers(people: Map[String, UserId], bots: Map[String, UserId]):
    def ++(other: Workers): Workers = Workers(people ++ other.people, bots ++ other.bots)
    def among(names: Set[String]): Workers =
      Workers(
        people.filter((name, _) => names(name)),
        bots.filter((name, _) => names(name))
      )

  private object Workers:
    val None: Workers = Workers(Map.empty, Map.empty)
    def of(accounts: Map[String, AccountFacts]): Workers =
      val (bots, people) = accounts.partition((_, facts) => facts.bot)
      def ids(of: Map[String, AccountFacts]) = of.map((name, facts) => name -> facts.id)
      Workers(ids(people), ids(bots))

  /** What the rows of `activity` gave, before anything is asked of edits. */
  final class Gathered private[Collector] (
      val activity: Activity,
      private[Collector] val period: Period,
      private[Collector] val rows: Vector[Row],
      private[Collector] val pages: Vector[ListedPages],
      private[Collector] val named: Vector[(String, Map[String, UserId])],
      private[Collector] val works: Vector[(String, WantedWorks)],
      private[Collector] val workers: Vector[(String, Workers)],
      private[Collector] val unread: Boolean,
      private[Collector] val contests: Vector[ContestRead]
  ):

    /** Whether a row asks for the pages of a wiki that has no proofreading. */
    private[Collector] def unavailable: Boolean =
      rows.flatMap(_.notes).exists {
        case Note.NoProofreading(_, _) => true
        case _                         => false
      }

    /** The hashtags, each with its row's line and wiki, and whether the row asks for sources. */
    private[Collector] def tags: Vector[(Long, String, Hashtag, Boolean)] =
      activity.sources.collect { case Source(line, wiki, Reading.Hashtag(tag, sources)) =>
        (line, wiki, tag, sources)
      }

    /** What the pages of the contests tell. */
    private[Collector] def pictured: Pictured =

      /** One for all the contests, where each tells it. */
      def all(number: ContestTotal => Option[Long]): Option[Set[ContestNumber]] =
        val each = contests.map(of => of.total.toOption.flatMap(number).flatMap(of.number))
        Option.when(each.forall(_.nonEmpty))(each.flatten.toSet)
      Pictured(
        all(total => Some(total.objects)),
        all(_.first.toOption),
        contests.flatMap(_.page).map(_.at).filter(_.isBefore(period.until)).minOption
      )

    /** How much the lists have. */
    def listed: ListedSizes =
      val lists = rows.filterNot(_.apart)
      val files = rows.flatMap(_.photos).map(photo => FileKey.of(photo.wiki, photo.facts.title))
      def people(as: PeopleAs) = rows.filter(_.as == as).flatMap(_.people).distinct.size
      val objects =
        if contests.isEmpty then None else pictured.objects.map(ContestNumber.sum)
      ListedSizes(
        pages.map(_.titles.size).sum,
        files.distinct.size,
        people(PeopleAs.SignedUp),
        people(PeopleAs.Editors),
        objects,
        tags.map((_, _, tag, _) => tag.text).distinct,
        works.map((wiki, _) => wiki),
        nothing = (lists.nonEmpty || contests.nonEmpty) && lists.forall(_.isEmpty) &&
          (contests.isEmpty || objects.contains(0)) && tags.isEmpty
      )

    /** The articles listed that do not exist, by wiki and title. */
    private[Collector] def missing: Set[(String, PageTitle)] =
      pages.flatMap { of =>
        val found = of.reads.flatMap((_, read) => read.found).map(_.title).toSet
        of.titles.filterNot(found).map(of.wiki -> _)
      }.toSet

    /** What counting the activity asks of each wiki's edits: every page whose edits or beginning it
      * may ask for, the hashtags, the accounts of the editors named there, and the works whose
      * pages count when they are proofread, with the editors named. A wiki of whose edits it asks
      * nothing is left out.
      */
    def wanted: Map[String, Wanted] =
      val listed =
        pages.map(of => of.wiki -> askedAbout(of.reads.map((_, read) => read)).map(_.id).toSet)
      val byWiki = listed.toMap
      val onWorks = workers.map((wiki, of) => wiki -> of.people)
      val accounts =
        (named ++ onWorks).groupMapReduce((wiki, _) => wiki)((_, ids) => ids.values.toSet)(_ ++ _)
      val ofWorks = works.toMap
      val tagged = tags.groupMap((_, wiki, _, _) => wiki)((_, _, tag, _) => tag)
      val all = for
        wiki <- byWiki.keySet ++ tagged.keySet ++ accounts.keySet ++ ofWorks.keySet
        ids = byWiki.getOrElse(wiki, Set.empty)
        words = tagged.getOrElse(wiki, Vector.empty).toSet
        editors = accounts.getOrElse(wiki, Set.empty)
        scanned = ofWorks.get(wiki)
        if ids.nonEmpty || words.nonEmpty || editors.nonEmpty || scanned.nonEmpty
      yield wiki -> Wanted(period, ids, words, editors, scanned)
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
      works: Option[WantedWorks] = None,
      apart: Boolean = false,
      notes: Vector[Note] = Vector.empty
  ):
    def isEmpty: Boolean = listings.isEmpty && photos.isEmpty && people.isEmpty &&
      works.forall(_.isEmpty) && !apart

  /** The articles that count, and how many of those listed are redirects, do not exist or were
    * begun after the activity, and `ofOtherYears` how many are work of its other years. `pages` are
    * all that were found, by wiki and id, those that do not count included, `gone` those of them
    * without a beginning, which are among the missing, and `elsewhere` how many tagged pages are in
    * another namespace by now.
    */
  private final case class ArticlesFound(
      articles: Vector[Article],
      redirects: Int,
      missing: Int,
      after: Int,
      ofOtherYears: Int,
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
        found.map(_.ofOtherYears).sum,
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

  /** What a listed article counts as. */
  private enum Place:
    case Created, Improved

    /** Nothing: it was begun after the activity. */
    case After

    /** Nothing here: it was begun on days of the activity that another year counts. */
    case OtherYear

  private object Place:

    /** The place of an article begun `at` and listed in the ways `listed`. Created by one row wins.
      */
    def of(at: Instant, listed: Set[Listed], days: CountedDays): Place =
      val auto = listed(Listed.Auto)
      if listed(Listed.Created) && !days.isOfOtherYear(at) || auto && days.period.contains(at) then
        Created
      else if listed(Listed.Improved) || auto && at.isBefore(days.period.from) then Improved
      else if auto && !at.isBefore(days.whole.until) then After
      else OtherYear

  /** How many were left out: the names in `notPeople`, those that are `nameless` apart, and the
    * works of `credits` by someone without a name.
    */
  private def leftOut(
      notPeople: Set[String],
      nameless: Set[String],
      credits: Vector[Credit]
  ): Vector[Note] =
    val (addresses, bots) = notPeople.partition(nameless)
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
