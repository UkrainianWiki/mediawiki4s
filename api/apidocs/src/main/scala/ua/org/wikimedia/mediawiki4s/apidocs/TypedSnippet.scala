package ua.org.wikimedia.mediawiki4s.apidocs

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.apidocs.Snippet.NotTyped
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** What a typed snippet takes as the library's. */
private[apidocs] object Typed:

  /** The library's own parameters, which a typed snippet leaves out: the token the session fills,
    * and what the pipeline and the session set (`format`, `formatversion`, `errorformat`, `assert`,
    * `assertuser`, `maxlag`, and the query's `continue`).
    */
  val LibraryParams: Set[String] = Set(
    "token",
    "format",
    "formatversion",
    "errorformat",
    "assert",
    "assertuser",
    "maxlag",
    "continue"
  )

/** The typed form of a request (`Snippet.typed`): which call of the bindings of `TypedBindings`
  * expresses it, or why none does.
  */
private[apidocs] object TypedSnippet:

  private type Pairs = Vector[(String, ParamValue)]

  private val QueryAction = "query"
  private val QueryModule = "query+"

  /** The unprefixed name of a selection binding's prop parameter, and the query's own `prop`. */
  private val PropName = "prop"
  private val ListName = "list"
  private val MetaName = "meta"
  private val GeneratorName = "generator"
  private val RedirectsName = "redirects"
  private val Selecting = Set(PropName, ListName, MetaName, GeneratorName)

  /** The page sets of a query and the `QueryBuilder` method of each. */
  private val PageSets: Map[String, String] =
    Map("titles" -> "titles", "pageids" -> "pageIds", "revids" -> "revIds")
  private val Titles = "titles"

  /** The forms a call prefers, the shortest first; a named form after them. */
  private val FormOrder: Vector[EntryForm] =
    Vector(EntryForm.Empty, EntryForm.Fields, EntryForm.Params, EntryForm.FieldsParams)

  private val Join = " ++ "

  /** The id type of each numbered page set. */
  private val IdTypes: Map[String, IdType] =
    Map("pageids" -> IdType.PageId, "revids" -> IdType.RevisionId)

  /** Where a module stands in the call: a call is a meta module of a query, an action one of a
    * typed call or write.
    */
  private enum Place:
    case Prop, Generator, List, Call, Action

  /** A module written as its binding's call, with the bindings it names and the imports its params
    * need.
    */
  private final case class Written(
      text: String,
      help: Option[DocText],
      bindings: Vector[String],
      imports: Vector[String]
  )

  def apply(
      action: String,
      params: Pairs,
      docs: ApiDocs,
      options: SnippetOptions
  ): Either[NotTyped, String] =
    val stated = RequestParams.lastValues(
      params.filterNot((name, _) => name == Layout.ActionName || Typed.LibraryParams(name))
    )
    val layout = Layout(Some(action), Snippet.wires(stated), docs)
    for
      actionOwner <- layout.action.toRight(NotTyped.UnknownAction(action))
      _ <- Either.cond(
        action == QueryAction || TypedBindings.byPath(action).exists(fits(_, Place.Action)),
        (),
        NotTyped.NoBinding(action)
      )
      pairs <- shown(stated, layout, options)
      written <-
        if action == QueryAction then query(actionOwner, layout, pairs, options)
        else actionCall(actionOwner, layout, pairs, options)
    yield written

  /** The pairs with their secrets redacted, or the first secret when they are kept. */
  private def shown(
      pairs: Pairs,
      layout: Layout,
      options: SnippetOptions
  ): Either[NotTyped, Pairs] =
    if options.redactSecrets then Right(RequestParams.redacted(pairs, layout))
    else
      pairs
        .collectFirst {
          case (name, _) if RequestParams.secret(name, layout.lookup(name).map(_.doc)) =>
            NotTyped.Secret(name)
        }
        .toLeft(pairs)

  // The call of an action

  /** An action of a typed call or write: `wiki.call(B(…))`, its params the action's own (the
    * session's `token`, a library parameter, already left out).
    */
  private def actionCall(
      actionOwner: Owner,
      layout: Layout,
      pairs: Pairs,
      options: SnippetOptions
  ): Either[NotTyped, String] =
    val actionPairs = owned(layout, pairs)(actionOwner)
    // A parameter that selects submodules (`purge`'s `generator`) brings modules the call's params
    // do not carry.
    val selecting =
      actionPairs.exists((name, _) => actionOwner.lookup(name).exists(_.doc.submodules))
    for
      _ <- stray(mainPairs(layout, pairs)).toLeft(())
      _ <- Either.cond(!selecting && layout.selected.isEmpty, (), NotTyped.Mixed)
      written <- module(actionOwner, Place.Action, actionPairs)
    yield header(Vector(written)) + callCode(written, options)

  /** `wiki.call(B(…))`, with the module's help under comments. */
  private def callCode(written: Written, options: SnippetOptions): String =
    val help = if options.comments then Snippet.comment(written.help) else ""
    s"wiki.call(${written.text})$help"

  // The shapes of a query

  private def query(
      actionOwner: Owner,
      layout: Layout,
      pairs: Pairs,
      options: SnippetOptions
  ): Either[NotTyped, String] =
    def selected(by: String): Vector[Owner] = layout.selected.filter(_.selectedBy.contains(by))
    val ownedBy = owned(layout, pairs)
    val actionPairs = ownedBy(actionOwner)
    // A selecting parameter that selects nothing, and `redirects` with a value, would be dropped;
    // one that names a module twice would be sent with each once (`Layout` keeps one owner each).
    val strays = mainPairs(layout, pairs) ++ actionPairs.filterNot((name, value) =>
      (Selecting(name) && valuesOf(value).nonEmpty &&
        valuesOf(value).distinct == valuesOf(value)) || PageSets.contains(name) ||
        (name == RedirectsName && value == ParamValue.Flag)
    )
    val pageSet = actionPairs.filter((name, _) => PageSets.contains(name))
    val redirects = actionPairs.exists((name, _) => name == RedirectsName)
    val props = selected(PropName)
    val singles = selected(MetaName) ++ selected(ListName)
    val generator = selected(GeneratorName).headOption
    for
      _ <- stray(strays).toLeft(())
      _ <- unknownModule(layout, actionPairs).toLeft(())
      written <-
        if singles.nonEmpty then
          singles match
            case Vector(single) if props.isEmpty && generator.isEmpty && pageSet.isEmpty =>
              alone(single, ownedBy(single), redirects, options)
            case _ => Left(NotTyped.Mixed)
        else if pageSet.nonEmpty && generator.nonEmpty then Left(NotTyped.PageSetWithGenerator)
        else if pageSet.isEmpty && generator.isEmpty then Left(NotTyped.Mixed)
        else pages(pageSet, generator, props, redirects, ownedBy, options)
    yield written

  /** The first value of a selecting parameter (`prop`, `list`, `meta`, `generator`) that selects no
    * module, as the module the binding would need.
    */
  private def unknownModule(layout: Layout, actionPairs: Pairs): Option[NotTyped] =
    val missing = for
      (name, value) <- actionPairs if Selecting(name)
      module <- valuesOf(value)
      path = QueryModule + module
      if !layout.selected.exists(o => o.selectedBy.contains(name) && o.module.path == path)
    yield NotTyped.NoBinding(path)
    missing.headOption

  /** One meta or list module alone: `wiki.call(…)` or `wiki.pager(…).all`. */
  private def alone(
      owner: Owner,
      pairs: Pairs,
      redirects: Boolean,
      options: SnippetOptions
  ): Either[NotTyped, String] =
    val meta = owner.selectedBy.contains(MetaName)
    for
      _ <- Either.cond(!redirects, (), NotTyped.StrayParameter(RedirectsName))
      written <- module(owner, if meta then Place.Call else Place.List, pairs)
    yield
      val help = if options.comments then Snippet.comment(written.help) else ""
      val code =
        if meta then callCode(written, options)
        else if options.comments then s"wiki.pager(${written.text})$help\n${Snippet.Indent}.all"
        else s"wiki.pager(${written.text}).all"
      header(Vector(written)) + code

  /** A query of pages: its page set or generator, its prop modules, `.redirects()`, `.pages.all`.
    */
  private def pages(
      pageSet: Pairs,
      generator: Option[Owner],
      props: Vector[Owner],
      redirects: Boolean,
      owned: Owner => Pairs,
      options: SnippetOptions
  ): Either[NotTyped, String] =
    for
      source <- generator match
        case Some(owner) =>
          module(owner, Place.Generator, owned(owner)).map(w =>
            w.copy(text = s".generator(${w.text})")
          )
        case None => pageSetCall(pageSet)
      modules <- each(props)(owner =>
        module(owner, Place.Prop, owned(owner)).map(w => w.copy(text = s".prop(${w.text})"))
      )
    yield
      val steps = (source +: modules) ++
        Option.when(redirects)(Written(".redirects()", None, Vector.empty, Vector.empty))
      val code =
        if !options.comments then s"wiki.query${steps.map(_.text).mkString}.pages.all"
        else
          ("wiki.query" +: steps.map(s => Snippet.Indent + s.text + Snippet.comment(s.help)) :+
            s"${Snippet.Indent}.pages" :+ s"${Snippet.Indent}.all").mkString("\n")
      header(steps) + code

  /** `.titles(Seq(…))`, `.pageIds(Seq(PageId(…)))` or `.revIds(Seq(RevisionId(…)))`. */
  private def pageSetCall(pageSet: Pairs): Either[NotTyped, Written] = pageSet match
    case Vector((name, value)) =>
      val values = valuesOf(value)
      val items =
        if name == Titles then Some(values.map(v => s"PageTitle(${Snippet.literal(v)})"))
        else
          val numbers = values.map(v => v.toLongOption.filter(_.toString == v))
          val ids = numbers.map(_.map(n => Snippet.idText(IdTypes(name), n)))
          Option.when(ids.forall(_.isDefined))(ids.flatten)
      // The engine sends no page set of no pages, and each page of a page set once
      // (`QueryBuilder.plan` takes its values `distinct`): an empty page set or a repeated value
      // would not be sent as the request sends it.
      // A title with `_` would be sent with a space: `PageTitle` reads `_` as one.
      if name == Titles && values.exists(v => PageTitle(v).value != v) then
        Left(NotTyped.Changed(QueryAction, Titles))
      else
        items
          .filter(_ => Wire.of(value).isDefined && values.nonEmpty && values.distinct == values)
          .map(list =>
            Written(
              s".${PageSets(name)}(${list.mkString("Seq(", ", ", ")")})",
              None,
              Vector.empty,
              IdTypes.get(name).map(Snippet.idImport).toVector ++
                Option.when(name == Titles)(s"${Snippet.TitlePackage}.PageTitle")
            )
          )
          .toRight(NotTyped.StrayParameter(name))
    case _ =>
      Left(NotTyped.StrayParameter(pageSet.drop(1).headOption.fold(Titles)((name, _) => name)))

  // A module as its binding's call

  private def module(owner: Owner, place: Place, pairs: Pairs): Either[NotTyped, Written] =
    val path = owner.module.path
    for
      entry <- TypedBindings.byPath(path).filter(fits(_, place)).toRight(NotTyped.NoBinding(path))
      // The generator form is held to the refusals of the binding's other forms too: conservative,
      // since a request it might have taken stays raw.
      _ <- refusal(entry, owner, pairs).toLeft(())
      propWire = owner.prefix + owner.module.prefix + PropName
      prop = Option
        .when(entry.selections.nonEmpty)(pairs.collectFirst { case (`propWire`, value) => value })
        .flatten
      rest =
        if entry.selections.isEmpty then pairs else pairs.filterNot((name, _) => name == propWire)
      selection <- selectionOf(entry, owner, place, propWire, prop)
      _ <- Either.cond(
        place == Place.Generator || entry.reads.forall(holds(owner, pairs, _)),
        (),
        NotTyped.Unreadable(path)
      )
      (form, params) <- formOf(entry, owner, place, selection, rest, propWire)
      paramsText <-
        if !carriesParams(form) then Right(Snippet.Expression("", Vector.empty))
        else Snippet.paramsExpression(owner, params).toRight(NotTyped.NotBuildable(path))
    yield
      val binding = Snippet.identifier(entry.binding)
      val fields = selection.fold("")(
        _.map(s => s"${Snippet.identifier(entry.fieldsFrom)}.${Snippet.identifier(s.member)}")
          .mkString(Join)
      )
      val text = form match
        case EntryForm.Empty         => s"$binding()"
        case EntryForm.Fields        => s"$binding($fields)"
        case EntryForm.Params        => s"$binding(${paramsText.text})"
        case EntryForm.FieldsParams  => s"$binding($fields, ${paramsText.text})"
        case EntryForm.Named(method) =>
          s"$binding.${Snippet.identifier(method)}(${paramsText.text})"
      val named = entry.binding +: Option.when(carriesFields(form))(entry.fieldsFrom).toVector
      Written(text, owner.module.description, named, paramsText.imports)

  private def fits(entry: TypedBinding, place: Place): Boolean = place match
    case Place.Prop      => entry.shape == Shape.Prop
    case Place.Generator => entry.generatorForm.isDefined
    case Place.List      => entry.shape == Shape.List || entry.shape == Shape.ListGenerator
    case Place.Call      => entry.shape == Shape.Call
    case Place.Action    => entry.shape == Shape.Call || entry.shape == Shape.Write

  /** A templated parameter, one the binding refuses, or a value outside its bound. */
  private def refusal(entry: TypedBinding, owner: Owner, pairs: Pairs): Option[NotTyped] =
    val path = owner.module.path
    pairs.collectFirst {
      case (name, _) if owner.lookup(name).exists(_.doc.templateVars.nonEmpty) =>
        NotTyped.Templated(name)
      case (name, _) if entry.refused(unprefixed(owner, name)) => NotTyped.Refused(path, name)
      case (name, value)
          if entry.bounds.exists(b => b.wire == unprefixed(owner, name) && !within(value, b.min)) =>
        NotTyped.Refused(path, name)
    }

  /** Whether a value is one whole number of at least `min`, as the binding reads it. */
  private def within(value: ParamValue, min: Long): Boolean = value match
    case ParamValue.Single(text)               => text.toLongOption.exists(_ >= min)
    case ParamValue.Multi(Seq(text))           => text.toLongOption.exists(_ >= min)
    case ParamValue.Multi(_) | ParamValue.Flag => false

  /** The selections the call writes: `None` for a fixed binding. */
  private def selectionOf(
      entry: TypedBinding,
      owner: Owner,
      place: Place,
      propWire: String,
      prop: Option[ParamValue]
  ): Either[NotTyped, Option[Vector[Selection]]] =
    val path = owner.module.path
    def defaultSelection = entry.default.flatMap(m => entry.selections.find(_.member == m))
    if entry.selections.isEmpty then Right(None)
    else
      place match
        // The generator form sends no prop: any selection stands for the fields it ignores.
        case Place.Generator =>
          if prop.isDefined then Left(NotTyped.Changed(path, propWire))
          else Right(defaultSelection.orElse(entry.selections.headOption).map(Vector(_)))
        case Place.Prop | Place.List | Place.Call | Place.Action =>
          prop match
            case Some(value) => chosen(entry, path, valuesOf(value)).map(Some(_))
            case None        =>
              val recorded = owner.module
                .parameter(owner.module.prefix + PropName)
                .flatMap(_.default)
                .fold(Set.empty[String])(d => Wire.split(d).toSet)
              defaultSelection
                .filter(_.values == recorded)
                .map(d => Some(Vector(d)))
                .toRight(NotTyped.NoDefault(path))

  /** The selections that send exactly the requested prop values: those without a value, then for
    * each value in request order the first selection in table order that carries it and no value
    * the request lacks.
    */
  private def chosen(
      entry: TypedBinding,
      path: String,
      requested: Vector[String]
  ): Either[NotTyped, Vector[Selection]] =
    val wanted = requested.toSet
    val picked = requested.foldLeft(entry.selections.filter(_.values.isEmpty)) { (acc, value) =>
      if acc.exists(_.values(value)) then acc
      else
        entry.selections.find(s => s.values(value) && s.values.subsetOf(wanted)).fold(acc)(acc :+ _)
    }
    Either.cond(
      wanted.nonEmpty && picked.flatMap(_.values).toSet == wanted,
      picked,
      NotTyped.NoSelection(path, wanted)
    )

  /** Whether the request meets a read condition of the binding. */
  private def holds(owner: Owner, pairs: Pairs, condition: Condition): Boolean =
    val value = pairs.collectFirst {
      case (name, v) if unprefixed(owner, name) == condition.wire => v
    }
    condition match
      case Condition.Present(_)                 => value.isDefined
      case Condition.Absent(_)                  => value.isEmpty
      case Condition.AbsentOrHolding(_, values) =>
        value.forall(v => values.subsetOf(valuesOf(v).toSet))
      case Condition.AbsentOrHoldingAny(_, values) =>
        value.forall(v => valuesOf(v).exists(values))

  /** The shortest form that carries the selection and the params, with the params it carries (less
    * those an addition of that form sends as they are); a generator's own form; else the first
    * parameter no form carries, as `Changed`.
    */
  private def formOf(
      entry: TypedBinding,
      owner: Owner,
      place: Place,
      selection: Option[Vector[Selection]],
      rest: Pairs,
      propWire: String
  ): Either[NotTyped, (EntryForm, Pairs)] =
    val path = owner.module.path
    entry.generatorForm.filter(_ => place == Place.Generator) match
      case Some(form) => Right(form -> rest)
      case None       =>
        val values = selection.fold(Set.empty[String])(_.flatMap(_.values).toSet)
        // Only the default selection alone goes without fields: the forms without them send it.
        val needsFields =
          selection.exists(s => !entry.default.exists(d => s.map(_.member) == Vector(d)))
        // The pairs the form's params must carry: the request's, less those an addition of the form
        // sends itself.
        def leftToParams(form: EntryForm): Pairs = rest.filterNot { (name, value) =>
          entry.additions.exists(a =>
            a.form.forall(_ == form) && a.whenSelected.forall(values) &&
              a.wire == unprefixed(owner, name) && Wire.of(value).contains(a.value)
          )
        }
        val named = entry.forms.toVector.collect { case n: EntryForm.Named => n }.sortBy(_.method)
        val forms = FormOrder.filter(entry.forms) ++ named
        // The pair no form carries: neither as params nor as an addition it sends itself.
        def uncarried = rest
          .collectFirst {
            case pair @ (name, _)
                if forms
                  .forall(form => !carriesParams(form) && leftToParams(form).contains(pair)) =>
              name
          }
          .getOrElse(propWire)
        forms
          .map(form => form -> leftToParams(form))
          .find((form, params) =>
            (params.isEmpty || carriesParams(form)) && (!needsFields || carriesFields(form))
          )
          .toRight(NotTyped.Changed(path, uncarried))

  private def carriesParams(form: EntryForm): Boolean = form match
    case EntryForm.Params | EntryForm.FieldsParams | EntryForm.Named(_) => true
    case EntryForm.Empty | EntryForm.Fields                             => false

  private def carriesFields(form: EntryForm): Boolean = form match
    case EntryForm.Fields | EntryForm.FieldsParams               => true
    case EntryForm.Empty | EntryForm.Params | EntryForm.Named(_) => false

  // Shared pieces

  /** The pairs of `owner` in the request's layout. */
  private def owned(layout: Layout, pairs: Pairs)(owner: Owner): Pairs =
    pairs.filter((name, _) => layout.ownerOf(name).contains(owner))

  /** The pairs of the main module (`uselang`), which no typed call carries. */
  private def mainPairs(layout: Layout, pairs: Pairs): Pairs =
    layout.main.toVector.flatMap(owned(layout, pairs))

  /** The first of `strays`, as the parameter the typed call has no place for. */
  private def stray(strays: Pairs): Option[NotTyped] =
    strays.headOption.map((name, _) => NotTyped.StrayParameter(name))

  /** A parameter's unprefixed name in its module. */
  private def unprefixed(owner: Owner, wire: String): String =
    owner.lookup(wire).map(_.doc.name).getOrElse(owner.local(wire).stripPrefix(owner.module.prefix))

  /** The values of a multi-value as MediaWiki splits its wire form; none for a flag or for one the
    * pipeline refuses. `WriteExamples` reads a request's values with it too.
    */
  private[apidocs] def valuesOf(value: ParamValue): Vector[String] =
    Wire.of(value).fold(Vector.empty[String])(Wire.split)

  /** The `// import` lines: each binding, then what the params need beyond `Snippet.Prelude` and
    * the bindings (a compare side names the `Compare` that the call imports already).
    */
  private def header(written: Vector[Written]): String =
    val bindings =
      written.flatMap(_.bindings).distinct.sorted.map(b => s"${TypedBindings.Package}.$b")
    val others = written.flatMap(_.imports).distinct.sorted.filterNot(bindings.contains)
    (bindings ++ others).map(name => s"${Snippet.ImportLine}$name\n").mkString

  /** Each of `items` through `f`, or the first reason one has none. */
  private def each[A, B](
      items: Vector[A]
  )(f: A => Either[NotTyped, B]): Either[NotTyped, Vector[B]] =
    items.foldLeft[Either[NotTyped, Vector[B]]](Right(Vector.empty)) { (acc, item) =>
      for
        done <- acc
        next <- f(item)
      yield done :+ next
    }
