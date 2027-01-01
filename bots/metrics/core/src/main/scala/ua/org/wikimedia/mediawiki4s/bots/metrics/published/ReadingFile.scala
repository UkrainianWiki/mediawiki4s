package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.time.Instant

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund.{PublishedMoney, PublishedSpent}
import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** What is kept of a reading beside the table of its figures, as `published-{year}.json`: `table`
  * is the text of that table as the bot wrote it, by which one that a person changed is known and
  * held against what was read, and `workbook` the name of the file that a person gave for the
  * sheets. `notRead` is `None` when it cannot be told: an entry left out would let the checks speak
  * where they must not. `money` is what the page tells of what was spent; the file has it only
  * where the page did, and one that does not read whole is `None`.
  */
final case class ReadingFile(
    year: Int,
    readAt: Instant,
    table: String,
    workbook: Option[String],
    sources: Vector[SourceRead],
    notRead: Option[Vector[NotRead]],
    money: Option[PublishedMoney]
)

object ReadingFile:

  /** The number of the file's form. Another one is not read. */
  private val Form = 1

  private val Indent = 2

  private val FormKey = "form"
  private val YearKey = "year"
  private val ReadAtKey = "readAt"
  private val TableKey = "table"
  private val WorkbookKey = "workbook"
  private val SourcesKey = "sources"
  private val NotReadKey = "notRead"

  private val WikiKey = "wiki"
  private val TitleKey = "title"
  private val RevisionKey = "revision"
  private val SavedAtKey = "savedAt"
  private val NameKey = "name"
  private val DocumentKey = "document"
  private val TabKey = "tab"

  private val PlaceKey = "place"
  private val ReasonKey = "reason"
  private val ValuesKey = "values"

  private val MoneyKey = "money"
  private val CurrencyKey = "currency"
  private val RowsKey = "rows"
  private val SpentKey = "spent"
  private val TotalKey = "total"

  def write(of: ReadingFile): String =
    val json = ujson.Obj(
      FormKey -> Form,
      YearKey -> of.year,
      ReadAtKey -> of.readAt.toString,
      TableKey -> of.table,
      WorkbookKey -> orNull(of.workbook)(ujson.Str(_)),
      SourcesKey -> ujson.Arr.from(of.sources.map(source)),
      NotReadKey -> orNull(of.notRead)(all => ujson.Arr.from(all.map(notRead)))
    )
    of.money.foreach(money => json(MoneyKey) = written(money))
    ujson.write(json, Indent) + "\n"

  /** `None` for a text of another form, or one that is broken. */
  def read(text: String): Option[ReadingFile] =
    try
      val json = ujson.read(text)
      Option.when(json(FormKey).num == Form)(
        ReadingFile(
          json(YearKey).num.toInt,
          Instant.parse(json(ReadAtKey).str),
          json(TableKey).str,
          unlessNull(json(WorkbookKey))(_.str),
          json(SourcesKey).arr.map(sourceOf).toVector,
          notReadOf(json(NotReadKey)),
          json.obj.get(MoneyKey).flatMap(moneyOf)
        )
      )
    catch case NonFatal(_) => None

  private def orNull[A](of: Option[A])(write: A => ujson.Value): ujson.Value =
    of.fold(ujson.Null)(write)

  private def unlessNull[A](json: ujson.Value)(read: ujson.Value => A): Option[A] =
    Option.unless(json.isNull)(read(json))

  private def source(of: SourceRead): ujson.Value = of match
    case SourceRead.Page(address, revision, savedAt, form) =>
      ujson.Obj(
        WikiKey -> address.wiki,
        TitleKey -> address.title.value,
        RevisionKey -> revision.value.toString,
        SavedAtKey -> savedAt.toString,
        FormKey -> form
      )
    case SourceRead.Tab(name, address, form) =>
      ujson.Obj(
        NameKey -> name,
        DocumentKey -> orNull(address)(of => ujson.Str(of.document)),
        TabKey -> orNull(address.flatMap(_.tab))(id => ujson.Str(id.toString)),
        FormKey -> form
      )

  private def sourceOf(json: ujson.Value): SourceRead =
    val form = json(FormKey).str
    if json.obj.contains(WikiKey) then
      SourceRead.Page(
        PageAddress(json(WikiKey).str, PageTitle(json(TitleKey).str)),
        RevisionId(json(RevisionKey).str.toLong),
        Instant.parse(json(SavedAtKey).str),
        form
      )
    else
      val tab = unlessNull(json(TabKey))(_.str.toLong)
      SourceRead.Tab(
        json(NameKey).str,
        unlessNull(json(DocumentKey))(of => SheetAddress(of.str, tab)),
        form
      )

  private def notRead(of: NotRead): ujson.Value = ujson.Obj(
    PlaceKey -> of.place,
    ReasonKey -> of.reason.id,
    ValuesKey -> ujson.Arr.from(of.values.map(ujson.Str(_)))
  )

  private def written(of: PublishedMoney): ujson.Value = ujson.Obj(
    YearKey -> of.year,
    CurrencyKey -> orNull(of.currency)(ujson.Str(_)),
    RowsKey -> ujson.Arr.from(
      of.rows.map(row => ujson.Obj(NameKey -> row.name, SpentKey -> orNull(row.spent)(sum)))
    ),
    TotalKey -> orNull(of.total)(sum),
    NotReadKey -> ujson.Arr.from(of.notRead.map(notRead))
  )

  /** A sum as a text, since a number of JSON is not exact. */
  private def sum(of: BigDecimal): ujson.Value = ujson.Str(of.bigDecimal.toPlainString)

  private def sumOf(json: ujson.Value): Option[BigDecimal] =
    unlessNull(json)(of =>
      PlainNumber.read(of.str).getOrElse(throw IllegalArgumentException("no sum"))
    )

  private def moneyOf(json: ujson.Value): Option[PublishedMoney] =
    try
      notReadOf(json(NotReadKey)).map(notRead =>
        PublishedMoney(
          json(YearKey).num.toInt,
          unlessNull(json(CurrencyKey))(_.str),
          json(RowsKey).arr.toVector.map(row =>
            PublishedSpent(row(NameKey).str, sumOf(row(SpentKey)))
          ),
          sumOf(json(TotalKey)),
          notRead
        )
      )
    catch case NonFatal(_) => None

  /** All of them or none. */
  private def notReadOf(json: ujson.Value): Option[Vector[NotRead]] =
    try
      unlessNull(json)(_.arr.toVector.map { one =>
        val reason = Reason
          .of(one(ReasonKey).str)
          .getOrElse(throw IllegalArgumentException("a reason that is not known"))
        NotRead(one(PlaceKey).str, reason, one(ValuesKey).arr.map(_.str).toVector)
      })
    catch case NonFatal(_) => None
