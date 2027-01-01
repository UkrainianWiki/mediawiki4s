package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.Php
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.LuaString

/** Makes of an entity, as `wbgetentities` writes it, what a module gets
  * (`ClientEntitySerializer.php`): the parts in Wikibase's order, on which `pairs` depends.
  */
private[wikidata] object EntityTables:

  /** The number of this form of an entity, which modules may ask for. */
  private val Version = 2L

  private val Hash = LuaString.of("hash")

  def text(value: String): Php = Php.Text(LuaString.of(value))

  /** The value of `name` in an object. */
  def field(value: Php, name: String): Option[Php] =
    val key = LuaString.of(name)
    entries(value).collectFirst { case (`key`, found) => found }

  def textOf(value: Php): Option[String] = value match
    case Php.Text(text) => Some(text.utf8)
    case _              => None

  /** The text of `name` in an object. */
  def textIn(value: Php, name: String): Option[String] = field(value, name).flatMap(textOf)

  def entries(value: Php): Vector[(Php.Key, Php)] = value match
    case Php.Entries(all) => all
    case _                => Vector.empty

  def values(value: Php): Vector[Php] = entries(value).map((_, one) => one)

  /** A list that begins at 1. */
  def list(all: Vector[Php]): Php = Php.Entries(all.zipWithIndex.map((one, at) => (at + 1L) -> one))

  private def made(all: (String, Php)*): Php =
    Php.Entries(all.map((name, value) => LuaString.of(name) -> value).toVector)

  /** The whole `entity` for a wiki in the language `own`. */
  def whole(entity: Php, own: String): Php =
    def kept(name: String) = field(entity, name).map(name -> _)
    def terms(name: String) = field(entity, name).map(all => name -> knownIn(withOwn(all, own)))
    val parts = Vector(
      kept("type"),
      kept("datatype"),
      kept("id"),
      terms("labels"),
      terms("descriptions"),
      field(entity, "aliases").map(all => "aliases" -> knownIn(all)),
      field(entity, "claims").map(all => "claims" -> changed(all)(changed(_)(statement))),
      field(entity, "sitelinks").map(all => "sitelinks" -> changed(all)(link))
    ).flatten.filterNot((_, value) => value == Php.Entries(Vector.empty))
    made(
      parts.map((name, value) => name -> fromOne(value)) :+ ("schemaVersion" -> Php.Whole(
        Version
      ))*
    )

  /** The statements of `entity` about `property`, by its id: all, or the best, which are the
    * preferred ones or else the normal ones.
    */
  def statements(entity: Php, property: String, areBest: Boolean): Php =
    val all = field(entity, "claims").flatMap(field(_, property)).fold(Vector.empty)(values)
    val asked = if areBest then best(all) else all
    if asked.isEmpty then Php.Entries(Vector.empty)
    else made(property -> list(asked.map(one => fromOne(statement(one)))))

  /** What the best statements of `entity` about `property` say, or those with one of `ranks`: 0 is
    * deprecated, 1 normal, 2 preferred.
    */
  def mainSnaks(entity: Php, property: String, ranks: Option[Set[Long]]): Vector[Php] =
    val all = field(entity, "claims").flatMap(field(_, property)).fold(Vector.empty)(values)
    val wanted = ranks.fold(best(all)): ranks =>
      val names = Ranks.zipWithIndex.collect { case (name, rank) if ranks(rank) => name }
      all.filter(textIn(_, "rank").exists(names.contains))
    wanted.flatMap(field(_, "mainsnak"))

  private val Ranks = Vector("deprecated", "normal", "preferred")

  private def best(statements: Vector[Php]): Vector[Php] =
    def ranked(rank: String) = statements.filter(textIn(_, "rank").contains(rank))
    val preferred = ranked("preferred")
    if preferred.nonEmpty then preferred else ranked("normal")

  /** What the main snaks of the best statements about `property` name: other entities. */
  def named(entity: Php, property: String): Vector[String] =
    best(field(entity, "claims").flatMap(field(_, property)).fold(Vector.empty)(values))
      .flatMap(field(_, "mainsnak"))
      .flatMap(field(_, "datavalue"))
      .filter(textIn(_, "type").contains("wikibase-entityid"))
      .flatMap(field(_, "value"))
      .flatMap(textIn(_, "id"))

  /** The badges of an item's page on the wiki `site`. */
  def badges(entity: Php, site: String): Vector[Php] =
    field(entity, "sitelinks")
      .flatMap(field(_, site))
      .flatMap(field(_, "badges"))
      .fold(Vector.empty)(values)

  /** With what the wiki shows in its language when an entity has nothing in it. */
  private def withOwn(terms: Php, own: String): Php =
    if field(terms, own).isDefined || entries(terms).isEmpty then terms
    else
      val (_, found) = TermLanguages.first(own)(code => field(terms, code))
      val shown =
        for
          (term, code) <- found
          value <- field(term, "value")
        yield made("value" -> value, "language" -> text(code))
      shown.fold(terms): shown =>
        Php.Entries(entries(terms) :+ (LuaString.of(own) -> shown))

  private def knownIn(terms: Php): Php =
    Php.Entries(entries(terms).filter:
      case (code: LuaString, _) => TermLanguages.isKnown(code.utf8)
      case _                    => false)

  private def changed(all: Php)(change: Php => Php): Php = all match
    case Php.Entries(all) => Php.Entries(all.map((key, value) => key -> change(value)))
    case other            => other

  private def changedIn(all: Php, name: String)(change: Php => Php): Php =
    val key = LuaString.of(name)
    Php.Entries(entries(all).map:
      case (`key`, value) => key -> change(value)
      case other          => other)

  /** Without the hashes that a module does not get: only qualifiers and references have theirs. */
  private def statement(value: Php): Php =
    val withoutHash = (snak: Php) => Php.Entries(entries(snak).filterNot((key, _) => key == Hash))
    changedIn(changedIn(value, "mainsnak")(withoutHash), "references")(
      changed(_)(changedIn(_, "snaks")(changed(_)(changed(_)(withoutHash))))
    )

  private def link(value: Php): Php =
    made(Vector("site", "title", "badges").flatMap(name => field(value, name).map(name -> _))*)

  /** With every list in it beginning at 1. */
  private def fromOne(value: Php): Php = value match
    case Php.Entries(all) =>
      val isList = all.headOption.exists((key, _) => key == 0L)
      Php.Entries(all.map:
        case (at: Long, one) if isList => (at + 1) -> fromOne(one)
        case (key, one)                => key -> fromOne(one))
    case other => other
