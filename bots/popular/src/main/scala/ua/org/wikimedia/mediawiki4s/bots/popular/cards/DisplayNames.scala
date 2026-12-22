package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.util.Locale

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.wikibase.model.EntityLookup
import ua.org.wikimedia.mediawiki4s.wikibase.{WbGetEntities, WbGetEntitiesParams}

/** Short names for articles, by title; a title without one is left out. */
trait NameSource:
  def labels(titles: Vector[String]): Map[String, String]

/** The label, in `language`, of the Wikidata item each title of the wiki `site` belongs to. */
final class WikidataNames(wikidata: Wiki[Identity], site: String, language: String)
    extends NameSource:

  def labels(titles: Vector[String]): Map[String, String] =
    titles
      .grouped(WbGetEntities.MaxIds)
      .flatMap { chunk =>
        val params = WbGetEntitiesParams()
          .sites(site)
          .titles(chunk*)
          .languages(language)
          .sitefilter(site)
        wikidata
          .call(WbGetEntities(WbGetEntities.labels ++ WbGetEntities.sitelinks, params))
          .collect { case EntityLookup.Found(entity) =>
            labelled(entity.sitelinks, entity.labels)
          }
          .flatten
      }
      .toMap

  private def labelled(
      sitelinks: Option[ujson.Value],
      labels: Option[ujson.Value]
  ): Option[(String, String)] =
    for
      title <- sitelinks.flatMap(valueAt(_, site, "title"))
      label <- labels.flatMap(valueAt(_, language, "value"))
    yield title -> label

  /** `json[key][field]` as a string; PHP writes an empty object as `[]`. */
  private def valueAt(json: ujson.Value, key: String, field: String): Option[String] =
    json.objOpt.flatMap(_.get(key)).flatMap(_.objOpt).flatMap(_.get(field)).flatMap(_.strOpt)

/** A card's name for an article, with the full name it was shortened from. */
final case class DisplayName(name: String, shortenedFrom: Option[String])

object DisplayNames:
  private val TitleAndName = 2

  /** The lines of a file of names: a title, a tab, the name; `_` in a title is a space; blank lines
    * and lines that start with `#` are skipped, and so is a line without a tab.
    */
  def read(lines: Seq[String]): Map[String, String] =
    lines
      .filterNot(line => line.isBlank || line.startsWith("#"))
      .flatMap(line =>
        line.split("\t", TitleAndName) match
          case Array(title, name) if name.trim.nonEmpty =>
            Some(title.replace('_', ' ').trim -> name.trim)
          case _ => None
      )
      .toMap

  /** Wikidata writes a label in lower case but for proper names (`українська мова`); a card names
    * an article as its title does, with a capital.
    */
  private def capitalised(label: String, language: String): String =
    if label.isEmpty then label
    else
      val first = label.offsetByCodePoints(0, 1)
      label.substring(0, first).toUpperCase(Locale.forLanguageTag(language)) + label.substring(
        first
      )

  /** For each title the operator's name as it is, else the source's label or the title itself,
    * without a person's patronymic in `language` ([[PersonNames]]).
    */
  def names(
      titles: Vector[String],
      source: NameSource,
      overrides: Map[String, String],
      language: String
  ): Vector[DisplayName] =
    val labels = source.labels(titles.filterNot(overrides.contains))
    titles.map(title =>
      overrides.get(title) match
        case Some(name) => DisplayName(name, None)
        case None       =>
          val full = labels.get(title).fold(title)(capitalised(_, language))
          PersonNames
            .shortened(full, language)
            .fold(DisplayName(full, None))(short => DisplayName(short, Some(full)))
    )
