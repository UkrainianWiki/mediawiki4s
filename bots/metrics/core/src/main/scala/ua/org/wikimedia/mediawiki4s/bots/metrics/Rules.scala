package ua.org.wikimedia.mediawiki4s.bots.metrics

/** How many people an activity has by the value of a rule and by one compared with it: its editors,
  * or its new editors for the rule `new`. Decisions on the rule itself are left out of both.
  */
final case class Comparison(
    rule: RuleName,
    value: String,
    compare: String,
    byValue: Int,
    byCompare: Int
)

/** How many edits with a hashtag added a source to an article that was there before, a new one or
  * one that it had already, and how many new sources they added.
  */
final case class AddedSources(edits: Int, added: Int)

/** An activity's counts: each account and each page once. `typed` holds what the register types,
  * added up for each metric, and is in none of the sets. `taggedEdits` are the edits with a hashtag
  * by people, reverted ones too, and `sources` what those that count did to the sources of
  * articles, `None` when no row asks for it. The pages proofread of a Wikisource are among the
  * `created`, and those `validated` apart; both are `notProofread` where the pages of some wiki are
  * not known. `decisionsApplied` is how many decisions moved a figure of the activity, alone or
  * together with another, those of a [[Comparison]] among them, and `decisionsIdle` how many moved
  * none. `newnessUnknown` are the editors, not among the new, of whom it is not known whether they
  * are.
  */
final case class ActivityCount(
    activity: Activity,
    editors: Set[String],
    newEditors: Set[String],
    signedUp: Set[String],
    created: Set[PageKey],
    improved: Set[PageKey],
    validated: Set[PageKey],
    notProofread: Boolean,
    files: Set[FileKey],
    pictured: Pictured,
    taggedEdits: Int,
    sources: Option[AddedSources],
    typed: Map[Metric, Long],
    comparisons: Vector[Comparison],
    differences: Vector[Difference],
    decisionsApplied: Int,
    decisionsIdle: Int,
    notes: Vector[Note],
    newnessUnknown: Set[String]
):

  /** What was counted and what was typed, together; `None` where it is not known: for a metric that
    * nothing of the activity could give, and for the new and the returning editors when
    * [[newUnknown]] of the editors may be either.
    */
  def value(metric: Metric): Option[Long] = metric match
    case Metric.NewEditors | Metric.ReturningEditors if newUnknown > 0 => None
    case _ if !has(metric)                                             => None
    case Metric.Files | Metric.Objects | Metric.ObjectsFirst | Metric.PagesCreated(_) |
        Metric.PagesImproved(_) | Metric.PagesValidated(_) =>
      Some(ActivityCount.sizeOf(found(metric)) + typedOf(metric))
    case Metric.Edits            => Some(taggedEdits.toLong)
    case Metric.EditsWithSources => sources.map(_.edits.toLong)
    case Metric.SourcesAdded     => sources.map(_.added.toLong)
    case _                       => people.of(metric).orElse(typed.get(metric))

  /** Whether the figures may still change: `wasOpen` tells that the activity was not over when it
    * was counted, or when an answer used for it was read, and a contest's page may be older than
    * its end.
    */
  def isNotFinal(wasOpen: Boolean): Boolean = wasOpen || pictured.isOfBeforeEnd

  /** How many editors were typed without how many of them are new. */
  def newUnknown: Long = if typed.contains(Metric.NewEditors) then 0 else typedOf(Metric.Editors)

  /** The accounts and the typed people added, the [[newUnknown]] among the returning. */
  def people: People = typedPeople + People.of(
    editors.size.toLong,
    newEditors.size.toLong,
    (signedUp -- editors).size.toLong
  )

  def typedPeople: People =
    People.of(typedOf(Metric.Editors), typedOf(Metric.NewEditors), typedOf(Metric.NonEditors))

  private def typedOf(metric: Metric): Long = typed.getOrElse(metric, 0L)

  /** The accounts, pages, files or numbers of objects counted for `metric`; none for one that is a
    * sum or only typed.
    */
  private[metrics] def found(metric: Metric): Set[ActivityCount.Found] = metric match
    case Metric.Editors                       => editors.toSet
    case Metric.NewEditors                    => newEditors.toSet
    case Metric.NonEditors                    => (signedUp -- editors).toSet
    case Metric.Files                         => files.toSet
    case Metric.Objects | Metric.ObjectsFirst => contests(metric).toSet
    case Metric.PagesCreated(project)         => created.filter(_.project == project).toSet
    case Metric.PagesImproved(project)        => improved.filter(_.project == project).toSet
    case Metric.PagesValidated(project)       => validated.filter(_.project == project).toSet
    case _                                    => Set.empty

  /** The numbers of the activity's contests for `metric`, none where one of them is not known. */
  private[metrics] def contests(metric: Metric): Set[ContestNumber] = metric match
    case Metric.Objects      => pictured.objects.getOrElse(Set.empty)
    case Metric.ObjectsFirst => pictured.first.getOrElse(Set.empty)
    case _                   => Set.empty

  /** Whether the wikis were read for `metric`, so that nothing found is a 0. */
  private[metrics] def counted(metric: Metric): Boolean = metric match
    case Metric.Participants     => counted(Metric.Editors) || counted(Metric.NonEditors)
    case Metric.ReturningEditors => counted(Metric.Editors)
    case Metric.NewEditors       => counted(Metric.Editors)
    case _                       => lookedFor(metric) || found(metric).nonEmpty

  /** Whether `metric` was counted or typed: the figure of one that was not is not known. */
  private[metrics] def has(metric: Metric): Boolean = metric match
    case Metric.Participants     => has(Metric.Editors) || has(Metric.NonEditors)
    case Metric.ReturningEditors => has(Metric.Editors)
    case _ => typed.contains(metric) || counted(metric) && !isPartOfUnread(metric)

  /** Whether pages proofread that are not known would be in `metric`. */
  private def isPartOfUnread(metric: Metric): Boolean =
    notProofread && ActivityCount.OfProofread(metric)

  /** What the activity's rows look for on a wiki, so that finding nothing is a count of 0: on
    * Commons files, which only a category gives, on another wiki articles, and with either their
    * editors; for a hashtag its edits, their editors and, but on Commons, the articles; for people
    * named the editors, or those who signed up; for a contest on wlx's page its objects and those
    * pictured for the first time, where they can be told; and on a Wikisource the pages proofread,
    * where they could be counted.
    */
  def lookedFor: Set[Metric] =
    ActivityCount.lookedFor(activity) -- Option.when(pictured.objects.isEmpty)(Metric.Objects) --
      Option.when(pictured.first.isEmpty)(Metric.ObjectsFirst) ++
      (if notProofread then Set.empty else ofProofread)

  /** What the pages proofread count as, where a row asks for them. */
  private def ofProofread: Set[Metric] =
    if activity.proofreadWikis.isEmpty then Set.empty else ActivityCount.OfProofread

  /** What the activity's rows type or look for, known or not, and the pages that were found. */
  private[metrics] def metrics: Set[Metric] =
    typed.keySet ++ ActivityCount.lookedFor(activity) ++ ofProofread ++
      created.map(page => Metric.PagesCreated(page.project)) ++
      improved.map(page => Metric.PagesImproved(page.project))

private object ActivityCount:

  /** What an activity counts, each once; the objects by a number for each contest. */
  type Found = String | PageKey | FileKey | ContestNumber

  /** How many `found` is. */
  def sizeOf(found: Set[Found]): Long =
    val (numbers, each) = found.partitionMap {
      case number: ContestNumber             => Left(number)
      case one: (String | PageKey | FileKey) => Right(one)
    }
    each.size + ContestNumber.sum(numbers)

  /** What a `proofread` row counts. */
  private val OfProofread: Set[Metric] =
    Set(Metric.PagesCreated(PageKey.Wikisource), Metric.PagesValidated(PageKey.Wikisource))

  /** All but the pages proofread, which not every run can count. */
  private def lookedFor(activity: Activity): Set[Metric] =
    def articles(wiki: String, listed: Listed): Vector[Metric] =
      val project = PageKey.projectOf(wiki)
      val pages = listed match
        case Listed.Created  => Vector(Metric.PagesCreated(project))
        case Listed.Improved => Vector(Metric.PagesImproved(project))
        case Listed.Auto     => Vector(Metric.PagesCreated(project), Metric.PagesImproved(project))
      Metric.Editors +: pages
    def people(as: PeopleAs): Metric = as match
      case PeopleAs.SignedUp => Metric.NonEditors
      case PeopleAs.Editors  => Metric.Editors
    activity.sources
      .flatMap(source =>
        source.reading match
          case Reading.Category(_, _) if PageKey.isCommons(source.wiki) =>
            Vector(Metric.Editors, Metric.Files)
          case Reading.Template(_, _) if PageKey.isCommons(source.wiki) => Vector.empty
          case Reading.Category(_, listed) => articles(source.wiki, listed)
          case Reading.Template(_, listed) => articles(source.wiki, listed)
          case Reading.Hashtag(_, _) if PageKey.isCommons(source.wiki) =>
            Vector(Metric.Editors, Metric.Edits)
          case Reading.Hashtag(_, sources) =>
            val ofSources =
              if sources then Vector(Metric.EditsWithSources, Metric.SourcesAdded)
              else Vector.empty
            (Metric.Edits +: ofSources) ++ articles(source.wiki, Listed.Auto)
          case Reading.PeopleCategory(_, as)            => Vector(people(as))
          case Reading.PeoplePage(_, as)                => Vector(people(as))
          case Reading.Accounts(_, _, as)               => Vector(people(as))
          case Reading.Wlx(_) if activity.countsObjects =>
            Vector(Metric.Objects, Metric.ObjectsFirst)
          case Reading.Typed(_, _) | Reading.Wlx(_) | Reading.Proofread(_) => Vector.empty
      )
      .toSet

  /** Whether the activity's rows are to give `metric`, counted or typed: where they are and it has
    * no figure, the figure is not known, and elsewhere it does not apply.
    */
  private[metrics] def isAsked(activity: Activity, metric: Metric): Boolean =
    val rows = lookedFor(activity) ++ activity.sources.map(_.reading).flatMap {
      case Reading.Typed(typed, _) => Vector(typed)
      case Reading.Proofread(_)    => OfProofread.toVector
      case _                       => Vector.empty
    }
    metric match
      case Metric.Participants     => rows(Metric.Editors) || rows(Metric.NonEditors)
      case Metric.NewEditors       => rows(metric) || rows(Metric.Editors)
      case Metric.ReturningEditors => rows(Metric.Editors)
      case _                       => rows(metric)

/** Counts an activity from its facts, its rules and what people decided; it reads nothing. */
object Rules:

  /** The counts of `collected`. Of `decisions`, those on its activity that have a verdict apply. */
  def count(collected: Collected, rules: RuleSet, decisions: Vector[Decision]): ActivityCount =
    val own = decisions.filter(_.activity == collected.activity.id)
    Counting(collected, rules, own).result

private final class Counting(collected: Collected, rules: RuleSet, decisions: Vector[Decision]):
  import Counting.*
  import collected.{activity, evidence}

  private val credits = Credits(collected.articles, collected.photos, collected.period)
  private val newcomers = Newcomers(collected)

  private def people(names: Set[String]): Set[String] = names -- evidence.notPeople

  private def credited(by: Vector[Credit]): Set[String] = people(Credits.accounts(by))

  /** The decisions that count somebody without an edit on the days counted and without a work that
    * counts here: another year may have what they did, so they are not applied in this one. Where
    * the pages proofread are not known, neither is who did nothing, and all are applied.
    */
  private val (ofOtherDays, applicable) = decisions.partition(decision =>
    decision.verdict.contains(Verdict.Count) && decision.rule != RuleName.New &&
      collected.atWork.exists(at =>
        AccountName.normal(decision.account).exists(name => people(Set(name)).exists(!at(_)))
      )
  )

  /** Those whom a person decided on for `rule`, whatever the rule says. */
  private def decided(rule: RuleName, verdict: Verdict): Set[String] =
    people(
      applicable
        .filter(decision => decision.rule == rule && decision.verdict.contains(verdict))
        .flatMap(decision => AccountName.normal(decision.account))
        .toSet
    )

  /** What the rule gives, once the decisions on it are applied. */
  private def settled(rule: RuleName, found: Set[String]): Set[String] =
    found ++ decided(rule, Verdict.Count) -- decided(rule, Verdict.LeaveOut)

  private val creators = credited(credits.creators)
  private val foundPhotographers = credited(credits.photographers(rules.photoPerson.value))
  private val photographers = settled(RuleName.PhotoPerson, foundPhotographers)
  private val foundImprovers = credited(credits.improvers(rules.improved.value))
  private val improvers = settled(RuleName.Improved, foundImprovers)

  /** The rule of the edits with a hashtag, with others to compare only where it says something. */
  private val tagged =
    if activity.asksForSources then rules.tagged else rules.tagged.copy(compare = Vector.empty)
  private val foundTaggers = credited(collected.byHashtag.credits(tagged.value))
  private val taggers = settled(RuleName.Tagged, foundTaggers)
  private val named = people(collected.namedEditors)

  /** Those named who made no edit on any wiki that names them, each with these wikis. */
  private val withoutEdit: Vector[(String, Vector[String])] =
    collected.namedEdits.without.filter((name, _) => named(name))

  /** Those named whose only edits on these wikis were deleted since. */
  private val onlyDeleted: Vector[(String, Vector[String])] =
    collected.namedEdits.onlyDeleted.filter((name, _) => named(name))

  /** The editors whom no rule and no decision is asked about. */
  private val byNoRule = creators ++ named
  private val editors = photographers ++ improvers ++ taggers ++ byNoRule
  private val foundNew = newcomers.among(editors, rules.newEditor.value)
  private val newEditors = settled(RuleName.New, foundNew).intersect(editors)

  /** The editors of whom neither the wikis nor a decision tells whether they are new. */
  private def newnessUnknown: Set[String] =
    (editors -- newEditors -- decided(RuleName.New, Verdict.LeaveOut)).filter(name =>
      !newcomers.isKnown(name) || newcomers.isNew(name, rules.newEditor.value).isEmpty
    )

  private val signedUp = people(collected.signedUp)

  /** The values compared with the one of a rule: `count` gives the people by a value, `detail` what
    * to say of an account on which the two values disagree.
    */
  private def compared[A](rule: RuleName, setting: Setting[A], text: A => String)(
      count: A => Set[String],
      detail: (A, A) => String => String
  ): Vector[(Comparison, Vector[Difference])] =
    val value = text(setting.value)
    val byValue = if setting.compare.isEmpty then Set.empty else count(setting.value)
    setting.compare.map { other =>
      val compare = text(other)
      val byCompare = count(other)
      val describe = detail(setting.value, other)
      val differing = (byValue -- byCompare) ++ (byCompare -- byValue)
      val differences = differing.toVector.sorted.map(name =>
        Difference(
          activity.id,
          rule,
          name,
          value,
          compare,
          byValue(name),
          byCompare(name),
          describe(name)
        )
      )
      Comparison(rule, value, compare, byValue.size, byCompare.size) -> differences
    }

  /** The works by which either value counts an account. */
  private def works[A](by: A => Vector[Credit])(value: A, compare: A): String => String =
    val titles = (by(value) ++ by(compare)).groupMap(_.by)(_.title)
    name => shortened(titles.getOrElse(Actor.Account(name), Vector.empty).distinct)

  private def comparisons: Vector[(Comparison, Vector[Difference])] =
    compared(RuleName.PhotoPerson, rules.photoPerson, _.text)(
      value => credited(credits.photographers(value)) ++ improvers ++ taggers ++ byNoRule,
      works(credits.photographers)(_, _)
    ) ++ compared(RuleName.New, rules.newEditor, _.text)(
      newcomers.among(editors, _),
      (value, compare) =>
        name => Vector(value, compare).map(newcomers.reason(name, _)).distinct.mkString(Separator)
    ) ++
      compared(RuleName.Improved, rules.improved, _.text)(
        value => credited(credits.improvers(value)) ++ photographers ++ taggers ++ byNoRule,
        works(credits.improvers)(_, _)
      ) ++
      compared(RuleName.Tagged, tagged, _.text)(
        value =>
          credited(collected.byHashtag.credits(value)) ++ photographers ++ improvers ++ byNoRule,
        works(collected.byHashtag.credits)(_, _)
      )

  /** Those named who edited no page of the works. */
  private val outsideWorks: Vector[String] = collected.proofreading.outside.filter(named)

  /** Those named whose only edits on pages of the works were deleted since. */
  private val onlyDeletedWorks: Vector[String] = collected.proofreading.onlyDeleted.filter(named)

  /** The accounts named without an edit that stands, with none on the works or whose pages there do
    * not count, as they are bots there, each once, for a person to look at: they count all the
    * same.
    */
  private def withoutEditTold: Vector[Difference] =
    val told = (withoutEdit ++ onlyDeleted).map((name, _) => name).toSet
    val works = s"of a page of the works on ${collected.proofreading.on.mkString(", ")}"
    def noEdit(asFar: String)(what: String) = s"no edit $what ${activity.onDays}, $asFar"
    def deleted(what: String) =
      s"the only edits $what ${activity.onDays} ${NamedEdits.Deleted}"
    val bots = collected.proofreading.byBots
      .filter(of => named(of.account))
      .groupMap(_.account)(_.wiki)
      .map((name, wikis) =>
        name -> s"a bot on ${wikis.mkString(", ")}, so its pages there are not counted"
      )
    def onWikis(of: Vector[(String, Vector[String])], detail: String => String) =
      of.map { (name, wikis) =>
        val also = bots.get(name).fold("")(bot => s"; $bot")
        namedTold(name, AnyEdit, detail(s"on ${wikis.mkString(", ")}") + also)
      }
    def onWorks(of: Vector[String], detail: String => String) =
      of.filterNot(told).map(namedTold(_, WorksEdit, detail(works)))
    onWikis(withoutEdit, noEdit(NamedEdits.AsFar)) ++ onWikis(onlyDeleted, deleted) ++
      onWorks(outsideWorks, noEdit(NamedEdits.AsFarOnWorks)) ++ onWorks(
        onlyDeletedWorks,
        deleted
      ) ++
      (bots -- told).toVector
        .sortBy((name, _) => name)
        .map((name, bot) => namedTold(name, WorksBot, bot))

  private def namedTold(name: String, compare: String, detail: String): Difference =
    Difference(
      activity.id,
      RuleName.Named,
      name,
      NamedValue,
      compare,
      byValue = true,
      byCompare = false,
      detail
    )

  /** What the editors proofread, whichever row made them editors. */
  private val proofreaders = collected.proofreading.by.filter(of => editors(of.account))
  private val proofread = proofreaders.flatMap(_.proofread).toSet
  private val validated = proofreaders.flatMap(_.validated).toSet

  /** The editors who are bots on the wiki of the works alone. */
  private val worksBots = collected.proofreading.byBots.filter(of => editors(of.account))

  private def notes: Vector[Note] =
    val undated =
      (editors -- newEditors).count(name => newcomers.isNew(name, rules.newEditor.value).isEmpty)
    val unknown =
      if newcomers.askedWikis.isEmpty then 0
      else (editors ++ signedUp).count(name => !newcomers.isKnown(name))
    val hasWorks = collected.articles.nonEmpty || collected.photos.nonEmpty ||
      collected.byHashtag.edits.nonEmpty
    val onlySignedUp = if hasWorks then (signedUp -- editors).size else 0
    val unchecked = collected.namedEdits.unchecked.intersect(named)
    val others =
      collected.proofreading.by.filter(of => signedUp(of.account) && !editors(of.account))
    val othersProofread = (others.flatMap(_.proofread).toSet -- proofread).size
    val othersValidated = (others.flatMap(_.validated).toSet -- validated).size
    val validatedUnknown = proofreaders.flatMap(_.validatedUnknown).toSet -- validated
    val problematic = proofreaders.flatMap(_.problematic).toSet -- proofread -- validated
    val byBots = (worksBots.flatMap(_.proofread).toSet -- proofread) ++
      (worksBots.flatMap(_.validated).toSet -- validated)
    val allUnchecked = !collected.namedEdits.checked.exists(named)
    collected.notes ++ Vector(
      Note.told(ofOtherDays.size)(Note.DecisionsOfOtherDays(_)),
      Note.told(undated)(Note.NewnessUnknown(_)),
      Note.told(unknown)(Note.UnknownAccounts(_)),
      Note.told(named.size)(Note.NamedEditors(_)),
      Note.told(withoutEdit.size)(Note.NamedWithoutEdit(_)),
      Note.told(onlyDeleted.size)(Note.NamedOnlyDeleted(_)),
      Note.told(unchecked.size)(Note.NamedUnchecked(_, allUnchecked)),
      Note.told(outsideWorks.size)(Note.NamedOutsideWorks(_)),
      Note.told(onlyDeletedWorks.size)(Note.NamedWorksDeleted(_)),
      Option.when(collected.proofreading.unread)(Note.NotProofread),
      Note.told(proofreaders.map(_.read.levelUnknown).sum)(Note.LevelUnknown(_)),
      Note.told(validatedUnknown.size)(Note.ValidatedUnknown(_)),
      Note.told(problematic.size)(Note.LeftProblematic(_)),
      Option.when(othersProofread + othersValidated > 0)(
        Note.RaisedBySignedUp(othersProofread, othersValidated)
      ),
      Note.told(worksBots.map(_.account).distinct.size)(Note.WorksBots(_, byBots.size)),
      Note.told(onlySignedUp)(Note.SignedUpOnly(_))
    ).flatten

  /** The editors by one rule, as it finds them and as decisions settle them, and by each value of
    * it when it has another to compare.
    */
  private final case class ByRule(
      found: Set[String],
      settled: Set[String],
      compared: Vector[Set[String]]
  )

  private def byRule[A](found: Set[String], settled: Set[String], setting: Setting[A])(
      by: A => Vector[Credit]
  ): ByRule =
    val compared =
      if setting.compare.isEmpty then Vector.empty
      else setting.all.map(value => credited(by(value)))
    ByRule(found, settled, compared)

  /** How many of the decisions on the rule of `one` moved a figure: the editors, for which an
    * account needs only one reason, or the people of a comparison of one of the `others`.
    */
  private def moving(one: ByRule, others: Vector[ByRule]): Int =
    val before = (one +: others).flatMap(_.found).toSet ++ byNoRule
    def movesComparison(name: String) = others.zipWithIndex.exists { (other, at) =>
      val beside = others.patch(at, Nil, 1).exists(_.settled(name)) || byNoRule(name)
      !beside && other.compared.exists(by => !by(name))
    }
    differing(one.found, one.settled).count(name =>
      before(name) != editors(name) ||
        !byNoRule(name) && !others.exists(_.settled(name)) ||
        movesComparison(name)
    )

  private def decisionsApplied: Int =
    val ofRules = Vector(
      byRule(foundPhotographers, photographers, rules.photoPerson)(credits.photographers),
      byRule(foundImprovers, improvers, rules.improved)(credits.improvers),
      byRule(foundTaggers, taggers, tagged)(collected.byHashtag.credits)
    )
    val moved =
      ofRules.zipWithIndex.map((one, at) => moving(one, ofRules.patch(at, Nil, 1))).sum
    moved + differing(foundNew, newEditors).size

  /** What the edits by people that count did to the sources of articles. */
  private def addedSources: Option[AddedSources] =
    Option.when(activity.asksForSources) {
      val changes = collected.byHashtag.sources.values.flatten.filter(_.hasSource).toVector
      AddedSources(changes.size, changes.map(_.added).sum)
    }

  def result: ActivityCount =
    val (created, improved) =
      (collected.articles ++ collected.byHashtag.articles).partition(_.created)
    val createdPages = created.map(key).toSet ++ proofread
    val beside = comparisons
    val applied = decisionsApplied
    ActivityCount(
      activity,
      editors,
      newEditors,
      signedUp,
      createdPages,
      improved.map(key).toSet -- createdPages,
      validated,
      collected.proofreading.isUnknown,
      collected.photos.map(photo => FileKey.of(photo.wiki, photo.facts.title)).toSet,
      collected.pictured,
      collected.byHashtag.edits.count(of => !evidence.notPeople(of.account)),
      addedSources,
      typed(activity),
      beside.map((comparison, _) => comparison),
      beside.flatMap((_, differences) => differences) ++ withoutEditTold,
      applied,
      applicable.count(_.verdict.nonEmpty) - applied,
      notes,
      newnessUnknown
    )

private object Counting:

  /** How many files or articles a difference names. */
  private val NamedWorks = 10
  private val Separator = "; "

  /** The `counts` of a row that names editors, and what it is compared with. */
  private val NamedValue = "editors"
  private val AnyEdit = "any-edit"
  private val WorksEdit = "works-edit"
  private val WorksBot = "works-bot"

  private def shortened(titles: Vector[String]): String =
    val more = titles.size - NamedWorks
    val rest = Option.when(more > 0)(s"and ${more.toString} more")
    (titles.take(NamedWorks) ++ rest).mkString(Separator)

  private def key(article: Article): PageKey = PageKey(article.wiki, article.facts.page.id)

  /** The accounts that are in one of the sets alone: each is one decision. */
  private def differing(before: Set[String], after: Set[String]): Set[String] =
    (before -- after) ++ (after -- before)

  private def typed(activity: Activity): Map[Metric, Long] =
    activity.sources
      .map(_.reading)
      .collect { case Reading.Typed(metric, value) => metric -> value }
      .groupMapReduce((metric, _) => metric)((_, value) => value)(_ + _)
