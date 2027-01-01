package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** An item a person's statement names, with its Ukrainian label, else its English one, and its
  * uk.wikipedia article.
  */
final case class Named(item: EntityId, label: Option[String], article: Option[PageTitle])

/** A year of death as Wikidata states it, with its precision
  * ([[ua.org.wikimedia.mediawiki4s.item.TimePrecision]]); of a precision coarser than a year,
  * `year` is not the year of death.
  */
final case class DeathDate(year: Int, precision: Int)

/** What the sources say of one candidate.
  *
  * @param labels
  *   by language: `uk`, `en`, `ru`
  * @param description
  *   the Ukrainian one
  * @param names
  *   labels and English aliases, for matching text
  * @param article
  *   on uk.wikipedia
  * @param wikisource
  *   the author's page on uk.wikisource
  * @param died
  *   the best statements of P570
  * @param works
  *   notable works (P800) only
  * @param commonsCategory
  *   P373
  * @param commonsCreator
  *   P1472
  * @param views
  *   of the uk.wikipedia article by users, over the year before the list's
  */
final case class Person(
    item: EntityId,
    labels: Map[String, String],
    description: Option[String],
    names: Vector[String],
    article: Option[PageTitle],
    wikisource: Option[PageTitle],
    born: Option[Int],
    died: Vector[DeathDate],
    occupations: Vector[Named],
    works: Vector[Named],
    commonsCategory: Option[String],
    commonsCreator: Option[String],
    esu: Option[String],
    vue: Option[String],
    sitelinks: Int,
    views: Long,
    sources: Vector[Source]
)

/** Why one of the year's dead on Wikidata is a candidate: an article in uk.wikipedia, a birth or a
  * death in Ukraine, its citizenship, or Ukrainian or Crimean Tatar as a language.
  */
enum Tie:
  case Article, Born, Died, Citizen, Language

/** Where a candidate, or a fact of one, comes from. */
enum Source:

  /** uk.wikipedia's `Категорія:Померли {year}`. */
  case DiedCategory(year: Int)

  /** Wikidata's dump of the day `dump`, by which the person died in `year`. It names a candidate
    * and is no source of the year: that is asked of the item as it is now.
    */
  case WikidataDump(dump: LocalDate, year: Int, ties: Vector[Tie])

  /** uk.wikipedia's `Категорія:Посмертно реабілітовані`. */
  case PosthumouslyRehabilitated

  /** The field `реабілітація` of the author template of a page of uk.wikisource: its first year,
    * `None` where it writes no year.
    */
  case WikisourceAuthor(page: PageTitle, rehabilitated: Option[Int])

  /** A pattern over the text of an article: a hint, never a source of the year. */
  case WikipediaHint(article: PageTitle, year: Int)

  /** Added by the decisions file. */
  case Decided
