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

  /** A page's title fills a file's name when its namespace is File, sent without the prefix. */
  case FileNamespaceWithoutPrefix

  /** A page's title fills a category's name when its namespace is Category, sent without the
    * prefix.
    */
  case CategoryNamespaceWithoutPrefix

  /** A file's or a category's title fills its name sent without the namespace's prefix. */
  case WithoutPrefix

  /** A file's or a category's name fills its title sent with the namespace's prefix added. */
  case WithPrefix

  /** Whoever did something fills a parameter that takes only these forms of user when it is one of
    * them: an account's name, a temporary account, an IP address or an imported author.
    */
  case UserForms(takes: Set[UserType])

  /** As [[UserForms]], for a parameter that the wiki ignores, and so answers for every user, when
    * the text is no valid name and no address: an old address (`192.0.2.xxx`) or an account's name
    * that is no longer valid (`Old/name`) does not fill it.
    */
  case ValidUserForms(takes: Set[UserType])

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
  * `id-keys.tsv` with the parameters' id types, namespaces, title forms and user types and a sum
  * case's kinds. An account's name fills every parameter that takes a user, whoever did something
  * (an IP address too) those forms of it that the parameter takes. An answer's timestamps, tags and
  * other strings are no kind and make no link.
  */
final class Links(modules: Vector[ModuleDoc], shared: Vector[AnswerKey]):

  /** Every link, by the answer's module (the shared keys last), its key, then the parameter's
    * module and wire name. A field that names a thing of another wiki ([[Links.OtherWiki]]) has
    * none.
    */
  lazy val all: Vector[Link] =
    val fields =
      modules.flatMap(m =>
        m.answerKeys
          .filterNot(key => Links.OtherWiki.contains(m.path -> key.path))
          .map(AnswerField(AnswerSource.Module(m.path), _))
      ) ++ shared.distinct.map(AnswerField(AnswerSource.Shared, _))
    fields.flatMap(linksOf).sortBy(order)

  /** The links from the key of this path of this module's answer, or of every answer. */
  def feeds(module: String, key: String): Vector[Link] =
    all.filter { link =>
      link.from.key.path == key && (link.from.source match
        case AnswerSource.Module(path) => path == module
        case AnswerSource.Shared       => true)
    }

  /** Whether the key of this path of this module's answer names a thing of another wiki, and so
    * fills no parameter of this one.
    */
  def otherWiki(module: String, path: String): Boolean = Links.OtherWiki.contains(module -> path)

  /** The links to this parameter of this module, in a sum's case or not. */
  def fedBy(module: String, wireName: String): Vector[Link] =
    all.filter(link => link.to.module == module && link.to.wireName == wireName)

  private def order(link: Link): (Int, String, String, String, String) =
    val (rank, path) = link.from.source match
      case AnswerSource.Module(p) => (0, p)
      case AnswerSource.Shared    => (1, "")
    (rank, path, link.from.key.path, link.to.module, link.to.wireName)

  /** The field's links: a parameter once with each case that sends it with the kind, else once on
    * its own.
    */
  private def linksOf(field: AnswerField): Vector[Link] =
    val across = field.key.kind == AnswerKind.Id(IdType.GlobalUserId)
    val cases = modules.flatMap(inCases(_, field.key.kind)).distinct
    val sent = cases.map((target, _) => (target.module, target.wireName)).toSet
    val plain = modules
      .flatMap(inParameters(_, field.key.kind))
      .filterNot((target, _) => sent((target.module, target.wireName)))
    (cases ++ plain).map((target, condition) => Link(field, target, condition, across))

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
      Links.fills(kind, module.path, param).map(LinkTarget(module.path, param.wireName, None) -> _)
    }

object Links:

  /** The links of every set of these docs. */
  def apply(docs: ApiDocs): Links = new Links(docs.modules, docs.sharedAnswerKeys)

  /** The keys of answers that name a thing of another wiki, by module path and key path: a link
    * from one would fill a parameter of this wiki with it, so they have none (a global user id, the
    * same on every wiki, is the one field that holds across wikis).
    */
  private[apidocs] val OtherWiki: Set[(String, String)] = Set(
    "parse" -> "iwlinks[].title", // a page of the wiki of the link's prefix
    "parse" -> "langlinks[].title", // a page of the wiki of the other language
    "query+globaluserinfo" -> "merged[].id", // the account's id on the wiki of `merged[].wiki`
    "query+globalusage" -> "title", // a page of the wiki that uses the file
    "query+langlinks" -> "title" // a page of the wiki of the other language
  )

  /** The forms of user that whoever did something (`user.UserTarget.Actor`) can have. */
  private val ActorForms: Set[UserType] =
    Set(UserType.Name, UserType.Temp, UserType.Ip, UserType.Interwiki)

  /** The `string` parameters that take a user, by module path and wire name, with the forms they
    * take: paraminfo does not give them, so they are read from the source (MediaWiki, CentralAuth
    * and AbuseFilter, REL1_43 and master).
    */
  private[apidocs] val UserStrings: Map[(String, String), Set[UserType]] =
    import UserType.{Ip, Name, Temp}
    Map(
      // UserNameUtils::getCanonical: an address or an imported author is answered as invalid
      ("query+users", "ususers") -> Set(Name, Temp),
      ("query+globalusers", "gususers") -> Set(Name, Temp),
      // an address or UserFactory::newFromName; for another text the filter is left out silently
      ("query+abuselog", "afluser") -> Set(Name, Temp, Ip),
      // CentralAuthForcedLocalCreationService: any global account, a temporary one too
      ("createlocalaccount", "username") -> Set(Name, Temp),
      // CentralAuthUser::adminDelete: any global account, a temporary one too
      ("deleteglobalaccount", "user") -> Set(Name, Temp),
      // CentralAuthUser::applyLock: a temporary account cannot be locked (master)
      ("setglobalaccountstatus", "user") -> Set(Name)
    )

  /** The parameters that take a user and are ignored for a text that is none: AbuseFilter adds no
    * condition then, in `QueryAbuseLog::addUserFilter` (REL1_43: `execute`).
    */
  private val IgnoredUnlessValid: Set[(String, String)] = Set("query+abuselog" -> "afluser")

  /** Whether a user of `kind` fills the parameter `to`, which takes `forms`, as [[fills]] says it.
    */
  private def fillsUser(
      kind: AnswerKind,
      to: (String, String),
      forms: Set[UserType]
  ): Option[Option[LinkCondition]] =
    val takes = forms.intersect(ActorForms)
    kind match
      case _ if IgnoredUnlessValid(to) => Some(Some(LinkCondition.ValidUserForms(takes)))
      case AnswerKind.UserName         => Option.when(takes(UserType.Name))(None)
      case _                           =>
        Option.when(takes.nonEmpty)(
          Option.when(takes != ActorForms)(LinkCondition.UserForms(takes))
        )

  /** Whether a value of `kind` fills `param` of `module`, with the condition it needs: `None` when
    * it does not, `Some(None)` when it always does. A file's or a category's name fills only the
    * forms of its namespace, since as a page's title it would name a page of the main namespace.
    */
  private def fills(
      kind: AnswerKind,
      module: String,
      param: ParamDoc
  ): Option[Option[LinkCondition]] =
    import AnswerKind as K
    import LinkCondition as C
    import TitleForm as F
    def when(condition: LinkCondition) = Some(Some(condition))
    val always = Some(None)
    (kind, param.titleForm) match
      case (K.Id(idType), _)         => Option.when(param.idType.contains(idType))(None)
      case (K.Namespace, _)          => Option.when(param.kind == ParamKind.Namespace)(None)
      case (K.UserName | K.Actor, _) =>
        val to = module -> param.wireName
        val forms =
          if param.userTypes.nonEmpty then param.userTypes.toSet
          else UserStrings.getOrElse(to, Set.empty)
        fillsUser(kind, to, forms)
      case (_, None)                                 => None
      case (K.TitleText, Some(F.Text))               => when(C.RequestNamespace)
      case (K.PageTitle, Some(F.Page))               => always
      case (K.PageTitle, Some(F.FileTitle))          => when(C.FileNamespace)
      case (K.PageTitle, Some(F.FileName))           => when(C.FileNamespaceWithoutPrefix)
      case (K.PageTitle, Some(F.CategoryTitle))      => when(C.CategoryNamespace)
      case (K.PageTitle, Some(F.CategoryName))       => when(C.CategoryNamespaceWithoutPrefix)
      case (K.FileTitle, Some(F.Page | F.FileTitle)) => always
      case (K.FileTitle, Some(F.FileName))           => when(C.WithoutPrefix)
      case (K.FileName, Some(F.FileName))            => always
      case (K.FileName, Some(F.FileTitle))           => when(C.WithPrefix)
      case (K.CategoryTitle, Some(F.Page | F.CategoryTitle)) => always
      case (K.CategoryTitle, Some(F.CategoryName))           => when(C.WithoutPrefix)
      case (K.CategoryName, Some(F.CategoryName))            => always
      case (K.CategoryName, Some(F.CategoryTitle))           => when(C.WithPrefix)
      case _                                                 => None
