package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.util.regex.Pattern

import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.apidocs.{AnswerField, AnswerKey, AnswerKind, AnswerSource}

/** A key of the answers of a step, and where a row of that step holds it: the first of `paths` the
  * row has.
  */
private[mediawiki4s] final case class SourceField(field: AnswerField, paths: Vector[FieldPath])

/** The keys the rows of a step hold, by the docs' answer keys: what a bare parameter of the next
  * step can take, and what a `{field}` of it is checked against.
  */
private[mediawiki4s] final case class RowSource(fields: Vector[SourceField]):

  /** The key a row holds at `path`, if the docs know one there. */
  def at(path: FieldPath): Option[SourceField] = fields.find(_.paths.contains(path))

private[mediawiki4s] object RowSource:

  /** The rows of a whole response, or of stdin: no key is known. */
  val Unknown: RowSource = RowSource(Vector.empty)

  private val Query = "query"
  private val ModuleMark = "+"
  private val GeneratorParam = "generator"
  private val PropParam = "prop"
  private val MultiSeparator = "|"

  /** A page's own title, which every page of a page set has. */
  private val PageTitle = AnswerKey("title", AnswerKind.PageTitle)

  /** The props that write their keys into the page itself; every other one with an answer key fills
    * an array of its own name.
    */
  private val InPage = Set("info", "pageimages", "proofread")

  /** The keys, by generator, that it adds to its pages (`ApiPageSet::setGeneratorData`). */
  private val AddedToPage = Map("search" -> Set("redirecttitle"))

  /** The generators whose pages may not be of the kind that their rows' `title` is: without
    * `gafunique` the pages that use a file, and not the file.
    */
  private val OtherPages = Set("allfileusages")

  /** The key of `generator`'s rows as its pages have it, if they do. */
  private def onPage(generator: String, field: AnswerField): Option[AnswerField] =
    field.key.path match
      case PageTitle.path if OtherPages(generator) => Some(field.copy(key = PageTitle))
      case PageTitle.path                          => Some(field)
      case path => Option.when(AddedToPage.get(generator).exists(_(path)))(field)

  /** The keys of the rows of `request` in `mode`:
    *   - the items of a list: the list module's keys and the shared keys, at their paths;
    *   - pages: the page's title and the shared keys at their paths, the shared keys at
    *     `{prop}[].{path}` of every prop too; each `prop` module's keys there, or at their own
    *     paths for a prop that writes into the page ([[InPage]]). A generator gives pages and not
    *     its own rows, so of its keys only the title, and what it adds to a page ([[AddedToPage]]),
    *     is there;
    *   - whole responses: none.
    */
  def of(request: ApiRequest, mode: RowMode, facts: Facts): RowSource =
    val shared = facts.docs.sharedAnswerKeys.distinct
    def keysOf(name: String) = facts.docs.module(Query + ModuleMark + name).toVector.flatMap { m =>
      m.answerKeys.map(AnswerField(AnswerSource.Module(m.path), _))
    }
    def plain(key: AnswerKey) = Vector(path(key.path)).flatten
    mode match
      case RowMode.ListItems(list) =>
        val own = keysOf(list)
        val sources = own.map(field => SourceField(field, plain(field.key))) ++ shared.map { key =>
          SourceField(AnswerField(AnswerSource.Shared, key), plain(key) ++ inRevisions(key))
        }
        RowSource(distinct(sources))
      case RowMode.Pages =>
        val props = values(request, PropParam)
        val generated =
          for
            generator <- values(request, GeneratorParam)
            key <- keysOf(generator)
            field <- onPage(generator, key)
          yield field
        val page =
          if generated.exists(_.key.path == PageTitle.path) then generated
          else generated :+ AnswerField(AnswerSource.Shared, PageTitle)
        def inProp(prop: String, key: AnswerKey) =
          path(s"$prop[]${FieldPath.Separator}${key.path}").toVector
        val top = page.map(field => SourceField(field, plain(field.key)))
        val common = shared.map(key =>
          SourceField(
            AnswerField(AnswerSource.Shared, key),
            plain(key) ++ props.flatMap(inProp(_, key))
          )
        )
        val fromProps = props.flatMap(prop => keysOf(prop).map(prop -> _)).map { (prop, field) =>
          SourceField(field, if InPage(prop) then plain(field.key) else inProp(prop, field.key))
        }
        RowSource(distinct(top ++ common ++ fromProps))
      case RowMode.Responses => Unknown

  private def path(text: String): Option[FieldPath] = FieldPath.parse(text)

  /** The items of `allrevisions`, `alldeletedrevisions` and `deletedrevs` are pages that hold their
    * revisions in this array, so a shared key is looked for in its elements too.
    */
  private val Revisions = "revisions"

  private def inRevisions(key: AnswerKey): Vector[FieldPath] =
    path(s"$Revisions[]${FieldPath.Separator}${key.path}").toVector

  /** Each key once, the first that names it kept. */
  private def distinct(fields: Vector[SourceField]): Vector[SourceField] =
    fields.filter(_.paths.nonEmpty).distinctBy(field => (field.field.key, field.paths))

  private def values(request: ApiRequest, name: String): Vector[String] =
    request.params
      .collect { case (`name`, value) => value }
      .flatMap {
        case ParamValue.Single(text)   => text.split(Pattern.quote(MultiSeparator)).toVector
        case ParamValue.Multi(several) => several.toVector
        case ParamValue.Flag           => Vector.empty
      }
      .filter(_.nonEmpty)
