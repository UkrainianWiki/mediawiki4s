package ua.org.wikimedia.mediawiki4s.json

import ua.org.wikimedia.mediawiki4s.id.{GlobalUserId, LogId, PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.Namespace
import upickle.default.{ReadWriter, readwriter}

/** The upickle codecs of `model`'s ids and of `title.Namespace`, which `model` keeps out of its own
  * companions so that it depends on no JSON library. Each id is read and written as the number it
  * is. Bring them in with `import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given` wherever
  * upickle reads or writes an id, a case class's reader (`macroR`) included.
  */
object IdCodecs:

  /** A page id as its number. */
  given ReadWriter[PageId] = readwriter[Long].bimap[PageId](_.value, PageId(_))

  /** A revision id as its number. */
  given ReadWriter[RevisionId] = readwriter[Long].bimap[RevisionId](_.value, RevisionId(_))

  /** A user id as its number. */
  given ReadWriter[UserId] = readwriter[Long].bimap[UserId](_.value, UserId(_))

  /** A global user id as its number. */
  given ReadWriter[GlobalUserId] = readwriter[Long].bimap[GlobalUserId](_.value, GlobalUserId(_))

  /** A log id as its number. */
  given ReadWriter[LogId] = readwriter[Long].bimap[LogId](_.value, LogId(_))

  /** A namespace as its number. */
  given ReadWriter[Namespace] = readwriter[Int].bimap[Namespace](_.value, Namespace(_))
