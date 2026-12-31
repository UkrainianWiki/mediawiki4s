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
  private val Writer = "Q36180"
  private val Poet = "Q49757"
  private val Playwright = "Q214917"
  private val Journalist = "Q1930187"
  private val LiteraryCritic = "Q4263842"
  private val Historian = "Q201788"
  private val Photographer = "Q33231"
  private val Painter = "Q1028181"
  private val GraphicArtist = "Q1925963"

  /** The authors of a film of Article 16(1) but the composer, who also writes music by itself. */
  val Film: Set[EntityId] =
    items(FilmDirector, Screenwriter, DirectorOfPhotography, ProductionDesigner)

  val Translation: Set[EntityId] = items(Translator)

  /** A performer's rights are not an author's. */
  val Performing: Set[EntityId] = items(Singer, Actor, Dancer)

  /** The authors of works that freedom of panorama is about. */
  val Panorama: Set[EntityId] = items(Sculptor, Architect)

  /** The authors of buildings, which may be photographed in the US. */
  val Building: Set[EntityId] = items(Architect)

  /** The authors whose texts uk.wikisource may host. */
  val Writing: Set[EntityId] =
    items(Writer, Poet, Translator, Playwright, Journalist, LiteraryCritic, Historian)

  /** The authors of works that Commons holds as pictures. */
  val Visual: Set[EntityId] = items(Photographer, Painter, GraphicArtist, Sculptor, Architect)

  /** Fails on an id that does not parse, so that a typo cannot turn a note off unseen. */
  private def items(ids: String*): Set[EntityId] =
    ids
      .map(id =>
        EntityId.parse(id).getOrElse(throw IllegalArgumentException(s"$id is not an entity id"))
      )
      .toSet
