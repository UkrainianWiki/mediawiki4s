package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.IOException
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** One read asked of [[FakeReads]]. */
enum Call:
  case Category(wiki: String, title: String)
  case Template(wiki: String, title: String)
  case LinkedUsers(wiki: String, page: String)
  case Articles(wiki: String, titles: Vector[PageTitle], period: Period)
  case Edits(wiki: String, article: PageTitle, period: Period)
  case Files(wiki: String, category: String, withAuthor: Boolean)
  case Accounts(wiki: String, names: Vector[String])
  case EditedIn(wiki: String, name: String, period: Period)
  case Tagged(wiki: String, account: String, tag: Hashtag, period: Period)
  case HashtagTool(wiki: String, tag: Hashtag, period: Period)
  case RegisteredGlobally(name: String)
  case EditedAnywhereBefore(name: String, at: Instant)

/** The wikis in memory. Every map is keyed by the wiki and then the title or the name, taken as
  * written; what a map lacks, the wiki lacks.
  *
  * `pages` are the articles that exist. `history` is each article's revisions, oldest first, and
  * `uploads` each category's files with their authors. `activity` is when an account edited a wiki,
  * `registrations` the unified accounts' dates and `firstEdits` each account's earliest edit
  * anywhere, `None` for one that never edited. `hashtagged` has each account's edits whose summary
  * has the one tag that a spec uses, and `tool` what the hashtag tool has of each wiki, with all
  * its edits inside the period. Every read of the wiki `broken` throws, and so does the tool when
  * `toolDown`.
  */
final class FakeReads(
    categories: Map[(String, String), CategoryRead] = Map.empty,
    templates: Map[(String, String), Vector[PageRef]] = Map.empty,
    links: Map[(String, String), Vector[String]] = Map.empty,
    pages: Map[(String, PageTitle), ArticleFacts] = Map.empty,
    history: Map[(String, PageTitle), Vector[Edit]] = Map.empty,
    uploads: Map[(String, String), Vector[FileFacts]] = Map.empty,
    users: Map[(String, String), AccountFacts] = Map.empty,
    activity: Map[(String, String), Vector[Instant]] = Map.empty,
    registrations: Map[String, Instant] = Map.empty,
    firstEdits: Map[String, Option[Instant]] = Map.empty,
    hashtagged: Map[(String, String), Vector[TaggedEdit]] = Map.empty,
    tool: Map[String, ToolRead] = Map.empty,
    toolDown: Boolean = false,
    broken: Option[String] = None
) extends Wikis:

  private val asked = AtomicReference(Vector.empty[Call])

  /** Every read so far, in order. */
  def calls: Vector[Call] = asked.get

  private def record(call: Call): Unit = asked.updateAndGet(_ :+ call): Unit

  def apply(wiki: String): WikiReads = new WikiReads:

    private def read[A](call: Call)(answer: => A): A =
      record(call)
      if broken.contains(wiki) then throw IOException(s"$wiki cannot be read")
      answer

    def category(title: String): CategoryRead =
      read(Call.Category(wiki, title))(
        categories.getOrElse((wiki, title), CategoryRead(Vector.empty, 0))
      )

    def template(title: String): Vector[PageRef] =
      read(Call.Template(wiki, title))(templates.getOrElse((wiki, title), Vector.empty))

    def linkedUsers(page: String): Vector[String] =
      read(Call.LinkedUsers(wiki, page))(links.getOrElse((wiki, page), Vector.empty))

    def articles(titles: Vector[PageTitle], period: Period): ArticlesRead =
      read(Call.Articles(wiki, titles, period)) {
        val asked = titles.distinct
        val found = asked.flatMap(title => pages.get((wiki, title)))
        ArticlesRead(found, asked.size - found.size)
      }

    def edits(article: PageTitle, period: Period): Vector[Edit] =
      read(Call.Edits(wiki, article, period))(
        history.getOrElse((wiki, article), Vector.empty).filter(edit => period.contains(edit.at))
      )

    def files(category: String, withAuthor: Boolean): Vector[FileFacts] =
      read(Call.Files(wiki, category, withAuthor)) {
        val all = uploads.getOrElse((wiki, category), Vector.empty)
        if withAuthor then all else all.map(_.copy(author = None))
      }

    def accounts(names: Vector[String]): Map[String, AccountFacts] =
      read(Call.Accounts(wiki, names))(
        names.flatMap(name => users.get((wiki, name)).map(name -> _)).toMap
      )

    def editedIn(name: String, period: Period): Boolean =
      read(Call.EditedIn(wiki, name, period))(
        activity.getOrElse((wiki, name), Vector.empty).exists(period.contains)
      )

    def tagged(account: String, tag: Hashtag, period: Period): Vector[TaggedEdit] =
      read(Call.Tagged(wiki, account, tag, period))(
        hashtagged.getOrElse((wiki, account), Vector.empty).filter(edit => period.contains(edit.at))
      )

  def hashtagTool(wiki: String, tag: Hashtag, period: Period): ToolRead =
    record(Call.HashtagTool(wiki, tag, period))
    if toolDown then throw HashtagToolNotAnswering("502", None)
    tool.getOrElse(wiki, ToolRead(Map.empty))

  def registeredGlobally(name: String): Option[Instant] =
    record(Call.RegisteredGlobally(name))
    registrations.get(name)

  def editedAnywhereBefore(name: String, at: Instant): Option[Boolean] =
    record(Call.EditedAnywhereBefore(name, at))
    firstEdits.get(name).map(_.exists(_.isBefore(at)))
