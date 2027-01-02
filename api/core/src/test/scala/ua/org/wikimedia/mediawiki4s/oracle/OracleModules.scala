package ua.org.wikimedia.mediawiki4s.oracle

import ua.org.wikimedia.mediawiki4s.title.{Category, CategoryName, PageTitle}
import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.api.ApiCall
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.PagedCall
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.modules.generated.LoginParams
import ua.org.wikimedia.mediawiki4s.modules.generated.ModuleRegistry
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.PropModule
import ua.org.wikimedia.mediawiki4s.user.UserName

/** The 27 typed core read modules, each built from its binding's own entry point.
  *
  * Choices beyond "the binding's form over the state targets":
  *   - `query+revisions` asks by `revids`, every seeded revision: the prop form gives a page's
  *     latest revision only, and the hidden revisions are the first of their pages. Its examples
  *     still get the seeded titles.
  *   - `query+imageinfo` asks `iilimit=max` (the old versions carry `archivename` and the deleted
  *     one's flags) and `iiurlwidth` (the server fills `thumb` only then); its rows are the pages,
  *     because a version names no title, revision or seeded user.
  *   - `query+logevents`, `query+recentchanges` and `query+allrevisions` are filtered by time only:
  *     the run's entries span performers (the editor, the admin, an IP address, the blocked
  *     accounts) and namespaces, so no other filter selects them. They are read back to the
  *     seeding's start (`{prefix}end`, `Seeded.since`), so a container seeded many times answers
  *     them no longer; `Seeded.keep` drops the rows of other specs written meanwhile.
  *   - `query+usercontribs` and `query+alldeletedrevisions` list the editor's rows, an account
  *     every run edits as, back to the seeding's start likewise (`ucend`, `adrend`).
  *   - `query+allrevisions` and `query+alldeletedrevisions` claim `Revisions`' selections, which
  *     its binding reads.
  *   - A composite selection (`default`, `recordFields`) is skipped as `Claims.Composites` says,
  *     except for its fields no other selection claims (`Info.default`'s).
  */
object OracleModules:

  /** The typed core writes, which the oracle does not ask. */
  val Writes: Set[String] = Set(
    "block",
    "delete",
    "edit",
    "move",
    "protect",
    "purge",
    "revisiondelete",
    "undelete",
    "upload"
  )

  val Titles = "titles"
  val PageIds = "pageids"
  val RevIds = "revids"

  /** The parameters of `action=query` that name its page set. */
  val PageSetParams: Set[String] = Set(Titles, PageIds, RevIds)

  private val Query = "query"
  private val QueryProp = "prop"

  /** The unprefixed name of a module's prop parameter. */
  private[oracle] val PropName = "prop"

  /** The thumbnail width `query+imageinfo` asks, so that the server fills `thumb`. */
  private val ThumbWidth = 120L

  /** The two revisions of [[Catalogue.OrdinaryPage]] `compare` sets side by side. */
  private val ComparedRevisions = 2

  private type Selection = Fields[Tuple, Tuple]

  /** The prop value that shows whether a change is patrolled. */
  private val Patrolled = "patrolled"

  /** The prop values the server refuses outright to an anonymous reader, by module:
    * `rcprop=patrolled` and `ucprop=patrolled` need `patrol` or `patrolmarks`
    * (`ApiQueryRecentChanges::run`, `ApiQueryUserContribs::prepareQuery`: `useRCPatrol` or
    * `useNPPatrol`, else `apierror-permissiondenied-patrolflag`). No other prop value of the 27 is
    * refused for want of a right in MediaWiki 1.43 to 1.47.
    */
  private val Restricted: Map[String, Set[String]] = Map(
    RecentChangesParams.meta.path -> Set(Patrolled),
    UserContribsParams.meta.path -> Set(Patrolled)
  )

  /** The state of the page a one-page example gets, by module; [[Catalogue.OrdinaryPage]] for the
    * others.
    */
  private val ExampleStates: Map[String, StateId] = Map(
    ImageInfoParams.meta.path -> Catalogue.FileTwoVersions,
    LinksParams.meta.path -> Catalogue.Linking,
    TemplatesParams.meta.path -> Catalogue.Linking,
    ImagesParams.meta.path -> Catalogue.Linking,
    CategoriesParams.meta.path -> Catalogue.Linking,
    LangLinksParams.meta.path -> Catalogue.Linking
  )

  private[oracle] def exampleTargetOf(meta: ModuleMeta): Seeded => String =
    seeded => target(seeded, ExampleStates.getOrElse(meta.path, Catalogue.OrdinaryPage))

  /** The current revision of the ordinary page: the revision a one-revision example gets (the
    * seeding records no revision's page, so it is the same for every module).
    */
  def ordinaryCurrentRevision(seeded: Seeded): Long = ordinaryRevisions(seeded).to.value

  private def restrictedOf(meta: ModuleMeta): Set[String] =
    Restricted.getOrElse(meta.path, Set.empty)

  /** The deprecated prop value of the revision modules that slots exclude. */
  private val ParseTree = "parsetree"

  /** The prop values the server refuses, for every reader, in the AllValues request, by module:
    * `inprop=preloadcontent` and `editintro` in a request of several pages
    * (`ApiQueryInfo.php:262-269`, `apierror-info-singlepagerevision`, `invalidparammix`), and
    * `parsetree` beside the slots the binding sends with content (`rvslots`, `arvslots`,
    * `adrslots`: `ApiQueryRevisionsBase`, `invalidparammix`). No field of a binding needs them.
    */
  private val Excluded: Map[String, Set[String]] = Map(
    InfoParams.meta.path -> Set("preloadcontent", "editintro"),
    RevisionsParams.meta.path -> Set(ParseTree),
    AllRevisionsParams.meta.path -> Set(ParseTree),
    AllDeletedRevisionsParams.meta.path -> Set(ParseTree)
  )

  /** The prop value that brings a revision's `revid` or a log entry's `logid`. */
  private val Ids = "ids"

  /** The prop value of `recentchanges` that brings a log row's `logid`. */
  private val LogInfo = "loginfo"

  /** The prop value of `redirects` and `allredirects` that brings a row's `title`. */
  private val RedirectTitle = "title"

  /** The identity values by module ([[OracleModule.identityValues]]). */
  private val Identity: Map[String, Set[String]] = Map(
    RevisionsParams.meta.path -> Set(Ids),
    AllRevisionsParams.meta.path -> Set(Ids),
    AllDeletedRevisionsParams.meta.path -> Set(Ids),
    UserContribsParams.meta.path -> Set(Ids),
    LogEventsParams.meta.path -> Set(Ids),
    RecentChangesParams.meta.path -> Set(Ids, LogInfo),
    // A redirect is known by its title, which only `rdprop=title` brings.
    RedirectsParams.meta.path -> Set(RedirectTitle),
    // A row of allredirects is known by its target's title, which only `arprop=title` brings.
    AllRedirectsParams.meta.path -> Set(RedirectTitle)
  )

  private def identityOf(meta: ModuleMeta): Set[String] = Identity.getOrElse(meta.path, Set.empty)

  /** The objects keyed by data, by module ([[OracleModule.maps]]): `siteinfo`'s namespaces by id
    * (`ApiQuerySiteinfo::appendNamespaces`), `userinfo`'s rate limits by action, then by the group
    * they apply to (`ApiQueryUserInfo::getRateLimits`), and `imageinfo`'s extended metadata by
    * field name (`FormatMetadata::fetchExtendedMetadata`, read as a `Map`) and thumbnails by width
    * (`ApiQueryImageInfo::getInfo`), and `paraminfo`'s template variables and submodules by name
    * (`ApiParamInfo::getModuleInfo`, read as `Map`s), and what a parsed text sets by name
    * (`ApiParse::execute`), and a page's properties by name (`ApiQueryPageProps::execute`).
    */
  private val Maps: Map[String, Set[KeyPath]] = Map(
    SiteInfoParams.meta.path -> Set(KeyPath.parse("query.namespaces")),
    UserInfoParams.meta.path -> Set(
      KeyPath.parse("query.userinfo.ratelimits"),
      KeyPath.parse("query.userinfo.ratelimits{}")
    ),
    ImageInfoParams.meta.path -> Set("extmetadata", "thumburls")
      .map(named => KeyPath.parse(s"query.pages[].imageinfo[].$named")),
    PagePropsParams.meta.path -> Set(KeyPath.parse("query.pages[].pageprops")),
    ParamInfoParams.meta.path -> (for
      list <- Set("parameters", "templatedparameters")
      named <- Set("submodules", "templatevars")
    yield KeyPath.parse(s"paraminfo.modules[].$list[].$named")),
    ParseParams.meta.path -> Set("properties", "indicators", "jsconfigvars")
      .map(named => KeyPath.parse(s"parse.$named"))
  )

  private def mapsOf(meta: ModuleMeta): Set[KeyPath] = Maps.getOrElse(meta.path, Set.empty)

  /** The separator of the values of a recorded default. */
  private val DefaultSeparator = '|'

  /** The prop parameter's recorded default values. */
  private[oracle] def defaultsOf(path: String): Vector[String] =
    CoreSnapshot
      .info(path)
      .parameters
      .find(_.name == PropName)
      .flatMap(_.default)
      .fold(Vector.empty[String])(_.split(DefaultSeparator).toVector.filter(_.nonEmpty))

  private def excludedOf(meta: ModuleMeta): Set[String] = Excluded.getOrElse(meta.path, Set.empty)

  /** A request and the binding's decoder over a whole answer body. */
  private final case class Form(request: ApiRequest, decode: ujson.Value => Any)

  /** A form of a binding's selections besides its main one: its name ([[ClaimUnit.form]]) and its
    * request for a selection.
    */
  private final case class Named(name: String)(val build: (Seeded, Selection) => Form)

  /** A module with the binding whose selections it claims; None for a fixed row. */
  private final case class Entry(module: OracleModule, binding: Option[AnyRef])

  lazy val all: Vector[OracleModule] = entries.map(_.module).sortBy(_.path)

  /** The prop parameter's values: the snapshot's enumeration without its internal values, then any
    * value the binding's selections send that the snapshot lacks. Empty for a fixed row.
    */
  def propValues(module: OracleModule): Vector[String] =
    entries
      .find(_.module.path == module.path)
      .flatMap(_.binding)
      .fold(Vector.empty[String])(valuesOf(module.path, _))

  /** The prop parameter's values in 1.47's snapshot, without its internal values; None for a module
    * whose snapshot has no prop parameter.
    */
  def snapshotPropValues(path: String): Option[Vector[String]] =
    CoreSnapshot
      .info(path)
      .parameters
      .find(_.name == PropName)
      .map(prop => prop.`type`.values.filterNot(prop.internalvalues.contains).toVector)

  /** The wire name of the module's prop parameter (`siprop`, `uiprop`), from its generated
    * metadata; None for a module whose 1.47 snapshot has no prop parameter.
    */
  def snapshotPropParameter(path: String): Option[String] =
    ModuleRegistry.get(path).flatMap(_.parameters.find(_.name == PropName)).map(_.wireName)

  private def valuesOf(path: String, binding: AnyRef): Vector[String] =
    val known = snapshotPropValues(path).getOrElse(Vector.empty)
    val sent = selectionsOf(binding).flatMap(_.values).distinct.sorted
    known ++ sent.filterNot(known.contains)

  /** The singles of `Claims.selections`, then those of a composite that no other selection holds.
    */
  private def selectionsOf(binding: AnyRef): Vector[Selection] =
    val claimed = Claims.selections(binding, Claims.Composites)
    claimed ++ Claims
      .selections(binding, Set.empty)
      .filterNot(single => claimed.exists(sameClaim(_, single)))

  /** The labels of a selection binding's units of its main form, in order. */
  def labelsOf(binding: AnyRef): Vector[String] = selectionsOf(binding).map(Claims.label)

  private def sameClaim(one: Selection, other: Selection): Boolean =
    Claims.label(one) == Claims.label(other) && Claims.gate(one) == Claims.gate(other)

  /** Every field of the selections in one selection: the binding's request for all of them. */
  private def union(singles: Vector[Selection]): Selection =
    new Fields[Tuple, Tuple](singles.flatMap(_.specs))

  /** A module whose units are the binding's form for each of its selections. */
  private def selected(
      meta: ModuleMeta,
      binding: AnyRef,
      rows: Option[KeyPath],
      baseline: Seeded => Option[ApiRequest],
      targets: Seeded => Vector[(String, ParamValue)],
      targetParams: Set[String]
  )(form: (Seeded, Selection) => Form): Entry =
    val wire = BindingSupport.wireName(meta, PropName)
    val module = OracleModule(
      path = meta.path,
      rows = rows,
      propParameter = Some(wire),
      units = seeded =>
        selectionsOf(binding).map { single =>
          val built = form(seeded, single)
          ClaimUnit(
            meta.path,
            Claims.label(single),
            Some(Claims.gate(single)),
            built.request,
            built.decode
          )
        },
      baseline = baseline,
      allValues = (seeded, reader) =>
        val values = valuesOf(meta.path, binding).filterNot(value =>
          excludedOf(meta)(value) || reader == Reader.Anonymous && restrictedOf(meta)(value)
        )
        Some(form(seeded, union(selectionsOf(binding))).request.param(wire, Multi(values)))
      ,
      restrictedValues = restrictedOf(meta),
      excludedValues = excludedOf(meta),
      identityValues = identityOf(meta),
      propDefaults = defaultsOf(meta.path),
      targets = targets,
      targetParams = targetParams,
      exampleTarget = exampleTargetOf(meta),
      maps = mapsOf(meta)
    )
    Entry(module, Some(binding))

  /** A module of a fixed row: one unit, labelled `row`. */
  private def fixed(
      meta: ModuleMeta,
      rows: Option[KeyPath],
      baseline: Seeded => Option[ApiRequest],
      targets: Seeded => Vector[(String, ParamValue)],
      targetParams: Set[String]
  )(form: Seeded => Form): Entry =
    val module = OracleModule(
      path = meta.path,
      rows = rows,
      propParameter = None,
      units = seeded =>
        val built = form(seeded)
        Vector(ClaimUnit(meta.path, Claims.Row, None, built.request, built.decode))
      ,
      baseline = baseline,
      allValues = (_, _) => None,
      restrictedValues = Set.empty,
      excludedValues = Set.empty,
      identityValues = Set.empty,
      propDefaults = Vector.empty,
      targets = targets,
      targetParams = targetParams,
      exampleTarget = exampleTargetOf(meta),
      maps = mapsOf(meta)
    )
    Entry(module, None)

  /** The request the query engine sends for a prop module over one chunk of a page set: `prop`, the
    * page set, then the module's own parameters (no `redirects`, which is asked separately).
    */
  private def propForm(set: (String, ParamValue), module: PropModule[?, ?, ?]): Form =
    Form(
      ApiRequest(Query, Vector(QueryProp -> Multi(Seq(module.name)), set) ++ module.params),
      Claims.pages(module)
    )

  private def listForm(call: PagedCall[?]): Form = Form(call.request, Claims.batch(call))

  private def callForm(call: ApiCall[?]): Form = Form(call.request, Claims.call(call))

  /** Another entry point of a binding as a unit of its own (`label`, no gate), which takes only its
    * own answers: its decoder is not the main form's.
    */
  private def entryPoint(meta: ModuleMeta, label: String)(
      form: Seeded => Form
  ): Seeded => Vector[ClaimUnit] = seeded =>
    val built = form(seeded)
    Vector(
      ClaimUnit(meta.path, label, None, built.request, built.decode, withAllValues = false, label)
    )

  /** The binding's selections once more for each of `forms`, each unit under its selection's label
    * and gate: the same decoder over answers of other requests (another state, a side given as a
    * text).
    */
  private def moreForms(meta: ModuleMeta, binding: AnyRef)(
      forms: Named*
  ): Seeded => Vector[ClaimUnit] = moreFormsOf(meta, binding, _ => true)(forms*)

  /** [[moreForms]] for the selections whose label `only` keeps. */
  private def moreFormsOf(meta: ModuleMeta, binding: AnyRef, only: String => Boolean)(
      forms: Named*
  ): Seeded => Vector[ClaimUnit] = seeded =>
    for
      form <- forms.toVector
      single <- selectionsOf(binding) if only(Claims.label(single))
      built = form.build(seeded, single)
    yield ClaimUnit(
      meta.path,
      Claims.label(single),
      Some(Claims.gate(single)),
      built.request,
      built.decode,
      withAllValues = true,
      form.name
    )

  extension (entry: Entry)
    /** The entry with `more` units after its own. */
    private def plus(more: Seeded => Vector[ClaimUnit]): Entry =
      val module = entry.module
      entry.copy(module = module.copy(units = seeded => module.units(seeded) ++ more(seeded)))

  // The seeded targets, without those of the states that only the recorded modules need
  // (Catalogue.Recorded): a request names at most 50 pages or revisions.

  private def asked[A](seeded: Map[A, StateId]): Vector[A] =
    seeded.collect { case (key, state) if !Catalogue.Recorded(state) => key }.toVector

  private def titlesOf(seeded: Seeded): Vector[String] = asked(seeded.titles).sorted

  /** The seeded categories, each with a small first letter, so that the answer tells under which
    * title it has each.
    */
  private def categoriesOf(seeded: Seeded): Vector[CategoryName] =
    titlesOf(seeded).collect { case s"Category:$name" =>
      CategoryName(s"${name.head.toLower}${name.tail}")
    }

  private[oracle] def titleSet(seeded: Seeded): (String, ParamValue) =
    Titles -> Multi(titlesOf(seeded))

  private def revisionSet(seeded: Seeded): (String, ParamValue) =
    RevIds -> Multi(asked(seeded.revisions).sorted.map(_.toString))

  private def target(seeded: Seeded, state: StateId): String =
    seeded.targets
      .get(state)
      .flatMap(_.headOption)
      .getOrElse(throw IllegalStateException(s"no target in state ${state.name}"))

  private def editor(seeded: Seeded): String = target(seeded, Catalogue.Editor)

  private def userNames(seeded: Seeded): Vector[String] = asked(seeded.users).sorted

  /** The names of the oracle's accounts: the users but the names without an account. */
  private def accountNames(seeded: Seeded): Vector[String] =
    seeded.users.collect { case (name, state) if Catalogue.Accounts(state) => name }.toVector.sorted

  /** The longest prefix of every seeded account's name (the editor's name). */
  private def accountPrefix(seeded: Seeded): String =
    accountNames(seeded)
      .reduceOption((one, other) => one.take(one.zip(other).takeWhile((a, b) => a == b).size))
      .getOrElse(editor(seeded))

  private def template(seeded: Seeded): String =
    seeded.targets
      .getOrElse(Catalogue.OtherNamespace, Vector.empty)
      .find(_.startsWith(Seeder.TemplatePrefix))
      .getOrElse(throw IllegalStateException("no template among the seeded targets"))

  /** A text that transcludes the seeded template. */
  private def transclusion(seeded: Seeded): String =
    s"{{${template(seeded).stripPrefix(Seeder.TemplatePrefix)}}}"

  /** The two oldest revisions of [[Catalogue.OrdinaryPage]]: the ordinary page's, which the seeding
    * saves first (the current revisions of the hiding pages are in that state too, made later).
    */
  private def ordinaryRevisions(seeded: Seeded): Sides =
    seeded.revisions
      .collect { case (id, state) if state == Catalogue.OrdinaryPage => id }
      .toVector
      .sorted
      .take(ComparedRevisions) match
      case Vector(from, to) => Sides(RevisionId(from), RevisionId(to))
      case other            => throw IllegalStateException(s"not two ordinary revisions: $other")

  /** The two revisions `compare` sets side by side. */
  private final case class Sides(from: RevisionId, to: RevisionId)

  private def baselineOf(set: Seeded => (String, ParamValue)): Seeded => Option[ApiRequest] =
    seeded => Some(ApiRequest(Query, Vector(set(seeded))))

  private val NoBaseline: Seeded => Option[ApiRequest] = _ => None

  private def wires(meta: ModuleMeta, names: String*): Set[String] =
    names.map(BindingSupport.wireName(meta, _)).toSet

  private def single(meta: ModuleMeta, name: String)(
      value: Seeded => String
  ): Seeded => Vector[(String, ParamValue)] =
    seeded => Vector(BindingSupport.wireName(meta, name) -> Single(value(seeded)))

  private val NoTargets: Seeded => Vector[(String, ParamValue)] = _ => Vector.empty

  private val titleTargets: Seeded => Vector[(String, ParamValue)] = seeded =>
    Vector(titleSet(seeded))

  private def path(text: String): Option[KeyPath] = Some(KeyPath.parse(text))

  private def pageRows(name: String): Option[KeyPath] = path(s"query.pages[].$name[]")

  private val Pages: Option[KeyPath] = path("query.pages[]")

  private def listRows(name: String): Option[KeyPath] = path(s"query.$name[]")

  /** A selected prop module over the seeded titles. */
  private def selectedProp(meta: ModuleMeta, binding: AnyRef, rows: Option[KeyPath])(
      module: Selection => PropModule[?, ?, ?]
  ): Entry =
    selected(meta, binding, rows, baselineOf(titleSet), titleTargets, PageSetParams)(
      (seeded, single) => propForm(titleSet(seeded), module(single))
    )

  /** A fixed prop module over the seeded titles. */
  private def fixedProp(meta: ModuleMeta, rows: Option[KeyPath])(
      module: PropModule[?, ?, ?]
  ): Entry =
    fixed(meta, rows, baselineOf(titleSet), titleTargets, PageSetParams)(seeded =>
      propForm(titleSet(seeded), module)
    )

  /** The labels of the units of other entry points: `AllUsers.active`, `Search.answers`,
    * `CategoryInfo.byNames` and `Backlinks.throughRedirects`.
    */
  val Active = "active"
  val Answers = "answers"
  val ByNames = "byNames"
  val ThroughRedirects = "throughRedirects"

  /** The modules `paraminfo` describes: the main module (no `group`), a generator
    * (`query+revisions`), a prop module that is none (`query+info`, no `generator`) and a module
    * that needs no read rights (`login`, no `readrights`).
    */
  val ParamInfoModules: Vector[String] =
    Vector("main", RevisionsParams.meta.path, InfoParams.meta.path, LoginParams.meta.path)

  /** The names of the forms besides the main ones ([[ClaimUnit.form]]), which [[OracleRefusals]]
    * names too: `compare` of the ordinary revisions reversed and of a side given as a text, `parse`
    * of a text, `alldeletedrevisions` of the run's pages by title.
    */
  val ReversedForm = "ordinary reversed"
  val TextFromForm = "text as the from side"
  val TextToForm = "text as the to side"
  val WikitextForm = "wikitext"
  val RunPrefixForm = "the run's prefix"

  /** The form of `compare` of the first revision of `from` against the first of `to`. */
  def comparedForm(from: StateId, to: StateId): String = s"${from.name} against ${to.name}"

  /** The form of `parse` of the first revision of `state` by its `oldid`. */
  def oldidForm(state: StateId): String = s"oldid of ${state.name}"

  /** The labels of `Parse.visibility`. */
  val ParsedVisibility: Set[String] = Set("textdeleted", "textsuppressed")

  private val MainSlot = "main"
  private val Wikitext = "wikitext"

  /** The text a side of `compare` is given as. */
  private val ComparedText = "A text given as a side."

  /** Which side of `compare` a text is given as. */
  private enum Side:
    case From, To
  import Side.*

  /** `params` with the main slot's text and model of `side` given as [[ComparedText]]. */
  private def textSide(params: CompareParams, side: Side): CompareParams = side match
    case From =>
      params.fromtextSlot(MainSlot, ComparedText).fromcontentmodelSlot(MainSlot, Wikitext)
    case To => params.totextSlot(MainSlot, ComparedText).tocontentmodelSlot(MainSlot, Wikitext)

  /** The first revision of `from` against the first of `to`: each side's hidden flags (both orders
    * of a pair), a deleted revision's `archive`, and `next` of a hidden revision (its page's
    * current revision follows it).
    */
  private def compared(from: StateId, to: StateId): Named =
    Named(comparedForm(from, to)) { (seeded, fields) =>
      callForm(
        Compare(
          fields,
          CompareParams()
            .from(Compare.Side.Rev(revisionOf(seeded, from)))
            .to(Compare.Side.Rev(revisionOf(seeded, to)))
        )
      )
    }

  /** `parse` of the first revision of `state` by its `oldid`. */
  private def parsedOldid(state: StateId): Named =
    Named(oldidForm(state)) { (seeded, fields) =>
      callForm(
        Parse(fields, ParseParams().source(ParseParams.Source.Revision(revisionOf(seeded, state))))
      )
    }

  /** The first revision of `state`. */
  private def revisionOf(seeded: Seeded, state: StateId): RevisionId =
    seeded.revisions
      .collect { case (id, `state`) => id }
      .minOption
      .map(RevisionId(_))
      .getOrElse(throw IllegalStateException(s"no revision of ${state.name}"))

  /** The wikitext `parse` is given: a link and a transclusion of seeded pages. */
  private def parsedText(seeded: Seeded): String =
    s"[[${target(seeded, Catalogue.OrdinaryPage)}]] ${transclusion(seeded)}"

  private lazy val entries: Vector[Entry] = Vector(
    // prop modules
    selected(
      RevisionsParams.meta,
      Revisions,
      pageRows("revisions"),
      baselineOf(revisionSet),
      titleTargets,
      PageSetParams
    )((seeded, single) => propForm(revisionSet(seeded), Revisions(single))),
    selectedProp(CategoriesParams.meta, Categories, pageRows("categories"))(Categories(_)),
    selectedProp(ImageInfoParams.meta, ImageInfo, Pages)(single =>
      ImageInfo(single, ImageInfoParams().limitMax().urlwidth(ThumbWidth))
    ),
    selectedProp(InfoParams.meta, Info, Pages)(Info(_)),
    selectedProp(LangLinksParams.meta, LangLinks, pageRows("langlinks"))(LangLinks(_)),
    selectedProp(RedirectsParams.meta, Redirects, pageRows("redirects"))(Redirects(_)),
    fixedProp(LinksParams.meta, pageRows("links"))(Links()),
    fixedProp(TemplatesParams.meta, pageRows("templates"))(Templates()),
    fixedProp(ImagesParams.meta, pageRows("images"))(Images()),
    fixedProp(CategoryInfoParams.meta, Pages)(CategoryInfo()).plus(
      entryPoint(CategoryInfoParams.meta, ByNames)(seeded =>
        listForm(CategoryInfo.byNames(categoriesOf(seeded)))
      )
    ),
    fixedProp(PagePropsParams.meta, Pages)(PageProps()),
    // list modules of a selection
    selected(
      UsersParams.meta,
      Users,
      listRows("users"),
      NoBaseline,
      seeded =>
        Vector(BindingSupport.wireName(UsersParams.meta, "users") -> Multi(userNames(seeded))),
      wires(UsersParams.meta, "users", "userids")
    )((seeded, single) => listForm(Users.byNames(userNames(seeded).map(UserName(_)), single))),
    selected(
      AllUsersParams.meta,
      AllUsers,
      listRows("allusers"),
      NoBaseline,
      single(AllUsersParams.meta, "prefix")(accountPrefix),
      wires(AllUsersParams.meta, "from", "to", "prefix")
    )((seeded, fields) =>
      listForm(AllUsers(fields, AllUsersParams().prefix(accountPrefix(seeded))))
    ).plus(
      entryPoint(AllUsersParams.meta, Active)(seeded =>
        listForm(AllUsers.active(AllUsers.identity, AllUsersParams().prefix(accountPrefix(seeded))))
      )
    ),
    selected(
      LogEventsParams.meta,
      LogEvents,
      listRows("logevents"),
      NoBaseline,
      single(LogEventsParams.meta, "user")(editor),
      wires(LogEventsParams.meta, "user", "title", "prefix")
    )((seeded, fields) => listForm(LogEvents(fields, LogEventsParams().end(seeded.since)))),
    selected(
      RecentChangesParams.meta,
      RecentChanges,
      listRows("recentchanges"),
      NoBaseline,
      single(RecentChangesParams.meta, "user")(editor),
      wires(RecentChangesParams.meta, "user", "title")
    )((seeded, fields) => listForm(RecentChanges(fields, RecentChangesParams().end(seeded.since)))),
    selected(
      AllRevisionsParams.meta,
      // its rows are Revisions' rows, selected by Revisions' fields
      Revisions,
      path("query.allrevisions[].revisions[]"),
      NoBaseline,
      single(AllRevisionsParams.meta, "user")(editor),
      wires(AllRevisionsParams.meta, "user")
    )((seeded, fields) => listForm(AllRevisions(fields, AllRevisionsParams().end(seeded.since)))),
    selected(
      UserContribsParams.meta,
      UserContribs,
      listRows("usercontribs"),
      NoBaseline,
      single(UserContribsParams.meta, "user")(editor),
      wires(UserContribsParams.meta, "user", "userids", "userprefix", "iprange")
    )((seeded, fields) =>
      listForm(
        UserContribs(
          fields,
          UserContribsParams(UserContribsParams.By.Users(Seq(UserName(editor(seeded)))))
            .end(seeded.since)
        )
      )
    ),
    selected(
      AllDeletedRevisionsParams.meta,
      // its rows are Revisions' rows, selected by Revisions' fields
      Revisions,
      path("query.alldeletedrevisions[].revisions[]"),
      NoBaseline,
      single(AllDeletedRevisionsParams.meta, "user")(editor),
      wires(AllDeletedRevisionsParams.meta, "user")
    )((seeded, fields) =>
      listForm(
        AllDeletedRevisions(
          fields,
          AllDeletedRevisionsParams().user(UserName(editor(seeded))).end(seeded.since)
        )
      )
    ).plus(
      // Every deleted revision of the run's pages, whoever made it (an IP address's `anon`): the
      // editor's alone lack it, and an example reaches the run's rows only on a fresh container.
      moreForms(AllDeletedRevisionsParams.meta, Revisions)(Named(RunPrefixForm) {
        (seeded, fields) =>
          listForm(AllDeletedRevisions(fields, AllDeletedRevisionsParams().prefix(seeded.prefix)))
      })
    ),
    selected(
      SearchParams.meta,
      Search,
      listRows("search"),
      NoBaseline,
      single(SearchParams.meta, "search")(_.prefix),
      wires(SearchParams.meta, "search")
    )((seeded, fields) => listForm(Search(seeded.prefix, fields)))
      .plus(
        entryPoint(SearchParams.meta, Answers)(seeded =>
          listForm(Search.answers(seeded.prefix, Search.page))
        )
      ),
    // list modules of a fixed row
    fixed(
      CategoryMembersParams.meta,
      listRows("categorymembers"),
      NoBaseline,
      single(CategoryMembersParams.meta, "title")(target(_, Catalogue.FullCategory)),
      wires(CategoryMembersParams.meta, "title", "pageid")
    )(seeded =>
      listForm(
        CategoryMembers(Category(target(seeded, Catalogue.FullCategory).stripPrefix("Category:")))
      )
    ),
    fixed(
      EmbeddedInParams.meta,
      listRows("embeddedin"),
      NoBaseline,
      single(EmbeddedInParams.meta, "title")(template),
      wires(EmbeddedInParams.meta, "title", "pageid")
    )(seeded => listForm(EmbeddedIn(PageTitle(template(seeded))))),
    fixed(
      BacklinksParams.meta,
      listRows("backlinks"),
      NoBaseline,
      single(BacklinksParams.meta, "title")(target(_, Catalogue.OrdinaryPage)),
      wires(BacklinksParams.meta, "title", "pageid")
    )(seeded => listForm(Backlinks(PageTitle(target(seeded, Catalogue.OrdinaryPage)))))
      .plus(
        entryPoint(BacklinksParams.meta, ThroughRedirects)(seeded =>
          listForm(Backlinks.throughRedirects(PageTitle(target(seeded, Catalogue.OrdinaryPage))))
        )
      ),
    fixed(
      AllPagesParams.meta,
      listRows("allpages"),
      NoBaseline,
      single(AllPagesParams.meta, "prefix")(_.prefix),
      wires(AllPagesParams.meta, "from", "to", "prefix")
    )(seeded => listForm(AllPages(AllPagesParams().prefix(seeded.prefix)))),
    selected(
      AllRedirectsParams.meta,
      AllRedirects,
      listRows("allredirects"),
      NoBaseline,
      single(AllRedirectsParams.meta, "prefix")(_.prefix),
      wires(AllRedirectsParams.meta, "from", "to", "prefix")
    )((seeded, fields) =>
      listForm(AllRedirects(fields, AllRedirectsParams().prefix(seeded.prefix)))
    ),
    // calls of a selection
    selected(
      ParseParams.meta,
      Parse,
      None,
      NoBaseline,
      single(ParseParams.meta, "page")(target(_, Catalogue.Linking)),
      wires(ParseParams.meta, "page", "pageid", "oldid")
    )((seeded, fields) =>
      callForm(Parse.page(PageTitle(target(seeded, Catalogue.Linking)), fields))
    )
      .plus(
        moreForms(ParseParams.meta, Parse)(Named(WikitextForm) { (seeded, fields) =>
          callForm(
            Parse.fromWikitext(
              parsedText(seeded),
              PageTitle(target(seeded, Catalogue.Missing)),
              fields
            )
          )
        })
      )
      .plus(
        moreFormsOf(ParseParams.meta, Parse, ParsedVisibility)(
          // A revision whose text is hidden, and one whose text is suppressed: textdeleted and
          // textsuppressed, for a reader who may see the text. Only the visibility's units: the
          // others' answers would hold the flags with their own prop alone, and the gate check
          // would read Gate.Always as a gate on those props.
          parsedOldid(Catalogue.TextHidden),
          parsedOldid(Catalogue.Suppressed)
        )
      ),
    selected(
      ExpandTemplatesParams.meta,
      ExpandTemplates,
      None,
      NoBaseline,
      single(ExpandTemplatesParams.meta, "text")(transclusion),
      wires(ExpandTemplatesParams.meta, "text")
    )((seeded, fields) => callForm(ExpandTemplates(transclusion(seeded), fields))),
    selected(
      CompareParams.meta,
      Compare,
      None,
      NoBaseline,
      seeded =>
        val sides = ordinaryRevisions(seeded)
        Vector(
          BindingSupport.wireName(CompareParams.meta, "fromrev") -> Single(sides.from.toString),
          BindingSupport.wireName(CompareParams.meta, "torev") -> Single(sides.to.toString)
        )
      ,
      wires(CompareParams.meta, "fromrev", "torev", "fromtitle", "totitle", "fromid", "toid")
    )((seeded, fields) =>
      val sides = ordinaryRevisions(seeded)
      callForm(Compare.revisions(sides.from, sides.to, fields))
    ).plus(
      moreForms(CompareParams.meta, Compare)(
        compared(Catalogue.UserHidden, Catalogue.CommentHidden),
        compared(Catalogue.CommentHidden, Catalogue.UserHidden),
        compared(Catalogue.TextHidden, Catalogue.Suppressed),
        compared(Catalogue.Suppressed, Catalogue.TextHidden),
        compared(Catalogue.DeletedPage, Catalogue.DeletedTextHidden),
        compared(Catalogue.DeletedTextHidden, Catalogue.DeletedPage),
        // The later ordinary revision against the earlier: `prev` of the one, `next` of the other.
        Named(ReversedForm) { (seeded, fields) =>
          val sides = ordinaryRevisions(seeded)
          callForm(Compare.revisions(sides.to, sides.from, fields))
        },
        Named(TextFromForm) { (seeded, fields) =>
          val params = textSide(CompareParams().fromslots(MainSlot), From)
          callForm(Compare(fields, params.to(Compare.Side.Rev(ordinaryRevisions(seeded).to))))
        },
        Named(TextToForm) { (seeded, fields) =>
          val params = textSide(CompareParams().toslots(MainSlot), To)
          callForm(Compare(fields, params.from(Compare.Side.Rev(ordinaryRevisions(seeded).from))))
        }
      )
    ),
    // calls of a fixed row
    fixed(SiteInfoParams.meta, None, NoBaseline, NoTargets, Set.empty)(_ => callForm(SiteInfo())),
    fixed(FileRepoInfoParams.meta, None, NoBaseline, NoTargets, Set.empty)(_ =>
      callForm(FileRepoInfo())
    ),
    fixed(UserInfoParams.meta, None, NoBaseline, NoTargets, Set.empty)(_ => callForm(UserInfo())),
    fixed(ParamInfoParams.meta, None, NoBaseline, NoTargets, Set.empty)(_ =>
      callForm(ParamInfo(ParamInfoModules*))
    )
  )
