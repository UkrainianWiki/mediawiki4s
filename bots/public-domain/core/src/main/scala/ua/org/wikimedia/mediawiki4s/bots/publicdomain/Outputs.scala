package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8
import java.text.Collator
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.TimePrecision
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, Tsv, WikiTable}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A candidate, the verdict on them for the list's year and the decisions about them. */
final case class Row(person: Person, verdict: Verdict, decisions: Vector[Decision]):

  /** The Ukrainian label, else the English one, else the item's id. */
  def name: String =
    ukrainian.orElse(person.labels.get(Messages.English)).getOrElse(person.item.value)

  /** The Ukrainian label alone, the name a page of uk.wikipedia or uk.wikisource would have. */
  def ukrainian: Option[String] = person.labels.get(Row.Ukrainian)

  /** The years of death that the item states to a year, with the death category's. */
  def stated: Vector[Int] =
    (person.died.filter(_.precision >= TimePrecision.Year).map(_.year) ++
      person.sources.collect { case Source.DiedCategory(year) => year }).distinct.sorted

  /** The years of death that count: a `Died` decision's, else [[stated]]. */
  def died: Vector[Int] =
    val decided = decisions.collect { case Decision.Died(_, year, _) => year }.distinct.sorted
    if decided.nonEmpty then decided else stated

  /** Whether a source or a decision says that the candidate was rehabilitated. */
  def rehabilitated: Boolean =
    person.sources.exists {
      case Source.PosthumouslyRehabilitated | Source.WikisourceAuthor(_, _) |
          Source.WikipediaHint(_, _) =>
        true
      case Source.DiedCategory(_) | Source.WikidataDump(_, _, _) | Source.Decided => false
    } || decisions.exists {
      case Decision.Rehabilitated(_, _, _) => true
      case _                               => false
    }

  /** The author's page on uk.wikisource: the item's link, else the page that named them. */
  def wikisource: Option[PageTitle] =
    person.wikisource.orElse(person.sources.collectFirst { case Source.WikisourceAuthor(page, _) =>
      page
    })

  /** What a person wrote about the row in the decisions file. */
  def remarks: Vector[String] = decisions.collect { case Decision.Remark(_, text) => text }

  /** Whether the row is in the list of its year. */
  def listed: Boolean = verdict.status match
    case Status.Listed => true
    case _             => false

object Row:
  private val Ukrainian = "uk"

/** The files that `list` writes: the list for uk.wikipedia, the review table, the press sheet and
  * the leads for Commons and uk.wikisource. A value from a source or a person is written as plain
  * text in each format; only the bot's own texts and the links it builds are markup.
  */
object Outputs:

  val Start: String = "<!-- public-domain-bot:start -->"
  val End: String = "<!-- public-domain-bot:end -->"

  private val LawUrl = "https://zakon.rada.gov.ua/laws/show/2811-20"
  private val WikidataUrl = "https://www.wikidata.org/wiki/"
  private val WikipediaUrl = "https://uk.wikipedia.org/wiki/"
  private val WikisourceUrl = "https://uk.wikisource.org/wiki/"
  private val CommonsUrl = "https://commons.wikimedia.org/wiki/"
  private val EsuUrl = "https://esu.com.ua/search_articles.php?id="
  private val VueUrl = "https://vue.gov.ua/"
  private val OpenListUrl = "https://ru.openlist.wiki/index.php?search="

  private val WikidataPrefix = "d:"
  private val WikisourcePrefix = "s:"
  private val CommonsPrefix = "c:"
  private val AuthorPrefix = "Автор:"
  private val CategoryPrefix = "Category:"
  private val CreatorPrefix = "Creator:"

  private val WikiClass = "wikitable sortable"
  private val MostOccupations = 3
  private val Part2 = 2
  private val Part6 = 6
  private val Comma = ", "
  private val Semicolon = "; "
  private val Dash = "–"
  private val Unknown = "?"
  private val LineEnd = "\n"
  private val Yes = "yes"
  private val No = "no"

  /** The characters that keep a text from being a link's target: those no title can hold, and `#`,
    * which would make the rest a section.
    */
  private val NotInTargets = "[]{}|<>#".toSet

  /** What would be read as a signature or a magic word anywhere in the text. */
  private val NotInTargetsText = Vector("~~~", "__")

  private val Ukrainian = Locale.of("uk")

  /** Every candidate of `prepared` with its verdict, by the views of its article, then by its
    * sitelinks, then by its name in Ukrainian order.
    */
  def rows(prepared: Prepared, decisions: Vector[Decision]): Vector[Row] =
    prepared.people
      .map { person =>
        val own = decisions.filter(_.about == person.item)
        Row(person, Term.verdict(person, own, prepared.year), own)
      }
      .sorted(using order)

  private def order: Ordering[Row] =
    val collator = Collator.getInstance(Ukrainian)
    val names: Ordering[String] = (left, right) => collator.compare(left, right)
    Ordering
      .by[Row, Long](row => -row.person.views)
      .orElseBy(row => -row.person.sitelinks)
      .orElse(names.on[Row](_.name))
      .orElseBy(_.person.item.value)

  // The list.

  /** A row of the list with its place. */
  private final case class Numbered(number: Int, row: Row)

  /** The listed rows as a table for uk.wikipedia between [[Start]] and [[End]], with the lines that
    * say how many and in what order above it, and the footnotes citing the law below it.
    */
  def listPage(rows: Vector[Row], year: Int, messages: Messages): String =
    val listed = rows.filter(_.listed)
    val numbered = listed.zipWithIndex.map((row, index) => Numbered(index + 1, row))
    val views = messages(Label.ColumnViews)
    val sitelinks = messages(Label.ColumnSitelinks)
    val table = WikiTable(WikiTable.Options(WikiClass, None, Set(views, sitelinks)))
      .text(listColumns(messages), numbered)
    Vector(
      Start,
      messages(Label.ListIntro, listed.size, year.toString),
      "",
      messages(Label.ListOrder, (year - 1).toString),
      table.stripTrailing,
      s"""<references group="${messages(Label.NoteGroup)}" />""",
      End
    ).mkString("", LineEnd, LineEnd)

  private def listColumns(m: Messages): Columns[Numbered] =
    Columns(
      Column.int(m(Label.ColumnNumber))(_.number),
      Column.markup(m(Label.ColumnAuthor))(numbered => author(numbered.row)),
      Column.text(m(Label.ColumnYears))(numbered => life(numbered.row)),
      Column.text(m(Label.ColumnOccupations))(numbered => occupations(numbered.row)),
      Column.markup(m(Label.ColumnBasis))(numbered => basisCell(numbered.row, m)),
      Column.markup(m(Label.ColumnWorks))(numbered => works(numbered.row)),
      Column.markup(m(Label.ColumnWikisource))(numbered => wikisourceCell(numbered.row)),
      Column.markup(m(Label.ColumnCommons))(numbered => commonsCell(numbered.row)),
      Column.int(m(Label.ColumnSitelinks))(_.row.person.sitelinks),
      Column.long(m(Label.ColumnViews))(_.row.person.views),
      Column.text(m(Label.ColumnNotes))(numbered => notes(numbered.row, m))
    )

  /** A link to the article, else the name as plain text with a link to the item. No red link is
    * made of a label: its title may be a namesake's page, a disambiguation or a redirect.
    */
  private def author(row: Row): String =
    row.person.article
      .map(_.value)
      .filter(linkable)
      .fold(WikiTable.plain(row.name) + " (" + itemLink(row.person.item) + ")")(link(_, row.name))

  /** A link to a page that a source names; a target that could be read as other markup is written
    * as the plain label.
    */
  private def link(target: String, label: String): String =
    if linkable(target) then s"[[:$target|${WikiTable.plain(label)}]]" else WikiTable.plain(label)

  private def linkable(target: String): Boolean =
    target.nonEmpty && !target.exists(c => NotInTargets(c) || c.isControl) &&
      !NotInTargetsText.exists(target.contains)

  private def itemLink(item: EntityId): String =
    s"[[:$WikidataPrefix${item.value}|${item.value}]]"

  private def life(row: Row): String =
    row.person.born.fold(Unknown)(_.toString) + Dash + row.died.mkString(Comma)

  private def occupationLabels(row: Row): Vector[String] =
    row.person.occupations.flatMap(_.label).take(MostOccupations)

  private def occupations(row: Row): String = occupationLabels(row).mkString(Comma)

  private def basisText(basis: Basis, m: Messages): String = basis match
    case Basis.Death(year)          => m(Label.BasisDeath, year.toString)
    case Basis.Rehabilitation(year) => m(Label.BasisRehabilitation, year.toString)

  private def part(basis: Basis): Int = basis match
    case Basis.Death(_)          => Part2
    case Basis.Rehabilitation(_) => Part6

  private def citation(basis: Basis, m: Messages): String = basis match
    case Basis.Death(_)          => m(Label.CitePart2)
    case Basis.Rehabilitation(_) => m(Label.CitePart6)

  private def basisCell(row: Row, m: Messages): String =
    row.verdict.basis.fold("") { basis =>
      val name = s"publicdomain-article-31-part-${part(basis).toString}"
      basisText(basis, m) +
        s"""<ref name="$name" group="${m(Label.NoteGroup)}">[$LawUrl ${citation(basis, m)}]</ref>"""
    }

  /** The notable works (P800), each linked to its article where it has one. */
  private def works(row: Row): String =
    row.person.works
      .map(work =>
        work.label.fold(itemLink(work.item))(label =>
          work.article.fold(WikiTable.plain(label))(article => link(article.value, label))
        )
      )
      .mkString(Comma)

  private def wikisourceCell(row: Row): String =
    row.wikisource.fold("")(page =>
      link(WikisourcePrefix + page.value, page.value.stripPrefix(AuthorPrefix))
    )

  private def commonsCell(row: Row): String =
    (row.person.commonsCategory.map(category =>
      link(CommonsPrefix + CategoryPrefix + category, category)
    ) ++ row.person.commonsCreator.map(creator =>
      link(CommonsPrefix + CreatorPrefix + creator, CreatorPrefix + creator)
    )).mkString(Comma)

  private def noteText(note: Note, m: Messages): String = note match
    case Note.Films                     => m(Label.NoteFilms)
    case Note.Translations              => m(Label.NoteTranslations)
    case Note.Performer                 => m(Label.NotePerformer)
    case Note.RehabilitatedInLife(year) => m(Label.NoteRehabilitatedInLife, year.toString)

  private def notes(row: Row, m: Messages): String =
    (row.verdict.notes.map(noteText(_, m)) ++ row.remarks).mkString(Semicolon)

  // The review table.

  /** A line of the review table: a candidate, or what was read and gives no candidate. */
  private enum Entry:
    case Candidate(row: Row)
    case WithoutItem(page: PageTitle)
    case Unconfirmed(page: PageTitle)
    case Missing(item: EntityId)

  private def entries(rows: Vector[Row], prepared: Prepared): Vector[Entry] =
    rows.map(Entry.Candidate(_)) ++ prepared.withoutItem.map(Entry.WithoutItem(_)) ++
      prepared.unconfirmed.map(Entry.Unconfirmed(_)) ++ prepared.missing.map(Entry.Missing(_))

  private def statusText(status: Status, m: Messages): String = status match
    case Status.Listed          => m(Label.StatusListed)
    case Status.Review(_)       => m(Label.StatusReview)
    case Status.OtherYear(year) => m(Label.StatusOtherYear, year.toString)
    case Status.Excluded(why)   => m(Label.StatusExcluded, why)

  private def reasonText(reason: Reason, m: Messages): String = reason match
    case Reason.NoDeathDate               => m(Label.ReasonNoDeathDate)
    case Reason.VagueDeathDate            => m(Label.ReasonVagueDeathDate)
    case Reason.DeathDatesDisagree(years) =>
      m(Label.ReasonDeathDatesDisagree, years.mkString(Comma))
    case Reason.RehabilitationUnsourced(year) =>
      m(Label.ReasonRehabilitationUnsourced, year.toString)
    case Reason.RehabilitationsDisagree(years) =>
      m(Label.ReasonRehabilitationsDisagree, years.mkString(Comma))
    case Reason.RehabilitatedAfterDeathUnknown => m(Label.ReasonRehabilitatedAfterDeathUnknown)

  private def reasons(row: Row, m: Messages): Vector[String] = row.verdict.status match
    case Status.Review(reasons) => reasons.map(reasonText(_, m))
    case _                      => Vector.empty

  /** How the sources column writes a value: a text, and the link to a decision's source. */
  private final case class Writing(text: String => String, source: String => String)

  private val AsText = Writing(identity, identity)

  private def sourceText(source: Source, m: Messages, w: Writing): String = source match
    case Source.DiedCategory(year)             => m(Label.SourceDiedCategory, year.toString)
    case Source.WikidataDump(dump, year, ties) =>
      val told = ties.map(tie => m(tieLabel(tie))).mkString(", ")
      m(Label.SourceWikidataDump, dump.toString, year.toString, told)
    case Source.PosthumouslyRehabilitated    => m(Label.SourcePosthumouslyRehabilitated)
    case Source.WikisourceAuthor(page, year) =>
      m(Label.SourceWikisource, w.text(page.value), year.fold(Unknown)(_.toString))
    case Source.WikipediaHint(article, year) =>
      m(Label.SourceHint, w.text(article.value), year.toString)
    case Source.Decided => m(Label.SourceDecided)

  private def tieLabel(tie: Tie): Label = tie match
    case Tie.Article  => Label.TieArticle
    case Tie.Born     => Label.TieBorn
    case Tie.Died     => Label.TieDied
    case Tie.Citizen  => Label.TieCitizen
    case Tie.Language => Label.TieLanguage

  private def decisionText(decision: Decision, m: Messages, w: Writing): Option[String] =
    decision match
      case Decision.Died(_, year, source) =>
        Some(m(Label.DecisionDied, year.toString, w.source(source)))
      case Decision.Rehabilitated(_, year, source) =>
        Some(m(Label.DecisionRehabilitated, year.toString, w.source(source)))
      case Decision.Include(_, source) => Some(m(Label.DecisionInclude, w.source(source)))
      // An exclusion is the row's status, a remark one of its notes.
      case Decision.Exclude(_, _) | Decision.Remark(_, _) => None

  private def sources(row: Row, m: Messages, w: Writing = AsText): String =
    (row.person.sources.map(sourceText(_, m, w)) ++ row.decisions.flatMap(decisionText(_, m, w)))
      .mkString(Semicolon)

  private def entryStatus(entry: Entry, m: Messages): String = entry match
    case Entry.Candidate(row) => statusText(row.verdict.status, m)
    case _                    => m(Label.StatusReview)

  private def entryReasons(entry: Entry, m: Messages): String = entry match
    case Entry.Candidate(row) => reasons(row, m).mkString(Semicolon)
    case Entry.WithoutItem(_) => m(Label.ReasonNoItem)
    case Entry.Unconfirmed(_) => m(Label.ReasonUnconfirmed)
    case Entry.Missing(_)     => m(Label.ReasonNotRead)

  private def candidate[A](entry: Entry)(get: Row => A): Option[A] = entry match
    case Entry.Candidate(row) => Some(get(row))
    case _                    => None

  private def itemOf(entry: Entry): Option[EntityId] = entry match
    case Entry.Candidate(row) => Some(row.person.item)
    case Entry.Missing(item)  => Some(item)
    case _                    => None

  private def nameOf(entry: Entry): String = entry match
    case Entry.Candidate(row)    => row.name
    case Entry.WithoutItem(page) => page.value
    case Entry.Unconfirmed(page) => page.value
    case Entry.Missing(_)        => ""

  private def encoded(text: String): String = URLEncoder.encode(text, UTF_8).replace("+", "%20")

  /** A page's address as MediaWiki writes it: `:` and `/` are kept, parentheses are not, so the
    * address also ends no markdown link early.
    */
  private def pageUrl(base: String, title: String): String =
    base + encoded(title.replace(' ', '_')).replace("%3A", ":").replace("%2F", "/")

  private def itemUrl(item: EntityId): String = WikidataUrl + item.value

  /** A page that names a candidate, on uk.wikisource if it is an author's page. */
  private def namingPageUrl(page: PageTitle): String =
    pageUrl(if page.value.startsWith(AuthorPrefix) then WikisourceUrl else WikipediaUrl, page.value)

  private def articleUrl(entry: Entry): Option[String] = entry match
    case Entry.Candidate(row) =>
      row.person.article.map(article => pageUrl(WikipediaUrl, article.value))
    case Entry.WithoutItem(page) => Some(namingPageUrl(page))
    case _                       => None

  private def wikisourceUrl(entry: Entry): Option[String] = entry match
    case Entry.Candidate(row)    => row.wikisource.map(page => pageUrl(WikisourceUrl, page.value))
    case Entry.Unconfirmed(page) => Some(pageUrl(WikisourceUrl, page.value))
    case _                       => None

  private def esuUrl(row: Row): Option[String] = row.person.esu.map(EsuUrl + encoded(_))

  private def vueUrl(row: Row): Option[String] = row.person.vue.map(VueUrl + encoded(_))

  private def openListUrl(row: Row): Option[String] =
    Option.when(row.rehabilitated)(OpenListUrl + encoded(row.name))

  /** Every candidate, also those left out, and every page and item read that gave none, with its
    * status, its reasons, its sources and the links a reviewer checks it by; in English.
    */
  def reviewTsv(rows: Vector[Row], prepared: Prepared): String =
    val m = Label.texts(Messages.English)
    Tsv.text(
      Columns[Entry](
        Column.text("status")(entryStatus(_, m)),
        Column.text("reasons")(entryReasons(_, m)),
        Column.optionalText("item")(itemOf(_).map(_.value)),
        Column.text("name")(nameOf),
        Column.optionalText("died")(candidate(_)(_.died.mkString(Comma))),
        Column.optionalInt("free")(candidate(_)(_.verdict.free).flatten),
        Column.optionalText("basis")(candidate(_)(_.verdict.basis.map(basisText(_, m))).flatten),
        Column.optionalInt("article_31_part")(candidate(_)(_.verdict.basis.map(part)).flatten),
        Column.optionalText("notes")(candidate(_)(notes(_, m))),
        Column.optionalText("sources")(candidate(_)(sources(_, m))),
        Column.optionalText("item_url")(itemOf(_).map(itemUrl)),
        Column.optionalText("article_url")(articleUrl),
        Column.optionalText("wikisource_url")(wikisourceUrl),
        Column.optionalText("esu_url")(candidate(_)(esuUrl).flatten),
        Column.optionalText("vue_url")(candidate(_)(vueUrl).flatten),
        Column.optionalText("open_list_url")(candidate(_)(openListUrl).flatten)
      ),
      entries(rows, prepared)
    )

  /** The review table as a wiki table, in the language of `messages`, below a line that says what
    * it holds.
    */
  def reviewWiki(rows: Vector[Row], prepared: Prepared, messages: Messages): String =
    val m = messages
    val table = WikiTable(WikiTable.Options(WikiClass, None, Set.empty)).text(
      Columns[Entry](
        Column.text(m(Label.ColumnStatus))(entryStatus(_, m)),
        Column.markup(m(Label.ColumnAuthor))(reviewAuthor),
        Column.text(m(Label.ColumnDied))(entry =>
          candidate(entry)(_.died.mkString(Comma)).getOrElse("")
        ),
        Column.text(m(Label.ColumnFree))(entry =>
          candidate(entry)(_.verdict.free.fold("")(_.toString)).getOrElse("")
        ),
        Column.markup(m(Label.ColumnBasis))(entry =>
          candidate(entry)(basisCell(_, m)).getOrElse("")
        ),
        Column.text(m(Label.ColumnReasons))(entryReasons(_, m)),
        Column.text(m(Label.ColumnNotes))(entry => candidate(entry)(notes(_, m)).getOrElse("")),
        Column.markup(m(Label.ColumnSources))(entry =>
          candidate(entry)(sources(_, m, wikiSources(m))).getOrElse("")
        ),
        Column.markup(m(Label.ColumnLinks))(reviewLinks(_, m))
      ),
      entries(rows, prepared)
    )
    Vector(
      m(Label.ReviewIntro, prepared.year.toString),
      table.stripTrailing,
      s"""<references group="${m(Label.NoteGroup)}" />"""
    ).mkString("", LineEnd, LineEnd)

  private def reviewAuthor(entry: Entry): String = entry match
    case Entry.Candidate(row) =>
      val linked = row.person.article.exists(article => linkable(article.value))
      if linked then author(row) + " (" + itemLink(row.person.item) + ")" else author(row)
    case Entry.WithoutItem(page) =>
      val prefix = if page.value.startsWith(AuthorPrefix) then WikisourcePrefix else ""
      link(prefix + page.value, page.value)
    case Entry.Unconfirmed(page) => link(WikisourcePrefix + page.value, page.value)
    case Entry.Missing(item)     => itemLink(item)

  /** The links that a reviewer checks a candidate by; each address is one the bot built. */
  private def reviewLinks(entry: Entry, m: Messages): String =
    entry match
      case Entry.Candidate(row) =>
        Vector(
          Some(external(itemUrl(row.person.item), m(Label.LinkItem))),
          row.person.article.map(article => link(article.value, m(Label.LinkArticle))),
          row.wikisource.map(page => link(WikisourcePrefix + page.value, m(Label.LinkWikisource))),
          esuUrl(row).map(external(_, m(Label.LinkEsu))),
          vueUrl(row).map(external(_, m(Label.LinkVue))),
          openListUrl(row).map(external(_, m(Label.LinkOpenList)))
        ).flatten.mkString(Comma)
      case _ => ""

  private def external(url: String, label: String): String = s"[$url ${WikiTable.plain(label)}]"

  /** The characters that keep a person's address from being written as a link. */
  private val NotInAddresses = "[]{}|<>\"'".toSet

  /** A decision's source as an external link, when it is an address that cannot change the page;
    * else as plain text.
    */
  private def sourceLink(source: String, m: Messages): String =
    val address = Schemes.exists(source.startsWith) &&
      !source.exists(c => c.isWhitespace || c.isControl || NotInAddresses(c)) &&
      !NotInTargetsText.exists(source.contains)
    if address then external(source, m(Label.LinkSource)) else WikiTable.plain(source)

  private def wikiSources(m: Messages): Writing = Writing(WikiTable.plain, sourceLink(_, m))

  private val Schemes = Vector("http://", "https://")

  // The press sheet.

  /** A markdown text as plain text: what could start markup is escaped, a line break is a space. */
  private def md(text: String): String =
    text.flatMap {
      case c if c.isControl               => " "
      case '&'                            => "&amp;"
      case c if MarkdownSigns.contains(c) => s"\\$c"
      case c                              => c.toString
    }

  private val MarkdownSigns = "\\`*_[]()<>|~!#".toSet

  private def mdLink(label: String, url: String): String = s"[${md(label)}]($url)"

  /** The data sheet for a press release, in the language of `messages`: the law, the first `top`
    * listed rows, then as many rows for review that have an article. Each sentence about a person
    * is a fixed text filled with the sources' facts, and one whose fact is missing is left out.
    */
  def press(rows: Vector[Row], year: Int, top: Int, messages: Messages): String =
    val m = messages
    val counted = year - Term.Offset
    val listed = rows.filter(_.listed).take(top)
    val check = rows
      .filter(row =>
        row.person.article.nonEmpty && (row.verdict.status match
          case Status.Review(_) => true
          case _                => false)
      )
      .take(top)
    val law = Vector(
      s"> «${m(Label.LawPart2)}»",
      ">",
      s"> — ${mdLink(m(Label.CitePart2), LawUrl)}",
      "",
      s"> «${m(Label.LawPart6)}»",
      ">",
      s"> — ${mdLink(m(Label.CitePart6), LawUrl)}"
    )
    def section(paragraphs: Vector[String]) =
      if paragraphs.isEmpty then Vector(m(Label.PressNone)) else paragraphs
    val listedParagraphs =
      listed.zipWithIndex.map((row, index) => listedParagraph(index + 1, row, year, m))
    (Vector(
      s"# ${m(Label.PressTitle, year.toString)}",
      "",
      s"## ${m(Label.PressLawHeading)}",
      ""
    ) ++
      law ++ Vector("", m(Label.PressLawMeaning, year.toString, counted.toString), "") ++
      Vector(
        s"## ${m(Label.PressListHeading)}",
        "",
        m(Label.PressListIntro, (year - 1).toString),
        ""
      ) ++
      section(listedParagraphs).flatMap(Vector(_, "")) ++
      Vector(s"## ${m(Label.PressCheckHeading)}", "", m(Label.PressCheckIntro), "") ++
      section(check.map(checkParagraph(_, m))).flatMap(Vector(_, "")))
      .mkString(LineEnd)
      .stripTrailing +
      LineEnd

  private def pressLife(row: Row, m: Messages): Option[String] =
    Option.when(row.died.nonEmpty) {
      val died = row.died.mkString(Comma)
      row.person.born.fold(m(Label.PressDeath, died))(born =>
        m(Label.PressLife, born.toString, died)
      )
    }

  private def listedParagraph(number: Int, row: Row, year: Int, m: Messages): String =
    val head =
      s"**${number.toString}. ${md(row.name)}**" + pressLife(row, m).fold("")(life =>
        s" ($life)"
      ) + "."
    val occupation = Option
      .when(occupationLabels(row).nonEmpty)(occupationLabels(row).map(md).mkString(Comma))
      .map(m(Label.PressOccupations, _))
    val basis = row.verdict.basis.map {
      case Basis.Death(died)          => m(Label.PressBasisDeath, year.toString, died.toString)
      case Basis.Rehabilitation(when) =>
        m(Label.PressBasisRehabilitation, year.toString, when.toString)
    }
    val named =
      row.person.works.map(work => work.label.fold(mdLink(work.item.value, itemUrl(work.item)))(md))
    val works = Option.when(named.nonEmpty)(m(Label.PressWorks, named.mkString(Comma)))
    val notes = row.verdict.notes.map(note => m(Label.PressNote, noteText(note, m)))
    (Vector(Some(head), occupation, basis, works).flatten ++ notes ++ pressLinks(row, m))
      .mkString(" ")

  private def checkParagraph(row: Row, m: Messages): String =
    val head = s"**${md(row.name)}**."
    val why = m(Label.PressCheckReasons, reasons(row, m).mkString(Semicolon))
    val died = Option.when(row.died.nonEmpty)(m(Label.PressCheckDied, row.died.mkString(Comma)))
    (Vector(head, why) ++ died ++ pressLinks(row, m)).mkString(" ")

  private def pressLinks(row: Row, m: Messages): Option[String] =
    val links = Vector(
      row.person.article.map(article =>
        mdLink(m(Label.LinkArticle), pageUrl(WikipediaUrl, article.value))
      ),
      Some(mdLink(m(Label.LinkItem), itemUrl(row.person.item))),
      row.wikisource.map(page =>
        mdLink(m(Label.LinkWikisource), pageUrl(WikisourceUrl, page.value))
      ),
      row.person.commonsCategory.map(category =>
        mdLink(m(Label.LinkCommons), pageUrl(CommonsUrl, CategoryPrefix + category))
      )
    ).flatten
    Option.when(links.nonEmpty)(m(Label.PressLinks, links.mkString(Comma)))

  // Commons and uk.wikisource.

  /** A line of `commons.tsv`. */
  private final case class CommonsLine(
      kind: String,
      page: String,
      url: String,
      items: Vector[EntityId],
      names: String,
      status: String,
      occupations: String,
      creator: String,
      note: String
  )

  /** The years from its publication that a work of Ukraine is protected in the US (URAA). */
  private val UsTermYears = 95

  /** The deletion requests of Commons that concern the list, those whose page was not read, and
    * each candidate who made pictures, sculptures or buildings, with what Commons may now take; in
    * English. Nothing here marks a file as free in the US.
    */
  def commonsTsv(prepared: Prepared, rows: Vector[Row]): String =
    val m = Label.texts(Messages.English)
    // A work published in this year or later is still protected in the US.
    val usProtected = (prepared.year - UsTermYears).toString
    val byItem = rows.map(row => row.person.item -> row).toMap
    def about(items: Vector[EntityId], what: Row => String) =
      items.map(item => byItem.get(item).fold(item.value)(what)).mkString(Semicolon)
    val leads = prepared.leads.map { lead =>
      val (kind, note) = lead.kind match
        case LeadKind.Undelete =>
          ("undelete", m(Label.CommonsUndelete, prepared.year.toString))
        case LeadKind.FreedomOfPanorama => ("freedom-of-panorama", m(Label.CommonsPanorama))
      CommonsLine(
        kind,
        lead.request.value,
        pageUrl(CommonsUrl, lead.request.value),
        lead.people,
        about(lead.people, _.name),
        about(lead.people, row => statusText(row.verdict.status, m)),
        "",
        "",
        note
      )
    }
    val unread = prepared.unread.map(request =>
      CommonsLine(
        "unread",
        request.value,
        pageUrl(CommonsUrl, request.value),
        Vector.empty,
        "",
        "",
        "",
        "",
        m(Label.CommonsUnread)
      )
    )
    val artists = rows
      .filter(
        _.person.occupations.exists(occupation => Occupations.Visual.contains(occupation.item))
      )
      .map { row =>
        val kinds = row.person.occupations.map(_.item).filter(Occupations.Visual.contains)
        // Buildings may be photographed in the US; sculptures and pictures are not free there.
        val building =
          Option.when(kinds.exists(Occupations.Building.contains))(m(Label.CommonsBuilding))
        val other = Option.when(kinds.exists(!Occupations.Building.contains(_)))(
          m(Label.CommonsUs, usProtected)
        )
        CommonsLine(
          "artist",
          row.person.commonsCategory.fold("")(CategoryPrefix + _),
          row.person.commonsCategory
            .fold("")(category => pageUrl(CommonsUrl, CategoryPrefix + category)),
          Vector(row.person.item),
          row.name,
          statusText(row.verdict.status, m),
          row.person.occupations.flatMap(_.label).mkString(Comma),
          row.person.commonsCreator.fold("")(CreatorPrefix + _),
          (building ++ other).mkString(Semicolon)
        )
      }
    Tsv.text(
      Columns[CommonsLine](
        Column.text("kind")(_.kind),
        Column.text("page")(_.page),
        Column.text("url")(_.url),
        Column.text("items")(_.items.map(_.value).mkString(Comma)),
        Column.text("names")(_.names),
        Column.text("status")(_.status),
        Column.text("occupations")(_.occupations),
        Column.text("creator")(_.creator),
        Column.text("note")(_.note)
      ),
      leads ++ unread ++ artists
    )

  /** The listed authors who wrote or translated, with their page on uk.wikisource or the title it
    * would have by their Ukrainian label, for volunteers choosing what to add there. `linked` says
    * whether the item or a page of uk.wikisource names the page; a suggested title may be a
    * namesake's page.
    */
  def wikisourceTsv(rows: Vector[Row]): String =
    val writers = rows.filter(row =>
      row.listed && row.person.occupations.exists(occupation =>
        Occupations.Writing.contains(occupation.item)
      )
    )
    def page(row: Row) = row.wikisource.map(_.value).orElse(row.ukrainian.map(AuthorPrefix + _))
    Tsv.text(
      Columns[Row](
        Column.text("item")(_.person.item.value),
        Column.text("name")(_.name),
        Column.text("years")(life),
        Column.text("occupations")(_.person.occupations.flatMap(_.label).mkString(Comma)),
        Column.optionalText("page")(page),
        Column.text("linked")(row => if row.wikisource.nonEmpty then Yes else No),
        Column.optionalText("url")(row => page(row).map(pageUrl(WikisourceUrl, _)))
      ),
      writers
    )
