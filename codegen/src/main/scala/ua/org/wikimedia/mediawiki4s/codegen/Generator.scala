package ua.org.wikimedia.mediawiki4s.codegen

import scala.collection.immutable.SortedMap

/** The files of one set, by name, and what the generation had to say.
  *
  * @param docs
  *   the set's docs resource (`DocsResource`), `None` for a set without `docsOutput`
  */
final case class Generated(
    main: Map[String, String],
    test: Map[String, String],
    warnings: Vector[String],
    docs: Option[String]
)

/** Renders a whole snapshot set: a `{Module}Params` file per generated module, the registry that
  * lists their `meta`, the examples that build each class once and the docs resource.
  */
object Generator:

  private val NoWarn = "@nowarn(\"cat=deprecation\")"
  private val NoWarnImport = "import scala.annotation.nowarn"

  /** File name to content for one set, whose help links only to its own modules. */
  def generate(set: SnapshotSet, names: ModuleNames, open: OpenEnums): Generated =
    generate(set, names, open, IdParams.Empty, Map.empty)

  /** File name to content for one set without id parameters (see the overload with `ids`). */
  def generate(
      set: SnapshotSet,
      names: ModuleNames,
      open: OpenEnums,
      linked: Map[String, String]
  ): Generated =
    generate(set, names, open, IdParams.Empty, linked)

  /** File name to content for one set. Pure: no file is read or written. The `integer` parameters
    * `ids` names take their id types. A link of the help to a module of the set is a link to its
    * class; to a module of `linked` (path to a qualified class name, the core set's for a pack), a
    * link to that class; to any other, a code span.
    */
  def generate(
      set: SnapshotSet,
      names: ModuleNames,
      open: OpenEnums,
      ids: IdParams,
      linked: Map[String, String]
  ): Generated =
    generate(set, names, open, ids, TitleParams.Empty, linked)

  /** File name to content for one set, as the overload with `ids`; the `string` and `title`
    * parameters `titles` names also take their forms of a title.
    */
  def generate(
      set: SnapshotSet,
      names: ModuleNames,
      open: OpenEnums,
      ids: IdParams,
      titles: TitleParams,
      linked: Map[String, String]
  ): Generated =
    generate(set, names, open, ids, titles, SumParams.Empty, linked)

  /** File name to content for one set, as the overload with `titles`; the groups of `sums` are each
    * one argument or one setter of their module's class (`Sums.resolve`).
    */
  def generate(
      set: SnapshotSet,
      names: ModuleNames,
      open: OpenEnums,
      ids: IdParams,
      titles: TitleParams,
      sums: SumParams,
      linked: Map[String, String]
  ): Generated =
    generate(set, names, open, ids, titles, sums, IdKeys.Empty, linked)

  /** File name to content for one set, as the overload with `sums`; the docs resource carries the
    * answer keys of `answerKeys`: each module its own lines, and the set the `*` lines.
    */
  def generate(
      set: SnapshotSet,
      names: ModuleNames,
      open: OpenEnums,
      ids: IdParams,
      titles: TitleParams,
      sums: SumParams,
      answerKeys: IdKeys,
      linked: Map[String, String]
  ): Generated =
    generate(set, names, open, ids, titles, sums, answerKeys, Vector.empty, linked)

  /** File name to content for one set, as the overload with `answerKeys`; each module that
    * `bindings` has the metadata of gets a `{Module}Binding` file too ([[BindingCode]]).
    */
  def generate(
      set: SnapshotSet,
      names: ModuleNames,
      open: OpenEnums,
      ids: IdParams,
      titles: TitleParams,
      sums: SumParams,
      answerKeys: IdKeys,
      bindings: Vector[BindingFile],
      linked: Map[String, String]
  ): Generated =
    val config = set.config
    val models =
      set.modules
        .filter(ApiModel.isGenerated)
        .sortBy(_.path)
        .map(m =>
          ApiModel
            .module(m, open, ids, titles, set.help.get(m.path))
            .copy(groups = set.groups.flatMap(_.modules.find(_.path == m.path)))
        )
    if models.isEmpty && bindings.isEmpty then Generated(Map.empty, Map.empty, Vector.empty, None)
    else
      val classes = classNames(models, names)
      val rendered = models.map(m =>
        RenderedModule(
          m,
          Renderer.render(
            config.name,
            config.pkg,
            m,
            names,
            p => classes.get(p).orElse(linked.get(p)),
            Sums.resolve(m, sums)
          )
        )
      )
      val registry = config.registry
      if !Naming.isIdentifier(registry) then
        throw GenerationError(
          s"set ${config.name}: the registry name ${Naming.stringLiteral(registry)} is not an identifier"
        )
      val taken = rendered.map(r => r.output.className -> s"module ${r.module.path}").toMap
      SortedMap.from(rendered.groupMap(_.output.className)(_.module.path)).foreach { (cls, paths) =>
        if paths.size > 1 then
          throw GenerationError(
            s"the modules ${paths.sorted.mkString(" and ")} both get the class " +
              s"$cls: name one of them in module-names.tsv"
          )
      }
      taken.get(registry).foreach { owner =>
        throw GenerationError(
          s"the registry of set ${config.name} is called $registry, the name of the class of " +
            s"$owner: rename the registry in snapshots/${config.name}/set.json or the module in " +
            "module-names.tsv"
        )
      }
      bindings.map(_.path).diff(models.map(_.path)).foreach { path =>
        throw GenerationError(
          s"bindings/${config.name}/$path.tsv: the set generates no such module"
        )
      }
      val bound = for
        file <- bindings
        module <- rendered.find(_.module.path == file.path)
      yield s"${module.output.className.stripSuffix("Params")}Binding.scala" ->
        BindingCode.render(config, module.module, file, module.output)
      val main = rendered.map(r => s"${r.output.className}.scala" -> r.output.source).toMap ++
        bound +
        (s"$registry.scala" ->
          registryFile(config, rendered.map(_.output.className), models.exists(_.deprecated)))
      val test = Map(s"${registry}Examples.scala" -> examplesFile(config, rendered))
      val warnings = rendered.flatMap { r =>
        val path = r.module.path
        r.output.warnings.map(w => if w.startsWith(path) then w else s"$path: $w")
      }
      val docs =
        config.docsOutput.map(_ =>
          DocsResource.render(set, models, rendered.map(_.output), sums, answerKeys)
        )
      Generated(main, test, warnings, docs)

  /** The qualified class (`{package}.{Class}`) of each generated module of a set, by path: what a
    * link to it from the help of another set becomes.
    */
  def links(set: SnapshotSet, names: ModuleNames, open: OpenEnums): Map[String, String] =
    val models = set.modules.filter(ApiModel.isGenerated).map(ApiModel.module(_, open))
    classNames(models, names).map((path, cls) => path -> s"${set.config.pkg}.$cls")

  /** The class of each module, by path: what a link of the help to a module of the set becomes. */
  def classNames(models: Vector[ApiModule], names: ModuleNames): Map[String, String] =
    models.map(m => m.path -> Renderer.className(m, names)).toMap

  private def header(config: SetConfig): String =
    s"${Output.Header}snapshots/${ScalaText.comment(config.name)}/manifest.json.\n" +
      "// Do not edit: change the snapshot or the generator, then regenerate.\n" +
      ScalaText.packageClause(config.pkg)

  /** The `@nowarn` for deprecation and its line break, only when something deprecated is used: an
    * unused `@nowarn` is itself a warning (`-Wunused`), fatal with `-Werror`.
    */
  private def noWarn(used: Boolean): String = if used then s"$NoWarn\n" else ""

  private def registryFile(
      config: SetConfig,
      classes: Vector[String],
      deprecated: Boolean
  ): String =
    val entries = classes.map(c => s"    $c.meta").mkString(",\n")
    Vector(
      Some(header(config)),
      Option.when(deprecated)(NoWarnImport),
      Renderer.importOf("ua.org.wikimedia.mediawiki4s.modules", Vector("ModuleMeta", "ModuleSet")),
      Some(
        s"/** The modules of the set ${ScalaText.comment(config.name)}, in path order. */\n" +
          s"${noWarn(deprecated)}object ${config.registry} extends ModuleSet:\n\n" +
          s"  val modules: Vector[ModuleMeta] = Vector(\n$entries\n  )"
      )
    ).flatten.mkString("", "\n\n", "\n")

  /** The `SumExample` of a sum of the module at `path` (a literal). */
  private def sumExample(path: String, sum: RenderedSum): String =
    val members = sum.members.map(Naming.stringLiteral).mkString("Vector(", ", ", ")")
    val second = sum.second
      .map((wire, value) => s"${Naming.stringLiteral(wire)} -> $value")
      .mkString("Vector(", ", ", ")")
    s"SumExample($path, ${Naming.stringLiteral(sum.sum.setter)}, ${sum.only}, $members, " +
      s"() => (${sum.twice}).toParams, $second)"

  /** A module with what the renderer wrote for it. */
  private final case class RenderedModule(module: ApiModule, output: Rendered)

  private def examplesFile(config: SetConfig, rendered: Vector[RenderedModule]): String =
    val entries = rendered
      .map { case RenderedModule(module, output) =>
        val files =
          if module.hasUpload then s"() => (${output.example}).toFiles.map(_.name)"
          else "() => Vector.empty"
        val request =
          if module.group == ApiGroup.Action then s"() => Some((${output.example}).toRequest)"
          else "() => None"
        val path = Naming.stringLiteral(module.path)
        def built(example: String) = s"() => ($example).toParams"
        def list(items: Vector[String]) = items.mkString("Vector(", ", ", ")")
        val extra = Vector(
          Option.when(output.extraExamples.nonEmpty)(
            s"extra = ${list(output.extraExamples.map(built))}"
          ),
          Option.when(output.uncased.nonEmpty)(
            s"uncased = ${list(output.uncased.map(Naming.stringLiteral))}"
          ),
          Option.when(output.sums.nonEmpty)(
            s"sums = ${list(output.sums.map(sumExample(path, _)))}"
          )
        ).flatten
        (Vector(
          path,
          s"() => (${output.example}).toParams",
          files,
          s"() => ${output.exampleEnums}",
          request
        ) ++ extra).mkString("    ParamsExample(\n      ", ",\n      ", "\n    )")
      }
      .mkString(",\n")
    val expressions = rendered.flatMap(r =>
      Vector(r.output.example) ++ r.output.extraExamples ++ r.output.sums.map(_.twice)
    )
    val withSums = rendered.exists(_.output.sums.nonEmpty)
    // Only what the examples call: the class of a deprecated module, a deprecated setter, or an
    // enum case they pass that is deprecated.
    val deprecated = rendered.exists(_.output.exampleDeprecated)
    Vector(
      Some(header(config)),
      Option.when(expressions.exists(_.contains(ScalaParam.SampleInstant)))(
        "import java.time.Instant"
      ),
      Option.when(deprecated)(NoWarnImport),
      Some(
        Renderer
          .importsOf(
            ("ua.org.wikimedia.mediawiki4s.modules.ParamsExample" +:
              rendered.flatMap(_.output.exampleImports)) ++
              Option.when(withSums)("ua.org.wikimedia.mediawiki4s.modules.SumExample") ++
              Option.when(withSums)("ua.org.wikimedia.mediawiki4s.api.ParamValue")
          )
          .mkString("\n")
      ),
      Some(
        s"/** One example per module of the set ${ScalaText.comment(config.name)}, in path order: its " +
          "class built with every setter\n  * called once, the wire values of its enums and its request.\n  */\n" +
          s"${noWarn(deprecated)}object ${config.registry}Examples:\n\n" +
          s"  val all: Vector[ParamsExample] = Vector(\n$entries\n  )"
      )
    ).flatten.mkString("", "\n\n", "\n")
