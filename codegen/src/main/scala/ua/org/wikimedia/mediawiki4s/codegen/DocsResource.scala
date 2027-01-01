package ua.org.wikimedia.mediawiki4s.codegen

/** The docs resource of a set, `docs.json` in the set's `docsOutput`: for each generated module its
  * code names (the class, each parameter's setter or argument, its enum's type and cases, as the
  * Scala emitter named them), the facts of its parameters and the text of its recorded help in the
  * `DocText` JSON form (`HelpText.toJson`). `mediawiki4s-apidocs` reads it at run time.
  *
  * Its contract, every object's keys written sorted:
  *
  *   - the file: `generatedBy`, `set`, `mediawiki` (the version the snapshot was recorded from),
  *     `package` (of the generated classes), `modules`, in path order, and `sharedAnswerKeys`, the
  *     keys every module's answer may have (`id-keys.tsv`'s `*` lines), each `path` and `kind`;
  *   - a module: `path`, `name`, `prefix`, `group` (`main`, `action`, `prop`, `list`, `meta` or the
  *     snapshot's own group), `generator`, `dynamicParameters` (the module takes parameters its
  *     metadata does not list, `dynamicparameters` of the module file), `className`, `licenseTag`,
  *     `licenseLink`, `helpUrls`, `description`, `examples` (`query` and `description`),
  *     `parameters`, in the class's order, `groups`, `sums` and `answerKeys` (its own lines of
  *     `id-keys.tsv`, in the table's order, each `path` and `kind`: an id type's name, `Namespace`
  *     or a title type's name);
  *   - a group: `check` (`only`, `max`, `least` or `conflict`), `members` and `trigger` (wire
  *     names, `trigger` `null` for none), `recorded` (`true` for a group of `groups.json` or of a
  *     `php` line of `sum-params.tsv`, which come first in that order, `false` for an `alone` group
  *     of the table, which come after, one for each such sum) and `sum` (the index of the sum that
  *     covers it in `sums`, `null` for none);
  *   - a sum: `setter` (the name of its setter, or of its argument of `apply`), `argumentPosition`
  *     (its place among the arguments of `apply`, `null` for a setter), `type` (an own enum as
  *     `{Class}.{Enum}`, a shared sum as the code writes it: `PageRef`, `DiffTo`, `Compare.Side`)
  *     and `cases` (`name` and `sends`); a send is `wire`, `field`, `optional`, `kind` (`null` for
  *     the parameter's own type) and `encoding` (`null` for none) for a field, `wire` and `value`
  *     for a fixed value, `wire` and `flag` for a flag, `type` and `members` for a shared sum
  *     nested in the case;
  *   - a parameter: `name`, `wireName`, `kind` (the paraminfo type name: `enum` for a list of
  *     values, a text-like type's own name, `string`, `text`, `user`, `title`, `password` or `raw`,
  *     and an unknown type name as it is, which a consumer reads as an unknown kind), `role`
  *     (`argument`, `setter`, `session` or `member`, a member of a sum, which has no setter and no
  *     argument), `argumentPosition` (its place among the arguments of `apply`, `null` for any
  *     other role), `setter` (the name of its main setter, or for a required argument the name of
  *     its argument of `apply`; `null` for a member), `groups` (the indices of the module's groups
  *     it is a member of), `maxSetter`, `allSetter`, `required`, `multi`, `deprecated`,
  *     `sensitive`, `templateVars`, `allSpecifier`, `default`, `lowLimit`, `highLimit`, `min`,
  *     `max`, `highMax`, `maxBytes`, `maxChars`, `submodules` (whether the parameter selects
  *     submodules), `submoduleParamPrefix` (the prefix the parameters of the selected submodule
  *     take, `null` when the module file gives none), `enum` (`type`, `open`, `values`: `wire`,
  *     `case`, `deprecated` and `description`, and `internalValues`: the values of the type list
  *     that are internal, which no client sends and which have no case and no entry in `values`; a
  *     value of an open enumeration that the class leaves out of its cases has no entry either),
  *     `idType` (for an `integer` parameter that `id-params.tsv` names, the id type its setter
  *     takes, `PageId`, `RevisionId`, `UserId`, `GlobalUserId`, `LogId`, `RecentChangeId`,
  *     `BlockId`, `AbuseLogId`, `AbuseFilterId` or `FileArchiveId`; `null` for any other),
  *     `userTypes` (for a `user` parameter, the forms its `subtypes` name, `name`, `ip`, `temp`,
  *     `interwiki`, `cidr` or `id`, in their order; empty for any other), `titleForm` (for a
  *     `string` or `title` parameter that `title-params.tsv` names, the form it takes a title in,
  *     `page`, `file-title`, `category-title`, `file-name`, `category-name` or `text`; `null` for
  *     any other), `description` and `info` (`name` and `text`).
  *
  * The names of code (`className`, `setter`, `maxSetter`, `allSetter`, an enum's `type` and each
  * value's `case`) are written bare, never in backticks: a consumer that writes code from them puts
  * a Scala hard keyword (`type`, `export`, ...) in backticks, and the soft keyword `using` too
  * where the name is an argument of `apply`, as the generated class does. (A class, enum type or
  * case name starts with a capital letter, so only a setter's name can be a keyword.)
  *
  * A text the help does not give, a set without help included, is `null` (`info` and `examples` are
  * then empty; an example without a text has `description` `null`); a name or fact a parameter does
  * not have is `null`. Nothing in it depends on the time, the machine or the order of the input.
  */
object DocsResource:

  /** The resource's file name in the set's `docsOutput`. */
  val FileName: String = "docs.json"

  /** What every resource starts with, which `Output.planResource` checks. */
  val Mark: String = "{\"generatedBy\":"

  /** The indent of the resource's lines. */
  private val Indent = 1

  /** The largest whole number a JSON reader holds exactly as a double. */
  private val MaxExact = 1L << 53

  /** The resource of a set: `models` are its generated modules, in path order, and `rendered` what
    * the Scala emitter wrote for each, in the same order.
    */
  def render(set: SnapshotSet, models: Vector[ApiModule], rendered: Vector[Rendered]): String =
    render(set, models, rendered, SumParams.Empty)

  /** The resource of a set whose `php` lines are in `table`. */
  def render(
      set: SnapshotSet,
      models: Vector[ApiModule],
      rendered: Vector[Rendered],
      table: SumParams
  ): String =
    render(set, models, rendered, table, IdKeys.Empty)

  /** The resource of a set whose `php` lines are in `table`, with the answer keys of `answerKeys`:
    * each module's own lines as its `answerKeys`, the `*` lines as the set's `sharedAnswerKeys`.
    */
  def render(
      set: SnapshotSet,
      models: Vector[ApiModule],
      rendered: Vector[Rendered],
      table: SumParams,
      answerKeys: IdKeys
  ): String =
    val config = set.config
    if models.size != rendered.size then
      throw GenerationError(
        s"set ${config.name}: ${models.size} modules but ${rendered.size} rendered classes"
      )
    val json = ujson.Obj(
      "generatedBy" -> s"sbt generateModules from snapshots/${config.name}/manifest.json",
      "mediawiki" -> set.manifest.mediawiki,
      "modules" -> ujson.Arr.from(
        models.zip(rendered).map { (model, output) =>
          module(
            model,
            output,
            Sums.php(model, table),
            answerKeys.rules.filter(_.module == model.path)
          )
        }
      ),
      "package" -> config.pkg,
      "set" -> config.name,
      "sharedAnswerKeys" -> keys(answerKeys.rules.filter(_.module == IdKeys.AnyModule))
    )
    val text = ujson.write(json, indent = Indent, escapeUnicode = false, sortKeys = true)
    // The writer opens the object on a line of its own; the first key goes beside the brace, so
    // that the file starts with the mark.
    "{" + text.stripPrefix("{\n" + " " * Indent) + "\n"

  /** Answer keys as the resource writes them: each its path and its kind, in the table's order. */
  private def keys(rules: Vector[IdKeys.Rule]): ujson.Value =
    ujson.Arr.from(rules.map(r => ujson.Obj("kind" -> r.kind, "path" -> r.path)))

  /** A group of the resource: what it is, whether it is recorded, and its sum's index. */
  private final case class DocGroup(group: RecordedGroup, recorded: Boolean, sum: Option[Int])

  private def module(
      model: ApiModule,
      output: Rendered,
      php: Vector[RecordedGroup],
      answerKeys: Vector[IdKeys.Rule]
  ): ujson.Value =
    val sums = output.sums
    val params = output.params
    // The arguments of `apply` in order: each argument, and an `only` sum where its first member is.
    val firsts = sums.map(s => params.indexWhere(p => s.sum.members.exists(_.name == p.api.name)))
    val arguments: Vector[Either[String, Int]] = params.indices.toVector.flatMap { i =>
      Option.when(params(i).isArgument)(Left(params(i).api.wireName)).toVector ++
        sums.indices.filter(j => sums(j).only && firsts(j) == i).map(Right(_))
    }
    val positions = arguments.zipWithIndex.collect { case (Left(wire), at) => wire -> at }.toMap
    val sumPositions = arguments.zipWithIndex.collect { case (Right(sum), at) => sum -> at }.toMap
    def coveredBy(g: RecordedGroup) =
      Option(sums.indexWhere(_.sum.covers.contains(g))).filter(_ >= 0)
    val groups =
      (model.groups.toVector.flatMap(_.groups) ++ php).map(g => DocGroup(g, true, coveredBy(g))) ++
        sums.indices.filter(sums(_).sum.alone).map { i =>
          val s = sums(i).sum
          DocGroup(RecordedGroup(s.check, s.members.map(_.name), None), false, Some(i))
        }
    val members = sums.flatMap(_.sum.members).map(_.name).toSet
    val wireOf = model.allParameters.map(p => p.name -> p.wireName).toMap
    def wire(name: String) = ujson.Str(wireOf.getOrElse(name, name))
    ujson.Obj(
      "answerKeys" -> keys(answerKeys),
      "groups" -> ujson.Arr.from(groups.map { g =>
        ujson.Obj(
          "check" -> g.group.check.wire,
          "members" -> ujson.Arr.from(g.group.members.map(wire)),
          "recorded" -> g.recorded,
          "sum" -> g.sum.fold[ujson.Value](ujson.Null)(ujson.Num(_)),
          "trigger" -> g.group.trigger.fold[ujson.Value](ujson.Null)(wire)
        )
      }),
      "sums" -> ujson.Arr.from(sums.indices.map { i =>
        sum(output.className, sums(i).sum, sumPositions.get(i))
      }),
      "className" -> output.className,
      "description" -> text(model.description),
      "dynamicParameters" -> model.dynamicParameters,
      "examples" -> ujson.Arr.from(model.examples.map { example =>
        ujson.Obj("description" -> text(example.description), "query" -> example.query)
      }),
      "generator" -> model.generator,
      "group" -> group(model.group),
      "helpUrls" -> ujson.Arr.from(model.helpUrls.map(ujson.Str(_))),
      "licenseLink" -> string(model.licenseLink),
      "licenseTag" -> string(model.licenseTag),
      "name" -> model.name,
      "parameters" -> ujson.Arr.from(
        output.params.map { p =>
          val in = groups.indices.filter(i => groups(i).group.members.contains(p.api.name))
          parameter(model, p, positions.get(p.api.wireName), members(p.api.name), in.toVector)
        }
      ),
      "path" -> model.path,
      "prefix" -> model.prefix
    )

  private def sum(cls: String, s: ScalaSum, position: Option[Int]): ujson.Value =
    def send(value: ScalaSend): ujson.Value = value match
      case ScalaSend.Field(p, field, optional, kind) =>
        ujson.Obj(
          "encoding" -> string(kind.flatMap(_.encoding)),
          "field" -> field,
          "kind" -> string(kind.map(_.typeName)),
          "optional" -> optional,
          "wire" -> p.wireName
        )
      case ScalaSend.Fixed(p, fixed)    => ujson.Obj("value" -> fixed, "wire" -> p.wireName)
      case ScalaSend.Flag(p)            => ujson.Obj("flag" -> true, "wire" -> p.wireName)
      case ScalaSend.Nested(shared, ps) =>
        ujson.Obj(
          "members" -> ujson.Arr.from(ps.map(p => ujson.Str(p.wireName))),
          "type" -> SumCode.written(shared)
        )
    ujson.Obj(
      "argumentPosition" -> position.fold[ujson.Value](ujson.Null)(ujson.Num(_)),
      "cases" -> ujson.Arr.from(s.cases.map { c =>
        ujson.Obj("name" -> c.name, "sends" -> ujson.Arr.from(c.sends.map(send)))
      }),
      "setter" -> s.setter,
      "type" -> (s.sum match
        case SumType.Own            => s"$cls.${s.typeName}"
        case SumType.Shared(shared) => SumCode.written(shared))
    )

  private def parameter(
      model: ApiModule,
      p: ScalaParam,
      position: Option[Int],
      member: Boolean,
      groups: Vector[Int]
  ): ujson.Value =
    val api = p.api
    def number(key: String, value: Option[Long]): (String, ujson.Value) =
      key -> value.fold[ujson.Value](ujson.Null) { n =>
        // Not `n.abs`: `Long.MinValue.abs` is negative.
        if n > MaxExact || n < -MaxExact then
          throw GenerationError(
            s"${model.path}: parameter ${Naming.stringLiteral(api.name)}: $key $n is out of the " +
              "range the docs resource holds exactly"
          )
        ujson.Num(n.toDouble)
      }
    ujson.Obj.from(
      Vector(
        "allSetter" -> string(p.allSetter),
        "allSpecifier" -> string(api.allSpecifier),
        "argumentPosition" -> position.fold[ujson.Value](ujson.Null)(ujson.Num(_)),
        "default" -> string(api.default),
        "deprecated" -> ujson.Bool(api.deprecated),
        "description" -> text(api.description),
        "enum" -> p.enumeration.fold[ujson.Value](ujson.Null)(enumeration(api, _)),
        "groups" -> ujson.Arr.from(groups.map(ujson.Num(_))),
        "idType" -> string(api.idKind.map(_.modelName)),
        "info" -> ujson.Arr.from(api.info.map { info =>
          ujson.Obj("name" -> info.name, "text" -> HelpText.toJson(info.text))
        }),
        "kind" -> ujson.Str(api.typeName),
        "maxSetter" -> string(p.maxSetter),
        "submoduleParamPrefix" -> string(api.submoduleParamPrefix),
        "submodules" -> ujson.Bool(api.selectsSubmodules),
        "multi" -> ujson.Bool(api.multi),
        "name" -> ujson.Str(api.name),
        "required" -> ujson.Bool(api.required),
        "role" -> ujson.Str(if member then "member" else role(api.role)),
        "sensitive" -> ujson.Bool(api.sensitive),
        "setter" -> (if member then ujson.Null else ujson.Str(p.name)),
        "templateVars" -> ujson.Arr.from(api.templateVars.map(ujson.Str(_))),
        "titleForm" -> string(api.titleForm.map(_.wire)),
        "userTypes" -> ujson.Arr.from(api.userForms.map(f => ujson.Str(f.wire))),
        "wireName" -> ujson.Str(api.wireName),
        number("highLimit", api.highLimit.map(_.toLong)),
        number("highMax", api.highMax),
        number("lowLimit", api.lowLimit.map(_.toLong)),
        number("max", api.max),
        number("maxBytes", api.maxBytes.map(_.toLong)),
        number("maxChars", api.maxChars.map(_.toLong)),
        number("min", api.min)
      )
    )

  private def enumeration(api: ApiParam, e: ScalaEnum): ujson.Value =
    ujson.Obj(
      "internalValues" -> ujson.Arr.from(api.internalValues.map(ujson.Str(_))),
      "open" -> e.open,
      "type" -> e.typeName,
      "values" -> ujson.Arr.from(e.cases.map { c =>
        ujson.Obj(
          "case" -> c.name,
          "deprecated" -> c.value.deprecated,
          "description" -> text(api.valueText.get(c.value.wire)),
          "wire" -> c.value.wire
        )
      })
    )

  private def text(doc: Option[DocText]): ujson.Value =
    doc.fold[ujson.Value](ujson.Null)(HelpText.toJson)

  private def string(value: Option[String]): ujson.Value =
    value.fold[ujson.Value](ujson.Null)(ujson.Str(_))

  private def group(group: ApiGroup): String = group match
    case ApiGroup.Main        => "main"
    case ApiGroup.Action      => "action"
    case ApiGroup.Prop        => "prop"
    case ApiGroup.List        => "list"
    case ApiGroup.Meta        => "meta"
    case ApiGroup.Other(name) => name

  private def role(role: ParamRole): String = role match
    case ParamRole.RequiredArgument => "argument"
    case ParamRole.OptionalSetter   => "setter"
    case ParamRole.FilledBySession  => "session"
