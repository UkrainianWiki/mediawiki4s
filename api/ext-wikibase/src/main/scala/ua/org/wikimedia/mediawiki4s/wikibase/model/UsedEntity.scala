package ua.org.wikimedia.mediawiki4s.wikibase.model

/** What a page takes from one entity of the wiki with the items.
  *
  * @param entity
  *   the entity's id (`Q101`, `P101`)
  * @param aspects
  *   what of it (`EntityUsage`): `S` its pages on other wikis, `T` its page on this one, `L` its
  *   labels, `D` its descriptions, `C` its statements, `O` something else, `X` all of it; with what
  *   it is narrowed to after a dot, `L.en`, `C.P101`
  */
final case class UsedEntity(entity: String, aspects: Vector[String])
