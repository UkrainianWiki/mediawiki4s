package ua.org.wikimedia.mediawiki4s.model.imageinfo

import upickle.default.Reader
import upickle.default.reader

/** One entry of a file's `metadata` or `commonmetadata`; the value is any JSON. */
case class MetadataItem(name: String, value: ujson.Value)
object MetadataItem:
  given Reader[MetadataItem] = reader[ujson.Value].map { item =>
    MetadataItem(item("name").str, item.obj.getOrElse("value", ujson.Null))
  }

/** One entry of `extmetadata`. `value` is the string, the JSON text of a value that is not a
  * string, or `None` for `null` or an absent value; `hidden` is true when the key is present.
  */
case class ExtMetadataValue(value: Option[String], source: Option[String], hidden: Boolean = false)
object ExtMetadataValue:
  given Reader[ExtMetadataValue] = reader[ujson.Value].map { entry =>
    ExtMetadataValue(
      entry.obj.get("value") match
        case Some(ujson.Str(s))      => Some(s)
        case Some(ujson.Null) | None => None
        case Some(other)             => Some(ujson.write(other))
      ,
      entry.obj.get("source").collect { case ujson.Str(s) => s },
      entry.obj.contains("hidden")
    )
  }
