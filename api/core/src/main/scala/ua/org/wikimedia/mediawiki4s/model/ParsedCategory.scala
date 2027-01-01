package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport.rowReader
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.CategoryName
import upickle.default.Reader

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
  private val CategoryKey = DeclaredKey[CategoryName]("category")

  /** The keys read, in the row. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = Vector(CategoryKey)

  given Reader[ParsedCategory] = rowReader { obj =>
    def flag(key: String): Boolean = obj.value.get(key).exists {
      case ujson.False | ujson.Null => false
      case _                        => true
    }
    ParsedCategory(
      CategoryKey.required(obj),
      Option(obj("sortkey").str).filter(_.nonEmpty),
      hidden = flag("hidden"),
      missing = flag("missing"),
      known = flag("known")
    )
  }
