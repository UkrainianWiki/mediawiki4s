package ua.org.wikimedia.mediawiki4s.bots.popular.cards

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

  /** For each title the operator's name, else the source's label, else the title itself. */
  def names(
      titles: Vector[String],
      source: NameSource,
      overrides: Map[String, String]
  ): Vector[String] =
    val labels = source.labels(titles.filterNot(overrides.contains))
    titles.map(title => overrides.getOrElse(title, labels.getOrElse(title, title)))
