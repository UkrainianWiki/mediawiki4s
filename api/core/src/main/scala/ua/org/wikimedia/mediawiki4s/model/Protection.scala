package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport.rowReader
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import upickle.default.Reader

/** One protection of a page. `expiry` is a timestamp or `"infinity"`; `source` is the page a
  * cascading protection comes from, `None` for a protection of the page itself.
  */
final case class Protection(
    `type`: String,
    level: String,
    expiry: String,
    cascade: Boolean = false,
    source: Option[PageTitle] = None
)

object Protection:
  private val SourceKey = DeclaredKey[PageTitle]("source")

  /** The keys read, in the row. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = Vector(SourceKey)

  given Reader[Protection] = rowReader { obj =>
    Protection(
      obj("type").str,
      obj("level").str,
      obj("expiry").str,
      obj.value.get("cascade").exists(_.boolOpt.contains(true)),
      SourceKey.optional(obj)
    )
  }
