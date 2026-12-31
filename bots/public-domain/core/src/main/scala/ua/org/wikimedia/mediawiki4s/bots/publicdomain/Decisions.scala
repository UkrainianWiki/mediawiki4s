package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import ua.org.wikimedia.mediawiki4s.id.EntityId

/** What a person has decided about one candidate, with the link to where they found it. */
enum Decision:
  case Rehabilitated(item: EntityId, year: Int, source: String)
  case Died(item: EntityId, year: Int, source: String)
  case Include(item: EntityId, source: String)
  case Exclude(item: EntityId, why: String)
  case Remark(item: EntityId, text: String)
