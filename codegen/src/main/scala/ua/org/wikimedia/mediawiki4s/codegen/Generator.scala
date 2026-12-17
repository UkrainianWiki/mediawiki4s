package ua.org.wikimedia.mediawiki4s.codegen

/** The files of one set, by name, and what the generation had to say. */
final case class Generated(
    main: Map[String, String],
    test: Map[String, String],
    warnings: Vector[String]
)

/** Renders a whole snapshot set: a `{Module}Params` file per generated module, the registry that
  * lists their `meta` and the examples that build each class once.
  */
object Generator:

  private val NoWarn = "@scala.annotation.nowarn(\"cat=deprecation\")"

  /** File name to content for one set. Pure: no file is read or written. */
  def generate(set: SnapshotSet, names: ModuleNames, open: OpenEnums): Generated =
    val config = set.config
    val models =
      set.modules.filter(ApiModel.isGenerated).sortBy(_.path).map(ApiModel.module(_, open))
    if models.isEmpty then Generated(Map.empty, Map.empty, Vector.empty)
    else
      val rendered = models.map(m => m -> Renderer.render(config.name, config.pkg, m, names))
      val registry = config.registry
      if !Naming.isIdentifier(registry) then
        throw GenerationError(
          s"set ${config.name}: the registry name ${Naming.stringLiteral(registry)} is not an identifier"
        )
      val taken = rendered.map((m, r) => r.className -> s"module ${m.path}").toMap
      rendered.groupBy((_, r) => r.className).toVector.sortBy((cls, _) => cls).foreach {
        (cls, group) =>
          if group.size > 1 then
            throw GenerationError(
              s"the modules ${group.map((m, _) => m.path).sorted.mkString(" and ")} both get the class " +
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
      val main = rendered.map((_, r) => s"${r.className}.scala" -> r.source).toMap +
        (s"$registry.scala" ->
          registryFile(config, rendered.map((_, r) => r.className), models.exists(_.deprecated)))
      val test = Map(s"${registry}Examples.scala" -> examplesFile(config, rendered))
      val warnings = rendered.flatMap { (m, r) =>
        r.warnings.map(w => if w.startsWith(m.path) then w else s"${m.path}: $w")
      }
      Generated(main, test, warnings)

  private def header(config: SetConfig): String =
    s"${Output.Header}snapshots/${ScalaText.comment(config.name)}/manifest.json.\n" +
      "// Do not edit: change the snapshot or the generator, then regenerate.\n" +
      ScalaText.packageClause(config.pkg)

  /** The `@nowarn` for deprecation and its line break, only when something deprecated is used: an
    * unused `@nowarn` is itself a warning (`-Wunused`), fatal with `-Werror`.
    */
  private def noWarn(used: Boolean): String = if used then s"$NoWarn\n" else ""

  /** Whether the module, one of its parameters or one of their values is deprecated. */
  private def usesDeprecated(m: ApiModule): Boolean =
    m.deprecated || m.allParameters.exists { p =>
      p.deprecated || (p.kind match
        case ParamKind.Enumeration(values, _) => values.exists(_.deprecated)
        case _                                => false)
    }

  private def registryFile(
      config: SetConfig,
      classes: Vector[String],
      deprecated: Boolean
  ): String =
    val entries = classes.map(c => s"    $c.meta").mkString(",\n")
    Vector(
      header(config),
      "import ua.org.wikimedia.mediawiki4s.modules.ModuleMeta\n" +
        "import ua.org.wikimedia.mediawiki4s.modules.ModuleSet",
      s"/** The modules of the set ${ScalaText.comment(config.name)}, in path order. */\n" +
        s"${noWarn(deprecated)}object ${config.registry} extends ModuleSet:\n\n" +
        s"  val modules: Vector[ModuleMeta] = Vector(\n$entries\n  )"
    ).mkString("", "\n\n", "\n")

  private def examplesFile(config: SetConfig, rendered: Vector[(ApiModule, Rendered)]): String =
    val entries = rendered
      .map { (m, r) =>
        val files =
          if m.hasUpload then s"() => (${r.example}).toFiles.map(_.name)" else "() => Vector.empty"
        val request =
          if m.group == ApiGroup.Action then s"() => Some((${r.example}).toRequest)"
          else "() => None"
        s"    ParamsExample(\n      ${Naming.stringLiteral(m.path)},\n" +
          s"      () => (${r.example}).toParams,\n      $files,\n" +
          s"      () => ${r.exampleEnums},\n      $request\n    )"
      }
      .mkString(",\n")
    Vector(
      header(config),
      "import ua.org.wikimedia.mediawiki4s.modules.ParamsExample",
      s"/** One example per module of the set ${ScalaText.comment(config.name)}, in path order: its " +
        "class built with every setter\n  * called once, the wire values of its enums and its request.\n  */\n" +
        s"${noWarn(rendered.exists((m, _) => usesDeprecated(m)))}object ${config.registry}Examples:\n\n" +
        s"  val all: Vector[ParamsExample] = Vector(\n$entries\n  )"
    ).mkString("", "\n\n", "\n")
