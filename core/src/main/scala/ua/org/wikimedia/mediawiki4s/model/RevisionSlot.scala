package ua.org.wikimedia.mediawiki4s.model

import upickle.default.Reader
import upickle.default.reader

/** One slot of a revision (`main`, or another role). `content` is `None` when the server hides it
  * (`texthidden`) or cannot load it (`textmissing`).
  */
final case class RevisionSlot(
    contentmodel: Option[String],
    contentformat: Option[String],
    content: Option[String],
    texthidden: Boolean = false,
    textmissing: Boolean = false
)

object RevisionSlot:
  /** An absent or `null` key is `None`; a value of another type fails. */
  given Reader[RevisionSlot] = reader[ujson.Value].map { value =>
    val slot = value.obj
    def text(key: String) = slot.get(key).filter(_ != ujson.Null).map(_.str)
    def flag(key: String) = slot.get(key).exists {
      case ujson.Bool(b) => b
      case ujson.Null    => false
      case _             => true
    }
    RevisionSlot(
      contentmodel = text("contentmodel"),
      contentformat = text("contentformat"),
      content = text("content"),
      texthidden = flag("texthidden"),
      textmissing = flag("textmissing")
    )
  }
