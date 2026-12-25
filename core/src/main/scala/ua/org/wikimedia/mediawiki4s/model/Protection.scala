package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import upickle.default.*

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
  given Reader[Protection] = reader[ujson.Value].map { value =>
    val obj = value.obj
    Protection(
      obj("type").str,
      obj("level").str,
      obj("expiry").str,
      obj.get("cascade").exists(_.boolOpt.contains(true)),
      obj.get("source").flatMap(_.strOpt).map(PageTitle(_))
    )
  }
