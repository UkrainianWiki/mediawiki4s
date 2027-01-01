package ua.org.wikimedia.mediawiki4s.apidocs

/** Where an answer's key is: in one module's answer, or in every module's
  * (`ApiDocs.sharedAnswerKeys`).
  */
enum AnswerSource:
  case Module(path: String)
  case Shared

/** A key of an answer, and whose answer it is in. */
final case class AnswerField(source: AnswerSource, key: AnswerKey)

/** The case of a sum that sends a parameter: the sum's setter (or argument) name, the case's name,
  * and the wire names and values the case always sends beside it (`type=logging`).
  */
final case class CaseRef(setter: String, name: String, fixed: Vector[(String, String)])

/** A parameter an answer's field can fill: its module, its wire name without a generator's prefix,
  * and the case of a sum it is sent in, when only that case sends it with this kind.
  */
final case class LinkTarget(module: String, wireName: String, inCase: Option[CaseRef])

/** What must hold of the value for the link to hold. */
enum LinkCondition:

  /** A page's title fills a file's title or name when its namespace is File. */
  case FileNamespace

  /** A page's title fills a category's title or name when its namespace is Category. */
  case CategoryNamespace

  /** A title's text names the page in the namespace the request names beside it. */
  case RequestNamespace

/** One answer field that can fill one parameter: of the same kind, on the answer's wiki but when
  * `acrossWikis` (a global user id, the same on every wiki of the farm).
  */
final case class Link(
    from: AnswerField,
    to: LinkTarget,
    condition: Option[LinkCondition],
    acrossWikis: Boolean
)

/** Which answer fields feed which request parameters, joined by their kinds: the answer keys of
  * `id-keys.tsv` with the parameters' id types, namespaces and title forms and a sum case's kinds.
  * An answer's users, timestamps and strings are no kind and make no link.
  */
final class Links(modules: Vector[ModuleDoc], shared: Vector[AnswerKey]):

  /** Every link, by the answer's module (the shared keys last), its key, then the parameter's
    * module and wire name.
    */
  lazy val all: Vector[Link] =
    val fields =
      modules.flatMap(m => m.answerKeys.map(AnswerField(AnswerSource.Module(m.path), _))) ++
        shared.distinct.map(AnswerField(AnswerSource.Shared, _))
    fields.flatMap(linksOf).sortBy(order)

  /** The links from the key of this path of this module's answer, or of every answer. */
  def feeds(module: String, key: String): Vector[Link] =
    all.filter { link =>
      link.from.key.path == key && (link.from.source match
        case AnswerSource.Module(path) => path == module
        case AnswerSource.Shared       => true)
    }

  /** The links to this parameter of this module, in a sum's case or not. */
  def fedBy(module: String, wireName: String): Vector[Link] =
    all.filter(link => link.to.module == module && link.to.wireName == wireName)

  private def order(link: Link): (Int, String, String, String, String) =
    val (rank, path) = link.from.source match
      case AnswerSource.Module(p) => (0, p)
      case AnswerSource.Shared    => (1, "")
    (rank, path, link.from.key.path, link.to.module, link.to.wireName)

  /** The field's links, one per parameter: a parameter that a case also sends with the kind is
    * named with that case.
    */
  private def linksOf(field: AnswerField): Vector[Link] =
    val across = field.key.kind == AnswerKind.Id(IdType.GlobalUserId)
    val found = modules.flatMap(m => inCases(m, field.key.kind) ++ inParameters(m, field.key.kind))
    found
      .distinctBy((target, _) => (target.module, target.wireName))
      .map((target, condition) => Link(field, target, condition, across))

  private def inCases(
      module: ModuleDoc,
      kind: AnswerKind
  ): Vector[(LinkTarget, Option[LinkCondition])] =
    kind match
      case AnswerKind.Id(idType) =>
        for
          sum <- module.sums
          one <- sum.cases
          case SendDoc.Field(wire, _, _, Some(sent), _) <- one.sends
          if sent == idType.toString
        yield
          val fixed = one.sends.collect { case SendDoc.Fixed(w, value) => w -> value }
          LinkTarget(module.path, wire, Some(CaseRef(sum.setter, one.name, fixed))) -> None
      case _ => Vector.empty

  private def inParameters(
      module: ModuleDoc,
      kind: AnswerKind
  ): Vector[(LinkTarget, Option[LinkCondition])] =
    module.parameters.flatMap { param =>
      Links.fills(kind, param).map(LinkTarget(module.path, param.wireName, None) -> _)
    }

object Links:

  /** The links of every set of these docs. */
  def apply(docs: ApiDocs): Links = new Links(docs.modules, docs.sharedAnswerKeys)

  /** Whether a value of `kind` fills `param`, with the condition it needs: `None` when it does not,
    * `Some(None)` when it always does.
    */
  private def fills(kind: AnswerKind, param: ParamDoc): Option[Option[LinkCondition]] =
    import AnswerKind as K
    import TitleForm as F
    val always = Some(None)
    (kind, param.titleForm) match
      case (K.Id(idType), _)         => Option.when(param.idType.contains(idType))(None)
      case (K.Namespace, _)          => Option.when(param.kind == ParamKind.Namespace)(None)
      case (_, None)                 => None
      case (K.TitleText, Some(form)) =>
        Option.when(form == F.Text)(Some(LinkCondition.RequestNamespace))
      case (K.PageTitle, Some(F.Page))                   => always
      case (K.PageTitle, Some(F.FileTitle | F.FileName)) => Some(Some(LinkCondition.FileNamespace))
      case (K.PageTitle, Some(F.CategoryTitle | F.CategoryName)) =>
        Some(Some(LinkCondition.CategoryNamespace))
      case (K.FileTitle | K.FileName, Some(F.Page | F.FileTitle | F.FileName)) => always
      case (K.CategoryTitle | K.CategoryName, Some(F.Page | F.CategoryTitle | F.CategoryName)) =>
        always
      case _ => None
