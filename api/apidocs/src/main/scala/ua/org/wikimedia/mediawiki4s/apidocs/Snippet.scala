package ua.org.wikimedia.mediawiki4s.apidocs

import java.time.Instant
import java.util.Locale
import java.util.regex.Pattern

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.modules.ParamsSupport
import ua.org.wikimedia.mediawiki4s.modules.generated.QueryParams
import ua.org.wikimedia.mediawiki4s.title.{Category, File, Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.UserTarget

/** How a snippet is written.
  *
  * @param comments
  *   each call on a line of its own, followed by `// ` and the first sentence of its help
  * @param redactSecrets
  *   the value of a secret parameter (a name `ApiRequest` redacts, such as `lgpassword` or `token`,
  *   or one the docs mark sensitive) written as the literal `"<redacted>"`, in the same setter or
  *   `param` form; `SnippetOptions(comments)` sets it, and only code that must keep the values
  *   (placeholders of MediaWiki's examples) clears it
  * @param typed
  *   `Snippet.render` writes the request as a call of the typed bindings of `core` where one
  *   expresses it (`Snippet.typed`), else as the raw form
  */
final case class SnippetOptions(comments: Boolean, redactSecrets: Boolean, typed: Boolean)

object SnippetOptions:

  /** Options of the raw form. */
  def apply(comments: Boolean, redactSecrets: Boolean): SnippetOptions =
    SnippetOptions(comments, redactSecrets, typed = false)

  /** Options of the raw form that redact secrets. */
  def apply(comments: Boolean): SnippetOptions = SnippetOptions(comments, redactSecrets = true)

  /** What `Snippet.render` without options uses: no comments, secrets redacted. */
  val Default: SnippetOptions = SnippetOptions(comments = false)

/** A request as Scala source over the generated classes (`{Module}Params`), for the help of a
  * module or an example of it.
  *
  * The snippet is one expression of type `ApiRequest`, after a header of comment lines
  * `// import {name}`, one per import it needs beyond `Prelude`:
  *   - one module, the action alone: `{Class}({arguments}).{setter}(…)….toRequest`;
  *   - with modules the action selects (`list`, `prop`, `meta`, `generator`) or parameters of the
  *     main module (`uselang`, `maxlag`, …):
  *     `{Class}.meta.request({Class}(…)….toParams ++ {Module}(…)….toParams ++ …)`, the action
  *     first, then the selected modules in the order they are selected, then `MainParams`; a module
  *     appears only with parameters of its own, the generator always. The generator writes
  *     `.toGeneratorParams`, which carries `generator={name}`, so the action's `generator` is left
  *     out. The action's metadata builds the request as `toRequest` does, so it is posted, a write
  *     or given its token type just the same.
  *
  * Which module takes a parameter, and how a value is written, follow `Query`'s rules: a value of
  * its kind becomes the setter's argument (a string literal; `7L`; an id's type around its number,
  * `PageId(7)`, with an `L` only past an `Int`; a core namespace's constant, `Namespace.Main`, or
  * `Namespace(100)`; a user as the case of its form, `UserName("…")`, `UserTarget.Ip("…")`,
  * `UserTarget.Interwiki("…")`, `UserTarget.Range("…")` or `UserTarget.Id(UserId(n))`, when the
  * parameter takes that form and the case sends the same text; `20`; `limitMax()`;
  * `namespaceAll()`; `Instant.parse("…")`; a flag's `x()`; `{Class}.{Enum}.{Case}`, or a literal
  * for an open enumeration's other value; a templated setter's variables first). Any other value
  * (outside a closed enumeration, an internal value, a value that is not of its kind or that the
  * setter would not send as it is), and a parameter the module does not know (also a dynamic one),
  * is set with `.param("{wire}", ParamValue.…)`. A module that cannot be built with its class (a
  * required argument missing or not of its kind) is written as its parameters,
  * `Vector("{wire}" -> ParamValue.…, …)`, the action alone as `{Class}.meta.request(Vector(…))`; an
  * action the docs do not know as `ApiRequest("{action}", "{wire}" -> ParamValue.…, …)`, which has
  * none of the flags of `toRequest`. A parameter named `action` is left out (the action is the
  * request's), as are the request's file parts.
  *
  * With `SnippetOptions.redactSecrets` (the default), a secret parameter's value is written as
  * `"<redacted>"`, so a request that carries a password or a token can be shown; such a snippet
  * still compiles but no longer sends the secret.
  *
  * Names are written as the docs resource gives them, a Scala hard keyword in backticks (`` `type`
  * ``, `` `export` ``); arguments are passed by position, so no argument name is written.
  *
  * With `SnippetOptions.typed`, a request that a typed binding of `core` expresses whole is written
  * as that call instead (see `typed`).
  */
object Snippet:

  /** Why a request has no typed form (`typed`), each with a one-line `summary`. */
  enum NotTyped:

    /** The docs do not know the action. */
    case UnknownAction(action: String)

    /** No typed binding of `core` takes the module (`path`) where the request names it: a pack's
      * module, one the docs do not know, one whose binding has no call of that kind (a prop module
      * without a generator form as the generator), or an action without a typed call or write
      * (`login`, whose session the library keeps).
      */
    case NoBinding(path: String)

    /** The modules do not join in one typed call: a list, a meta or a prop module beside a kind the
      * shape does not join (a list or a meta beside props, a generator or a page set; a meta beside
      * a list), two lists or two metas, or prop modules without a page set or a generator; or an
      * action's call or write that carries modules or a generator beyond its own params (`purge`
      * with `generator`), which its params class does not carry.
      */
    case Mixed

    /** A parameter the typed call has no place for: a parameter of the main module (`uselang`), in
      * a query or in an action's call; or one of the `query` action other than the page set, the
      * modules it selects and `redirects` (which only a query of pages takes), such as
      * `indexpageids`, a selecting parameter that selects nothing or names a module twice
      * (`list=allpages|allpages`; the call selects each once), an empty page set, a page set that
      * names a page twice (the engine sends each once), a second page set, or a page id that is not
      * a number.
      */
    case StrayParameter(wire: String)

    /** A generator beside an explicit page set (`titles`, `pageids` or `revids`). */
    case PageSetWithGenerator

    /** No set of the binding's selections sends exactly these prop values: one no selection
      * carries, or none at all (an empty prop, which the binding would leave out).
      */
    case NoSelection(path: String, values: Set[String])

    /** The request has no prop parameter, and the binding has no default selection that sends the
      * module's recorded default.
      */
    case NoDefault(path: String)

    /** The binding refuses the parameter, or its value, inside `F` before anything is sent. */
    case Refused(path: String, wire: String)

    /** The binding would send another value for the parameter, or none: a call that cannot carry
      * it, or a generator form that drops a selection's prop.
      */
    case Changed(path: String, wire: String)

    /** The binding cannot read the answer to this request, or a write's binding cannot send it in
      * this form (an upload from a `url` or of a file's content, which `Upload.publish`, the
      * publication of a stashed file, does not stand for).
      */
    case Unreadable(path: String)

    /** The module's class cannot build its parameters (a required argument missing). */
    case NotBuildable(path: String)

    /** A templated parameter (`rvcontentformat-{slot}`). */
    case Templated(wire: String)

    /** A secret kept as a value (`SnippetOptions.redactSecrets` off). */
    case Secret(wire: String)

    /** The reason in one line, for a message: wire names, actions and module paths as Scala string
      * literals.
      */
    def summary: String = this match
      case UnknownAction(action)     => s"the docs do not know the action ${literal(action)}"
      case NoBinding(path)           => s"no typed binding of core takes ${literal(path)} here"
      case Mixed                     => "the request's modules do not join in one typed call"
      case StrayParameter(wire)      => s"a typed call has no place for ${literal(wire)}"
      case PageSetWithGenerator      => "a generator beside an explicit page set"
      case NoSelection(path, values) =>
        s"no selection of ${literal(path)} sends exactly ${values.toVector.sorted.map(literal).mkString(", ")}"
      case NoDefault(path) =>
        s"${literal(path)} has no default selection that sends its recorded default"
      case Refused(path, wire) => s"the binding of ${literal(path)} refuses ${literal(wire)}"
      case Changed(path, wire) =>
        s"the binding of ${literal(path)} would send another value for ${literal(wire)}, or none"
      case Unreadable(path) =>
        s"the binding of ${literal(path)} cannot read the answer to this request"
      case NotBuildable(path) => s"the class of ${literal(path)} cannot build its parameters"
      case Templated(wire)    => s"${literal(wire)} is a templated parameter"
      case Secret(wire)       => s"${literal(wire)} holds a secret, kept as a value"

  /** The imports every snippet takes as given and its header does not list: `ApiRequest` and the
    * package of the core set's generated classes.
    */
  val Prelude: Vector[String] =
    Vector(classOf[ApiRequest].getName, s"${classOf[QueryParams].getPackageName}.*")

  /** The packages the prelude imports whole. */
  private val PreludePackages = Set(classOf[QueryParams].getPackageName)

  private[apidocs] val ImportLine = "// import "
  private val CommentStart = " // "
  private[apidocs] val Indent = "  "
  private val Max = "max"

  /** The words the Scala 3 scanner reads as keywords wherever they stand
    * (`dotty.tools.dotc.parsing.Tokens.alphaKeywords`, `if` to `macro`); `end`, the last of that
    * range, is read as one only as an end marker. A name that is one goes in backticks.
    */
  private[apidocs] val HardKeywords: Set[String] = Set(
    "abstract",
    "case",
    "catch",
    "class",
    "def",
    "do",
    "else",
    "enum",
    "export",
    "extends",
    "false",
    "final",
    "finally",
    "for",
    "forSome",
    "given",
    "if",
    "implicit",
    "import",
    "lazy",
    "macro",
    "match",
    "new",
    "null",
    "object",
    "override",
    "package",
    "private",
    "protected",
    "return",
    "sealed",
    "super",
    "then",
    "this",
    "throw",
    "trait",
    "true",
    "try",
    "type",
    "val",
    "var",
    "while",
    "with",
    "yield"
  )

  /** Scala source that builds this request, with `SnippetOptions.Default`; see `Snippet`. */
  def render(request: ApiRequest, docs: ApiDocs): String =
    render(request, docs, SnippetOptions.Default)

  /** Scala source that builds this request; see `Snippet`. */
  def render(request: ApiRequest, docs: ApiDocs, options: SnippetOptions): String =
    render(request.action, request.params, docs, options)

  /** The request as a call of the typed bindings of `core`, or why it has none.
    *
    * The snippet is one expression over a `wiki: Wiki[Identity]` in scope, after a header of
    * comment lines `// import {name}`: each binding it names, then what the params classes need
    * beyond `Prelude`. A query of pages is `wiki.query.titles(Seq(…))` (or `pageIds`, `revIds`, or
    * `.generator(G(…))`), one `.prop(B(…))` per prop module in the order `prop` names them,
    * `.redirects()` when the request sets it, and `.pages.all`; one list module alone is
    * `wiki.pager(B(…)).all`; one meta module alone is `wiki.call(B(…))`. A selection binding takes
    * the selections whose prop values are exactly the request's (`Revisions.ids ++
    * Revisions.timestamp`), or its default selection when the request has no prop and the default
    * sends the module's recorded default; the module's other parameters go into its params class,
    * written as the raw form writes them. An action of a typed call or write (`parse`, `compare`,
    * `expandtemplates`, `paraminfo`, `edit`, `upload`'s publication of a stashed file, …) is
    * `wiki.call(B(…))` over the action's own parameters, without the `token` the session fills.
    *
    * The typed call sends what the request sends but for: the library's own parameters (`token`,
    * `format`, `formatversion`, `errorformat`, `assert`, `assertuser`, `maxlag`, `continue`), which
    * are left out; a parameter the request lacks that the binding adds by itself (its
    * `{prefix}limit=max`, the default selection's prop, `{prefix}slots=main` with content); and the
    * order of the prop values. A request that any other difference would change has no typed form:
    * the reason is a `NotTyped`. Secrets are redacted as `options.redactSecrets` says, and a secret
    * kept as a value has no typed form. `options.typed` is not read.
    */
  def typed(request: ApiRequest, docs: ApiDocs, options: SnippetOptions): Either[NotTyped, String] =
    TypedSnippet(request.action, request.params, docs, options)

  /** Scala source that builds a request of this action with these parameters; see `Snippet`. */
  def render(
      action: String,
      params: Vector[(String, ParamValue)],
      docs: ApiDocs,
      options: SnippetOptions
  ): String =
    val typedForm =
      if options.typed then TypedSnippet(action, params, docs, options).toOption else None
    typedForm.getOrElse(raw(action, params, docs, options))

  /** The raw form; see `Snippet`. */
  private def raw(
      action: String,
      params: Vector[(String, ParamValue)],
      docs: ApiDocs,
      options: SnippetOptions
  ): String =
    val stated =
      RequestParams.lastValues(params.filterNot((name, _) => name == Layout.ActionName))
    val pairs =
      if options.redactSecrets then
        RequestParams.redacted(stated, Layout(Some(action), wires(stated), docs))
      else stated
    val layout = Layout(Some(action), wires(pairs), docs)
    val plan = layout.action match
      case None              => Plan.Unknown(pairs)
      case Some(actionOwner) => planned(actionOwner, layout, pairs)
    imports(plan).map(name => s"$ImportLine$name\n").mkString + code(plan, action, options)

  private[apidocs] def wires(pairs: Vector[(String, ParamValue)]): Vector[(String, String)] =
    pairs.map((name, value) => name -> Wire.of(value).getOrElse(""))

  /** An expression and the imports it needs beyond `Prelude`. */
  private[apidocs] final case class Expression(text: String, imports: Vector[String])

  /** A module's parameters as an expression of its class (`{Class}(…).{setter}(…)`, on one line),
    * written as the raw form writes them; `None` when the class cannot build them.
    */
  private[apidocs] def paramsExpression(
      owner: Owner,
      pairs: Vector[(String, ParamValue)]
  ): Option[Expression] =
    segment(owner, pairs) match
      case _: Segment.Raw       => None
      case typed: Segment.Typed =>
        val text = lines(typed, Terminal.Bare, SnippetOptions(comments = false)).mkString
        Some(
          Expression(
            text,
            (classImports(Vector(owner.module)) ++ valueImports(Vector(typed))).distinct.sorted
          )
        )

  // The plan of a snippet

  /** One expression of an argument or of a setter's argument, and the imports it needs (`Instant`,
    * `Namespace`).
    */
  private[apidocs] final case class Value(text: String, imports: Set[String])

  private enum Call:
    case Setter(name: String, args: Vector[Value], help: Option[DocText])
    case Fallback(wire: String, value: ParamValue, help: Option[DocText])

  private enum Segment:
    case Typed(owner: Owner, args: Vector[Value], calls: Vector[Call])
    case Raw(pairs: Vector[(String, ParamValue)])

  private enum Plan:
    /** An action the docs do not know, as its parameters. */
    case Unknown(pairs: Vector[(String, ParamValue)])

    /** The action alone. */
    case Single(action: Owner, segment: Segment)

    /** The action, the selected modules and the main module, each as its parameters. */
    case Combined(action: Owner, parts: Vector[Segment])

    def segments: Vector[Segment] = this match
      case Unknown(pairs)     => Vector(Segment.Raw(pairs))
      case Single(_, segment) => Vector(segment)
      case Combined(_, parts) => parts

    /** The action's module, whose class the snippet names. */
    def actionModule: Option[ModuleDoc] = this match
      case Unknown(_)         => None
      case Single(owner, _)   => Some(owner.module)
      case Combined(owner, _) => Some(owner.module)

  private def planned(
      actionOwner: Owner,
      layout: Layout,
      pairs: Vector[(String, ParamValue)]
  ): Plan =
    val owned = pairs.groupBy((name, _) => layout.ownerOf(name))
    def of(owner: Owner) = owned.getOrElse(Some(owner), Vector.empty)
    val others =
      (layout.selected ++ layout.main.toVector).map(owner => owner -> segment(owner, of(owner)))
    // The generator's class writes `generator={name}`: the action's own parameter is left out.
    val selecting = others
      .collect { case (owner, _: Segment.Typed) if owner.generator => owner }
      .flatMap(_.selectedBy)
      .toSet
    val actionPairs = of(actionOwner).filterNot((name, _) => selecting(name))
    val actionSegment = segment(actionOwner, actionPairs)
    val shown = others.collect {
      case (owner, typed: Segment.Typed)
          if owner.generator || typed.args.nonEmpty ||
            typed.calls.nonEmpty =>
        typed
      case (_, raw @ Segment.Raw(rawPairs)) if rawPairs.nonEmpty => raw
    }
    if shown.isEmpty then Plan.Single(actionOwner, actionSegment)
    else if actionPairs.isEmpty then Plan.Combined(actionOwner, shown)
    else Plan.Combined(actionOwner, actionSegment +: shown)

  /** A module's parameters as its class builds them, or as they are when the class cannot.
    *
    * The members of a sum that the request sends are written as the one case that sends exactly
    * them (`SumSnippet`): as an argument of `apply` for a sum that is one, else as the sum's setter
    * where its first member stands. Members that no case sends so stay `.param(…)` calls, and the
    * class cannot build its parameters when the sum is an argument.
    */
  private def segment(owner: Owner, pairs: Vector[(String, ParamValue)]): Segment =
    val module = owner.module
    val cls = identifier(module.className)
    val byLocal = pairs.map((name, value) => owner.local(name) -> value).toMap
    val sums = module.sums
    // The members of each sum the request sends, with their wire values; `None` when one has none.
    val sent = sums.map { sum =>
      val members = SumSnippet.members(sum).filter(byLocal.contains)
      val wires = members.flatMap(m => byLocal.get(m).flatMap(Wire.of).map(m -> _))
      Option.when(wires.size == members.size)(wires.toMap)
    }
    val cases = sums.indices.map { i =>
      sent(i).filter(_.nonEmpty).flatMap(SumSnippet.value(cls, module, sums(i), _))
    }
    val parameters = module.parameters.filter(_.role == ParamRole.Argument)
    val slots =
      parameters.map(p =>
        p.argumentPosition -> byLocal.get(p.wireName).flatMap(argument(cls, p, _))
      ) ++ sums.indices.collect {
        case i if sums(i).argumentPosition.isDefined => sums(i).argumentPosition -> cases(i)
      }
    val args = slots.sortBy((position, _) => position).map((_, value) => value)
    if args.exists(_.isEmpty) then Segment.Raw(pairs)
    else
      val argumentNames = parameters.map(_.wireName).toSet
      val written = sums.indices.filter(cases(_).isDefined)
      def sumOf(local: String) = written.find(i => sent(i).exists(_.contains(local)))
      val locals = pairs.map((name, _) => owner.local(name))
      val calls = pairs.indices.flatMap { at =>
        val (name, value) = pairs(at)
        val local = locals(at)
        sumOf(local) match
          case _ if argumentNames(local)                     => None
          case Some(i) if sums(i).argumentPosition.isDefined => None
          case Some(i)                                       =>
            // The setter stands where the sum's first member does.
            Option.when(locals.indexWhere(l => sumOf(l).contains(i)) == at) {
              Call.Setter(
                sums(i).setter,
                cases(i).toVector,
                module.parameter(local).flatMap(_.description)
              )
            }
          case None => Some(call(cls, owner, name, value))
      }
      Segment.Typed(owner, args.flatten, calls.toVector)

  private def argument(cls: String, doc: ParamDoc, value: ParamValue): Option[Value] =
    for
      wire <- Wire.of(value)
      values <- if doc.multi then manyOf(cls, doc, wire) else one(cls, doc, wire).map(Vector(_))
    yield
      if doc.multi then
        Value(values.map(_.text).mkString("Seq(", ", ", ")"), values.flatMap(_.imports).toSet)
      else values.head

  private def call(cls: String, owner: Owner, wire: String, value: ParamValue): Call =
    val found = owner.lookup(wire)
    found
      .flatMap(setter(cls, _, value))
      .getOrElse(Call.Fallback(owner.local(wire), value, found.flatMap(_.doc.description)))

  private def setter(cls: String, found: Found, value: ParamValue): Option[Call] =
    val doc = found.doc
    val variables = found.variables.map(v => Value(literal(v), Set.empty))
    def named(name: String, args: Vector[Value]) =
      Call.Setter(name, variables ++ args, doc.description)
    for
      wire <- Wire.of(value)
      if found.variables.size == doc.templateVars.size
      main <- doc.setter
      made <- setterOf(cls, doc, main, wire, named)
    yield made

  /** The setter call of a value in wire form, through `named(setter, arguments)`; `main` is the
    * parameter's main setter. A member of a sum has none: its value stays a pair.
    */
  private def setterOf(
      cls: String,
      doc: ParamDoc,
      main: String,
      wire: String,
      named: (String, Vector[Value]) => Call
  ): Option[Call] = doc.kind match
    case ParamKind.Bool                     => Option.when(wire.isEmpty)(named(main, Vector.empty))
    case ParamKind.Limit if wire == Max     => doc.maxSetter.map(named(_, Vector.empty))
    case ParamKind.Limit | ParamKind.Upload =>
      one(cls, doc, wire).map(v => named(main, Vector(v)))
    case _ if doc.allSpecifier.contains(wire) && doc.allSetter.isDefined =>
      doc.allSetter.map(named(_, Vector.empty))
    case _ if doc.multi => manyOf(cls, doc, wire).map(named(main, _))
    case _              => one(cls, doc, wire).map(v => named(main, Vector(v)))

  /** The values of a multi-valued parameter, each of its kind; `None` when one is not, or when the
    * values would not be sent as this wire value (a value that holds U+001F, which the setter's
    * multi-value could not send, or a wire value MediaWiki reads as the same values but that is
    * written otherwise, such as a lone U+001F), so the value is kept as it is.
    */
  private[apidocs] def manyOf(cls: String, doc: ParamDoc, wire: String): Option[Vector[Value]] =
    val values = Wire.split(wire)
    if !Wire.of(ParamValue.Multi(values)).contains(wire) then None
    else
      val made = values.map(one(cls, doc, _))
      Option.when(made.forall(_.isDefined))(made.flatten)

  /** One value of its kind, as the setter takes it; `None` when it is not of its kind or would not
    * be sent as it is.
    */
  private[apidocs] def one(cls: String, doc: ParamDoc, wire: String): Option[Value] =
    def plain(text: String) = Value(text, Set.empty)
    doc.kind match
      case ParamKind.Text(_) if doc.userTypes.nonEmpty  => userValue(doc.userTypes, wire)
      case ParamKind.Text(_) if doc.titleForm.isDefined =>
        doc.titleForm.flatMap(titleValue(_, wire))
      case ParamKind.Text(_) | ParamKind.Expiry => Some(plain(literal(wire)))
      case ParamKind.Integer                    =>
        wire.toLongOption
          .filter(_.toString == wire)
          .map(n => doc.idType.fold(plain(s"${n}L"))(t => Value(idText(t, n), Set(idImport(t)))))
      case ParamKind.Namespace =>
        wire.toIntOption
          .filter(_.toString == wire)
          .map(n => Value(namespaceText(Namespace(n)), Set(NamespaceImport)))
      case ParamKind.Limit =>
        wire.toIntOption.filter(_.toString == wire).map(n => plain(n.toString))
      case ParamKind.Timestamp =>
        Try(Instant.parse(wire)).toOption
          .filter(ParamsSupport.instant(_) == wire)
          .map(_ => Value(s"Instant.parse(${literal(wire)})", Set(classOf[Instant].getName)))
      case ParamKind.Enumeration =>
        doc.enumeration.flatMap { e =>
          e.values
            .find(_.wire == wire)
            .map(v => plain(s"$cls.${identifier(e.typeName)}.${identifier(v.caseName)}"))
            .orElse(Option.when(e.open && !e.internalValues.contains(wire))(plain(literal(wire))))
        }
      case ParamKind.Bool | ParamKind.Upload | ParamKind.Unknown(_) => None

  /** A user value as the case of `user.UserTarget` its form is ([[UserTarget.parse]]), a name as a
    * bare `UserName`; `None` when the parameter does not take that form, or when the case would
    * send another text (a name with `_`, which `UserName` reads as a space; an id with leading
    * zeros), so the value is kept as it is.
    */
  private def userValue(types: Vector[UserType], wire: String): Option[Value] =
    def target(text: String, imports: String*) =
      Value(s"UserTarget.$text", (UserTargetImport +: imports).toSet)
    val parsed = UserTarget.parse(wire)
    val made = parsed match
      case UserTarget.Name(name) if types.contains(UserType.Name) =>
        Some(Value(s"UserName(${literal(name.value)})", Set(UserNameImport)))
      case UserTarget.Ip(address) if types.contains(UserType.Ip) =>
        Some(target(s"Ip(${literal(address)})"))
      case UserTarget.Interwiki(name) if types.contains(UserType.Interwiki) =>
        Some(target(s"Interwiki(${literal(name)})"))
      case UserTarget.Range(cidr) if types.contains(UserType.Cidr) =>
        Some(target(s"Range(${literal(cidr)})"))
      case UserTarget.Id(id) if types.contains(UserType.Id) =>
        Some(target(s"Id(${idText(IdType.UserId, id.value)})", idImport(IdType.UserId)))
      case _ => None
    made.filter(_ => parsed.wire == wire)

  /** A title value as the literal of its form whose sent text is the wire value exactly: any page a
    * `PageTitle`, a file's or a category's prefixed title `File(…)` or `Category(…)` when it starts
    * with the canonical prefix, a name `FileName(…)` or `CategoryName(…)`, a text without its
    * namespace `TitleText(…)`; `None` when no literal sends that text (a title with `_`, which the
    * title types read as a space; a file's title under another prefix), so the value is kept as it
    * is.
    */
  private def titleValue(form: TitleForm, wire: String): Option[Value] =
    def made(name: String, text: String) =
      Value(s"$name(${literal(text)})", Set(s"$TitlePackage.$name"))
    def prefixed(prefix: String, name: String) =
      Option.when(wire.startsWith(prefix))(made(name, wire.stripPrefix(prefix)))
    val value = form match
      case TitleForm.Page          => Some(made("PageTitle", wire))
      case TitleForm.FileTitle     => prefixed(FileTitlePrefix, "File")
      case TitleForm.CategoryTitle => prefixed(CategoryTitlePrefix, "Category")
      case TitleForm.FileName      => Some(made("FileName", wire))
      case TitleForm.CategoryName  => Some(made("CategoryName", wire))
      case TitleForm.Text          => Some(made("TitleText", wire))
    value.filter(_ => PageTitle(wire).value == wire)

  /** The package of the title types. */
  private[apidocs] val TitlePackage: String = Namespace.getClass.getPackageName

  /** The canonical prefixes `File(…)` and `Category(…)` write. */
  private val FileTitlePrefix: String = File("").value
  private val CategoryTitlePrefix: String = Category("").value

  /** The imports of the types a user setter takes. */
  private val UserNameImport: String = s"${UserTarget.getClass.getPackageName}.UserName"
  private val UserTargetImport: String = s"${UserTarget.getClass.getPackageName}.UserTarget"

  // Imports

  private def imports(plan: Plan): Vector[String] =
    val segments = plan.segments
    val typed = segments.collect { case t: Segment.Typed => t }
    (classImports(plan.actionModule.toVector ++ typed.map(_.owner.module)) ++
      valueImports(segments)).distinct.sorted

  /** The imports of the modules' classes that `Prelude` lacks. */
  private def classImports(modules: Vector[ModuleDoc]): Vector[String] =
    modules.collect {
      case m if !PreludePackages(m.packageName) => s"${m.packageName}.${m.className}"
    }

  /** The imports the segments' values need: `Instant`, `Namespace`, `ParamValue`. */
  private def valueImports(segments: Vector[Segment]): Vector[String] =
    val typed = segments.collect { case t: Segment.Typed => t }
    val values = typed.flatMap(t =>
      t.args ++ t.calls.flatMap {
        case Call.Setter(_, args, _) => args
        case _: Call.Fallback        => Vector.empty
      }
    )
    val paramValue = segments.exists {
      case Segment.Raw(pairs)         => pairs.nonEmpty
      case Segment.Typed(_, _, calls) =>
        calls.exists {
          case _: Call.Fallback => true
          case _: Call.Setter   => false
        }
    }
    values.flatMap(_.imports).distinct ++ Option.when(paramValue)(classOf[ParamValue].getName)

  /** The import of the type a namespace setter takes. */
  private val NamespaceImport: String = s"${Namespace.getClass.getPackageName}.Namespace"

  /** The import of the type an id setter takes. */
  private[apidocs] def idImport(idType: IdType): String =
    s"${PageId.getClass.getPackageName}.$idType"

  /** An id as code: its type around the number, which has an `L` only past an `Int`, so the literal
    * always compiles (`PageId(7)`, `PageId(3000000000L)`).
    */
  private[apidocs] def idText(idType: IdType, n: Long): String =
    if n.isValidInt then s"$idType($n)" else s"$idType(${n}L)"

  /** A namespace as code: a core namespace's constant (`Namespace.UserTalk`, its canonical name
    * with each word capitalised and the spaces dropped; `Namespace.Main` for 0), any other
    * `Namespace(n)`.
    */
  private[apidocs] def namespaceText(ns: Namespace): String =
    if ns == Namespace.Main then "Namespace.Main"
    else
      Namespace.CanonicalNames
        .get(ns)
        .map(name => s"Namespace.${name.split(" ").map(_.capitalize).mkString}")
        .getOrElse(s"Namespace(${ns.value})")

  // Writing

  private def code(plan: Plan, action: String, options: SnippetOptions): String = plan match
    case Plan.Unknown(pairs) =>
      val items = literal(action) +: pairs.map(pair)
      if options.comments && pairs.nonEmpty then
        items.map(Indent + _).mkString("ApiRequest(\n", ",\n", "\n)")
      else items.mkString("ApiRequest(", ", ", ")")
    case Plan.Single(_, typed: Segment.Typed) =>
      lines(typed, Terminal.Request, options).mkString("\n")
    case Plan.Single(owner, raw: Segment.Raw) =>
      s"${metaRequest(owner)}(${lines(raw, Terminal.Bare, options).mkString})"
    case Plan.Combined(owner, segments) =>
      val written = segments.map(s => lines(s, terminal(s), options))
      if !options.comments then
        s"${metaRequest(owner)}(${written.map(_.mkString).mkString(" ++ ")})"
      else
        val body = written.zipWithIndex.flatMap { (segmentLines, index) =>
          val last = index == written.size - 1
          val shifted = segmentLines.map(Indent + _)
          if last then shifted else shifted.init :+ (shifted.last + " ++")
        }
        (s"${metaRequest(owner)}(" +: body :+ ")").mkString("\n")

  /** `{Class}.meta.request`: the action's metadata, which builds the request as `toRequest` does.
    */
  private def metaRequest(action: Owner): String =
    s"${identifier(action.module.className)}.meta.request"

  private enum Terminal(val text: String):
    case Request extends Terminal(".toRequest")
    case Params extends Terminal(".toParams")
    case GeneratorParams extends Terminal(".toGeneratorParams")
    case Bare extends Terminal("")

  private def terminal(segment: Segment): Terminal = segment match
    case Segment.Typed(owner, _, _) if owner.generator => Terminal.GeneratorParams
    case _: Segment.Typed                              => Terminal.Params
    case _: Segment.Raw                                => Terminal.Bare

  /** A segment's lines: one without comments, else the class and each call on its own line, the
    * calls indented, each followed by its help's first sentence.
    */
  private def lines(segment: Segment, end: Terminal, options: SnippetOptions): Vector[String] =
    segment match
      case Segment.Raw(pairs) => Vector(pairs.map(pair).mkString("Vector(", ", ", ")"))
      case Segment.Typed(owner, args, calls) =>
        val head = s"${identifier(owner.module.className)}(${args.map(_.text).mkString(", ")})"
        val written = calls.map(c => "." + callText(c) -> help(c))
        if !options.comments then Vector(head + written.map((text, _) => text).mkString + end.text)
        else
          (head + comment(owner.module.description)) +:
            (written.map((text, h) => Indent + text + comment(h)) :+ (Indent + end.text))

  private def help(call: Call): Option[DocText] = call match
    case Call.Setter(_, _, h)   => h
    case Call.Fallback(_, _, h) => h

  private def callText(call: Call): String = call match
    case Call.Setter(name, args, _)    => s"${identifier(name)}(${args.map(_.text).mkString(", ")})"
    case Call.Fallback(wire, value, _) => s"param(${literal(wire)}, ${paramValue(value)})"

  private def pair(name: String, value: ParamValue): String =
    s"${literal(name)} -> ${paramValue(value)}"

  private def paramValue(value: ParamValue): String = value match
    case ParamValue.Single(v) => s"ParamValue.Single(${literal(v)})"
    case ParamValue.Multi(vs) => s"ParamValue.Multi(Seq(${vs.map(literal).mkString(", ")}))"
    case ParamValue.Flag      => "ParamValue.Flag"

  // Text

  /** The end of the first sentence: a full stop before a capital letter or at the end, but not the
    * one that ends "e.g." or "i.e." in any case ("E.G.", "I.e.").
    */
  private val SentenceEnd = Pattern.compile("(?<!\\b(?i:e\\.g|i\\.e))\\.(?=\\s+\\p{Lu}|$)")
  private val Spaces = Pattern.compile("\\s+")
  private val Colon = ":"
  private val FullStop = "."

  /** `// ` and the first sentence of the help's first block, on one line; `""` without help. */
  private[apidocs] def comment(text: Option[DocText]): String =
    text.flatMap(_.blocks.headOption).fold("") { block =>
      val words = DocText(Vector(block)).plain.codePoints.toArray
        .map(cp => if invisible(cp) then " " else Character.toString(cp))
        .mkString
      val flat = Spaces.matcher(words).replaceAll(" ").trim
      val matcher = SentenceEnd.matcher(flat)
      val sentence = if matcher.find() then flat.substring(0, matcher.end()) else flat
      // A text that introduces the values listed after it ends with a full stop instead.
      val ended = if sentence.endsWith(Colon) then sentence.dropRight(1) + FullStop else sentence
      if ended.isEmpty then "" else CommentStart + ended
    }

  /** A code point a literal or a comment must not hold as it is. */
  private def invisible(codePoint: Int): Boolean =
    Character.getType(codePoint) match
      case Character.CONTROL | Character.FORMAT | Character.LINE_SEPARATOR |
          Character.PARAGRAPH_SEPARATOR | Character.SURROGATE | Character.UNASSIGNED |
          Character.PRIVATE_USE =>
        true
      case _ => false

  /** A Scala string literal: `\` and `"` escaped, every `invisible` code point as `\uXXXX` (a
    * supplementary one as its two surrogates); any other character, non-ASCII too, as it is.
    */
  private[apidocs] def literal(text: String): String =
    text.codePoints.toArray
      .map { cp =>
        if cp == '\\' then "\\\\"
        else if cp == '"' then "\\\""
        else if invisible(cp) then
          Character.toChars(cp).map(c => "\\u%04x".formatLocal(Locale.ROOT, c.toInt)).mkString
        else Character.toString(cp)
      }
      .mkString("\"", "", "\"")

  /** A name as code: as it is when it is a plain identifier and no hard keyword, else in backticks.
    * Throws `IllegalArgumentException` for a name no backticks can hold.
    */
  private[apidocs] def identifier(name: String): String =
    val points = name.codePoints.toArray
    val plain = points.nonEmpty && Character.isUnicodeIdentifierStart(points.head) &&
      points.tail.forall(cp =>
        Character.isUnicodeIdentifierPart(cp) && !Character.isIdentifierIgnorable(cp)
      )
    if plain && !HardKeywords(name) then name
    else if points.isEmpty || points.exists(cp => cp == '`' || invisible(cp)) then
      throw IllegalArgumentException(s"apidocs: ${literal(name)} cannot be a Scala name")
    else s"`$name`"
