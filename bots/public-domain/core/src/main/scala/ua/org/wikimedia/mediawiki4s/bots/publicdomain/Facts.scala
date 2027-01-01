package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import java.time.LocalDate

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.TimeValue
import ua.org.wikimedia.mediawiki4s.pageviews.{Agent, PageviewsApi}
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikibase.model.{
  EntityLookup,
  Statement,
  StatementValue,
  Statements
}
import ua.org.wikimedia.mediawiki4s.wikibase.{WbGetEntities, WbGetEntitiesParams}

/** The people of the found items.
  *
  * @param missing
  *   the found items that give no person: Wikidata has none of that id, or its statements cannot be
  *   read
  */
final case class People(people: Vector[Person], missing: Vector[EntityId])

/** What Wikidata says of the candidates, and how often their articles are read. */
object Facts:

  /** `date of birth` */
  private val Born = property("P569")

  /** `date of death` */
  private val Died = property("P570")

  /** `occupation` */
  private val Occupation = property("P106")

  /** `notable work` */
  private val NotableWork = property("P800")

  /** `Commons category` */
  private val CommonsCategory = property("P373")

  /** `Commons Creator page` */
  private val CommonsCreator = property("P1472")

  /** `Encyclopedia of Modern Ukraine ID` */
  private val Esu = property("P4613")

  /** `Great Ukrainian Encyclopedia Online ID` */
  private val Vue = property("P9765")

  private val Ukrainian = "uk"
  private val English = "en"
  private val Russian = "ru"
  private val PersonLanguages = Vector(Ukrainian, English, Russian)
  private val NamedLanguages = Vector(Ukrainian, English)
  private val UkWikipedia = "ukwiki"
  private val UkWikisource = "ukwikisource"
  private val ViewedWiki = "uk.wikipedia"

  private val PersonFields =
    WbGetEntities.identity ++ WbGetEntities.labels ++ WbGetEntities.descriptions ++
      WbGetEntities.aliases ++ WbGetEntities.claims ++ WbGetEntities.sitelinks

  private val NamedFields =
    WbGetEntities.identity ++ WbGetEntities.labels ++ WbGetEntities.sitelinks

  /** What one item says, before its occupations and works are named. */
  private final case class Read(
      item: EntityId,
      labels: Map[String, String],
      description: Option[String],
      aliases: Vector[String],
      links: Map[String, PageTitle],
      sitelinks: Int,
      claims: Map[EntityId, Vector[Statement]]
  ):
    def best(property: EntityId): Vector[StatementValue] =
      Statements.best(claims.getOrElse(property, Vector.empty)).map(_.value)

    def times(property: EntityId): Vector[TimeValue] =
      best(property).collect { case StatementValue.Time(value) => value }

    def items(property: EntityId): Vector[EntityId] =
      best(property).collect { case StatementValue.Item(id) => id }.distinct

    def text(property: EntityId): Option[String] =
      best(property).collectFirst { case StatementValue.Text(value) => value }

  /** One person for each distinct item of `found`, in the order of `found`, with the sources of all
    * that name it; an item that redirects is the one it redirects to. A found item that gives no
    * person is in `missing`, never dropped. The views are those of the uk.wikipedia article over
    * the year before `year`.
    */
  def people(
      wikidata: Wiki[Identity],
      views: PageviewsApi,
      found: Vector[Found],
      year: Int
  ): People =
    val asked = found.map(_.item).distinct
    val entities = readAll(wikidata, asked)
    val (missing, answered) = asked.partitionMap(id => entities.get(id).toRight(id))
    val names = namesOf(wikidata, answered.flatMap(named))
    val byItem = found.groupBy(one => entities.get(one.item).map(_.item))
    val people = answered.distinctBy(_.item).map { read =>
      val own = byItem.getOrElse(Some(read.item), Vector.empty)
      person(read, own, names, views, year)
    }
    People(people, missing)

  private def person(
      read: Read,
      found: Vector[Found],
      names: Map[EntityId, Named],
      views: PageviewsApi,
      year: Int
  ): Person =
    val article = read.links.get(UkWikipedia).orElse(found.flatMap(_.article).headOption)
    val labelled = PersonLanguages.flatMap(read.labels.get)
    def of(property: EntityId) =
      read.items(property).map(id => names.getOrElse(id, Named(id, None, None)))
    Person(
      item = read.item,
      labels = read.labels,
      description = read.description,
      names = (labelled ++ read.aliases).distinct,
      article = article,
      wikisource = read.links.get(UkWikisource).orElse(found.flatMap(_.wikisource).headOption),
      born = read.times(Born).filter(_.yearKnown).flatMap(yearOf).headOption,
      died = read.times(Died).flatMap(deathDate),
      occupations = of(Occupation),
      works = of(NotableWork),
      commonsCategory = read.text(CommonsCategory),
      commonsCreator = read.text(CommonsCreator),
      esu = read.text(Esu),
      vue = read.text(Vue),
      sitelinks = read.sitelinks,
      views = article.fold(0L)(viewsOf(views, _, year - 1)),
      sources = found.flatMap(_.sources).distinct
    )

  /** The year as written, also where the precision is coarser than a year, so that the term can
    * tell a vague date from none.
    */
  private def deathDate(time: TimeValue): Option[DeathDate] =
    yearOf(time).map(DeathDate(_, time.precision))

  /** `None` for a year of no person, beyond an `Int`. */
  private def yearOf(time: TimeValue): Option[Int] =
    Option.when(time.year.isValidInt)(time.year.toInt)

  private def viewsOf(views: PageviewsApi, article: PageTitle, year: Int): Long =
    val (first, last) =
      (LocalDate.ofYearDay(year, 1), LocalDate.ofYearDay(year + 1, 1).minusDays(1))
    views.article(ViewedWiki, article, Agent.User, first, last)

  private def named(read: Read): Vector[EntityId] =
    read.items(Occupation) ++ read.items(NotableWork)

  /** The items of `ids` that can be read, by the id asked for. */
  private def readAll(wikidata: Wiki[Identity], ids: Vector[EntityId]): Map[EntityId, Read] =
    batched(wikidata, ids) { some =>
      val params = WbGetEntitiesParams().ids(some*).languages(PersonLanguages*)
      wikidata.call(WbGetEntities(PersonFields, params)).flatMap {
        case EntityLookup.Found(row) =>
          val claims = row.claims.fold(Right(Map.empty))(Statements.read)
          for
            asked <- EntityId.parse(row.redirectedFrom.getOrElse(row.id))
            item <- EntityId.parse(row.id)
            statements <- claims.toOption
          yield
            val links = linksOf(row.sitelinks)
            asked -> Read(
              item,
              termsOf(row.labels),
              termsOf(row.descriptions).get(Ukrainian),
              aliasesOf(row.aliases),
              links,
              row.sitelinks.flatMap(_.objOpt).fold(0)(_.size),
              statements
            )
        case EntityLookup.MissingId(_) | EntityLookup.MissingTitle(_, _) => None
      }
    }

  /** The occupations and works of `ids` with their names; one that Wikidata lacks is left out. */
  private def namesOf(wikidata: Wiki[Identity], ids: Vector[EntityId]): Map[EntityId, Named] =
    batched(wikidata, ids.distinct) { some =>
      val params = WbGetEntitiesParams()
        .ids(some*)
        .languages(NamedLanguages*)
        .sitefilter(UkWikipedia)
      wikidata.call(WbGetEntities(NamedFields, params)).flatMap {
        case EntityLookup.Found(row) =>
          val labels = termsOf(row.labels)
          val label = NamedLanguages.flatMap(labels.get).headOption
          val article = linksOf(row.sitelinks).get(UkWikipedia)
          EntityId
            .parse(row.redirectedFrom.getOrElse(row.id))
            .map(id => id -> Named(id, label, article))
        case EntityLookup.MissingId(_) | EntityLookup.MissingTitle(_, _) => None
      }
    }

  private def batched[A](wiki: Wiki[Identity], ids: Vector[EntityId])(
      ask: Vector[String] => Vector[(EntityId, A)]
  ): Map[EntityId, A] =
    ids.map(_.value).grouped(wiki.multiValueLimit).flatMap(ask).toMap

  /** The values of `{"uk": {"language": "uk", "value": …}, …}`; PHP writes an empty one as `[]`. */
  private def termsOf(json: Option[ujson.Value]): Map[String, String] =
    entries(json).flatMap((language, term) => valueOf(term, "value").map(language -> _)).toMap

  private def aliasesOf(json: Option[ujson.Value]): Vector[String] =
    entries(json)
      .collect { case (English, list) => list.arrOpt.toVector.flatten }
      .flatten
      .flatMap(valueOf(_, "value"))

  private def linksOf(json: Option[ujson.Value]): Map[String, PageTitle] =
    entries(json)
      .flatMap((site, link) => valueOf(link, "title").map(title => site -> PageTitle(title)))
      .toMap

  private def entries(json: Option[ujson.Value]): Vector[(String, ujson.Value)] =
    json.flatMap(_.objOpt).fold(Vector.empty)(_.toVector)

  private def valueOf(json: ujson.Value, key: String): Option[String] =
    json.objOpt.flatMap(_.get(key)).flatMap(_.strOpt)

  private def property(id: String): EntityId =
    EntityId.parse(id).getOrElse(throw IllegalArgumentException(s"$id is not an entity id"))
