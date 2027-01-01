package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.charset.StandardCharsets.US_ASCII

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.item.{Calendar, TimeValue}

import ItemLinks.{DateCounts, LeftOut}

/** Is given what the statements of an item say, each property's after one another. */
private[wikidata] trait LineFound:

  def link(property: Int, value: Int, isBest: Boolean): Unit

  /** @param isUncertain
    *   whether a statement of this date has a qualifier P1480, "sourcing circumstances"
    */
  def date(property: Int, value: TimeValue, isBest: Boolean, isUncertain: Boolean): Unit

  /** Is called once for each property of which something is to be counted. */
  def datesLeftOut(property: Int, counts: DateCounts): Unit

/** Which items and dates an entity has as values, and on which wikis it has a page, read from its
  * line of a dump without a tree of it.
  */
private[wikidata] object LineLinks:

  /** Gives `found` each link of `line` once: the property, the item that is the value, and whether
    * it is one of the best, those that the query service calls `wdt:`: the preferred ones, or where
    * nothing is preferred, also no value that is no item, the normal ones. A value of both ranks is
    * one of the best. What it gives back is how many statements were left out.
    *
    * So with each date. Two that differ only in what their precision does not reach are one, and
    * the first is given. What is no date, whatever is written in its place, is counted.
    *
    * Every item of a dump has a field for its statements and one for its pages, also with nothing
    * in it. A line without them, or that is written otherwise, is a [[DamagedLine]].
    */
  def of(line: ItemLine, found: LineFound): LeftOut =
    Statements(line.claims.getOrElse(throw JsonWalk.noJson()), found).read()

  /** Gives `use` what Wikidata calls each wiki on which the item has a page. */
  def sites(line: ItemLine)(use: String => Unit): Unit =
    val pages = line.sitelinks.getOrElse(throw JsonWalk.noJson())
    pages.fields: () =>
      use(pages.word)
      pages.skip()

  /** The statements of one entity, which `walk` goes over. */
  private final class Statements(walk: JsonWalk, found: LineFound):

    /** The values of one property that are items, of the ranks from which its best are taken. */
    private val preferred = mutable.ArrayBuffer.empty[Int]
    private val normal = mutable.ArrayBuffer.empty[Int]

    /** The different dates of one property, of both ranks. */
    private val dates = mutable.ArrayBuffer.empty[Dated]

    // What was read of a property, of a statement and of its value.
    // scalafix:off DisableSyntax.var
    private var hasPreferred = false
    private var left = LeftOut()
    private var datesLeft = NoneLeftOut
    private var rank = Rank.Normal
    private var kind = Kind.Value
    private var isForItems = false
    private var isForDates = false
    private var isEntity = false
    private var time = Option.empty[JsonWalk]
    private var qualifiers = Option.empty[JsonWalk]
    private var isItem = false
    private var item = 0
    // scalafix:on DisableSyntax.var

    def read(): LeftOut =
      walk.fields: () =>
        val property = walk.numberAfter('P').getOrElse(throw JsonWalk.noJson())
        hasPreferred = false
        walk.elements(() => readStatement())
        give(property)
        giveDates(property)
      left

    private def give(property: Int): Unit =
      val (best, others) = if hasPreferred then (preferred, normal) else (normal, preferred)
      if best.length == 1 then found.link(property, best.head, isBest = true)
      else best.distinct.foreach(found.link(property, _, isBest = true))
      if others.nonEmpty then
        val taken = best.toSet
        others.distinct.filterNot(taken).foreach(found.link(property, _, isBest = false))
      preferred.clear()
      normal.clear()

    private def giveDates(property: Int): Unit =
      for one <- dates do
        found.date(property, one.value, one.isPreferred || !hasPreferred, one.isUncertain)
      dates.clear()
      if datesLeft ne NoneLeftOut then
        found.datesLeftOut(property, datesLeft)
        datesLeft = NoneLeftOut

    private def readStatement(): Unit =
      var hasRank, hasValue = false // scalafix:ok DisableSyntax.var
      isForItems = false
      isForDates = false
      isEntity = false
      time = None
      qualifiers = None
      walk.fields: () =>
        if walk.isWord(Mainsnak) then
          readSnak()
          hasValue = true
        else if walk.isWord(RankName) then
          rank = oneOf(Ranks)
          hasRank = true
        else if walk.isWord(Qualifiers) then qualifiers = Some(walk.later())
        else walk.skip()
      if !hasRank || !hasValue then throw JsonWalk.noJson()
      if rank == Rank.Preferred then hasPreferred = true
      if isForDates then addDate() else add()

    /** Counts the statement that was read, or keeps its value. */
    private def add(): Unit =
      if rank == Rank.Deprecated then
        if isForItems then left = left.copy(deprecated = left.deprecated + 1)
      else
        kind match
          case Kind.Unknown => if isForItems then left = left.copy(unknown = left.unknown + 1)
          case Kind.NoValue => if isForItems then left = left.copy(noValue = left.noValue + 1)
          case Kind.Value   =>
            if isEntity && isItem then
              (if rank == Rank.Preferred then preferred else normal) += item: Unit
            else if isEntity then left = left.copy(otherEntities = left.otherEntities + 1)

    /** The same for a statement whose property is for dates. */
    private def addDate(): Unit =
      if rank == Rank.Deprecated then
        datesLeft = datesLeft.copy(deprecated = datesLeft.deprecated + 1)
      else
        kind match
          case Kind.Unknown => datesLeft = datesLeft.copy(unknown = datesLeft.unknown + 1)
          case Kind.NoValue => datesLeft = datesLeft.copy(noValue = datesLeft.noValue + 1)
          case Kind.Value   =>
            time.filter(_.isObject) match
              case Some(value) => readDate(value)
              case None        => datesLeft = datesLeft.copy(unreadable = datesLeft.unreadable + 1)

    private def readDate(value: JsonWalk): Unit =
      var written = "" // scalafix:ok DisableSyntax.var
      var precision = NoPrecision // scalafix:ok DisableSyntax.var
      var calendar = Option.empty[Calendar] // scalafix:ok DisableSyntax.var
      var hasBefore, hasAfter, hasTimezone = false // scalafix:ok DisableSyntax.var
      def isUsed(): Boolean = value.integer().exists(_ != 0)
      value.fields: () =>
        if value.isWord(Time) && value.isText then
          value.readWord()
          written = value.word
        else if value.isWord(Precision) then
          precision = value.integer().filter(_.isValidInt).fold(NoPrecision)(_.toInt)
        else if value.isWord(CalendarModel) && value.isText then
          value.readWord()
          calendar = Calendars.collectFirst { case (name, one) if value.isWord(name) => one }
        else if value.isWord(Before) then hasBefore = isUsed()
        else if value.isWord(After) then hasAfter = isUsed()
        else if value.isWord(Timezone) then hasTimezone = isUsed()
        else value.skip()
      // Read as a Gregorian one, a date of another calendar is told from what is no date
      TimeValue.parse(written, precision, calendar.getOrElse(Calendar.Gregorian).model) match
        case None => datesLeft = datesLeft.copy(unreadable = datesLeft.unreadable + 1)
        case Some(_) if calendar.isEmpty =>
          datesLeft = datesLeft.copy(otherCalendar = datesLeft.otherCalendar + 1)
        case Some(date) =>
          if hasBefore then datesLeft = datesLeft.copy(before = datesLeft.before + 1)
          if hasAfter then datesLeft = datesLeft.copy(after = datesLeft.after + 1)
          if hasTimezone then datesLeft = datesLeft.copy(timezone = datesLeft.timezone + 1)
          keep(Dated(date, rank == Rank.Preferred, isUncertain))

    private def keep(date: Dated): Unit =
      val at = dates.indexWhere(_.value.sameDate(date.value))
      if at < 0 then dates += date: Unit
      else
        val first = dates(at)
        dates(at) = Dated(
          first.value,
          first.isPreferred || date.isPreferred,
          first.isUncertain || date.isUncertain
        )

    /** Whether the statement tells its circumstances. */
    private def isUncertain: Boolean =
      var isTold = false // scalafix:ok DisableSyntax.var
      for walk <- qualifiers.filter(_.isObject) do
        walk.fields: () =>
          if walk.isWord(Circumstances) then isTold = true
          walk.skip()
      isTold

    private def readSnak(): Unit =
      var hasKind, hasData = false // scalafix:ok DisableSyntax.var
      walk.fields: () =>
        if walk.isWord(SnakType) then
          kind = oneOf(Kinds)
          hasKind = true
        else if walk.isWord(DataType) then
          walk.readWord()
          isForItems = walk.isWord(ItemType)
          isForDates = walk.isWord(Time)
        else if walk.isWord(DataValue) && walk.isObject then hasData = readValue()
        else walk.skip()
      if !hasKind || (kind == Kind.Value && !hasData && !isForDates) then throw JsonWalk.noJson()

    /** Whether it says of what type it is, without which it is nothing that can be read. */
    private def readValue(): Boolean =
      isItem = false
      var hasType, isTime = false // scalafix:ok DisableSyntax.var
      // The type, which mostly comes after the value, tells how to read it
      var value = Option.empty[JsonWalk] // scalafix:ok DisableSyntax.var
      walk.fields: () =>
        if walk.isWord(Value) then value = Some(walk.later())
        else if walk.isWord(Type) && walk.isText then
          walk.readWord()
          isEntity = walk.isWord(EntityType)
          isTime = walk.isWord(Time)
          hasType = true
        else walk.skip()
      if isEntity then readEntity(value.getOrElse(throw JsonWalk.noJson()))
      else if isTime then time = value
      hasType

    /** The id goes before the number, which not every kind of entities has. */
    private def readEntity(value: JsonWalk): Unit =
      var byId = Option.empty[Int] // scalafix:ok DisableSyntax.var
      var byNumber = Option.empty[Int] // scalafix:ok DisableSyntax.var
      var hasId, isOfItems = false // scalafix:ok DisableSyntax.var
      value.fields: () =>
        if value.isWord(Id) && value.isText then
          value.readWord()
          hasId = true
          byId = value.numberAfter('Q')
        else if value.isWord(NumericId) then byNumber = Some(value.readNumber())
        else if value.isWord(EntityKind) then
          value.readWord()
          isOfItems = value.isWord(Item)
        else value.skip()
      val found = if hasId then byId else byNumber.filter(_ => isOfItems)
      isItem = found.isDefined
      item = found.getOrElse(0)

    /** The one of `all` whose name comes next. */
    private def oneOf[A](all: Vector[(Array[Byte], A)]): A =
      walk.readWord()
      all
        .collectFirst { case (name, one) if walk.isWord(name) => one }
        .getOrElse(throw JsonWalk.noJson())

  /** A date, and what its statements say of it. */
  private final case class Dated(value: TimeValue, isPreferred: Boolean, isUncertain: Boolean)

  /** Compared by reference, so that an item without dates costs nothing. */
  private val NoneLeftOut = DateCounts()

  /** What no date has. */
  private val NoPrecision = -1

  private enum Rank:
    case Preferred, Normal, Deprecated

  private enum Kind:
    case Value, Unknown, NoValue

  private def bytes(text: String): Array[Byte] = text.getBytes(US_ASCII)

  private val Ranks = Vector(
    bytes("normal") -> Rank.Normal,
    bytes("preferred") -> Rank.Preferred,
    bytes("deprecated") -> Rank.Deprecated
  )
  private val Kinds = Vector(
    bytes("value") -> Kind.Value,
    bytes("somevalue") -> Kind.Unknown,
    bytes("novalue") -> Kind.NoValue
  )

  private val Mainsnak = bytes("mainsnak")
  private val RankName = bytes("rank")
  private val SnakType = bytes("snaktype")
  private val DataType = bytes("datatype")
  private val DataValue = bytes("datavalue")
  private val Value = bytes("value")
  private val Type = bytes("type")
  private val EntityType = bytes("wikibase-entityid")
  private val ItemType = bytes("wikibase-item")
  private val Id = bytes("id")
  private val NumericId = bytes("numeric-id")
  private val EntityKind = bytes("entity-type")
  private val Item = bytes("item")
  private val Time = bytes("time")
  private val Precision = bytes("precision")
  private val CalendarModel = bytes("calendarmodel")
  private val Before = bytes("before")
  private val After = bytes("after")
  private val Timezone = bytes("timezone")
  private val Qualifiers = bytes("qualifiers")
  private val Circumstances = bytes("P1480")

  /** The dumps escape the slashes; JSON does not ask for it. */
  private val Calendars =
    for
      calendar <- Calendar.values.toVector
      name <- Vector(calendar.model.replace("/", "\\/"), calendar.model)
    yield bytes(name) -> calendar
