package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.title.CategoryName
import upickle.default.*

/** A category of a parsed text (`action=parse`, `prop=categories`), as
  * `ApiParse::formatCategoryLinks` builds it.
  *
  * @param category
  *   the category's name without the namespace (the server writes it in its database form, with
  *   underscores, which the name reads as spaces)
  * @param sortKey
  *   the sort key the text gives, `None` when it gives none (the server sends `""`, and the page's
  *   default sort key applies)
  * @param hidden
  *   the category page exists and is a hidden category
  * @param missing
  *   no category page exists
  * @param known
  *   a missing category page is known all the same (an extension provides it)
  */
final case class ParsedCategory(
    category: CategoryName,
    sortKey: Option[String],
    hidden: Boolean,
    missing: Boolean,
    known: Boolean
)

object ParsedCategory:
  given Reader[ParsedCategory] = reader[ujson.Obj].map { obj =>
    def flag(key: String): Boolean = obj.value.get(key).exists {
      case ujson.False | ujson.Null => false
      case _                        => true
    }
    ParsedCategory(
      CategoryName(obj("category").str),
      Option(obj("sortkey").str).filter(_.nonEmpty),
      hidden = flag("hidden"),
      missing = flag("missing"),
      known = flag("known")
    )
  }
