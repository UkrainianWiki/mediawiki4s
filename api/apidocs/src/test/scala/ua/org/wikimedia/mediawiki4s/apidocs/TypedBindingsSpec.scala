package ua.org.wikimedia.mediawiki4s.apidocs

import ua.org.wikimedia.mediawiki4s.title.{Category, FileName, PageRef, PageTitle}
import ua.org.wikimedia.mediawiki4s.id.RevisionId
import java.lang.reflect.Method
import java.lang.reflect.Modifier

import scala.util.Failure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.apidocs.BindingRuns.Place
import ua.org.wikimedia.mediawiki4s.modules.BindingStyle
import ua.org.wikimedia.mediawiki4s.modules.Revisions
import ua.org.wikimedia.mediawiki4s.modules.generated.*
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.user.UserName

/** The hand-kept table of the typed core bindings, checked against the bindings: their files and
  * tiers (through core's `BindingStyle`), their objects' public selections and entry points (by
  * reflection), and the modules the core docs know.
  */
class TypedBindingsSpec extends AnyFlatSpec with Matchers:

  private val Modules = "ua.org.wikimedia.mediawiki4s.modules"
  private val Generated = s"$Modules.generated"
  private val TypedTiers = Set("fixed", "selected")
  private val DefaultMember = "default"

  private lazy val docs = ApiDocs()

  /** The core binding files that state a typed tier, by name. */
  private lazy val typedBindings: Set[String] =
    val files = BindingStyle.bindingFiles(
      BindingStyle.sourceDir("api/core", "src/main/scala/ua/org/wikimedia/mediawiki4s/modules")
    )
    BindingStyle.statedTiers(files).collect { case (name, tier) if TypedTiers(tier) => name }.toSet

  /** The public `Fields` members of a binding object that are not selections a request maps to, by
    * object, member and reason.
    */
  private val NotSelections: Map[String, Map[String, String]] = Map(
    "Categories" -> Map(DefaultMember -> "an alias of title, which the entry's default names"),
    "ImageInfo" -> Map("recordFields" -> "a composite of other selections, for toRecord"),
    "LangLinks" -> Map(DefaultMember -> "an alias of link, which the entry's default names"),
    "Revisions" -> Map(
      "recordFields" -> "a composite of other selections, for toRecord",
      "recordFieldsWithContent" -> "a composite of other selections, for toRecordWithContent"
    ),
    "Users" -> Map(
      DefaultMember -> "an alias of identity, which the entry's default names",
      "recordFields" -> "a composite of other selections, for toRecord"
    )
  )

  private def objectOf(name: String): Class[?] = Class.forName(s"$Modules.$name$$")

  private def instanceOf(cls: Class[?]): AnyRef =
    // A static field: reflection reads it with no receiver.
    cls.getField("MODULE$").get(null) // scalafix:ok DisableSyntax.null

  private def isPublic(method: Method): Boolean =
    Modifier.isPublic(method.getModifiers) && !method.isSynthetic && !method.isBridge &&
      !method.getName.contains("$")

  /** The public `Fields` members of the object `name`, by member. */
  private def fieldsMembers(name: String): Map[String, Fields[?, ?]] =
    val cls = objectOf(name)
    val instance = instanceOf(cls)
    cls.getDeclaredMethods.toVector
      .filter(m => isPublic(m) && m.getParameterCount == 0)
      .filter(m => classOf[Fields[?, ?]].isAssignableFrom(m.getReturnType))
      .flatMap { m =>
        m.invoke(instance) match
          case fields: Fields[?, ?] => Some(m.getName -> fields)
          case _                    => None
      }
      .toMap

  /** Whether the binding object has the entry form: its method name and parameter types. */
  private def hasForm(binding: String, form: EntryForm): Boolean =
    formMethod(binding, form).isDefined

  /** The binding object's method of an entry form: its name and parameter types. */
  private def formMethod(binding: String, form: EntryForm): Option[Method] =
    val params = Class.forName(s"$Generated.${binding}Params")
    val fields = classOf[Fields[?, ?]]
    val signature: (String, Seq[Class[?]]) = form match
      case EntryForm.Empty         => ("apply", Seq.empty)
      case EntryForm.Fields        => ("apply", Seq(fields))
      case EntryForm.Params        => ("apply", Seq(params))
      case EntryForm.FieldsParams  => ("apply", Seq(fields, params))
      case EntryForm.Named(method) => (method, Seq(params))
    signature match
      case (name, types) =>
        objectOf(binding).getMethods.find(m =>
          isPublic(m) && m.getName == name && m.getParameterTypes.toSeq == types
        )

  "TypedBindings" should "have an entry for every typed core binding" in {
    TypedBindings.all.map(_.binding).toSet shouldBe typedBindings
    TypedBindings.all.map(_.binding).distinct.size shouldBe TypedBindings.all.size
    TypedBindings.all.map(_.path).distinct.size shouldBe TypedBindings.all.size
  }

  it should "name only modules the core docs know" in {
    val unknown = TypedBindings.all.filterNot(e => docs.module(e.path).map(_.set) == Some("core"))
    unknown.map(_.path) shouldBe empty
  }

  it should "name each binding's own module" in {
    val wrong = for
      entry <- TypedBindings.all
      path = BindingStyle.metaOf(objectOf(entry.binding)).map(_.path)
      if !path.contains(entry.path)
    yield s"${entry.binding}: ${entry.path}, not $path"
    wrong shouldBe empty
  }

  it should "name only entry forms its binding has" in {
    val missing = for
      entry <- TypedBindings.all
      form <- entry.forms.toVector ++ entry.generatorForm
      if !hasForm(entry.binding, form)
    yield s"${entry.binding}: $form"
    missing shouldBe empty
  }

  it should "give a generator form exactly to the generators" in {
    val generators = Set(Shape.ListGenerator)
    for entry <- TypedBindings.all if entry.shape != Shape.Prop do
      withClue(entry.binding)(entry.generatorForm.isDefined shouldBe generators(entry.shape))
  }

  it should "list every public selection of a selection binding" in {
    for entry <- TypedBindings.all do
      val left = NotSelections.getOrElse(entry.fieldsFrom, Map.empty)
      val members = fieldsMembers(entry.fieldsFrom).keySet -- left.keySet
      withClue(entry.binding)(entry.selections.map(_.member).toSet shouldBe members)
      entry.selections.map(_.member).distinct.size shouldBe entry.selections.size
  }

  it should "compute each selection's values from the binding" in {
    TypedBindings
      .byPath("query+revisions")
      .get
      .selections
      .find(_.member == "content")
      .get
      .values shouldBe Revisions.content.values
    for
      entry <- TypedBindings.all
      members = fieldsMembers(entry.fieldsFrom)
      selection <- entry.selections
    do
      withClue(s"${entry.binding}.${selection.member}") {
        selection.values shouldBe members(selection.member).values
      }
  }

  it should "name as its default a selection whose values are the binding's default" in {
    for entry <- TypedBindings.all; default <- entry.default do
      val selection = entry.selections.find(_.member == default)
      withClue(entry.binding)(selection should not be empty)
      fieldsMembers(entry.fieldsFrom).get(DefaultMember).foreach { fields =>
        withClue(entry.binding)(selection.map(_.values) shouldBe Some(fields.values))
      }
  }

  it should "keep refused parameters the binding refuses" in {
    TypedBindings.byPath("query+revisions").get.refused should contain allOf (
      "limit",
      "dir",
      "start"
    )
    TypedBindings.byPath("query+backlinks").get.refused should contain("redirect")
  }

  it should "name only parameters and prop values the module has" in {
    val unknown = for
      entry <- TypedBindings.all
      module = docs.module(entry.path).get
      names = module.parameters.map(_.name).toSet
      wire <- entry.additions.map(_.wire) ++ entry.refused ++ entry.bounds.map(_.wire) ++
        entry.reads.map(_.wire)
      if !names(wire)
    yield s"${entry.path}: $wire"
    unknown shouldBe empty
    val unselectable = for
      entry <- TypedBindings.all
      addition <- entry.additions
      value <- addition.whenSelected
      if !entry.selections.exists(_.values(value))
    yield s"${entry.path}: ${addition.wire} when $value"
    unselectable shouldBe empty
  }

  it should "tie an addition only to a form its binding is called in" in {
    val wrong = for
      entry <- TypedBindings.all
      addition <- entry.additions
      form <- addition.form
      if !entry.forms(form)
    yield s"${entry.path}: ${addition.wire} in $form"
    wrong shouldBe empty
    TypedBindings.byPath("query+siteinfo").get.additions.map(_.form) shouldBe
      Vector(Some(EntryForm.Empty))
  }

  it should "leave to the library every parameter the session fills" in {
    // A typed snippet leaves the session's token out as one of the library's own parameters.
    val sessions = for
      entry <- TypedBindings.all
      param <- docs.module(entry.path).get.parameters if param.role == ParamRole.Session
    yield entry.path -> param.wireName
    sessions.filterNot((_, wire) => Typed.LibraryParams(wire)) shouldBe empty
    sessions.map((path, _) => path).toSet shouldBe
      TypedBindings.all.filter(_.shape == Shape.Write).map(_.path).toSet - "purge"
  }

  it should "bound the thumbnail size of imageinfo" in {
    TypedBindings.byPath("query+imageinfo").get.bounds shouldBe
      Vector(Bound("urlwidth", 1), Bound("urlheight", 1))
  }

  /** The selections a typed snippet can join for an entry: those it always includes (no prop
    * value), and each that is the first in table order to carry one of its own values among the
    * selections whose values it holds (so a request of exactly its values picks it).
    */
  private def joinable(entry: TypedBinding): Vector[Selection] =
    entry.selections.filter { selection =>
      selection.values.isEmpty || selection.values.exists { value =>
        entry.selections
          .find(other => other.values(value) && other.values.subsetOf(selection.values))
          .contains(selection)
      }
    }

  it should "give the selections a snippet can join labels of their own" in {
    val clashes = for
      entry <- TypedBindings.all
      members = fieldsMembers(entry.fieldsFrom)
      pair <- joinable(entry).combinations(2).toVector
      first <- pair.headOption.toVector
      second <- pair.lastOption.toVector
      common = members(first.member).labels.intersect(members(second.member).labels)
      if common.nonEmpty
    yield s"${entry.binding}: ${first.member} and ${second.member} share ${common.mkString(", ")}"
    clashes shouldBe empty
  }

  it should "find an entry by its path and no other" in {
    TypedBindings.byPath("query+categorymembers").map(_.binding) shouldBe Some("CategoryMembers")
    TypedBindings.byPath("query+example") shouldBe None
  }

  // The bindings run: what they add and refuse, on a recording backend

  /** The params of a binding whose generated class has required arguments, or that the binding
    * refuses empty, by binding, with the reason; every other binding runs with `{B}Params()`.
    */
  private val SmallestParams: Map[String, (() => AnyRef, String)] = Map(
    "Search" -> (() => SearchParams("Example"), "srsearch is a required argument"),
    "ExpandTemplates" -> (
      () => ExpandTemplatesParams("{{Example}}"),
      "text is a required argument"
    ),
    "Move" -> (
      () => MoveParams(PageRef.page(PageTitle("Example")), PageTitle("Example 2")),
      "the page and to are required arguments"
    ),
    "Undelete" -> (() => UndeleteParams(PageTitle("Example")), "title is a required argument"),
    "Protect" -> (
      () => ProtectParams(PageRef.page(PageTitle("Example")), Seq("edit=sysop")),
      "the page and protections are required arguments"
    ),
    "RevisionDelete" -> (
      () => RevisionDeleteParams(RevisionDeleteParams.Items.Revisions(Seq(RevisionId(1)), None)),
      "the items are a required argument"
    ),
    "Edit" -> (() => EditParams(PageRef.page(PageTitle("Example"))), "the page is required"),
    "Delete" -> (() => DeleteParams(PageRef.page(PageTitle("Example"))), "the page is required"),
    "CategoryMembers" -> (
      () => CategoryMembersParams(PageRef.category(Category("Example"))),
      "the category is a required argument"
    ),
    "EmbeddedIn" -> (
      () => EmbeddedInParams(PageRef.page(PageTitle("Template:Example"))),
      "the page is a required argument"
    ),
    "Backlinks" -> (
      () => BacklinksParams(PageRef.page(PageTitle("Example"))),
      "the page is a required argument"
    ),
    "UserContribs" -> (
      () => UserContribsParams(UserContribsParams.By.Users(Seq(UserName("ExampleUser")))),
      "whose contributions is a required argument"
    ),
    "Block" -> (
      () => BlockParams(BlockParams.Target.User(UserName("ExampleUser"))),
      "the target is a required argument"
    ),
    "Upload" -> (
      () => UploadParams().filename(FileName("Example.png")).filekey("example-key"),
      "Upload.publish refuses params without a filename, and publishes a stashed file by its key"
    )
  )

  /** One parameter of each binding, not in its `refused`, with a value its call sends as it is;
    * `None` with the reason where the binding takes none. That every other parameter is taken
    * without a refusal is the check of `notRefused`; this one checks that the value goes out
    * unchanged.
    */
  private val PassThrough: Map[String, Either[String, (String, String)]] = Map(
    "Revisions" -> Right("rvsection" -> "1"),
    "ImageInfo" -> Right("iiextmetadatalanguage" -> "en"),
    "Info" -> Right("intestactions" -> "edit"),
    "CategoryInfo" -> Left("its only parameter is cicontinue, which the prop form refuses"),
    "PageProps" -> Right("ppprop" -> "displaytitle"),
    "Links" -> Right("plnamespace" -> "0"),
    "Templates" -> Right("tlnamespace" -> "10"),
    "Images" -> Right("imimages" -> "File:Example.png"),
    "Categories" -> Right("clcategories" -> "Category:Example"),
    "LangLinks" -> Right("lllang" -> "de"),
    "Redirects" -> Right("rdnamespace" -> "0"),
    "CategoryMembers" -> Right("cmtitle" -> "Category:Example"),
    "EmbeddedIn" -> Right("eititle" -> "Template:Example"),
    "AllPages" -> Right("apprefix" -> "Example"),
    "AllRedirects" -> Right("arprefix" -> "Example"),
    "Backlinks" -> Right("bltitle" -> "Example"),
    "AllRevisions" -> Right("arvuser" -> "ExampleUser"),
    "RecentChanges" -> Right("rcnamespace" -> "0"),
    "Search" -> Right("srnamespace" -> "0"),
    "AllUsers" -> Right("auprefix" -> "Example"),
    "Users" -> Right("ususers" -> "ExampleUser"),
    "UserContribs" -> Right("ucuser" -> "ExampleUser"),
    "LogEvents" -> Right("leuser" -> "ExampleUser"),
    "AllDeletedRevisions" -> Right("adruser" -> "ExampleUser"),
    "SiteInfo" -> Right("siinlanguagecode" -> "en"),
    "FileRepoInfo" -> Left("its only form, FileRepoInfo(), takes no params"),
    "UserInfo" -> Left("its only form, UserInfo(), takes no params"),
    "ParamInfo" -> Right("modules" -> "query"),
    "Parse" -> Right("title" -> "Example"),
    "ExpandTemplates" -> Right("title" -> "Example"),
    "Compare" -> Right("fromtitle" -> "Example"),
    "Edit" -> Right("title" -> "Example"),
    "Upload" -> Right("comment" -> "Example"),
    "Move" -> Right("reason" -> "Example"),
    "Delete" -> Right("title" -> "Example"),
    "Undelete" -> Right("reason" -> "Example"),
    "Protect" -> Right("title" -> "Example"),
    "Purge" -> Right("titles" -> "Example"),
    "RevisionDelete" -> Right("reason" -> "Example"),
    "Block" -> Right("user" -> "ExampleUser")
  )

  private val Max = "max"
  private val GeneratorPrefix = "g"
  private val ActionName = "action"
  private val PropName = "prop"
  private val PropSeparator = '|'
  private val QueryModule = "query+"
  private val Sample = "1"

  private def paramsOf(binding: String): AnyRef =
    SmallestParams.get(binding) match
      case Some((build, _)) => build()
      case None             =>
        val companion = Class.forName(s"$Generated.${binding}Params$$")
        companion.getMethod("apply").invoke(instanceOf(companion))

  /** `params.param(wire, value)` of a generated params class. */
  private def withParam(params: AnyRef, wire: String, value: ParamValue): AnyRef =
    params.getClass
      .getMethod("param", classOf[String], classOf[ParamValue])
      .invoke(params, wire, value)

  /** The names a params value sends itself (`toParams`). */
  private def ownNames(params: AnyRef): Set[String] =
    params.getClass.getMethod("toParams").invoke(params) match
      case pairs: Vector[?] =>
        pairs.collect { case (name: String, _) => name }.toSet
      case _ => Set.empty

  /** The binding's value in a form, for a selection (a member) and params. */
  private def build(
      entry: TypedBinding,
      form: EntryForm,
      selection: Option[String],
      params: AnyRef
  ): AnyRef =
    val method = formMethod(entry.binding, form).get
    val fields = selection.map(fieldsMembers(entry.fieldsFrom)).toVector
    val args: Vector[AnyRef] = form match
      case EntryForm.Empty                       => Vector.empty
      case EntryForm.Fields                      => fields
      case EntryForm.Params | EntryForm.Named(_) => Vector(params)
      case EntryForm.FieldsParams                => fields :+ params
    method.invoke(instanceOf(objectOf(entry.binding)), args*)

  private def placeOf(entry: TypedBinding): Place = entry.shape match
    case Shape.Prop                       => Place.Prop
    case Shape.List | Shape.ListGenerator => Place.List
    case Shape.Call                       => Place.Call
    case Shape.Write                      => Place.Write

  /** The selection a form is run with: none for a fixed binding, the default for `Empty`, else the
    * default or the first selection, and the first selection that carries each value an addition
    * waits for; in the binding's fields form (`B(fields)`, or `B(fields, params)` for a binding
    * without it) outside a generator, every selection once.
    */
  private def selectionsFor(
      entry: TypedBinding,
      form: EntryForm,
      place: Place
  ): Vector[Option[String]] =
    if entry.selections.isEmpty then Vector(None)
    else
      val base = entry.default.orElse(entry.selections.headOption.map(_.member))
      val waited =
        if form == EntryForm.Empty || place == Place.Generator then Vector.empty
        else
          entry.additions
            .flatMap(_.whenSelected)
            .flatMap(value => entry.selections.find(_.values(value)).map(_.member))
      val fieldsForm =
        if entry.forms(EntryForm.Fields) then EntryForm.Fields else EntryForm.FieldsParams
      val every =
        if form == fieldsForm && place != Place.Generator then entry.selections.map(_.member)
        else Vector.empty
      (base +: (waited ++ every).map(Some(_))).distinct

  /** Every form of every entry, with its place: the call forms, then the generator form. */
  private def runs: Vector[(TypedBinding, Place, EntryForm)] =
    for
      entry <- TypedBindings.all
      (place, form) <- entry.forms.toVector.sortBy(_.toString).map(placeOf(entry) -> _) ++
        entry.generatorForm.map(Place.Generator -> _)
    yield (entry, place, form)

  /** The values of a prop as sent, joined by `|`; none for an empty prop. */
  private def propValues(wire: String): Set[String] =
    wire.split(PropSeparator).toSet.filter(_.nonEmpty)

  /** The parameters that select the entry's module at its place, which its run sends beside the
    * module's own: `prop` and the page set's `titles` for a prop module, `generator` at a
    * generator, `list` for a list module and `meta` for a meta module's call; none for an action.
    */
  private def selectorsOf(entry: TypedBinding, place: Place): Set[String] = place match
    case Place.Prop                                       => Set(PropName, "titles")
    case Place.Generator                                  => Set("generator")
    case Place.List                                       => Set("list")
    case Place.Call if entry.path.startsWith(QueryModule) => Set("meta")
    case Place.Call | Place.Write                         => Set.empty

  private def prefixOf(place: Place): String =
    if place == Place.Generator then GeneratorPrefix else ""

  it should "add, when run, exactly the parameters each form declares" in {
    val wrong = for
      (entry, place, form) <- runs
      selection <- selectionsFor(entry, form, place)
      module = docs.module(entry.path).get
      params = paramsOf(entry.binding)
      run = BindingRuns.run(place, module.name, build(entry, form, selection, params))
      sent <- run.sent.headOption.toVector
      prefix = prefixOf(place) + module.prefix
      own = ownNames(params).map(prefixOf(place) + _)
      propWire = prefix + PropName
      selecting = entry.selections.nonEmpty
      added = sent.collect {
        case (name, value)
            if name != ActionName && !selectorsOf(entry, place)(name) && !own(name) &&
              !Typed.LibraryParams(name) && !(selecting && name == propWire) &&
              !(name == prefix + "limit" && value == Max) =>
          name.stripPrefix(prefix) -> value
      }
      values = selection
        .flatMap(m => entry.selections.find(_.member == m))
        .fold(Set.empty)(_.values)
      // A selection binding sends its selection's values as its prop, but at a generator, whose
      // form sends no prop.
      expectedProp = if place == Place.Generator then Set.empty else values
      sentProp = sent.get(propWire).fold(Set.empty[String])(propValues)
      declared = entry.additions.collect {
        case a if a.form.forall(_ == form) && a.whenSelected.forall(values) => a.wire -> a.value
      }.toMap
      if added != declared || (selecting && sentProp != expectedProp)
    yield s"${entry.binding} $place $form ${selection.getOrElse("")}: sent $added, declared " +
      s"$declared; prop $sentProp, selected $expectedProp"
    wrong shouldBe empty
  }

  it should "send a request in every form it runs" in {
    val silent = for
      (entry, place, form) <- runs
      selection <- selectionsFor(entry, form, place)
      run = BindingRuns.run(
        place,
        docs.module(entry.path).get.name,
        build(entry, form, selection, paramsOf(entry.binding))
      )
      if run.sent.isEmpty
    yield s"${entry.binding} $place $form: ${run.outcome}"
    silent shouldBe empty
  }

  /** The first form of an entry that takes params, with its place, and the selection it runs with.
    */
  private def paramsForm(entry: TypedBinding): Option[(Place, EntryForm, Option[String])] =
    val place = placeOf(entry)
    entry.forms.toVector
      .filter {
        case EntryForm.Params | EntryForm.FieldsParams | EntryForm.Named(_) => true
        case EntryForm.Empty | EntryForm.Fields                             => false
      }
      .sortBy(_.toString)
      .headOption
      .map(form => (place, form, selectionsFor(entry, form, place).head))

  /** A run of the entry's params form with one more parameter. */
  private def runWith(
      entry: TypedBinding,
      wire: String,
      value: ParamValue
  ): Option[BindingRuns.Run] =
    for (place, form, selection) <- paramsForm(entry)
    yield BindingRuns.run(
      place,
      docs.module(entry.path).get.name,
      build(entry, form, selection, withParam(paramsOf(entry.binding), wire, value))
    )

  /** A value of the parameter's kind: the flag for a boolean, else a short text. */
  private def sample(entry: TypedBinding, wire: String): ParamValue =
    docs.module(entry.path).flatMap(_.parameter(wire)).map(_.kind) match
      case Some(ParamKind.Bool) => ParamValue.Flag
      case _                    => ParamValue.Single("1")

  /** Whether a run failed with the binding's refusal of `wire`: an `IllegalArgumentException` whose
    * message names it.
    */
  private def refusedBy(run: BindingRuns.Run, wire: String): Boolean = run.outcome match
    case Failure(e: IllegalArgumentException) => Option(e.getMessage).exists(_.contains(wire))
    case _                                    => false

  it should "refuse, when run, each parameter and value it is said to refuse, sending nothing" in {
    // The entries that take no params, where the refusals and pass-throughs cannot run.
    TypedBindings.all.filter(paramsForm(_).isEmpty).map(_.binding).toSet shouldBe
      Set("FileRepoInfo", "UserInfo")
    val sent = for
      entry <- TypedBindings.all
      module = docs.module(entry.path).get
      (wire, value) <- entry.refused.toVector.sorted.map(w =>
        (module.prefix + w) -> sample(entry, module.prefix + w)
      ) ++ entry.bounds.map(b =>
        (module.prefix + b.wire) -> ParamValue.Single((b.min - 1).toString)
      )
      run <- runWith(entry, wire, value).toVector
      if !refusedBy(run, wire) || run.sent.nonEmpty
    yield s"${entry.binding} $wire: ${run.outcome}, sent ${run.sent.size}"
    sent shouldBe empty
  }

  /** A value of the parameter's kind that its module takes: the flag for a boolean, an
    * enumeration's first value, the least value of a bound, else a short text.
    */
  private def accepted(entry: TypedBinding, doc: ParamDoc): ParamValue =
    doc.kind match
      case ParamKind.Bool => ParamValue.Flag
      case _              =>
        val bound = entry.bounds.find(_.wire == doc.name).map(_.min.toString)
        val listed = doc.enumeration.flatMap(_.values.headOption).map(_.wire)
        ParamValue.Single(bound.orElse(listed).getOrElse(Sample))

  /** The parameters of an entry's module that its params form must take without refusing: all but
    * those the table says it refuses, the prop parameter of a selection, a templated one, the
    * session's token, a file part and those its read rules hold.
    */
  private def notRefused(entry: TypedBinding): Vector[ParamDoc] =
    val held = entry.reads.map(_.wire).toSet
    docs.module(entry.path).toVector.flatMap(_.parameters).filterNot { doc =>
      entry.refused(doc.name) || (entry.selections.nonEmpty && doc.name == PropName) ||
      doc.templateVars.nonEmpty || doc.role == ParamRole.Session ||
      doc.kind == ParamKind.Upload || held(doc.name)
    }

  it should "take, when run, every parameter of its module the table does not say it refuses" in {
    val refused = for
      entry <- TypedBindings.all
      doc <- notRefused(entry)
      run <- runWith(entry, doc.wireName, accepted(entry, doc)).toVector
      if run.sent.isEmpty || refusedBy(run, doc.wireName)
    yield s"${entry.binding} ${doc.wireName}: ${run.outcome}, sent ${run.sent.size}"
    refused shouldBe empty
  }

  it should "send, when run, a parameter it does not refuse, as it is" in {
    PassThrough.keySet shouldBe TypedBindings.all.map(_.binding).toSet
    val lost = for
      entry <- TypedBindings.all
      (wire, value) <- PassThrough(entry.binding).toOption.toVector
      run <- runWith(entry, wire, ParamValue.Single(value)).toVector
      if !run.sent.headOption.exists(_.get(wire).contains(value))
    yield s"${entry.binding} $wire: ${run.outcome}, sent ${run.sent.headOption}"
    lost shouldBe empty
    // A bound's least value goes through, so the bound is exactly `min`.
    val bounded = for
      entry <- TypedBindings.all
      bound <- entry.bounds
      wire = docs.module(entry.path).get.prefix + bound.wire
      run <- runWith(entry, wire, ParamValue.Single(bound.min.toString)).toVector
      if !run.sent.headOption.exists(_.get(wire).contains(bound.min.toString))
    yield s"${entry.binding} $wire=${bound.min}: ${run.outcome}"
    bounded shouldBe empty
  }

  it should "send exactly the union of the values of the selections a snippet joins" in {
    // `a ++ b` is `new Fields(a.specs ++ b.specs)`; the evidence of distinct labels it asks for
    // cannot be given generically, so the joined selection is built as `++` builds it.
    def joined(parts: Vector[Fields[?, ?]]): Fields[?, ?] =
      new Fields[EmptyTuple, EmptyTuple](parts.flatMap(_.specs))
    val wrong = for
      entry <- TypedBindings.all
      members = fieldsMembers(entry.fieldsFrom)
      joinedSet = joinable(entry)
      parts <- joinedSet.combinations(2).toVector :+ joinedSet
      if parts.nonEmpty
      fields = parts.map(s => members(s.member))
      union = fields.flatMap(_.values).toSet
      if joined(fields).values != union
    yield s"${entry.binding}: ${parts.map(_.member).mkString(" ++ ")} sends " +
      s"${joined(fields).values}, not $union"
    wrong shouldBe empty
  }
