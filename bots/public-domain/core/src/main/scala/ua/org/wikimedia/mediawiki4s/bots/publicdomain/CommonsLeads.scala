package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.model.CategoryMember
import ua.org.wikimedia.mediawiki4s.modules.{CategoryMembers, CategoryMembersParams}
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.title.{Category, CategoryTitle, Namespace, PageRef, PageTitle}

/** Why a deletion request of Commons is worth a look in the year of a list. */
enum LeadKind:

  /** Filed to be restored that year. */
  case Undelete

  /** A file deleted for want of freedom of panorama in Ukraine. */
  case FreedomOfPanorama

/** A deletion request of Commons and the people of the list its text names, maybe none. */
final case class Lead(request: PageTitle, kind: LeadKind, people: Vector[EntityId])

/** @param unread
  *   the requests whose page could not be read: each is an [[LeadKind.Undelete]] lead with no
  *   people, or, in the freedom of panorama category, no lead
  */
final case class Leads(leads: Vector[Lead], unread: Vector[PageTitle])

/** The deletion requests of Commons that concern the list of a year. */
object CommonsLeads:

  private val PanoramaCategory = "Ukrainian FOP cases/deleted"

  private def undeleteCategory(year: Int): String = s"Undelete in $year"

  /** Every request of `Category:Undelete in {year}`, and those of the freedom of panorama category
    * that name a sculptor or an architect among `people`. Both are read with their direct
    * subcategories, one level only.
    */
  def leads(commons: Wiki[Identity], year: Int, people: Vector[Person]): Leads =
    val undelete = requests(commons, Category(undeleteCategory(year)))
    val panorama = requests(commons, Category(PanoramaCategory))
    val texts = textsOf(commons, (undelete ++ panorama).distinct)
    val named = people.map { person =>
      (
        person.item,
        NameMatch.Names(person.names),
        person.occupations.exists(occupation => Occupations.Panorama.contains(occupation.item))
      )
    }
    // The title too: a request often names the author only there ("Works of {name}").
    def namedIn(request: PageTitle) =
      val folded = texts.get(request).map(text => NameMatch.fold(request.value + " " + text))
      named.filter((_, names, _) => folded.exists(names.in))
    def lead(request: PageTitle, kind: LeadKind, found: Vector[(EntityId, ?, Boolean)]) =
      Lead(request, kind, found.map((item, _, _) => item))
    val restored =
      undelete.map(request => lead(request, LeadKind.Undelete, namedIn(request)))
    val artworks = panorama.flatMap { request =>
      val found = namedIn(request)
      Option.when(found.exists((_, _, artist) => artist))(
        lead(request, LeadKind.FreedomOfPanorama, found)
      )
    }
    val unread = (undelete ++ panorama).distinct.filterNot(texts.contains)
    Leads(restored ++ artworks, unread)

  /** The requests of `category`, then those of its subcategories. */
  private def requests(commons: Wiki[Identity], category: CategoryTitle): Vector[PageTitle] =
    val (subcategories, own) =
      members(commons, category, Namespace.Project, Namespace.Category)
        .partition(_.ns == Namespace.Category)
    val below = subcategories
      .flatMap(sub => sub.title.asCategory(sub.ns))
      .flatMap(members(commons, _, Namespace.Project))
    (own ++ below).map(_.title).distinct

  private def members(
      commons: Wiki[Identity],
      category: CategoryTitle,
      namespaces: Namespace*
  ): Vector[CategoryMember] =
    val params = CategoryMembersParams(PageRef.category(category)).namespace(namespaces*)
    commons.pager(CategoryMembers(params)).all

  private def textsOf(commons: Wiki[Identity], titles: Vector[PageTitle]): Map[PageTitle, String] =
    commons.pages
      .texts(titles)
      .all
      .collect { case PageResult.Found(_, _, title, page, _) => title -> page.content }
      .toMap
