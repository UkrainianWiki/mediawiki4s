package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.{Duration, Instant}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}
import java.util.concurrent.locks.ReentrantLock

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, EntitySource, Summary}
import ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikibase.*
import ua.org.wikimedia.mediawiki4s.wikibase.model.{EntityLookup, UsedEntity}
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.*
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki, WikiError}

/** The items and properties that the pages of `wiki` need, asked of Wikidata, `repository`, through
  * its API. Items are kept for [[LiveWiki.KeptFor]], properties for
  * [[LiveEntities.PropertiesKeptFor]]: they are few, change little and are needed by most pages, so
  * a change of one shows that much later. That there is no such property is known for as short as
  * an item.
  *
  * [[expect]] asks at once for all that a saved page takes; what it does not foresee is asked for
  * when it is needed. When Wikidata does not answer, nothing is thrown: what is not known is left
  * out, which a page tells as a problem, and for [[LiveEntities.Pause]] nothing more is asked, by
  * whatever page. Several threads may use one; it is asked one question at a time, and a thread
  * that waits for its turn can be interrupted.
  *
  * @param site
  *   what Wikidata calls the wiki, `ukwiki`
  */
final class LiveEntities private[api] (
    wiki: Wiki[Identity],
    repository: Wiki[Identity],
    site: => String,
    clock: () => Instant,
    room: Long
) extends EntitySource:

  import LiveEntities.*

  def this(
      wiki: Wiki[Identity],
      repository: Wiki[Identity],
      site: => String,
      clock: () => Instant
  ) = this(wiki, repository, site, clock, LiveEntities.MostWhole)

  private val wholes =
    val shelves = shelvesOf[Whole](room, MostProperties)(_.summary.isThere)
    Kept.onShelves[EntityId, Whole](clock, shelves, _.weight)(wholesOf)
  // What is kept of an entity depends on the languages asked for, so [[ask]] fills it
  private val names =
    val shelves = shelvesOf[Named](Kept.Most, Kept.Most)(_.summary.exists(_.isThere))
    Kept.onShelves[EntityId, Named](clock, shelves)(_ => Map.empty)
  // By a property whose statements a page reads the others of the page: modules read the property
  // itself too, one after another, for its type or for the address to which identifiers lead
  private val companions = Kept[EntityId, Vector[EntityId]](clock)(_ => Map.empty)
  private val items = Kept[(String, String), Option[EntityId]](clock)(itemsAt)
  private val labelled =
    val shelf = Kept.Shelf[Option[EntityId]](Kept.Most, propertiesKeptIf(_.isDefined))
    Kept.onShelves[(String, String), Option[EntityId]](clock, _ => shelf)(propertiesCalled)
  private val usages = Kept[PageTitle, Vector[UsedEntity]](clock)(usagesOf)

  private val turn = ReentrantLock()
  private val silentUntil = AtomicReference(Instant.MIN)
  private val isWithout = AtomicBoolean()

  /** Asks for what the wiki knows the saved `page` to take. What cannot be had is left for whoever
    * needs it.
    */
  def expect(page: PageTitle): Unit =
    if !isWithout.get then
      try usages(Vector(page)).get(page).filter(_.nonEmpty).foreach(expectAll(page, _))
      catch
        case _: ModuleUnavailable => isWithout.set(true)
        case _: WikiError         => ()

  private def expectAll(page: PageTitle, used: Vector[UsedEntity]): Unit =
    val known = used.flatMap(one => EntityId.parse(one.entity).map(_ -> one.aspects))
    val (whole, named) = known.partition((_, aspects) => aspects.exists(isOfWhole))
    val ofNames =
      for
        (_, aspects) <- named
        aspect <- aspects
        language <- languageOf(aspect)
      yield language
    val properties =
      for
        (_, aspects) <- whole
        aspect <- aspects
        property <- propertyOf(aspect)
      yield property
    entities(whole.map((id, _) => id)): Unit
    keepCompanions(whole)
    val languages = TermLanguages.chain(wiki.site.info.general.lang) ++ ofNames
    // Whether there is a property is asked before its statements are read
    val ids = named.map((id, _) => id) ++ properties
    summaries(ids.distinct, languages.distinct, Vector(site)): Unit
    val own = known.map((id, _) => id).find(pageOf(_).contains(page.value))
    own.foreach(id => items.keep(Map((site, page.value) -> Some(id))))

  private def keepCompanions(used: Vector[(EntityId, Vector[String])]): Unit =
    val ofItems =
      for
        (id, aspects) <- used
        // The wiki names no property when there are many
        if aspects.exists(aspect => isOfWhole(aspect) && propertyOf(aspect).isEmpty)
        one <- wholes.here(Vector(id)).get(id).toVector
        property <- one.properties
      yield property
    val known =
      wholes.here(used.map((id, _) => id)).valuesIterator.flatMap(_.properties).toSet
    // Those that the wiki names come first, also where the item has no statements of them: a module
    // reads them all the same
    val named =
      for
        (_, aspects) <- used
        id <- aspects.flatMap(propertyOf)
      yield ReadProperty(id, known(ReadProperty(id, isOfIdentifiers = true)))
    // A page that shows one identifier shows most of them, and one with an infobox may show none
    for group <- (named ++ ofItems).distinct.groupMap(_.isOfIdentifiers)(_.id).values do
      companions.keep(group.map(_ -> group).toMap)

  /** The page here of an entity that was asked for. */
  private def pageOf(id: EntityId): Option[String] =
    val told = wholes.here(Vector(id)).get(id).map(_.summary)
    told
      .orElse(names.here(Vector(id)).get(id).flatMap(_.summary))
      .filter(_.mergedInto.isEmpty)
      .flatMap(_.pages.get(site))

  def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
    val left = wholes.lacks(ids)
    val beside = companions.here(left).valuesIterator.flatten.toVector.distinct.diff(ids)
    val room = WholeAtOnce - left.size
    asked(wholes, ids ++ wholes.lacks(beside).take(room), WholeAtOnce).view
      .filterKeys(ids.contains)
      .mapValues(_.answer)
      .toMap

  override def summaries(
      ids: Vector[EntityId],
      languages: Vector[String],
      sites: Vector[String]
  ): Map[EntityId, Summary] =
    val whole = wholes.here(ids).view.mapValues(_.summary).toMap
    val left = ids.distinct.filterNot(whole.contains)
    val here = named(left, languages, sites)
    val told =
      if here.size == left.size then here else inTurn(namedAnew(left, languages, sites))
    told.collect { case (id, Named(Some(summary), _, _)) => id -> summary } ++ whole

  /** What is known of the names of `ids`, where it is in all of `languages` and `sites`. */
  private def named(
      ids: Vector[EntityId],
      languages: Vector[String],
      sites: Vector[String]
  ): Map[EntityId, Named] = names.here(ids).filter((_, one) => one.covers(languages, sites))

  /** The same after asking for what is not known. Only for the thread whose turn it is: what
    * another was told while this one waited is not asked for again, and is not lost either, as an
    * entity is asked for in the languages in which it is known too.
    */
  private def namedAnew(
      ids: Vector[EntityId],
      languages: Vector[String],
      sites: Vector[String]
  ): Map[EntityId, Named] =
    val here = named(ids, languages, sites)
    ids
      .filterNot(here.contains)
      .groupBy: id =>
        val before = names.here(Vector(id)).get(id)
        Wanted(
          (languages ++ before.fold(Vector.empty)(_.languages)).distinct,
          (sites ++ before.fold(Vector.empty)(_.sites)).distinct
        )
      .foreach: (wanted, some) =>
        some.grouped(repository.multiValueLimit).foreach(group => tried(ask(group, wanted)))
    named(ids, languages, sites)

  /** Asks for the names and pages of `ids` that are `wanted`, and keeps them. */
  private def ask(ids: Vector[EntityId], wanted: Wanted): Unit =
    // More languages or wikis than a request may name are asked for by naming none, which is all
    val languages = Some(wanted.languages).filter(_.size <= repository.multiValueLimit)
    val sites = Some(wanted.sites).filter(_.size <= repository.multiValueLimit)
    def params(some: Vector[EntityId]) =
      val named = WbGetEntitiesParams().ids(some.map(_.value)*)
      val inLanguages = languages.fold(named)(all => named.languages(all*))
      sites.fold(inLanguages)(all => inLanguages.sitefilter(all*))
    val found = eachOf(ids): some =>
      repository
        .call(WbGetEntities(NameFields, params(some)))
        .flatMap:
          case EntityLookup.Found(row) =>
            val fields = fieldsOf(
              "labels" -> row.labels,
              "descriptions" -> row.descriptions,
              "sitelinks" -> row.sitelinks
            )
            val summary = EntityJson.summaryOf(fields.toMap)
            withMerged(row.id, row.redirectedFrom, summary)(into => summary.copy(mergedInto = into))
          case EntityLookup.MissingId(id)      => EntityId.parse(id).map(_ -> Summary.Missing)
          case EntityLookup.MissingTitle(_, _) => None
        .toMap
    val beside = names.lacks(found.keySet.diff(ids.toSet).toVector)
    names.keep(
      (ids ++ beside).map(id => id -> Named(found.get(id), wanted.languages, wanted.sites)).toMap
    )

  def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] =
    val found = itemsWith(site, titles.map(_.value))
    titles.flatMap(title => found.get(title.value).map(title -> _)).toMap

  override def itemsWith(
      site: String,
      titles: Vector[String]
  ): Map[String, Option[EntityId]] = ofTexts(items, titles, repository.multiValueLimit)(site -> _)

  /** Those whose label in `language` is the very text. They are looked for in Wikidata's search,
    * which may not know a label of the last minutes yet.
    */
  override def properties(
      labels: Vector[String],
      language: String
  ): Map[String, Option[EntityId]] = ofTexts(labelled, labels, 1)(_ -> language)

  /** What `kept` has for each of `texts` by its key, asked `atOnce` at a time; nothing for a blank
    * one.
    */
  private def ofTexts[K](kept: Kept[K, Option[EntityId]], texts: Vector[String], atOnce: Int)(
      keyOf: String => K
  ): Map[String, Option[EntityId]] =
    val (blank, asking) = texts.partition(_.isBlank)
    val found = asked(kept, asking.map(keyOf), atOnce)
    asking.flatMap(text => found.get(keyOf(text)).map(text -> _)).toMap ++ blank.map(_ -> None)

  /** What `kept` tells of `keys`, those it lacks asked for `atOnce` at a time; one that Wikidata
    * does not tell of is left out.
    */
  private def asked[K, V](kept: Kept[K, V], keys: Vector[K], atOnce: Int): Map[K, V] =
    val here = kept.here(keys)
    kept
      .lacks(keys)
      .grouped(atOnce)
      .foldLeft(here): (known, some) =>
        known ++ tried(kept(some, keys.toSet)).getOrElse(Map.empty)

  /** What `question` gives; `None` when Wikidata does not answer, or is not to be asked now. That
    * is looked at when it is this question's turn: those that waited behind one without an answer
    * do not each wait for theirs.
    */
  private def tried[A](question: => A): Option[A] =
    inTurn:
      try if isWithout.get || clock().isBefore(silentUntil.get) then None else Some(question)
      catch
        // it answers, though not this
        case _: ApiError  => None
        case _: WikiError =>
          silentUntil.set(clock().plus(Pause))
          None

  /** `body` when no other thread asks; a body may take its turn again. */
  private def inTurn[A](body: => A): A =
    turn.lockInterruptibly()
    try body
    finally turn.unlock()

  /** The answers of `question` to all of `ids`. For one that it refuses, such as an item merged
    * into one that was merged itself, Wikidata refuses all: then each half is asked for by itself,
    * until those refused are alone, and they are left out.
    */
  private def eachOf[V](ids: Vector[EntityId])(
      question: Vector[EntityId] => Map[EntityId, V]
  ): Map[EntityId, V] =
    try question(ids)
    catch
      case error: ApiError if Refusals(error.code) =>
        if ids.sizeIs <= 1 then Map.empty
        else
          val (some, others) = ids.splitAt(ids.size / Halves)
          eachOf(some)(question) ++ eachOf(others)(question)

  private def wholesOf(ids: Vector[EntityId]): Map[EntityId, Whole] =
    eachOf(ids): some =>
      repository
        .call(WbGetEntities.byIds(some.map(_.value), WholeFields))
        .flatMap:
          case EntityLookup.Found(row) =>
            val json = ujson.Obj.from(
              Vector("type" -> ujson.Str(row.entityType), "id" -> ujson.Str(row.id)) ++
                row.datatype.map(kind => "datatype" -> ujson.Str(kind)) ++
                fieldsOf(
                  "labels" -> row.labels,
                  "descriptions" -> row.descriptions,
                  "aliases" -> row.aliases,
                  "claims" -> row.claims,
                  "sitelinks" -> row.sitelinks
                )
            )
            val summary = EntityJson.summaryOf(json.value)
            val itself =
              Whole(EntityAnswer.Found(ujson.write(json)), summary, propertiesIn(row.claims))
            withMerged(row.id, row.redirectedFrom, itself):
              _.fold(itself): into =>
                Whole(
                  EntityAnswer.Redirect(into),
                  summary.copy(mergedInto = Some(into)),
                  Vector.empty
                )
          case EntityLookup.MissingId(id) =>
            EntityId.parse(id).map(_ -> Whole(EntityAnswer.Missing, Summary.Missing, Vector.empty))
          case EntityLookup.MissingTitle(_, _) => None
        .toMap

  private def itemsAt(
      keys: Vector[(String, String)]
  ): Map[(String, String), Option[EntityId]] =
    keys
      .groupMap((site, _) => site)((_, title) => title)
      .flatMap: (site, titles) =>
        val byPage = titles.groupBy(PageTitle(_))
        val pages = titles.map(PageTitle(_)).distinct
        val params = WbGetEntitiesParams().sites(site).titles(pages*).sitefilter(site)
        val found =
          try
            repository
              .call(WbGetEntities(LinkFields, params))
              .flatMap:
                case EntityLookup.Found(row) =>
                  val links = EntityJson.summaryOf(fieldsOf("sitelinks" -> row.sitelinks).toMap)
                  links.pages.get(site).map(PageTitle(_) -> EntityId.parse(row.id))
                case EntityLookup.MissingTitle(_, title) => Some(title -> None)
                case EntityLookup.MissingId(_)           => None
          catch
            // Wikidata has no such wiki
            case error: ApiError if error.code == NoSuchSite => byPage.keys.map(_ -> None)
        for
          (page, item) <- found
          title <- byPage.getOrElse(page, Vector.empty)
        yield (site, title) -> item

  private def propertiesCalled(
      keys: Vector[(String, String)]
  ): Map[(String, String), Option[EntityId]] =
    keys
      .flatMap: (label, language) =>
        val params = WbSearchEntitiesParams(label, language)
          .strictlanguage()
          .`type`(WbSearchEntitiesParams.Type.Property)
        val hits = repository.call(WbSearchEntities(params)).hits
        val very = hits.find: hit =>
          hit.matchType == LabelMatch && hit.matchLanguage.contains(language) &&
            hit.matchText == label
        // It may be among the hits that did not fit
        if very.isEmpty && hits.sizeIs >= MostHits then None
        else Some((label, language) -> very.flatMap(hit => EntityId.parse(hit.id)))
      .toMap

  private def usagesOf(pages: Vector[PageTitle]): Map[PageTitle, Vector[UsedEntity]] =
    val found = for
      batch <- wiki.query.titles(pages).prop(WbEntityUsage()).batches.all
      known = batch.pages.collect { case PageResult.Found(_, _, title, page, _) =>
        title -> page.wbentityusage
      }.toMap
      page <- pages
      used <- known.get(batch.titles.resolve(page))
    yield page -> used
    found.toMap

object LiveEntities:

  /** How long nothing is asked of a Wikidata that did not answer: short, so that a page soon has
    * its items again.
    */
  val Pause: Duration = Duration.ofSeconds(10)

  /** How long what was told of a property is used again. */
  val PropertiesKeptFor: Duration = Duration.ofDays(1)

  /** How much of whole properties is held, in bytes: a common one is 90,000 letters of JSON, so 350
    * of them or more fit, and no item pushes them out.
    */
  private val MostProperties: Long = 64L * 1024 * 1024

  /** How much of whole items is held, in bytes, unless one page takes more. */
  private[api] val MostWhole: Long = 64L * 1024 * 1024

  /** An answer of ten whole items is a megabyte or a few: a big country alone is over one. */
  private val WholeAtOnce = 10

  /** The hits of one answer of the search. */
  private val MostHits = 50

  /** Items and properties each in a room of their own; `isThere` tells what is not known to be
    * missing.
    */
  private def shelvesOf[V](items: Long, properties: Long)(
      isThere: V => Boolean
  ): EntityId => Kept.Shelf[V] =
    val ofItems = Kept.Shelf[V](items, _ => LiveWiki.KeptFor)
    val ofProperties = Kept.Shelf[V](properties, propertiesKeptIf(isThere))
    id => if id.isProperty then ofProperties else ofItems

  private def propertiesKeptIf[V](isThere: V => Boolean)(value: V): Duration =
    if isThere(value) then PropertiesKeptFor else LiveWiki.KeptFor

  private val LabelMatch = "label"
  private val Identifier = "external-id"

  /** The codes with which one entity makes Wikidata refuse all that were asked for with it. */
  private val Refusals = Set("unresolved-redirect", "no-such-entity")

  private val Halves = 2

  private val NoSuchSite = "param-missing"

  private val NameFields = WbGetEntities.identity ++ WbGetEntities.labels ++
    WbGetEntities.descriptions ++ WbGetEntities.sitelinks

  private val LinkFields = WbGetEntities.identity ++ WbGetEntities.sitelinks

  private val WholeFields = NameFields ++ WbGetEntities.aliases ++ WbGetEntities.claims ++
    WbGetEntities.datatype

  /** Whether a page that uses `aspect` of an entity reads it whole: its statements (`C`, `C.P31`),
    * all of it (`X`) or something else of it (`O`).
    */
  private def isOfWhole(aspect: String): Boolean =
    aspect.startsWith("C") || aspect == "O" || aspect == "X"

  /** The property whose statements a page reads (`C.P31`). */
  private def propertyOf(aspect: String): Option[EntityId] = aspect match
    case s"C.$property" => EntityId.parse(property)
    case _              => None

  /** The language of a label (`L.uk`) or a description (`D.uk`). */
  private def languageOf(aspect: String): Option[String] = aspect match
    case s"L.$language" => Some(language)
    case s"D.$language" => Some(language)
    case _              => None

  private def fieldsOf(fields: (String, Option[ujson.Value])*): Vector[(String, ujson.Value)] =
    fields.toVector.flatMap((name, value) => value.map(name -> _))

  /** `itself` for the entity `id`, and for `from`, when that was asked for and is merged into it,
    * what `of` makes for the entity it leads to.
    */
  private def withMerged[V](id: String, from: Option[String], itself: V)(
      of: Option[EntityId] => V
  ): Vector[(EntityId, V)] =
    val own = EntityId.parse(id)
    (own.map(_ -> itself) ++ from.flatMap(EntityId.parse).map(_ -> of(own))).toVector

  /** The properties of which `claims` has statements. */
  private def propertiesIn(claims: Option[ujson.Value]): Vector[ReadProperty] =
    for
      (property, statements) <- claims.flatMap(_.objOpt).toVector.flatten
      statement <- statements.arrOpt.flatMap(_.headOption)
      snak <- statement.objOpt.flatMap(_.get("mainsnak")).flatMap(_.objOpt)
      id <- EntityId.parse(property)
    yield ReadProperty(id, snak.get("datatype").flatMap(_.strOpt).contains(Identifier))

  /** @param isOfIdentifiers
    *   whether its values are identifiers in some catalogue
    */
  private final case class ReadProperty(id: EntityId, isOfIdentifiers: Boolean)

  /** An entity that was asked for whole, with the properties of its statements. */
  private final case class Whole(
      answer: EntityAnswer,
      summary: Summary,
      properties: Vector[ReadProperty]
  ):

    /** The bytes of it, roughly. */
    def weight: Long =
      val names = Vector(summary.labels, summary.descriptions, summary.pages)
      val text = names.flatMap(_.values).map(_.length.toLong).sum + (answer match
        case EntityAnswer.Found(json) => json.length.toLong
        case _                        => 0L)
      1 + text * Character.BYTES

  private final case class Wanted(languages: Vector[String], sites: Vector[String])

  /** What was told of an entity that was asked for in `languages` and with its pages on `sites`;
    * `None` when Wikidata refused to tell.
    */
  private final case class Named(
      summary: Option[Summary],
      languages: Vector[String],
      sites: Vector[String]
  ):
    def covers(moreLanguages: Vector[String], moreSites: Vector[String]): Boolean =
      summary.isEmpty ||
        moreLanguages.forall(languages.contains) && moreSites.forall(sites.contains)
