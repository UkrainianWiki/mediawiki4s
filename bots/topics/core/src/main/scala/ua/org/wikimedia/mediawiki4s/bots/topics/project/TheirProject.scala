package ua.org.wikimedia.mediawiki4s.bots.topics.project

import java.nio.file.Path
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A project of another wiki, as a topic's file names it: `en.wikipedia`, `Chess`. */
final case class ProjectName(wiki: String, project: String):

  /** `Chess of en.wikipedia`. */
  def text: String = s"$project of $wiki"

/** An article of another wiki that a project there has marked as its own.
  *
  * @param quality
  *   the project's word for how good it is, as that wiki writes it; `None` when it gives none
  * @param importance
  *   the project's word for how much it matters, likewise
  */
final case class TheirArticle(
    title: PageTitle,
    item: Option[ItemId],
    quality: Option[String],
    importance: Option[String]
)

/** The articles of a project of another wiki, as they were on the day `date`.
  *
  * @param source
  *   where they were read from, [[ProjectSource.line]]
  */
final case class TheirProject(
    name: ProjectName,
    date: LocalDate,
    source: String,
    articles: Vector[TheirArticle]
):

  /** How many articles have no Wikidata item, so that nothing can be said of them here. */
  def withoutItem: Int = articles.count(_.item.isEmpty)

object TheirProject:

  /** Keeps `project` in `file`, whole or not at all. */
  def save(project: TheirProject, file: Path): Unit = TheirProjectFile.write(project, file)

  /** The project kept in `file`; `None` when the file is not there or cannot be read. */
  def load(file: Path): Option[TheirProject] = TheirProjectFile.read(file)
