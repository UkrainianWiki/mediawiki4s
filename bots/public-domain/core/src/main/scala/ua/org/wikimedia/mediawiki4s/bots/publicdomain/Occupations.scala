package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import ua.org.wikimedia.mediawiki4s.id.EntityId

/** The occupations (P106) that the bot tells apart, by their Wikidata items. */
object Occupations:

  private val FilmDirector = "Q2526255"
  private val Screenwriter = "Q28389"
  private val DirectorOfPhotography = "Q222344"
  private val ProductionDesigner = "Q2962070"
  private val Translator = "Q333634"
  private val Singer = "Q177220"
  private val Actor = "Q33999"
  private val Dancer = "Q5716684"
  private val Sculptor = "Q1281618"
  private val Architect = "Q42973"

  /** The authors of a film of Article 16(1) but the composer, who also writes music by itself. */
  val Film: Set[EntityId] =
    items(FilmDirector, Screenwriter, DirectorOfPhotography, ProductionDesigner)

  val Translation: Set[EntityId] = items(Translator)

  /** A performer's rights are not an author's. */
  val Performing: Set[EntityId] = items(Singer, Actor, Dancer)

  /** The authors of works that freedom of panorama is about. */
  val Panorama: Set[EntityId] = items(Sculptor, Architect)

  private def items(ids: String*): Set[EntityId] = ids.flatMap(EntityId.parse).toSet
