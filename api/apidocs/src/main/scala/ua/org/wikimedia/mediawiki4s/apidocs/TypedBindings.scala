package ua.org.wikimedia.mediawiki4s.apidocs

import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.query.Fields

/** How a typed binding is called. */
private[apidocs] enum Shape:
  /** `.prop(B(…))` on `wiki.query` with a page set or a generator. */
  case Prop

  /** `wiki.pager(B(…)).all`. */
  case List

  /** As [[List]], and also `.generator(B(…))` under `wiki.query`. */
  case ListGenerator

  /** `wiki.call(B(…))`, a read. */
  case Call

  /** `wiki.call(B(…))`, a typed write. */
  case Write

/** An entry point of a binding that a request maps to. */
private[apidocs] enum EntryForm:
  /** `B()`. */
  case Empty

  /** `B(fields)`. */
  case Fields

  /** `B(params)`. */
  case Params

  /** `B(fields, params)`. */
  case FieldsParams

  /** `B.{method}(params)` (`Upload.publish`, `Links.generator`). */
  case Named(method: String)

/** A named selection of a binding: its member (`Revisions.ids` is `ids`) and the prop values it
  * sends, read from the `Fields` value itself.
  */
private[apidocs] final case class Selection(member: String, values: Set[String])

private[apidocs] object Selection:
  def of(member: String, fields: Fields[?, ?]): Selection = Selection(member, fields.values)

/** A parameter a binding sends by itself when the params lack it: its unprefixed name, its value as
  * sent (several values joined by `|`), the prop value that must be selected for it to be sent
  * (`None`: whatever is selected), and the entry form that sends it (`None`: every form).
  *
  * A request's value is the addition's only when it is the same as sent, its values in the same
  * order: `uiprop=ratelimits|groups|rights` is not `UserInfo`'s `groups|rights|ratelimits`.
  */
private[apidocs] final case class Addition(
    wire: String,
    value: String,
    whenSelected: Option[String],
    form: Option[EntryForm]
)

/** A parameter, by its unprefixed name, whose value the binding refuses inside `F` unless it is one
  * whole number of at least `min` (a single value, or a multi-value of one).
  */
private[apidocs] final case class Bound(wire: String, min: Long)

/** A condition on a request's parameter, by its unprefixed name, under which the binding's decoder
  * reads the answer; a request outside it has no typed form.
  */
private[apidocs] enum Condition:
  def wire: String

  /** The request sets `wire`. */
  case Present(wire: String)

  /** The request does not set `wire`. */
  case Absent(wire: String)

  /** The request does not set `wire`, or sets it holding every value of `values`. */
  case AbsentOrHolding(wire: String, values: Set[String])

  /** The request does not set `wire`, or sets it holding at least one value of `values`. */
  case AbsentOrHoldingAny(wire: String, values: Set[String])

/** One typed binding of `core`, imported as `ua.org.wikimedia.mediawiki4s.modules.{binding}`.
  *
  * @param path
  *   the module path a request names (`query+revisions`, `edit`)
  * @param forms
  *   the entry forms a request maps to
  * @param generatorForm
  *   the form under `.generator(…)`: the list's own form for a [[Shape.ListGenerator]],
  *   `Named("generator")` for a prop module that is also a generator
  * @param fieldsFrom
  *   the binding object that holds the selections: the binding itself, or `Revisions` for the
  *   bindings whose rows are its rows (`AllRevisions`, `AllDeletedRevisions`)
  * @param selections
  *   the named selections of a selection binding, empty for a fixed one
  * @param default
  *   the member of `selections` that the forms without fields send (`B()`), if the binding has one
  * @param additions
  *   what the binding sends by itself beyond the generic `{prefix}limit=max` and the default
  *   selection's explicit prop
  * @param refused
  *   the unprefixed parameters the binding refuses inside `F` before anything is sent
  * @param bounds
  *   the parameters whose values the binding refuses inside `F` outside a bound
  * @param reads
  *   the conditions under which the binding's decoder reads the answer
  */
private[apidocs] final case class TypedBinding(
    path: String,
    binding: String,
    shape: Shape,
    forms: Set[EntryForm],
    generatorForm: Option[EntryForm],
    fieldsFrom: String,
    selections: Vector[Selection],
    default: Option[String],
    additions: Vector[Addition],
    refused: Set[String],
    bounds: Vector[Bound],
    reads: Vector[Condition]
)

/** The typed `core` bindings, one entry per binding file of `Response tier: fixed` or `selected`
  * whose module a request names.
  *
  * Kept by hand (the typed snippets design, approach 1): the call shapes and entry forms cannot be
  * derived by reflection (`byUser`, `history`, `Revisions` without `apply()`), and a binding does
  * not carry documentation data of its own. The table compiles against the bindings, so a renamed
  * binding or selection fails the build, and its selections' values are read from the real `Fields`
  * values. `TypedBindingsSpec` checks it against the bindings: an entry for every typed binding
  * file, every public selection listed, every form present and every parameter known.
  */
private[apidocs] object TypedBindings:

  /** The package of the bindings, which a snippet imports each binding from. */
  val Package: String = Revisions.getClass.getPackageName

  private val Generator = EntryForm.Named("generator")

  /** The unprefixed `continue` of a prop module, which `BindingSupport.propForm` refuses in the
    * prop form (api/core/CLAUDE.md, "Refused inside `F`": a caller's `{prefix}continue` in the prop
    * form).
    */
  private val PropRefused: Set[String] = Set("continue")

  /** `{prefix}slots=main` when content is selected (`BindingSupport.mainSlot`). */
  private val MainSlot = Addition("slots", "main", Some("content"), None)

  /** The rows of revisions read content from the main slot alone (`Revisions.content`), and
    * `mainSlot` keeps a caller's `{prefix}slots`: a request whose slots hold neither `main` nor `*`
    * would read no content.
    */
  private val ReadsMainSlot = Condition.AbsentOrHoldingAny("slots", Set("main", "*"))

  /** The name of a binding object (`Revisions`), so that the table names each binding through the
    * object itself and a renamed one fails compilation.
    */
  private def nameOf(binding: AnyRef): String = binding.getClass.getSimpleName.stripSuffix("$")

  private def fixed(
      path: String,
      binding: AnyRef,
      shape: Shape,
      forms: Set[EntryForm],
      generatorForm: Option[EntryForm]
  ): TypedBinding =
    TypedBinding(
      path,
      nameOf(binding),
      shape,
      forms,
      generatorForm,
      nameOf(binding),
      Vector.empty,
      None,
      Vector.empty,
      Set.empty,
      Vector.empty,
      Vector.empty
    )

  private def selected(
      path: String,
      binding: AnyRef,
      shape: Shape,
      forms: Set[EntryForm],
      generatorForm: Option[EntryForm],
      selections: Vector[Selection],
      default: Option[String]
  ): TypedBinding =
    fixed(path, binding, shape, forms, generatorForm)
      .copy(selections = selections, default = default)

  private val revisionSelections: Vector[Selection] = Vector(
    Selection.of("ids", Revisions.ids),
    Selection.of("timestamp", Revisions.timestamp),
    Selection.of("user", Revisions.user),
    Selection.of("userid", Revisions.userid),
    Selection.of("unregistered", Revisions.unregistered),
    Selection.of("userhidden", Revisions.userhidden),
    Selection.of("comment", Revisions.comment),
    Selection.of("parsedcomment", Revisions.parsedcomment),
    Selection.of("commenthidden", Revisions.commenthidden),
    Selection.of("sha1", Revisions.sha1),
    Selection.of("sha1hidden", Revisions.sha1hidden),
    Selection.of("size", Revisions.size),
    Selection.of("flags", Revisions.flags),
    Selection.of("tags", Revisions.tags),
    Selection.of("content", Revisions.content),
    Selection.of("texthidden", Revisions.texthidden),
    Selection.of("suppressed", Revisions.suppressed),
    Selection.of("slots", Revisions.slots)
  )

  private val props: Vector[TypedBinding] = Vector(
    selected(
      "query+revisions",
      Revisions,
      Shape.Prop,
      Set(EntryForm.Fields, EntryForm.FieldsParams),
      None,
      revisionSelections,
      None
    ).copy(
      additions = Vector(MainSlot),
      reads = Vector(ReadsMainSlot),
      // The enumeration-only parameters `Revisions.propForm` refuses in the prop form (api/core/CLAUDE.md,
      // "Refused inside `F`"; `Revisions.EnumerationOnly` is private, so they are listed here).
      refused = PropRefused ++
        Set("limit", "dir", "start", "end", "startid", "endid", "user", "excludeuser")
    ),
    selected(
      "query+imageinfo",
      ImageInfo,
      Shape.Prop,
      Set(EntryForm.Fields, EntryForm.FieldsParams),
      None,
      Vector(
        Selection.of("timestamp", ImageInfo.timestamp),
        Selection.of("user", ImageInfo.user),
        Selection.of("userid", ImageInfo.userid),
        Selection.of("unregistered", ImageInfo.unregistered),
        Selection.of("comment", ImageInfo.comment),
        Selection.of("parsedcomment", ImageInfo.parsedcomment),
        Selection.of("canonicaltitle", ImageInfo.canonicaltitle),
        Selection.of("url", ImageInfo.url),
        Selection.of("thumb", ImageInfo.thumb),
        Selection.of("size", ImageInfo.size),
        Selection.of("pagecount", ImageInfo.pagecount),
        Selection.of("duration", ImageInfo.duration),
        Selection.of("sha1", ImageInfo.sha1),
        Selection.of("mime", ImageInfo.mime),
        Selection.of("thumbmime", ImageInfo.thumbmime),
        Selection.of("mediatype", ImageInfo.mediatype),
        Selection.of("metadata", ImageInfo.metadata),
        Selection.of("commonmetadata", ImageInfo.commonmetadata),
        Selection.of("extmetadata", ImageInfo.extmetadata),
        Selection.of("archivename", ImageInfo.archivename),
        Selection.of("bitdepth", ImageInfo.bitdepth),
        Selection.of("uploadwarning", ImageInfo.uploadwarning),
        Selection.of("userhidden", ImageInfo.userhidden),
        Selection.of("commenthidden", ImageInfo.commenthidden),
        Selection.of("filehidden", ImageInfo.filehidden),
        Selection.of("all", ImageInfo.all)
      ),
      None
    ).copy(
      refused = PropRefused,
      // `ImageInfo.wire` refuses a thumbnail width or height that is not one whole number of at
      // least 1 pixel (api/core/CLAUDE.md, "Refused inside `F`").
      bounds = Vector(Bound("urlwidth", 1), Bound("urlheight", 1))
    ),
    selected(
      "query+info",
      Info,
      Shape.Prop,
      Set(EntryForm.Empty, EntryForm.Fields, EntryForm.FieldsParams),
      None,
      Vector(
        Selection.of("default", Info.default),
        Selection.of("url", Info.url),
        Selection.of("protection", Info.protection),
        Selection.of("talkid", Info.talkid),
        Selection.of("displaytitle", Info.displaytitle)
      ),
      Some("default")
    ).copy(refused = PropRefused),
    fixed(
      "query+categoryinfo",
      CategoryInfo,
      Shape.Prop,
      Set(EntryForm.Empty, EntryForm.Params),
      None
    ).copy(refused = PropRefused),
    fixed("query+links", Links, Shape.Prop, Set(EntryForm.Empty, EntryForm.Params), Some(Generator))
      .copy(refused = PropRefused),
    fixed(
      "query+templates",
      Templates,
      Shape.Prop,
      Set(EntryForm.Empty, EntryForm.Params),
      Some(Generator)
    ).copy(refused = PropRefused),
    fixed(
      "query+images",
      Images,
      Shape.Prop,
      Set(EntryForm.Empty, EntryForm.Params),
      Some(Generator)
    ).copy(refused = PropRefused),
    selected(
      "query+categories",
      Categories,
      Shape.Prop,
      Set(EntryForm.Empty, EntryForm.Fields, EntryForm.FieldsParams),
      Some(Generator),
      Vector(
        Selection.of("title", Categories.title),
        Selection.of("sortkey", Categories.sortkey),
        Selection.of("timestamp", Categories.timestamp),
        Selection.of("hidden", Categories.hidden)
      ),
      Some("title")
    ).copy(refused = PropRefused),
    selected(
      "query+langlinks",
      LangLinks,
      Shape.Prop,
      Set(EntryForm.Empty, EntryForm.Fields, EntryForm.FieldsParams),
      None,
      Vector(
        Selection.of("link", LangLinks.link),
        Selection.of("url", LangLinks.url),
        Selection.of("langname", LangLinks.langname),
        Selection.of("autonym", LangLinks.autonym)
      ),
      Some("link")
    ).copy(refused = PropRefused),
    selected(
      "query+redirects",
      Redirects,
      Shape.Prop,
      Set(EntryForm.Empty, EntryForm.Fields, EntryForm.FieldsParams),
      Some(Generator),
      Vector(
        Selection.of("pageid", Redirects.pageid),
        Selection.of("title", Redirects.title),
        Selection.of("fragment", Redirects.fragment),
        Selection.of("default", Redirects.default)
      ),
      Some("default")
    ).copy(refused = PropRefused)
  )

  private val lists: Vector[TypedBinding] = Vector(
    fixed(
      "query+categorymembers",
      CategoryMembers,
      Shape.ListGenerator,
      Set(EntryForm.Params),
      Some(EntryForm.Params)
    ).copy(
      // `model.CategoryMember` needs `pageid` (`ids`) and `ns` and `title` (`title`), the server's
      // default `cmprop`.
      reads = Vector(Condition.AbsentOrHolding("prop", Set("ids", "title")))
    ),
    fixed(
      "query+embeddedin",
      EmbeddedIn,
      Shape.ListGenerator,
      Set(EntryForm.Params),
      Some(EntryForm.Params)
    ),
    fixed(
      "query+allpages",
      AllPages,
      Shape.ListGenerator,
      Set(EntryForm.Empty, EntryForm.Params),
      Some(EntryForm.Params)
    ),
    selected(
      "query+allredirects",
      AllRedirects,
      Shape.ListGenerator,
      Set(EntryForm.Empty, EntryForm.Fields, EntryForm.FieldsParams),
      Some(EntryForm.FieldsParams),
      Vector(
        Selection.of("ids", AllRedirects.ids),
        Selection.of("title", AllRedirects.title),
        Selection.of("fragment", AllRedirects.fragment),
        Selection.of("interwiki", AllRedirects.interwiki),
        Selection.of("default", AllRedirects.default)
      ),
      Some("default")
    ),
    fixed(
      "query+backlinks",
      Backlinks,
      Shape.ListGenerator,
      Set(EntryForm.Params),
      Some(EntryForm.Params)
    ).copy(
      // `Backlinks.apply` refuses `blredirect` (api/core/CLAUDE.md, "Bindings": `throughRedirects` sends it).
      refused = Set("redirect")
    ),
    selected(
      "query+allrevisions",
      AllRevisions,
      Shape.ListGenerator,
      Set(EntryForm.Fields, EntryForm.FieldsParams),
      Some(EntryForm.FieldsParams),
      revisionSelections,
      None
    ).copy(
      fieldsFrom = nameOf(Revisions),
      additions = Vector(MainSlot),
      reads = Vector(ReadsMainSlot)
    ),
    selected(
      "query+recentchanges",
      RecentChanges,
      Shape.ListGenerator,
      Set(EntryForm.Empty, EntryForm.Fields, EntryForm.FieldsParams),
      Some(EntryForm.FieldsParams),
      Vector(
        Selection.of("changetype", RecentChanges.changetype),
        Selection.of("title", RecentChanges.title),
        Selection.of("ids", RecentChanges.ids),
        Selection.of("user", RecentChanges.user),
        Selection.of("userid", RecentChanges.userid),
        Selection.of("flags", RecentChanges.flags),
        Selection.of("sizes", RecentChanges.sizes),
        Selection.of("timestamp", RecentChanges.timestamp),
        Selection.of("comment", RecentChanges.comment),
        Selection.of("parsedcomment", RecentChanges.parsedcomment),
        Selection.of("redirect", RecentChanges.redirect),
        Selection.of("patrolled", RecentChanges.patrolled),
        Selection.of("loginfo", RecentChanges.loginfo),
        Selection.of("tags", RecentChanges.tags),
        Selection.of("sha1", RecentChanges.sha1),
        Selection.of("actionhidden", RecentChanges.actionhidden),
        Selection.of("userhidden", RecentChanges.userhidden),
        Selection.of("commenthidden", RecentChanges.commenthidden),
        Selection.of("visibility", RecentChanges.visibility),
        Selection.of("default", RecentChanges.default)
      ),
      Some("default")
    ),
    selected(
      "query+search",
      Search,
      Shape.ListGenerator,
      Set(EntryForm.FieldsParams),
      Some(EntryForm.FieldsParams),
      Vector(
        Selection.of("page", Search.page),
        Selection.of("size", Search.size),
        Selection.of("wordcount", Search.wordcount),
        Selection.of("timestamp", Search.timestamp),
        Selection.of("snippet", Search.snippet),
        Selection.of("titlesnippet", Search.titlesnippet),
        Selection.of("categorysnippet", Search.categorysnippet),
        Selection.of("redirecttitle", Search.redirecttitle),
        Selection.of("redirectsnippet", Search.redirectsnippet),
        Selection.of("sectiontitle", Search.sectiontitle),
        Selection.of("sectionsnippet", Search.sectionsnippet),
        Selection.of("isfilematch", Search.isfilematch),
        Selection.of("extensiondata", Search.extensiondata),
        Selection.of("default", Search.default)
      ),
      Some("default")
    ),
    selected(
      "query+allusers",
      AllUsers,
      Shape.List,
      Set(EntryForm.Empty, EntryForm.Fields, EntryForm.FieldsParams),
      None,
      Vector(
        Selection.of("identity", AllUsers.identity),
        Selection.of("editcount", AllUsers.editcount),
        Selection.of("registration", AllUsers.registration),
        Selection.of("groups", AllUsers.groups),
        Selection.of("implicitgroups", AllUsers.implicitgroups),
        Selection.of("rights", AllUsers.rights),
        Selection.of("block", AllUsers.block),
        Selection.of("tempexpired", AllUsers.tempexpired)
      ),
      // `AllUsers()` sends `Users.default`, which is `Users.identity`.
      Some("identity")
    ),
    selected(
      "query+users",
      Users,
      Shape.List,
      Set(EntryForm.FieldsParams),
      None,
      Vector(
        Selection.of("identity", Users.identity),
        Selection.of("editcount", Users.editcount),
        Selection.of("registration", Users.registration),
        Selection.of("groups", Users.groups),
        Selection.of("implicitgroups", Users.implicitgroups),
        Selection.of("rights", Users.rights),
        Selection.of("emailable", Users.emailable),
        Selection.of("gender", Users.gender),
        Selection.of("block", Users.block),
        Selection.of("tempexpired", Users.tempexpired)
      ),
      Some("identity")
    ),
    selected(
      "query+usercontribs",
      UserContribs,
      Shape.List,
      Set(EntryForm.FieldsParams),
      None,
      Vector(
        Selection.of("user", UserContribs.user),
        Selection.of("ids", UserContribs.ids),
        Selection.of("title", UserContribs.title),
        Selection.of("timestamp", UserContribs.timestamp),
        Selection.of("flags", UserContribs.flags),
        Selection.of("comment", UserContribs.comment),
        Selection.of("size", UserContribs.size),
        Selection.of("sizediff", UserContribs.sizediff),
        Selection.of("tags", UserContribs.tags),
        Selection.of("default", UserContribs.default)
      ),
      Some("default")
    ),
    selected(
      "query+logevents",
      LogEvents,
      Shape.List,
      Set(EntryForm.Empty, EntryForm.Fields, EntryForm.FieldsParams),
      None,
      Vector(
        Selection.of("ids", LogEvents.ids),
        Selection.of("title", LogEvents.title),
        Selection.of("type", LogEvents.`type`),
        Selection.of("user", LogEvents.user),
        Selection.of("userid", LogEvents.userid),
        Selection.of("timestamp", LogEvents.timestamp),
        Selection.of("comment", LogEvents.comment),
        Selection.of("parsedcomment", LogEvents.parsedcomment),
        Selection.of("details", LogEvents.details),
        Selection.of("tags", LogEvents.tags),
        Selection.of("actionhidden", LogEvents.actionhidden),
        Selection.of("userhidden", LogEvents.userhidden),
        Selection.of("commenthidden", LogEvents.commenthidden),
        Selection.of("visibility", LogEvents.visibility),
        Selection.of("default", LogEvents.default)
      ),
      Some("default")
    ),
    selected(
      "query+alldeletedrevisions",
      AllDeletedRevisions,
      Shape.List,
      Set(EntryForm.FieldsParams),
      None,
      revisionSelections,
      None
    ).copy(
      fieldsFrom = nameOf(Revisions),
      additions = Vector(MainSlot),
      reads = Vector(ReadsMainSlot)
    )
  )

  private val calls: Vector[TypedBinding] = Vector(
    fixed(
      "query+siteinfo",
      SiteInfo,
      Shape.Call,
      Set(EntryForm.Empty, EntryForm.Params),
      None
    ).copy(
      // What `SiteInfo()` sends (`SiteInfo.DefaultProps`); `SiteInfo(params)` sends the params' own.
      additions =
        Vector(Addition("prop", SiteInfo.DefaultProps.mkString("|"), None, Some(EntryForm.Empty))),
      // `title.SiteInfo.fromJson` needs `general`, the server's default when `siprop` is absent,
      // and reads an absent `namespaces` or other section as empty.
      reads = Vector(Condition.AbsentOrHolding("prop", Set("general")))
    ),
    fixed("query+filerepoinfo", FileRepoInfo, Shape.Call, Set(EntryForm.Empty), None),
    fixed("query+userinfo", UserInfo, Shape.Call, Set(EntryForm.Empty), None).copy(
      // `session.UserInfo.request`, on which the session's decoder depends.
      additions = Vector(Addition("prop", "groups|rights|ratelimits", None, None))
    ),
    fixed("paraminfo", ParamInfo, Shape.Call, Set(EntryForm.Params), None),
    selected(
      "parse",
      Parse,
      Shape.Call,
      Set(EntryForm.FieldsParams),
      None,
      Vector(
        Selection.of("title", Parse.title),
        Selection.of("revid", Parse.revid),
        Selection.of("text", Parse.text),
        Selection.of("wikitext", Parse.wikitext),
        Selection.of("displaytitle", Parse.displaytitle),
        Selection.of("categories", Parse.categories),
        Selection.of("links", Parse.links),
        Selection.of("templates", Parse.templates),
        Selection.of("images", Parse.images),
        Selection.of("externallinks", Parse.externallinks),
        Selection.of("parsewarnings", Parse.parsewarnings),
        Selection.of("langlinks", Parse.langlinks),
        Selection.of("iwlinks", Parse.iwlinks),
        Selection.of("tocdata", Parse.tocdata),
        Selection.of("sections", Parse.sections),
        Selection.of("showtoc", Parse.showtoc),
        Selection.of("properties", Parse.properties),
        Selection.of("indicators", Parse.indicators),
        Selection.of("modules", Parse.modules),
        Selection.of("jsconfigvars", Parse.jsconfigvars),
        Selection.of("encodedjsconfigvars", Parse.encodedjsconfigvars),
        Selection.of("headhtml", Parse.headhtml),
        Selection.of("categorieshtml", Parse.categorieshtml),
        Selection.of("subtitle", Parse.subtitle),
        Selection.of("parsewarningshtml", Parse.parsewarningshtml),
        Selection.of("limitreporthtml", Parse.limitreporthtml),
        Selection.of("parsetree", Parse.parsetree),
        Selection.of("parsedsummary", Parse.parsedsummary),
        Selection.of("visibility", Parse.visibility)
      ),
      None
    ).copy(
      // api/core/CLAUDE.md, "Refused inside `F`": `onlypst` in `Parse` (its answer has no title).
      refused = Set("onlypst")
    ),
    selected(
      "expandtemplates",
      ExpandTemplates,
      Shape.Call,
      Set(EntryForm.FieldsParams),
      None,
      Vector(
        Selection.of("wikitext", ExpandTemplates.wikitext),
        Selection.of("ttl", ExpandTemplates.ttl),
        Selection.of("volatile", ExpandTemplates.volatile)
      ),
      None
    ),
    selected(
      "compare",
      Compare,
      Shape.Call,
      Set(EntryForm.FieldsParams),
      None,
      Vector(
        Selection.of("ids", Compare.ids),
        Selection.of("title", Compare.title),
        Selection.of("diff", Compare.diff),
        Selection.of("diffsize", Compare.diffsize),
        Selection.of("rel", Compare.rel),
        Selection.of("size", Compare.size),
        Selection.of("timestamp", Compare.timestamp),
        Selection.of("user", Compare.user),
        Selection.of("comment", Compare.comment),
        Selection.of("parsedcomment", Compare.parsedcomment),
        Selection.of("visibility", Compare.visibility),
        Selection.of("archive", Compare.archive),
        Selection.of("default", Compare.default)
      ),
      Some("default")
    ).copy(
      // api/core/CLAUDE.md, "Refused inside `F`": `slots` in `Compare` (its answer has `bodies`).
      refused = Set("slots")
    )
  )

  private val writes: Vector[TypedBinding] = Vector(
    fixed("edit", Edit, Shape.Write, Set(EntryForm.Params), None),
    fixed("upload", Upload, Shape.Write, Set(EntryForm.Named("publish")), None).copy(
      // api/core/CLAUDE.md, "Refused inside `F`": `async`, `checkstatus`, and `stash` in `Upload.publish`.
      // A file part is refused too, but `file` and `chunk` set as text parameters are sent as they
      // are (TypedBindingsSpec runs it), so they are read conditions below.
      refused = Set("async", "checkstatus", "stash"),
      // `Upload.publish` publishes a stashed file: it names it by `filekey`, and refuses params
      // without a `filename`; an upload from a `url`, or of a file's content (`file`, `chunk`, a
      // file part of the request), is not a publication.
      reads = Vector(
        Condition.Present("filekey"),
        Condition.Present("filename"),
        Condition.Absent("url"),
        Condition.Absent("file"),
        Condition.Absent("chunk")
      )
    ),
    fixed("move", Move, Shape.Write, Set(EntryForm.Params), None),
    fixed("delete", Delete, Shape.Write, Set(EntryForm.Params), None),
    fixed("undelete", Undelete, Shape.Write, Set(EntryForm.Params), None),
    fixed("protect", Protect, Shape.Write, Set(EntryForm.Params), None),
    fixed("purge", Purge, Shape.Write, Set(EntryForm.Params), None),
    fixed("revisiondelete", RevisionDelete, Shape.Write, Set(EntryForm.Params), None),
    fixed("block", Block, Shape.Write, Set(EntryForm.Params), None)
  )

  val all: Vector[TypedBinding] = props ++ lists ++ calls ++ writes

  private val paths: Map[String, TypedBinding] = all.map(entry => entry.path -> entry).toMap

  def byPath(path: String): Option[TypedBinding] = paths.get(path)
