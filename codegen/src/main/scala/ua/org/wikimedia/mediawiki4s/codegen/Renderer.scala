package ua.org.wikimedia.mediawiki4s.codegen

import scala.collection.immutable.SortedMap

import ScalaText.{code, define}

final class GenerationError(message: String) extends RuntimeException(message)

/** What the renderer wrote for one module.
  *
  * @param params
  *   the Scala form of each parameter, in the module's order (`ApiModule.allParameters`): the names
  *   the class gives them, which the docs resource takes as they are
  * @param extraExamples
  *   for each sum, an example for each of its cases beyond the first: the main example with only
  *   that sum's case changed
  * @param uncased
  *   the wire names of the members of the sums that no case sends
  * @param sums
  *   the module's sums with their examples
  */
final case class Rendered(
    className: String,
    source: String,
    example: String,
    warnings: Vector[String],
    exampleEnums: String,
    exampleDeprecated: Boolean,
    params: Vector[ScalaParam],
    exampleImports: Vector[String],
    extraExamples: Vector[String] = Vector.empty,
    uncased: Vector[String] = Vector.empty,
    sums: Vector[RenderedSum] = Vector.empty
)

/** A sum of a module, with what its examples check.
  *
  * @param only
  *   whether it is an argument of `apply`
  * @param members
  *   the wire names of its members
  * @param twice
  *   the class built with its first case and then with its last (for an argument, with its last)
  * @param second
  *   the members its last case sends, each with the expression of the `ParamValue` it holds
  */
final case class RenderedSum(
    sum: ScalaSum,
    only: Boolean,
    members: Vector[String],
    twice: String,
    second: Vector[(String, String)]
)

/** The Scala emitter: one `{Module}Params` file from the language-neutral model of one module. */
object Renderer:

  /** More names than this imported from one package make it a wildcard import, as
    * `coalesceToWildcardImportThreshold` in `.scalafix.conf` has it.
    */
  val WildcardAbove: Int = 5

  /** The import of these names of `pkg`, as `OrganizeImports` writes it: one name plainly, several
    * in braces, more than [[WildcardAbove]] as the package's wildcard; none for no names.
    */
  def importOf(pkg: String, names: Vector[String]): Option[String] = names match
    case Vector()                                => None
    case Vector(name)                            => Some(s"import $pkg.$name")
    case several if several.size > WildcardAbove => Some(s"import $pkg.*")
    case several => Some(s"import $pkg.${several.mkString("{", ", ", "}")}")

  /** The imports of these qualified names, one line a package in the order of the packages, each as
    * [[importOf]] writes it.
    */
  def importsOf(qualified: Vector[String]): Vector[String] =
    qualified.distinct
      .groupMap(q => q.take(q.lastIndexOf('.')))(q => q.drop(q.lastIndexOf('.') + 1))
      .toVector
      .sortBy((pkg, _) => pkg)
      .flatMap((pkg, names) => importOf(pkg, names.sorted))

  /** One `{Module}Params` file, not yet formatted. `example` is the expression of Task 8's
    * examples.
    */
  def render(
      set: String,
      pkg: String,
      module: SnapshotModule,
      names: ModuleNames,
      open: OpenEnums
  ): Rendered =
    render(set, pkg, ApiModel.module(module, open), names)

  /** One file, the `integer` parameters `ids` names taking their id types. */
  def render(
      set: String,
      pkg: String,
      module: SnapshotModule,
      names: ModuleNames,
      open: OpenEnums,
      ids: IdParams
  ): Rendered =
    render(set, pkg, ApiModel.module(module, open, ids, None), names)

  /** One file, the `integer` parameters `ids` names taking their id types and the `string` or
    * `title` parameters `titles` names their forms of a title.
    */
  def render(
      set: String,
      pkg: String,
      module: SnapshotModule,
      names: ModuleNames,
      open: OpenEnums,
      ids: IdParams,
      titles: TitleParams
  ): Rendered =
    render(set, pkg, ApiModel.module(module, open, ids, titles, None), names)

  /** The file of a module whose help links to no class: a link to a module is a code span. */
  def render(set: String, pkg: String, model: ApiModule, names: ModuleNames): Rendered =
    render(set, pkg, model, names, _ => None)

  /** The file of a module; `classOf` gives the class of a module path that the help links to,
    * `None` for a module that has no class in the set (its link is then a code span).
    */
  def render(
      set: String,
      pkg: String,
      model: ApiModule,
      names: ModuleNames,
      classOf: String => Option[String]
  ): Rendered =
    render(set, pkg, model, names, classOf, Vector.empty)

  /** The file of a module whose groups are `sums` (`Sums.resolve`): each is one argument of `apply`
    * or one setter in place of its members'.
    */
  def render(
      set: String,
      pkg: String,
      model: ApiModule,
      names: ModuleNames,
      classOf: String => Option[String],
      sums: Vector[ScalaSum]
  ): Rendered =
    guarded(model.path, "the module")(renderModule(set, pkg, model, names, classOf, sums))

  /** The name of a module's class, `{Name}Params`. */
  def className(model: ApiModule, names: ModuleNames): String =
    guarded(model.path, s"module ${Naming.stringLiteral(model.name)}")(
      names.classNameOf(model.path, model.name)
    ) + "Params"

  private def renderModule(
      set: String,
      pkg: String,
      model: ApiModule,
      names: ModuleNames,
      classOf: String => Option[String],
      sums: Vector[ScalaSum]
  ) =
    val packageClause = ScalaText.packageClause(pkg)
    val cls = className(model, names)
    val inSum = sums.flatMap(_.members).map(_.name).toSet
    val params = model.allParameters.map(p => ScalaParam(model, cls, p, classOf, inSum(p.name)))
    val codes = sums.map(SumCode(_, cls, params))
    val placed = Placed(params, codes)
    checkClassNames(model, cls, params, codes)
    checkCompanionNames(model, cls, params, codes)
    val enums = params.flatMap(_.enumeration)
    val source = Vector(
      header(set, model.path) + packageClause,
      imports(model, params, codes),
      classDefinition(model, cls, params, classOf, placed),
      companion(model, cls, params, enums, placed, codes)
    ).mkString("", "\n\n", "\n")
    val enumValues = params.flatMap(_.exampleEnum)
    val main = example(cls, placed, Map.empty)
    val extra = codes.indices.flatMap(i =>
      (1 until codes(i).caseCount).map(c => example(cls, placed, Map(i -> c)))
    )
    val rendered = codes.indices.map { i =>
      val code = codes(i)
      val last = code.caseCount - 1
      RenderedSum(
        code.sum,
        code.isArgument,
        code.sum.members.map(_.wireName),
        if code.isArgument then example(cls, placed, Map(i -> last))
        else main + code.sampleCall(last),
        code.sample(last).sends
      )
    }
    Rendered(
      cls,
      source,
      main,
      model.warnings ++ enums.flatMap(_.warnings),
      if enumValues.isEmpty then "Vector.empty" else enumValues.mkString("Vector(", ", ", ")"),
      model.deprecated || params.exists(_.sampleDeprecated) || codes.exists(_.sampleDeprecated),
      params,
      (params.flatMap(_.sampleImports) ++ codes.flatMap(_.sampleImports)).distinct.sorted,
      extra.toVector,
      sums.flatMap(_.uncased).map(_.wireName),
      rendered.toVector
    )

  /** The sums placed among the parameters: each where its first member is, in the module's order.
    */
  private final case class Placed(params: Vector[ScalaParam], codes: Vector[SumCode]):
    private val first = codes.map { c =>
      val names = c.sum.members.map(_.name).toSet
      params.indexWhere(p => names(p.api.name))
    }

    /** The indices of the sums whose first member is the `at`th parameter. */
    def at(at: Int): Vector[Int] = codes.indices.filter(first(_) == at).toVector

  /** Runs `body`; a naming failure (`IllegalArgumentException`) becomes a `GenerationError` that
    * names the module and what was being named.
    */
  private[codegen] def guarded[A](path: String, what: => String)(body: => A): A =
    try body
    catch
      case e: IllegalArgumentException =>
        val error = GenerationError(s"$path: $what: ${e.getMessage}")
        error.initCause(e)
        throw error

  /** Members every class has or may have; a parameter's name never takes one (`Naming` renames). */
  private val FixedMembers = Vector(
    "param",
    "toParams",
    "get",
    "contains",
    "toFiles",
    "toGeneratorParams",
    "toRequest",
    "withParam",
    "without",
    "underlying",
    "fileParts"
  )

  /** Outside names the bodies of the class and of `apply` use, which a member must not shadow. */
  private def usedNames(cls: String) =
    Vector("ParamValue", "ParamsSupport", "FilePart", "Vector", cls)

  /** A name the generated code would define, and what it comes from. */
  private final case class NameSource(name: String, source: String)

  private def stopOnClash(model: ApiModule, what: String, entries: Vector[NameSource]): Unit =
    SortedMap.from(entries.groupMap(_.name)(_.source)).foreach { (name, all) =>
      val sources = all.distinct
      if sources.size > 1 then
        throw GenerationError(
          s"${model.path}: the $what `$name` comes from ${sources.mkString(" and from ")}"
        )
    }

  private def source(p: ScalaParam) = s"parameter ${Naming.stringLiteral(p.api.name)}"

  /** Any two members of the class, or arguments of `apply`, with one name; the overloads one
    * parameter gets (`x()` and `x(on)`) count once.
    */
  private def checkClassNames(
      model: ApiModule,
      cls: String,
      params: Vector[ScalaParam],
      codes: Vector[SumCode]
  ): Unit =
    stopOnClash(
      model,
      "member",
      params.flatMap(p => p.memberNames.map(NameSource(_, source(p)))) ++
        codes.map(c => NameSource(c.name, s"the sum ${c.name}")) ++
        FixedMembers.map(n => NameSource(n, s"the member `$n` of every class")) ++
        usedNames(cls).map(n => NameSource(n, s"the name `$n` the class uses"))
    )

  /** Any two types or terms of the companion with one name. */
  private def checkCompanionNames(
      model: ApiModule,
      cls: String,
      params: Vector[ScalaParam],
      codes: Vector[SumCode]
  ): Unit =
    stopOnClash(
      model,
      "companion member",
      params.flatMap(p =>
        p.enumeration.map(e => NameSource(e.typeName, s"the enum of ${source(p)}"))
      ) ++
        codes.flatMap(c => c.companionNames.map(NameSource(_, s"the sum ${c.name}"))) ++
        codes.flatMap(c => c.importedNames.map(n => NameSource(n, s"the type `$n` it imports"))) ++
        Vector(
          NameSource(cls, s"the class `$cls`"),
          NameSource("apply", "`apply`"),
          NameSource("meta", "`meta`")
        )
    )

  private def header(set: String, path: String): String =
    s"// Generated by `sbt generateModules` from snapshots/${ScalaText.comment(set)}/modules/" +
      s"${ScalaText.comment(path)}.json.\n// Do not edit: change the snapshot or the generator, then regenerate.\n"

  /** The imports as Scalafix's `OrganizeImports` has them (`groupedImports = Merge`,
    * `coalesceToWildcardImportThreshold`, `blankLines = Auto`): one line a package, java, scala and
    * the rest each a block of its own.
    */
  private def imports(
      model: ApiModule,
      params: Vector[ScalaParam],
      codes: Vector[SumCode]
  ): String =
    val api = Vector(
      Option.when(model.group == ApiGroup.Action)("ApiRequest"),
      Option.when(params.exists(_.isUpload))("FilePart"),
      Some("ParamValue")
    ).flatten
    val instant = params.exists(_.usesInstant) || codes.exists(_.usesInstant)
    val modules = Vector("ModuleGroup", "ModuleMeta") ++
      Option.when(params.nonEmpty)("ParamMeta") ++ Vector("ParamsSupport") ++
      Option.when(params.exists(_.enumeration.isDefined))("WireValue")
    Vector(
      Option.when(instant)("import java.time.Instant"),
      Option.when(params.exists(_.usesVarargs))("import scala.annotation.varargs"),
      Some(
        importsOf(
          api.map(n => s"ua.org.wikimedia.mediawiki4s.api.$n") ++
            modules.map(n => s"ua.org.wikimedia.mediawiki4s.modules.$n") ++
            params.flatMap(_.typeImports) ++ codes.flatMap(_.imports)
        ).mkString("\n")
      )
    ).flatten.mkString("\n\n")

  private def classDefinition(
      model: ApiModule,
      cls: String,
      params: Vector[ScalaParam],
      classOf: String => Option[String],
      placed: Placed
  ): String =
    val files = params.exists(_.isUpload)
    val fields = Vector("private val underlying: Vector[(String, ParamValue)]") ++
      Option.when(files)("private val fileParts: Vector[FilePart]")
    def rebuild(entries: String) =
      if files then s"new $cls($entries, fileParts)" else s"new $cls($entries)"
    val head = Vector(classDoc(model, classOf)) ++
      Option.when(model.deprecated)(ScalaText.Deprecated) :+
      ScalaText.arguments("", s"final class $cls private ", fields, ":")
    val helpers = Vector(
      define(
        "  ",
        s"private def withParam(name: String, value: ParamValue): $cls",
        rebuild("ParamsSupport.put(underlying, name, value)")
      )
    ) ++ Option.when(params.exists(_.isFlag))(
      define(
        "  ",
        s"private def without(name: String): $cls",
        rebuild("ParamsSupport.drop(underlying, name)")
      )
    )
    val generatorName = Naming.stringLiteral(model.name)
    val members = Vector(
      Some(
        "  /** Any parameter by its wire name, also one the snapshot lacks; replaces an earlier value. */\n" +
          define(
            "  ",
            s"def param(wireName: String, value: ParamValue): $cls",
            "withParam(wireName, value)"
          )
      ),
      Some(
        "  /** The parameters by wire name, in the order they were first set. */\n" +
          "  def toParams: Vector[(String, ParamValue)] = underlying"
      ),
      Some(
        "  /** The value set for this wire name, if any. */\n" +
          define(
            "  ",
            "def get(wireName: String): Option[ParamValue]",
            "underlying.collectFirst { case (name, value) if name == wireName => value }"
          )
      ),
      Some(
        "  /** Whether a value is set for this wire name. */\n" +
          define(
            "  ",
            "def contains(wireName: String): Boolean",
            "underlying.exists((name, _) => name == wireName)"
          )
      ),
      Option.when(files)(
        "  /** The files, sent as parts of a multipart request. */\n" +
          "  def toFiles: Vector[FilePart] = fileParts"
      ),
      Option.when(model.generator)(
        s"  /** The parameters as a generator: `generator=${ScalaText.comment(model.name)}` and every " +
          "name prefixed with `g`. */\n" +
          "  def toGeneratorParams: Vector[(String, ParamValue)] =\n" +
          "    val prefixed = underlying.map((name, value) => (\"g\" + name) -> value)\n" +
          s"    (\"generator\" -> ParamValue.Single($generatorName)) +: prefixed"
      ),
      Option.when(model.group == ApiGroup.Action)(
        "  /** The request of this action, as `ModuleMeta.request` builds it. */\n" +
          s"  def toRequest: ApiRequest = $cls.meta.request(underlying" +
          (if files then ", fileParts)" else ")")
      )
    ).flatten
    val setters = params.indices.flatMap { i =>
      params(i).setters ++
        placed.at(i).map(placed.codes).filterNot(_.isArgument).map(_.setter(rebuild))
    }
    val body = helpers.mkString("\n\n") +: (setters.toVector ++ members)
    head.mkString("\n") + "\n\n" + body.mkString("\n\n")

  /** The class scaladoc: the help's description, the parameters line, the examples' queries and a
    * `@see` for each help URL that a comment can carry; without help, the parameters line alone.
    * The examples come before the URLs, as a scaladoc tag runs to the next tag.
    */
  private def classDoc(model: ApiModule, classOf: String => Option[String]): String =
    val parameters = s"Parameters of ${code(model.path)}${prefix(model)}."
    val description = model.description.map(HelpText.scaladoc(_, classOf))
    val examples = Option.when(model.examples.nonEmpty)(
      ("Examples:" +: model.examples.map(e => s"- ${code(HelpText.decodeEntities(e.query))}"))
        .mkString("\n")
    )
    val urls = model.helpUrls.flatMap(HelpText.externalUrl).map(url => s"@see [[$url]]")
    val see = Option.when(urls.nonEmpty)(urls.mkString("\n"))
    if description.isEmpty && examples.isEmpty && see.isEmpty then s"/** $parameters */"
    else
      ScalaText.doc(
        "",
        (description.toVector ++ Vector(parameters) ++ examples ++ see).mkString("\n\n")
      )

  private def prefix(model: ApiModule): String =
    if model.prefix.isEmpty then "" else s" (prefix ${code(model.prefix)})"

  private def companion(
      model: ApiModule,
      cls: String,
      params: Vector[ScalaParam],
      enums: Vector[ScalaEnum],
      placed: Placed,
      codes: Vector[SumCode]
  ): String =
    val head = Option.when(model.deprecated)(ScalaText.Deprecated).toVector :+ s"object $cls:"
    val arguments = applyArguments(params, placed)
    val empty = if params.exists(_.isUpload) then ", Vector.empty" else ""
    val apply =
      if arguments.isEmpty then
        s"  /** No parameter set yet. */\n  def apply(): $cls = new $cls(Vector.empty$empty)"
      else
        val entries = applyEntries(arguments)
        val typeParameters = arguments.flatMap(_.evidence).indices.map(typeParameter)
        val generic =
          if typeParameters.isEmpty then "" else typeParameters.mkString("[", ", ", "]")
        val evidence = arguments.flatMap(_.evidence)
        val using = if evidence.isEmpty then "" else evidence.mkString("(using ", ", ", ")")
        applyDoc(arguments) + "\n" +
          s"  def apply$generic(${arguments.map(_.declaration).mkString(", ")})$using: $cls =\n" +
          s"    new $cls(\n      $entries" +
          (if empty.nonEmpty then ",\n      Vector.empty\n    )" else "\n    )")
    val meta = Vector(
      s"  /** What paraminfo says about ${code(model.path)}. */",
      "  val meta: ModuleMeta = ModuleMeta(",
      s"    ${Naming.stringLiteral(model.path)},",
      s"    ${Naming.stringLiteral(model.name)},",
      s"    ${Naming.stringLiteral(model.prefix)},",
      s"    ${group(model.group)},",
      s"    ${Naming.stringLiteral(model.source.getOrElse(""))},",
      s"    generator = ${model.generator},",
      s"    mustBePosted = ${model.mustBePosted},",
      s"    readRights = ${model.readRights},",
      s"    writeRights = ${model.writeRights},",
      s"    deprecated = ${model.deprecated},",
      s"    dynamicParameters = ${model.dynamicParameters},",
      s"    tokenType = ${model.tokenType.fold("None")(t => s"Some(${Naming.stringLiteral(t)})")},",
      if params.isEmpty then "    parameters = Vector.empty"
      else
        params.map(p => s"      ${p.meta}").mkString("    parameters = Vector(\n", ",\n", "\n    )")
      ,
      "  )"
    ).mkString("\n")
    (head.mkString("\n") +: (Vector(apply, meta) ++ enums.map(_.render) ++
      codes.flatMap(_.companion))).mkString("\n\n")

  /** The arguments of `apply`, each that takes a title in any of several forms given the next type
    * parameter (`A`, `B`, …) in the order of the arguments; an `only` sum's where its first member
    * is.
    */
  private def applyArguments(params: Vector[ScalaParam], placed: Placed): Vector[ApplyArgument] =
    val generic = params.filter(p => p.isArgument && p.takesTitleForm)
    params.indices.toVector.flatMap { i =>
      val p = params(i)
      p.argument(typeParameter(generic.indexOf(p).max(0))).toVector ++
        placed.at(i).map(placed.codes).filter(_.isArgument).map(_.argument)
    }

  /** The initial parameters of `apply`: the entries in one `Vector`, or, with a sum's argument, the
    * runs of entries joined with `++` to the pairs of each sum.
    */
  private def applyEntries(arguments: Vector[ApplyArgument]): String =
    def run(entries: Vector[ApplyArgument]) =
      entries.map(a => s"        ${a.entry}").mkString("Vector(\n", ",\n", "\n      )")
    if !arguments.exists(_.spread) then run(arguments)
    else
      val parts = Vector.newBuilder[String]
      val pending = Vector.newBuilder[ApplyArgument]
      def endRun(): Unit =
        val entries = pending.result()
        if entries.nonEmpty then parts += run(entries)
        pending.clear()
      arguments.foreach { a =>
        if a.spread then
          endRun()
          parts += a.entry
        else pending += a
      }
      endRun()
      parts.result().mkString(" ++ ")

  /** The `i`th type parameter of `apply`: `A`, `B`, … */
  private def typeParameter(i: Int): String = ('A' + i).toChar.toString

  /** The scaladoc of `apply(required…)`: the help of a sum's members, then a `@param` line for each
    * argument the help describes.
    */
  private def applyDoc(arguments: Vector[ApplyArgument]): String =
    val head = "The required parameters; the others are set by the methods of the class."
    val body = (head +: arguments.flatMap(_.help)).mkString("\n\n")
    val params = arguments.flatMap(_.doc)
    if params.isEmpty && body == head then s"  /** $head */"
    else
      ScalaText.doc(
        "  ",
        (body +: Option.when(params.nonEmpty)(params.mkString("\n")).toVector).mkString("\n\n")
      )

  private def group(group: ApiGroup): String = group match
    case ApiGroup.Other(name) => s"ModuleGroup.Other(${Naming.stringLiteral(name)})"
    case known                => s"ModuleGroup.${known.toString}"

  /** An example: the class built by `apply` and every setter called once; the `i`th sum with its
    * case `choice(i)`, else its first.
    */
  private def example(cls: String, placed: Placed, choice: Map[Int, Int]): String =
    val params = placed.params
    def sample(i: Int) = placed.codes(i).sample(choice.getOrElse(i, 0)).code
    val arguments = params.indices.flatMap { i =>
      params(i).sampleArgument.toVector ++
        placed.at(i).filter(placed.codes(_).isArgument).map(sample)
    }
    val calls = params.indices.flatMap { i =>
      params(i).sampleCall.toVector ++
        placed
          .at(i)
          .filterNot(placed.codes(_).isArgument)
          .map(j => placed.codes(j).sampleCall(choice.getOrElse(j, 0)))
    }
    s"$cls(${arguments.mkString(", ")})" + calls.mkString
