package ua.org.wikimedia.mediawiki4s.oracle

import java.lang.reflect.Method
import java.lang.reflect.Modifier

import ua.org.wikimedia.mediawiki4s.api.ApiCall
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.PagedCall
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Gate
import ua.org.wikimedia.mediawiki4s.query.PropModule

/** One claim of a binding: one field (or a fixed row's whole model), the request that selects it,
  * and the binding's own decoder applied to a whole answer body.
  *
  * @param withAllValues
  *   whether the module's AllValues answers are samples of the unit beside its own: true for a unit
  *   of the binding's main form, whose decoder reads them; false for another entry point of the
  *   binding (`AllUsers.active`, `Search.answers`), whose decoder expects its own request's answer
  * @param form
  *   which of its module's requests the unit is asked in: [[Shape.MainForm]], or the name of
  *   another form (a side of `compare` given as a text, an entry point); its answers' shape is
  *   `Shape.Unit(label, form)`
  */
final case class ClaimUnit(
    module: String,
    label: String,
    gate: Option[Gate],
    request: ApiRequest,
    decode: ujson.Value => Any,
    withAllValues: Boolean,
    form: String = Shape.MainForm
):

  /** Whether the decoder reads the pages of `query.pages` ([[Claims.pages]]): its page flags
    * ([[Claims.PageFlags]]) classify a page rather than carry a field, and only a found page is
    * read with `decode`.
    */
  def overPages: Boolean = decode match
    case _: Claims.Pages => true
    case _               => false

object ClaimUnit:

  /** A unit of the binding's main form, which also takes the AllValues answers. */
  def apply(
      module: String,
      label: String,
      gate: Option[Gate],
      request: ApiRequest,
      decode: ujson.Value => Any
  ): ClaimUnit = ClaimUnit(module, label, gate, request, decode, withAllValues = true)

object Claims:

  /** The label of a fixed row's unit, which claims the whole model. */
  val Row: String = "row"

  /** The selections of a binding that combine others: their fields are claimed by the others. */
  val Composites: Set[String] = Set("default", "recordFields")

  /** One single-field selection per field of `fields`, in order. */
  def labels[N <: Tuple, V <: Tuple](fields: Fields[N, V]): Vector[Fields[Tuple, Tuple]] =
    fields.specs.map(spec => new Fields[Tuple, Tuple](Vector(spec)))

  def gate(single: Fields[Tuple, Tuple]): Gate = only(single).gate

  def label(single: Fields[Tuple, Tuple]): String = only(single).label

  /** The public `Fields` values of a binding object (zero-argument methods returning Fields), in
    * the order of their names, split into single fields, skipping the names in `composites`. One
    * single field is kept per distinct label and gate: the same label under another gate (a
    * `sitelinks` and a `sitelinks/urls` selection) is a claim of its own, and of exact duplicates
    * the first by method name is kept.
    */
  def selections(binding: AnyRef, composites: Set[String]): Vector[Fields[Tuple, Tuple]] =
    val singles = binding.getClass.getMethods.toVector
      .filter(isSelection(_, composites))
      .sortBy(_.getName)
      .flatMap { method =>
        method.invoke(binding) match
          case fields: Fields[?, ?] => labels(fields)
          case _                    => Vector.empty
      }
    singles.foldLeft(Vector.empty[Fields[Tuple, Tuple]]) { (kept, single) =>
      if kept.exists(same(_, single)) then kept else kept :+ single
    }

  private val QueryKey = "query"
  private val PagesKey = "pages"

  /** A decoder over an answer body, its continuations merged: every page object of `query.pages`
    * (no `query` or no `pages` is no page), a found page through `module.decode`, as the query
    * engine reads it at `batchcomplete`, and every other page (missing, known, invalid or special)
    * through `module.decodeSlice`. The engine decodes only a known page so, and nothing of a
    * missing, invalid or special one; the oracle reads them all, so that their lookups are seen.
    *
    * A page is classified by the flags `PageResult.fromPage` reads, in its order (`invalid`,
    * `special`, `missing`, a known page being a missing one too), which on a page with its
    * `pageid`, `ns` and `title` gives what `fromPage` gives; `fromPage` itself is not called,
    * because the probe's samples (`ProbeSpec`) carry no `pageid`, `ns` or `title`, on which it
    * fails. The flags are read by walking the page's entries, so they are no lookups of the
    * module's ([[Lookups]] records only a `get`).
    */
  def pages(module: PropModule[?, ?, ?]): ujson.Value => Any = Pages(module)

  /** The decoder of [[pages]], a class of its own so that a unit tells it is over `query.pages`
    * ([[ClaimUnit.overPages]]).
    */
  final class Pages(module: PropModule[?, ?, ?]) extends (ujson.Value => Any):
    def apply(body: ujson.Value): Any =
      body.obj
        .get(QueryKey)
        .flatMap(_.obj.get(PagesKey))
        .fold(Vector.empty[ujson.Value])(_.arr.toVector)
        .map(page => decoded(module, page.obj))

  private def decoded(module: PropModule[?, ?, ?], page: ujson.Obj): Any =
    if found(page) then module.decode(page) else module.decodeSlice(page)

  /** The flags of a page that is not found, which `PageResult.fromPage` reads. */
  private val NotFound = Set("invalid", "special", "missing")

  /** The flags of a page object (`known` beside `missing` too): they classify the page, so the
    * probe of a unit over `query.pages` does not alter them; removing `missing` would make the
    * decoder read a missing page as a found one, which the engine never does.
    */
  val PageFlags: Set[KeyPath] =
    (NotFound + "known").map(flag => KeyPath.parse(s"$QueryKey.$PagesKey[]") / flag)

  /** Whether a page object is found: none of the flags `invalid`, `special` and `missing` is set.
    */
  def found(page: ujson.Obj): Boolean =
    !page.value.iterator.exists((key, value) => NotFound.contains(key) && set(value))

  /** The body with only its found pages in `query.pages` (the pages the engine reads with
    * `decode`); a body without them as it is.
    */
  def foundPagesOnly(body: ujson.Value): ujson.Value =
    within(body, QueryKey)(within(_, PagesKey) {
      case ujson.Arr(pages) =>
        ujson.Arr.from(pages.filter {
          case page: ujson.Obj => found(page)
          case _               => true
        })
      case other => other
    })

  /** The object with the value of `key` changed by `change`; any other value as it is. */
  private def within(value: ujson.Value, key: String)(
      change: ujson.Value => ujson.Value
  ): ujson.Value = value match
    case ujson.Obj(fields) =>
      ujson.Obj.from(
        fields.iterator.map((name, inner) =>
          if name == key then name -> change(inner) else name -> inner
        )
      )
    case other => other

  /** A flag is set unless `false` or `null`, as `PageResult.fromPage` reads it. */
  private def set(value: ujson.Value): Boolean = value match
    case ujson.Bool(on) => on
    case ujson.Null     => false
    case _              => true

  def batch(call: PagedCall[?]): ujson.Value => Any = body => call.decodeBatch(answer(body))

  def call(call: ApiCall[?]): ujson.Value => Any = body => call.decode(answer(body))

  /** A whole answer as one complete batch: no warnings and no continuation. */
  private def answer(body: ujson.Value): ApiResponse =
    ApiResponse(body, Nil, None, batchComplete = true)

  private def same(one: Fields[Tuple, Tuple], other: Fields[Tuple, Tuple]): Boolean =
    label(one) == label(other) && gate(one) == gate(other)

  private def only(single: Fields[Tuple, Tuple]): Fields.Spec =
    single.specs match
      case Vector(spec) => spec
      case specs        =>
        throw IllegalArgumentException(s"not a single field: ${specs.map(_.label).mkString(", ")}")

  private def isSelection(method: Method, composites: Set[String]): Boolean =
    method.getParameterCount == 0 && !Modifier.isStatic(method.getModifiers) &&
      !method.isBridge && !method.isSynthetic &&
      classOf[Fields[?, ?]].isAssignableFrom(method.getReturnType) &&
      !composites(method.getName)
