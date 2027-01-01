package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.charset.StandardCharsets.US_ASCII

import scala.collection.mutable

import ItemLinks.LeftOut

/** Which items an entity has as values, and on which wikis it has a page, read from its line of a
  * dump without a tree of it.
  */
private[wikidata] object LineLinks:

  /** Gives `use` each link of `line` once: the property, the item that is the value, and whether it
    * is one of the best, those that the query service calls `wdt:`: the preferred ones, or where
    * nothing is preferred, also no value that is no item, the normal ones. A value of both ranks is
    * one of the best. What it gives back is how many statements were left out.
    *
    * Every item of a dump has a field for its statements and one for its pages, also with nothing
    * in it. A line without them, or that is written otherwise, is a [[DamagedLine]].
    */
  def of(line: ItemLine)(use: (Int, Int, Boolean) => Unit): LeftOut =
    Statements(line.claims.getOrElse(throw JsonWalk.noJson()), use).read()

  /** Gives `use` what Wikidata calls each wiki on which the item has a page. */
  def sites(line: ItemLine)(use: String => Unit): Unit =
    val pages = line.sitelinks.getOrElse(throw JsonWalk.noJson())
    pages.fields: () =>
      use(pages.word)
      pages.skip()

  /** The statements of one entity, which `walk` goes over. */
  private final class Statements(walk: JsonWalk, use: (Int, Int, Boolean) => Unit):

    /** The values of one property that are items, of the ranks from which its best are taken. */
    private val preferred = mutable.ArrayBuffer.empty[Int]
    private val normal = mutable.ArrayBuffer.empty[Int]

    // What was read of a property, of a statement and of its value.
    // scalafix:off DisableSyntax.var
    private var hasPreferred = false
    private var left = LeftOut()
    private var rank = Rank.Normal
    private var kind = Kind.Value
    private var isForItems = false
    private var isEntity = false
    private var isItem = false
    private var item = 0
    // scalafix:on DisableSyntax.var

    def read(): LeftOut =
      walk.fields: () =>
        val property = walk.numberAfter('P').getOrElse(throw JsonWalk.noJson())
        hasPreferred = false
        walk.elements(() => readStatement())
        give(property)
      left

    private def give(property: Int): Unit =
      val (best, others) = if hasPreferred then (preferred, normal) else (normal, preferred)
      if best.length == 1 then use(property, best.head, true)
      else best.distinct.foreach(use(property, _, true))
      if others.nonEmpty then
        val taken = best.toSet
        others.distinct.filterNot(taken).foreach(use(property, _, false))
      preferred.clear()
      normal.clear()

    private def readStatement(): Unit =
      var hasRank, hasValue = false // scalafix:ok DisableSyntax.var
      isForItems = false
      isEntity = false
      walk.fields: () =>
        if walk.isWord(Mainsnak) then
          readSnak()
          hasValue = true
        else if walk.isWord(RankName) then
          rank = oneOf(Ranks)
          hasRank = true
        else walk.skip()
      if !hasRank || !hasValue then throw JsonWalk.noJson()
      add()

    /** Counts the statement that was read, or keeps its value. */
    private def add(): Unit =
      if rank == Rank.Preferred then hasPreferred = true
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

    private def readSnak(): Unit =
      var hasKind, hasData = false // scalafix:ok DisableSyntax.var
      walk.fields: () =>
        if walk.isWord(SnakType) then
          kind = oneOf(Kinds)
          hasKind = true
        else if walk.isWord(DataType) then
          walk.readWord()
          isForItems = walk.isWord(ItemType)
        else if walk.isWord(DataValue) then
          readValue()
          hasData = true
        else walk.skip()
      if !hasKind || (kind == Kind.Value && !hasData) then throw JsonWalk.noJson()

    private def readValue(): Unit =
      isItem = false
      var hasType = false // scalafix:ok DisableSyntax.var
      // The type, which mostly comes after the value, tells how to read it
      var value = Option.empty[JsonWalk] // scalafix:ok DisableSyntax.var
      walk.fields: () =>
        if walk.isWord(Value) then value = Some(walk.later())
        else if walk.isWord(Type) then
          walk.readWord()
          isEntity = walk.isWord(EntityType)
          hasType = true
        else walk.skip()
      if !hasType then throw JsonWalk.noJson()
      if isEntity then readEntity(value.getOrElse(throw JsonWalk.noJson()))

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
