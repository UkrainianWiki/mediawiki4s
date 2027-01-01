package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{
  AccountName,
  ImprovedRule,
  Period,
  PhotoPerson,
  RuleSet
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{Actor, Edit}

/** A file or an article that makes someone an editor: who it is, and the work's wiki and title. An
  * account has its name as [[AccountName.normal]] writes it.
  */
private[metrics] final case class Credit(by: Actor, wiki: String, title: String)

/** Whom an activity's files and articles make an editor, by each value of the rules. Bots and
  * others who are no people are still among them.
  */
private[metrics] final class Credits(
    articles: Vector[Article],
    photos: Vector[Photo],
    period: Period
):

  /** Whose the files uploaded in the period are; a file without a date is nobody's. */
  def photographers(rule: PhotoPerson): Vector[Credit] =
    for
      photo <- photos
      if photo.facts.uploaded.exists(period.contains)
    yield
      val author = rule match
        case PhotoPerson.Uploader => None
        case PhotoPerson.Author   => photo.facts.author.flatMap(AccountName.normal)
      val by = author.fold(Credits.named(photo.facts.uploader))(Actor.Account(_))
      Credit(by, photo.wiki, photo.facts.title.value)

  /** The creators of the articles listed as created, where they are known. One of an article begun
    * outside the period is among them only by an edit to it in the period, which only an account
    * can be told by: two edits without a name may be of two people.
    */
  val creators: Vector[Credit] =
    for
      article <- articles
      if article.created
      by <- article.facts.creator
      creator = Credits.named(by)
      if period.contains(article.facts.created) ||
        Credits.isAccount(creator) &&
        editsOf(article).exists(edit => Credits.named(edit.actor) == creator)
    yield Credit(creator, article.wiki, article.facts.page.title.value)

  /** Who improved an article listed as improved: the rule is for one person's edits to one article,
    * without those that were reverted and those that restore an earlier text. Edits without a name
    * (by IP addresses, temporary accounts or hidden names) may be of several people, so they are
    * not added up: the article is credited to one of them only when one such edit alone passes.
    */
  def improvers(rule: ImprovedRule): Vector[Credit] =
    for
      article <- articles
      if !article.created
      (by, edits) <- contributions(article).groupBy(edit => Credits.named(edit.actor))
      if (by match
        case Actor.Account(_) => Credits.passes(rule, edits)
        case _                => edits.exists(edit => Credits.passes(rule, Vector(edit)))
      )
    yield Credit(by, article.wiki, article.facts.page.title.value)

  /** Every credit by the chosen values of `rules`. */
  def byChosenOf(rules: RuleSet): Vector[Credit] =
    by(Vector(rules.photoPerson.value), Vector(rules.improved.value))

  /** Every credit by any value of `rules`, those compared included. */
  def byAnyOf(rules: RuleSet): Vector[Credit] = by(rules.photoPerson.all, rules.improved.all)

  private def by(photos: Vector[PhotoPerson], improved: Vector[ImprovedRule]): Vector[Credit] =
    photos.flatMap(photographers) ++ creators ++ improved.flatMap(improvers)

  /** How many articles count as created that were begun outside the period. */
  def createdOutside: Int =
    articles.count(article => article.created && !period.contains(article.facts.created))

  /** How many articles count as improved that nobody edited in the period, but for edits that never
    * count.
    */
  def improvedUnedited: Int =
    articles.count(article => !article.created && contributions(article).isEmpty)

  /** The edits that may count: not those that were reverted or that restore an earlier text. */
  private def contributions(article: Article): Vector[Edit] =
    editsOf(article).filter(_.isKept)

  private def editsOf(article: Article): Vector[Edit] =
    article.edits.filter(edit => period.contains(edit.at))

private[metrics] object Credits:

  /** The names of the accounts among `credits`. */
  def accounts(credits: Vector[Credit]): Set[String] =
    credits.map(_.by).collect { case Actor.Account(name) => name }.toSet

  /** `actor` with an account's name as [[AccountName.normal]] writes it. */
  def named(actor: Actor): Actor = actor match
    case Actor.Account(name) => AccountName.normal(name).fold(Actor.Hidden)(Actor.Account(_))
    case nameless            => nameless

  private def isAccount(actor: Actor): Boolean = actor match
    case Actor.Account(_) => true
    case _                => false

  private def passes(rule: ImprovedRule, edits: Vector[Edit]): Boolean = rule match
    case ImprovedRule.Added(bytes) => edits.map(_.delta.max(0)).sum >= bytes
    case ImprovedRule.Net(bytes)   => edits.map(_.delta).sum >= bytes
    case ImprovedRule.Edits(n)     => edits.size >= n
