package ua.org.wikimedia.mediawiki4s.bots.topics.project

import scala.concurrent.duration.DurationInt

import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.replicas.{Access, AssessedPage, Replicas}
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** The wikis' replicas, of which `read` gives the pages of a project. One question gives what takes
  * the wiki's API many, and the articles are the same. A rating with one word alone comes only from
  * here, since the API then leaves out both.
  */
final class ReplicaProjects(read: ProjectName => Vector[AssessedPage]) extends ProjectSource:

  val line: String = "the replicas"

  def articles(name: ProjectName): Vector[TheirArticle] =
    read(name)
      .filter(_.page.title.ns == Namespace.Main)
      .map(one =>
        TheirArticle(
          one.page.title.text.inMain,
          one.item.flatMap(ItemId.parse),
          ProjectSource.word(one.quality),
          ProjectSource.word(one.importance)
        )
      )

object ReplicaProjects:

  /** A question that runs longer is stopped, and only with a limit is a dead network noticed. */
  private val QueryLimit = 10.minutes

  /** The replicas reached by `access`. */
  def over(access: Access): ReplicaProjects =
    val replicas = Replicas(access).within(QueryLimit)
    ReplicaProjects(name => replicas.wiki(name.wiki).pagesOfProject(name.project).toVector)
