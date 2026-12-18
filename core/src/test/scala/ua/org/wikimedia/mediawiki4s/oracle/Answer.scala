package ua.org.wikimedia.mediawiki4s.oracle

import ua.org.wikimedia.mediawiki4s.api.ApiRequest

enum Reader:
  case Anonymous, Sysop, Suppressor

enum Shape:
  /** The binding's own request for one claim unit of one form of its module: [[Shape.MainForm]], or
    * another request the same unit is asked in ([[ClaimUnit.form]]), so that a refusal names the
    * form it came from.
    */
  case Unit(label: String, form: String = Shape.MainForm)

  /** The prop parameter with this value alone. */
  case PropValue(value: String)

  /** A prop value the scanned version lists and 1.47 lacks, asked alone; its answers inform the
    * shapes, never a rating. It is any value the version lists that the 1.47 snapshot lacks,
    * whether newer than 1.47 or removed since.
    */
  case NewerPropValue(value: String)
  case AllValues

  /** The same targets without the module. */
  case Baseline

  /** MediaWiki's example, targets replaced. */
  case Example(index: Int)

object Shape:

  /** The form of a binding's main request. */
  val MainForm = "main"

/** One request's answer: its continuation fragments merged, rows the run did not seed removed. */
final case class Answer(
    module: String,
    reader: Reader,
    shape: Shape,
    request: ApiRequest,
    props: Set[String],
    body: ujson.Value
):
  def isExample: Boolean = shape match
    case Shape.Example(_) => true
    case _                => false

  def isBaseline: Boolean = shape == Shape.Baseline

  /** The body as the server sent it: without the observer's [[Seeded.StateKey]]. */
  def serverBody: ujson.Value = Seeded.strip(body)

object Answer:

  private val Dropped = Set("continue", "batchcomplete")
  private val Pages = KeyPath.parse("query.pages")

  /** Merges fragments: objects key by key, page objects of query.pages by pageid (or title), arrays
    * concatenated, a scalar conflict keeps the first value; `continue` and `batchcomplete` are
    * dropped.
    */
  def merge(fragments: Seq[ujson.Value]): ujson.Value =
    val merged = fragments.reduceOption(combine(_, _, KeyPath.Root)).getOrElse(ujson.Obj())
    merged match
      case ujson.Obj(fields) => ujson.Obj.from(fields.filterNot((key, _) => Dropped(key)))
      case other             => other

  private def combine(left: ujson.Value, right: ujson.Value, at: KeyPath): ujson.Value =
    (left, right) match
      case (ujson.Obj(first), ujson.Obj(second)) =>
        val keys = first.keys ++ second.keys.filterNot(first.contains)
        ujson.Obj.from(keys.map { key =>
          key -> ((first.get(key), second.get(key)) match
            case (Some(a), Some(b)) => combine(a, b, at / key)
            case (Some(a), None)    => a
            case (None, Some(b))    => b
            case (None, None)       => ujson.Null)
        })
      case (ujson.Arr(first), ujson.Arr(second)) =>
        if at == Pages then ujson.Arr.from(mergePages(first.toVector, second.toVector, at))
        else ujson.Arr.from(first ++ second)
      case _ => left

  private def pageKey(page: ujson.Value): Option[String] = page match
    case ujson.Obj(fields) =>
      fields
        .get("pageid")
        .map(id => s"id:${id.render()}")
        .orElse(
          fields.get("title").map(title => s"title:${title.render()}")
        )
    case _ => None

  private def mergePages(
      first: Vector[ujson.Value],
      second: Vector[ujson.Value],
      at: KeyPath
  ): Vector[ujson.Value] =
    second.foldLeft(first) { (pages, page) =>
      val index = pageKey(page).fold(-1)(key => pages.indexWhere(pageKey(_).contains(key)))
      if index < 0 then pages :+ page
      else pages.updated(index, combine(pages(index), page, at.elements))
    }
