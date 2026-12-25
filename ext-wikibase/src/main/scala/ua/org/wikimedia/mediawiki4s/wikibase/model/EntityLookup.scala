package ua.org.wikimedia.mediawiki4s.wikibase.model

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** One entity of `action=wbgetentities`, in the order the wiki answers: an entity it found, with
  * the selected fields as `R`, or the id or the site and title for which it has none. Wikibase's
  * `ResultBuilder::addMissingEntity` sends a missing entity as the details that were asked for and
  * the key `missing`; `GetEntities` gives it the id of a lookup by id and the site and title of a
  * lookup by sitelink (keyed `-1`, `-2`, … in the answer).
  */
enum EntityLookup[+R]:
  case Found(entity: R)

  /** The entity was asked for by id and does not exist (or is a redirect, with `redirects=no`). */
  case MissingId(id: String)

  /** The entity was asked for by a sitelink (`sites` and `titles`) and no entity has it; `title` is
    * the title as the server echoes it, its underscores read as spaces; a normalised form, if the
    * wiki gives one, is not read.
    */
  case MissingTitle(site: String, title: PageTitle)
