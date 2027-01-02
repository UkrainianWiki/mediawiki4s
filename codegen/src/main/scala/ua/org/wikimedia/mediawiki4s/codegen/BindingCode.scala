package ua.org.wikimedia.mediawiki4s.codegen

import Cell.Settled

/** The Scala emitter of a binding: `{Module}Binding.scala` from the metadata of a module's answer
  * ([[BindingFile]]). The file holds a value of `Fields` for each group, the binding's `default`,
  * its entry points, a case class for each object whose keys have lines and an enum for each closed
  * list. Of a module without a `prop` parameter, whose rows are all alike, it holds a case class
  * for the row in the place of the groups. The public object that exports it, and whatever is
  * irregular, is written by hand.
  *
  * A reader takes a key that is null as one that is missing, where the key may be missing.
  */
object BindingCode:

  /** The file's text, not yet formatted; a [[GenerationError]] with everything that keeps the
    * binding from being generated, each open cell first.
    *
    * @param params
    *   what the renderer wrote of the module's parameters, which the entry points take
    */
  def render(config: SetConfig, model: ApiModule, file: BindingFile, params: Rendered): String =
    val open = file.open.map((key, column) => s"${Shown(key)}: $column is open")
    val problems =
      open ++ Option.unless(open.nonEmpty)(moduleProblems(model, file)).toVector.flatten
    stopOn(file, problems)
    val binding = Binding(config, model, file, params)
    stopOn(file, binding.problems)
    Renderer.guarded(model.path, "the binding")(binding.source)

  private def stopOn(file: BindingFile, problems: Vector[String]): Unit =
    if problems.nonEmpty then
      throw GenerationError(problems.mkString(s"bindings of ${file.path}: ", "; ", ""))

  private val PropName = "prop"
  private val LimitName = "limit"

  /** The rows of a list, which are under its name or deeper. */
  private val RowsPath = """query\.([^.\[\]{}]+)((?:\.[^.\[\]{}]+)*)\[\]""".r

  /** The keys under the module's name that lead to its rows; None for a path that is no list's. */
  private def belowOf(model: ApiModule, file: BindingFile): Option[Vector[String]] =
    file.rows match
      case RowsPath(name, below) if name == model.name =>
        Some(below.split('.').toVector.filter(_.nonEmpty))
      case _ => None

  private val CheckCommand = "run scripts/binding-rows.sh check"

  /** What no binding is generated for, and a head that is not the module's. */
  private def moduleProblems(model: ApiModule, file: BindingFile): Vector[String] =
    Vector(
      Option.when(model.group != ApiGroup.List)("only the binding of a list is generated"),
      Option.when(model.deprecated)("the module is deprecated"),
      Option.when(belowOf(model, file).isEmpty)(
        s"its rows are not under query.${model.name}, but at ${Shown(file.rows)}"
      ),
      Option.when(file.generator != model.generator)(
        s"`generator` is ${file.generator}, but ${model.generator} in the snapshot"
      ),
      file.checked match
        case None => Some(s"no `# checked: …`: $CheckCommand")
        case Some(Checked.By(print)) if print != file.fingerprint =>
          Some(s"the groups have changed since they were checked: $CheckCommand")
        case _ => None
    ).flatten ++ (if propOf(model).isEmpty then fixedProblems(file)
                  else
                    file.model
                      .map(_ => s"`# model` is for a module without a parameter `$PropName`")
                      .toVector)

  /** What a module without a `prop` parameter cannot have. */
  private def fixedProblems(file: BindingFile): Vector[String] =
    Vector(
      Option.when(file.model.isEmpty)(
        s"the module has no parameter `$PropName`: name the case class in `# model`"
      ),
      file.default.map(_ => "a fixed row has no groups, and there is no `# default`")
    ).flatten ++ file.lines.flatMap { line =>
      Vector(
        Option.when(line.group != Settled(""))(s"${Shown(line.key)}: a fixed row has no groups"),
        Option.unless(always(line))(
          s"${Shown(line.key)}: the module has no parameter `$PropName`, so its prop is `always`"
        )
      ).flatten
    }

  private def propOf(model: ApiModule): Option[ApiParam] =
    model.parameters.find(_.name == PropName)

  private def joined(names: Iterable[String], separator: String = ", "): String =
    names.mkString(separator)

  /** The group of a top key: its own name, or that of its one prop value. */
  private def groupOf(line: BindingLine): String = (line.group, line.prop) match
    case (Settled(""), Settled(prop)) => prop
    case (group, _)                   => group.text

  /** The parts that a request asks for to get the key whole; none for one that is always sent. */
  private def partsOf(line: BindingLine): Vector[Vector[String]] =
    Props.of(line.prop.text).parts.filter(_ != Vector(BindingFile.Always))

  private def propsOf(line: BindingLine): Vector[String] = partsOf(line).flatten.distinct

  private def always(line: BindingLine): Boolean = partsOf(line).isEmpty

  /** How the object of a nested key is held by the key above it. */
  private enum Holding(val mark: String, val tpe: String):
    case Single extends Holding("", BindingFile.Json)
    case Elements extends Holding("[]", BindingFile.vectorOf(BindingFile.Json))
    case Values extends Holding("{}", BindingFile.Json)

  /** A nested key's place: the key that holds its object, how, and its own name. */
  private final case class Place(holder: String, mark: String, name: String)

  private val Marks = """^(.*?)((?:\[\]|\{\})*)$""".r

  private def placeOf(key: String): Place =
    val dot = key.lastIndexOf('.')
    key.take(dot.max(0)) match
      case Marks(holder, mark) => Place(holder, mark, key.drop(dot + 1))
      case holder              => Place(holder, "", key.drop(dot + 1))

  private def nested(line: BindingLine): Boolean = line.key.contains('.')

  /** Members of every object, which neither a field nor a group may be called. */
  private val ObjectMembers =
    Set(
      "toString",
      "hashCode",
      "equals",
      "getClass",
      "notify",
      "notifyAll",
      "wait",
      "clone",
      "finalize",
      "eq",
      "ne",
      "synchronized",
      "asInstanceOf",
      "isInstanceOf",
      "copy",
      "canEqual",
      "productArity",
      "productElement",
      "productElementName",
      "productElementNames",
      "productIterator",
      "productPrefix"
    )

  private val Default = "default"

  /** Why a field cannot have the name. */
  private def labelProblem(name: String): Option[String] =
    nameProblem(name).orElse(
      Option.when(TableRenderer.ReservedLabels(name))(s"`$name` is a member of every named tuple")
    )

  /** Why a group cannot have the name, nor a field. */
  private def nameProblem(name: String): Option[String] =
    val quoted = s"`${Shown(name)}`"
    if !Naming.isIdentifier(name) then Some(s"$quoted is not a name in Scala")
    else if Naming.HardKeywords(name) then Some(s"$quoted is a keyword of Scala")
    else if ObjectMembers(name) then Some(s"$quoted is a member of every object")
    else None

  /** The Scala type of a value, the reader to name where none is given for the type, and the names
    * to import.
    */
  private final case class Value(tpe: String, reader: Option[String], imports: Vector[String]):
    def vector: Value =
      Value(
        s"Vector[$tpe]",
        reader.map(one => s"FieldReader.vector(using $one)"),
        imports ++ reader.map(_ => s"$Query.FieldReader")
      )

  private val Base = "ua.org.wikimedia.mediawiki4s"
  private val Query = s"$Base.query"
  private val Support = "BindingSupport"

  /** The package of a generated set; the one above it exports the classes of the parameters. */
  private val Generated = ".generated"
  private val VectorType = """Vector\[(.+)\]""".r

  private val ActorKind = "Actor"

  private def valueOf(tpe: String): Value = tpe match
    case VectorType(element) => valueOf(element).vector
    case BindingFile.Json    => Value("ujson.Value", None, Vector.empty)
    case BindingFile.Object  => Value("ujson.Obj", None, Vector.empty)
    case BindingFile.Time    => Value(tpe, None, Vector("java.time.Instant"))
    case ActorKind           =>
      Value("UserTarget.Actor", Some(s"$Support.actorText"), Vector(s"$Base.user.UserTarget"))
    case other if BindingFile.listOf(other).isDefined =>
      Value(BindingFile.listOf(other).getOrElse(other), None, Vector(s"$Query.FieldReader"))
    case other if BindingFile.Shared.contains(other) =>
      Value(other, None, BindingFile.Shared.get(other).toVector)
    case user if IdKeys.UserKinds(user)         => modelled("user", tpe)
    case id if IdKind.byModelName(id).isDefined => modelled("id", tpe)
    case title if IdKeys.Kinds(title)           => modelled("title", tpe)
    case _                                      => Value(tpe, None, Vector.empty)

  /** A type of the shared model that upickle reads with the codecs of core. */
  private def modelled(folder: String, tpe: String): Value =
    Value(tpe, None, Vector(s"$Base.$folder.$tpe", s"$Base.json.IdCodecs.given"))

  /** A field of a selection or of a case class: its type, and the expression that makes it. */
  private final case class Field(
      line: BindingLine,
      label: String,
      tpe: String,
      code: String,
      imports: Vector[String]
  ):
    def quoted: String = Naming.stringLiteral(label)

  private def fieldOf(line: BindingLine, name: String, value: Value, gate: String): Field =
    val label = line.field.getOrElse(name)
    val quoted = Naming.stringLiteral(label)
    val key = Naming.stringLiteral(name)
    val own = if label == name then Vector(quoted, gate) else Vector(quoted, gate, key)
    val whole = Vector(quoted, gate, key)
    val using = value.reader.fold("")(reader => s"(using $reader)")
    def option = s"Option[${value.tpe}]"
    def call(function: String, arguments: Vector[String]) =
      s"$function(${joined(arguments)})"
    // An older wiki does not send it, and that it sends none is no `false`.
    val later = line.since.isDefined
    val (tpe, code) = (line.tpe, line.presence) match
      case (Settled(BindingFile.ActorByFlags), Settled(BindingFile.Always)) if !later =>
        "UserTarget.Actor" -> call(s"$Support.requiredActorByFlags", Vector(quoted, gate))
      case (Settled(BindingFile.ActorByFlags), _) =>
        "Option[UserTarget.Actor]" -> call(s"$Support.actorByFlags", Vector(quoted, gate))
      case (Settled(BindingFile.Truth), Settled(BindingFile.Always | BindingFile.Flag)) if !later =>
        value.tpe -> call("Fields.flag", own)
      case (_, Settled(BindingFile.Always)) if !later =>
        value.tpe -> (call(s"Fields.required[${value.tpe}]", own) + using)
      case (Settled(tpe), Settled(BindingFile.NoneIfEmpty)) =>
        if IdKind.byModelName(tpe).isDefined then
          option -> call(s"Fields.optionalId[${value.tpe}]", own)
        else if tpe == BindingFile.Text then option -> call(s"$Support.optionalText", whole)
        else option -> (call(s"$Support.optionalFilled[${value.tpe}]", whole) + using)
      case _ => option -> (call(s"Fields.optional[${value.tpe}]", own) + using)
    val imports =
      if line.tpe == Settled(BindingFile.ActorByFlags) then Vector(s"$Base.user.UserTarget")
      else value.imports
    Field(line, label, tpe, code, imports :+ s"$Query.Fields" :+ s"$Query.Gate")

  /** A case class of an object whose keys have lines.
    *
    * @param holder
    *   the key that holds the object; None for the row itself
    */
  private final case class Model(
      holder: Option[BindingLine],
      name: String,
      fields: Vector[Field]
  ):
    /** PHP writes an object without keys as an empty array, which an object may be only where no
      * key of it is always there.
      */
    def mayBeEmpty: Boolean =
      fields.forall(_.line.presence != Settled(BindingFile.Always))

  /** A group of the binding with its fields, in the order of their keys. */
  private final case class Group(name: String, fields: Vector[Field]):
    def sentAlways: Boolean = fields.forall(field => always(field.line))
    def props: Vector[String] =
      fields.map(_.line).filterNot(always).flatMap(propsOf).distinct
    def sentWith(asked: Set[String]): Boolean =
      fields.forall(field => partsOf(field.line).forall(_.exists(asked)))

  private final class Binding(
      config: SetConfig,
      model: ApiModule,
      file: BindingFile,
      params: Rendered
  ):
    private val module = params.className.stripSuffix("Params")
    private val prop = propOf(model)
    private val (below, top) = file.lines.partition(nested)
    private val lineOf = file.lines.map(line => line.key -> line).toMap
    private val inside = below.groupBy(line => placeOf(line.key).holder)

    private val values: Vector[String] = prop.map(_.kind) match
      case Some(ParamKind.Enumeration(known, _)) => known.map(_.wire)
      case _                                     => Vector.empty

    private val asked: Vector[String] =
      prop.flatMap(_.default).toVector.flatMap(_.split('|')).filter(_.nonEmpty)

    /** The class of the objects at a key: the module's name and the key's, with `Value` after it
      * where that is the name of the parameters' class.
      */
    private def classOf(key: String): String =
      val name = module + Naming.className(key.replaceAll("""[\[\]{}.]+""", "_"))
      if name == params.className then s"${name}Value" else name

    private def valueAt(line: BindingLine): Value =
      inside.get(line.key).flatMap(_.headOption).map(one => placeOf(one.key).mark) match
        case None       => valueOf(line.tpe.text)
        case Some(mark) =>
          val single = Value(classOf(line.key), None, Vector.empty)
          if mark == Holding.Elements.mark then single.vector
          else if mark == Holding.Values.mark then
            Value(
              s"Map[String, ${single.tpe}]",
              Some(s"$Support.mapOf[${single.tpe}](${Naming.stringLiteral(nameOf(line))})"),
              Vector.empty
            )
          else single

    private def nameOf(line: BindingLine): String = placeOf(line.key).name

    private def gateOf(line: BindingLine): String =
      def quoted(part: Vector[String]) = joined(part.map(Naming.stringLiteral))
      (if nested(line) then Vector.empty else partsOf(line)) match
        case Vector()     => "Gate.Always"
        case Vector(part) => s"Gate.anyOf(${quoted(part)})"
        case parts        => s"Gate.parts(${joined(parts.map(part => s"Seq(${quoted(part)})"))})"

    private def field(line: BindingLine): Field =
      fieldOf(line, nameOf(line), valueAt(line), gateOf(line))

    private lazy val models: Vector[Model] =
      val held = for
        holder <- file.lines
        keys <- inside.get(holder.key)
      yield Model(Some(holder), classOf(holder.key), keys.map(field))
      held ++ row

    /** The row of a module without a `prop` parameter. */
    private lazy val row: Option[Model] =
      file.model.map(name => Model(None, name, top.map(field)))

    /** The groups: what is always sent first, then in the order of the module's prop values. */
    private lazy val groups: Vector[Group] =
      (if row.isDefined then Vector.empty else top)
        .groupBy(groupOf)
        .toVector
        .map((name, lines) => Group(name, lines.map(field)))
        .sortBy(group =>
          (!group.sentAlways, group.props.map(values.indexOf(_)).minOption, group.name)
        )

    private lazy val chosen: Vector[Group] = file.default match
      case Some(names) => names.flatMap(name => groups.find(_.name == name))
      case None        => groups.filter(_.sentWith(asked.toSet))

    /** What the file says that no code can be made of. */
    def problems: Vector[String] =
      val ofLines = file.lines.flatMap(line =>
        (docProblems(line) ++
          (if nested(line) then nestedProblems(line)
           else if row.isDefined then fieldProblems(line)
           else topProblems(line))).map(problem => s"${Shown(line.key)}: $problem")
      )
      if ofLines.nonEmpty then ofLines
      else
        typeProblems ++ groupProblems ++ (if row.isDefined then Vector.empty else defaultProblems)

    /** A `doc` that is missing, or does not say which parameter a request has to have for the key:
      * none would else look like a value that the wiki lacks.
      */
    private def docProblems(line: BindingLine): Vector[String] =
      if line.doc.isEmpty then Vector("no `doc`: it says what the value means")
      else
        val words = line.doc.split("[^A-Za-z0-9_-]+").toSet
        BindingMerge
          .itemsOf(line.note, BindingMerge.Needs)
          .fold(Vector.empty)(_.toVector.sorted)
          .filterNot(words)
          .map(name => s"it needs the parameter ${Shown(name)}, which its `doc` does not name")

    /** A name that two of the types in the object would have, and two values of one list that would
      * be one case.
      */
    private def typeProblems: Vector[String] =
      val cases = file.lists.flatMap(list =>
        repeated(list.values.map(Naming.enumCase))
          .map(name => s"${list.name}: two values would be the case $name")
      )
      val shared = file.lines
        .map(line => BindingFile.elementOf(line.tpe.text))
        .filter(BindingFile.Shared.contains)
        .distinct
      val names = models.map(_.name) ++ file.lists.map(_.name) ++ shared :+ params.className
      cases ++ repeated(names).map(name => s"two types would be called $name")

    private def fieldProblems(line: BindingLine): Vector[String] =
      val name = nameOf(line)
      val named = labelProblem(line.field.getOrElse(name)).map { problem =>
        s"$problem; give it another in the column `field`"
      }
      val actor = Option.when(line.tpe == Settled(BindingFile.ActorByFlags) && name != "user")(
        s"`${BindingFile.ActorByFlags}` is the type of a key `user`"
      )
      val flags = Option.when(
        line.tpe == Settled(BindingFile.vectorOf(BindingFile.ActorByFlags))
      )(s"no array is read as ${line.tpe.text}")
      val element = BindingFile.elementOf(line.tpe.text)
      val unknown = Option.unless(
        BindingFile.Types(element) || BindingFile.Shared.contains(element) ||
          BindingFile.listOf(element).isDefined
      )(s"bindings/shared.tsv has no type $element")
      named.toVector ++ actor ++ flags ++ unknown

    private def topProblems(line: BindingLine): Vector[String] =
      val unknown = propsOf(line).filterNot(values.contains)
      val group =
        if line.group == Settled("") && Props.of(line.prop.text).single.isEmpty then
          Some("a key of several prop values, or of every answer, needs the name of its group")
        else if groupOf(line) == Default then Some(s"a group is not called `$Default`")
        else
          nameProblem(groupOf(line)).map(problem =>
            s"$problem; give the group another in the column `group`"
          )
      unknown.map(value => s"${Shown(value)} is no value of the module's `$PropName`") ++ group ++
        fieldProblems(line)

    private def nestedProblems(line: BindingLine): Vector[String] =
      val place = placeOf(line.key)
      val marks = inside(place.holder).map(other => placeOf(other.key).mark).distinct
      val held = (Holding.values.find(_.mark == place.mark), lineOf.get(place.holder)) match
        case (None, _) => Some(s"the objects at ${place.holder}${place.mark} are read by hand")
        case (_, None) => Some(s"no line of the key ${place.holder}, which holds it")
        case (Some(holding), Some(holder)) =>
          if marks.size > 1 then
            Some(s"${place.holder} holds its objects in two ways: ${joined(marks.sorted)}")
          else if holder.tpe != Settled(holding.tpe) then
            Some(s"${place.holder}, which holds it, is a ${holder.tpe.text}, not ${holding.tpe}")
          else if line.presence == Settled(BindingFile.Always) && line.prop != holder.prop then
            Some(s"always there, but not with every prop value of ${place.holder}")
          else None
      val group = Option.when(line.group != Settled(""))(
        "a nested key has no group: it belongs to the key that holds it"
      )
      held.toVector ++ group ++ fieldProblems(line)

    private def groupProblems: Vector[String] =
      val twice = groups.flatMap(group =>
        repeated(group.fields.map(_.label)).map(label =>
          s"the group ${group.name} has $label twice"
        )
      )
      val inModels = models.flatMap(one =>
        repeated(one.fields.map(_.label)).map(label =>
          s"${one.holder.fold("the row")(_.key)} has $label twice"
        )
      )
      twice ++ inModels

    private def defaultProblems: Vector[String] =
      val unknown = file.default.toVector.flatten
        .filterNot(name => groups.exists(_.name == name))
        .map(name => s"`$Default`: no group $name")
      val brought = chosen.flatMap(_.props).toSet
      val lacking =
        if file.default.isDefined then Vector.empty
        else
          asked
            .filterNot(brought)
            .map(value =>
              s"the default $PropName value $value brings no whole group: name the groups in `# $Default`"
            )
      val labels = repeated(chosen.flatMap(_.fields).map(_.label))
        .map(label => s"`$Default` has $label twice")
      val empty = Option.when(chosen.isEmpty && unknown.isEmpty && lacking.isEmpty)(
        s"no group is selected by default: name the groups in `# $Default`"
      )
      unknown ++ lacking ++ labels ++ empty

    private def repeated(names: Vector[String]): Vector[String] =
      names.diff(names.distinct).distinct

    def source: String =
      val selections = if row.isDefined then Vector.empty else Vector(defaultCode)
      val members =
        file.lists.map(listCode) ++ models.map(modelCode) ++ groups.map(groupCode) ++ selections ++
          row.map(_ => keysCode) ++ entryPoints
      val fields = models.flatMap(_.fields) ++ groups.flatMap(_.fields)
      val used = fields.flatMap(_.imports) ++ Vector(
        s"$Base.modules.$Support",
        s"$Query.ListModule"
      ) ++ (if row.isDefined then Vector(s"$Query.DeclaredKey")
            else Vector(s"$Query.RowOf")) ++ Option.when(config.pkg.endsWith(Generated))(
        s"${config.pkg.stripSuffix(Generated)}.${params.className}"
      ) ++ Option.when(model.generator)(s"$Query.GeneratorModule") ++
        Option.when(models.nonEmpty)("upickle.default.Reader") ++
        Option.when(models.exists(_.mayBeEmpty))("upickle.default.reader")
      val made =
        if row.isDefined then "its row, and the entry points"
        else "a selection for each group of keys, and the entry points"
      val doc = ScalaText.doc(
        "",
        s"The answer of ${ScalaText.code(model.path)}, generated from its metadata: $made. The " +
          "module's public object exports it."
      )
      val (java, others) = used.distinct.partition(_.startsWith("java."))
      Vector(
        header,
        joined(Renderer.importsOf(java), "\n"),
        joined(Renderer.importsOf(others), "\n"),
        s"$doc\nprivate[mediawiki4s] object ${module}Binding:",
        joined(members, "\n\n")
      ).filter(_.nonEmpty).mkString("", "\n\n", "\n")

    private def header: String =
      val set = ScalaText.comment(config.name)
      val path = ScalaText.comment(model.path)
      s"${Output.Header}bindings/$set/$path.tsv and\n// snapshots/$set/modules/$path.json.\n" +
        "// Do not edit: change the metadata, the snapshot or the generator, then regenerate.\n" +
        ScalaText.packageClause(config.pkg)

    /** What brings a key: one prop value of each part. MediaWiki's `prop=ids|title` asks for both,
      * so that alternatives are written one by one.
      */
    private def sentence(line: BindingLine): String =
      if always(line) then "Always sent."
      else
        val name = prop.fold("")(_.wireName)
        val parts = partsOf(line).map(part =>
          listing(part.map(value => ScalaText.code(s"$name=$value")), "or")
        )
        val all =
          if partsOf(line).forall(_.sizeIs == 1) then listing(parts, "and")
          else joined(parts, ", and ")
        s"$all."

    /** `a, b and c`. */
    private def listing(names: Vector[String], last: String): String =
      joined((joined(names.dropRight(1)) +: names.takeRight(1)).filter(_.nonEmpty), s" $last ")

    /** When the value is none, as a sentence; nothing for one that never is. */
    private def noneOf(line: BindingLine): Option[String] =
      val reason = line.presence match
        case Settled(BindingFile.Optional | BindingFile.NoneIfEmpty) => Some(NoneText)
        // A flag that is not set is left out, as by a version that does not know it.
        case Settled(BindingFile.Flag) => line.since.map(_ => "None where it is not set")
        case _                         => None
      (reason, line.since) match
        case (Some(text), None)          => Some(s"$text.")
        case (Some(text), Some(version)) => Some(s"$text, and before MediaWiki $version.")
        case (None, Some(version))       => Some(s"None before MediaWiki $version.")
        case _                           => None

    private val NoneText = "None where the wiki has none or does not show it"

    /** What a scaladoc says of a field: its `doc`, what brings it, and what none means. */
    private def told(field: Field, sent: Option[String]): String =
      val line = field.line
      val doc = ScalaText.comment(line.doc)
      val meaning = if doc.lastOption.exists(".!?".contains(_)) then doc else s"$doc."
      joined(Vector(meaning) ++ sent ++ noneOf(line), " ")

    private def renamed(field: Field): Option[String] =
      Some(nameOf(field.line)).filter(_ != field.label).map(ScalaText.code)

    /** A line for each field. */
    private def listed(fields: Vector[Field], sent: BindingLine => Option[String]): Vector[String] =
      fields.map { field =>
        val key = renamed(field).fold("")(name => s", the key $name")
        s"- ${ScalaText.code(field.label)}$key: ${told(field, sent(field.line))}"
      }

    private def modelCode(one: Model): String =
      val what = one.holder match
        case Some(holder) => s"An object at ${ScalaText.code(holder.key)} of a row."
        case None         => s"A row of ${ScalaText.code(model.path)}."
      val doc = ScalaText.doc("  ", joined(what +: listed(one.fields, _ => None), "\n"))
      val parameters = one.fields.map(field => s"${field.label}: ${field.tpe}")
      val made = s"${one.name}(${joined(one.fields.map(field => s"row.${field.label}"))})"
      val reader = one.holder.filter(_ => one.mayBeEmpty) match
        case Some(holder) =>
          val key = Naming.stringLiteral(nameOf(holder))
          s"""    given Reader[${one.name}] = reader[ujson.Value].map { value =>
             |      val row = fields.decode($Support.answerObjectOf(value, $key))
             |      $made
             |    }""".stripMargin
        case None =>
          s"""    given Reader[${one.name}] = $Support.rowReader { obj =>
             |      val row = fields.decode(obj)
             |      $made
             |    }""".stripMargin
      val signature = ScalaText.arguments("  ", s"final case class ${one.name}", parameters, "")
      s"$doc\n$signature\n\n  object ${one.name}:\n\n" +
        s"    private val fields =\n      ${sum(one.fields.map(_.code), "        ")}\n\n$reader"

    /** The enum of a closed list. */
    private def listCode(list: ClosedList): String =
      val keys = file.lines
        .filter(line => BindingFile.listOf(line.tpe.text).contains(list.name))
        .map(line => ScalaText.code(line.key))
      val doc = ScalaText.doc(
        "  ",
        s"The values of ${listing(keys, "and")}. One that a later MediaWiki adds fails, and is named."
      )
      val cases = list.values.map(value =>
        s"    case ${Naming.enumCase(value)} extends ${list.name}(${Naming.stringLiteral(value)})"
      )
      s"$doc\n  enum ${list.name}(val wire: String):\n${joined(cases, "\n")}\n\n" +
        s"  object ${list.name}:\n    given FieldReader[${list.name}] =\n" +
        s"      $Support.closedList(${Naming.stringLiteral(list.name)}, values.toSeq)(_.wire)"

    /** The keys of a fixed row, which the check of the kinds of keys reads. */
    private def keysCode: String =
      val declared = file.lines
        .filterNot(line => inside.contains(line.key))
        .flatMap { line =>
          val element = BindingFile.elementOf(line.tpe.text)
          val path = line.key.replace(Holding.Values.mark, ".*") +
            (if element == line.tpe.text then "" else Holding.Elements.mark)
          val value =
            if element == BindingFile.ActorByFlags then valueOf(ActorKind) else valueOf(element)
          Option.unless(Shapeless(element)) {
            val using = value.reader.fold("")(reader => s"(using $reader)")
            s"DeclaredKey[${value.tpe}](${Naming.stringLiteral(path)})$using"
          }
        }
      "  /** The keys read, in the row. */\n" +
        "  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] =\n" +
        s"    Vector(${joined(declared)})"

    private val Shapeless = Set(BindingFile.Json, BindingFile.Object)

    private def sum(codes: Vector[String], indent: String): String =
      joined(codes, s" ++\n$indent")

    /** The scaladoc of a group: of one field all in one text, of several a line for each, with what
      * brings it where that is not the same of all.
      */
    private def groupCode(group: Group): String =
      val sentences = group.fields.map(field => sentence(field.line)).distinct
      val text = (group.fields, sentences) match
        case (Vector(field), _) =>
          joined(
            told(field, sentences.headOption) +: renamed(field)
              .map(key => s"The key $key.")
              .toVector,
            " "
          )
        case (fields, Vector(one)) => joined(one +: listed(fields, _ => None), "\n")
        case (fields, _)           =>
          val head =
            s"The fields of ${ScalaText.code(group.name)}, which several prop values bring."
          joined(head +: listed(fields, line => Some(sentence(line))), "\n")
      s"${ScalaText.doc("  ", text)}\n  val ${group.name}: ${typeOf(group.fields)} =\n" +
        s"    ${sum(group.fields.map(_.code), "      ")}"

    private def typeOf(fields: Vector[Field]): String =
      def tuple(types: Vector[String]) = types match
        case Vector(one) => s"$one *: EmptyTuple"
        case several     => s"(${joined(several)})"
      s"Fields[${tuple(fields.map(_.quoted))}, ${tuple(fields.map(_.tpe))}]"

    private def defaultCode: String =
      val from = file.default match
        case Some(_) => "What the binding selects when nothing is named."
        case None    => "What MediaWiki sends when no prop value is named."
      val one = s"    ${joined(chosen.map(_.name), " ++ ")}"
      s"  /** $from */\n  val $Default: ${typeOf(chosen.flatMap(_.fields))} =\n" +
        (if one.length <= ScalaText.MaxColumn then one
         else s"    ${sum(chosen.map(_.name), "      ")}")

    private def entryPoints: Vector[String] =
      val result =
        if model.generator then (row: String) => s"ListModule[$row] & GeneratorModule"
        else (row: String) => s"ListModule[$row]"
      val cls = params.className
      val limited = model.parameters.exists(_.name == LimitName)
      val sent =
        if limited then s"$Support.sized($cls.meta, params.toParams)" else "params.toParams"
      val limit =
        if limited then
          val wire = model.parameters.find(_.name == LimitName).fold("")(_.wireName)
          s" ${ScalaText.code(s"$wire=max")} is sent unless `params` set a limit."
        else ""
      val below = belowOf(model, file).getOrElse(Vector.empty)
      val place =
        if below.isEmpty then "" else s", Vector(${joined(below.map(Naming.stringLiteral))})"
      val generic = "[N <: Tuple, V <: Tuple]"
      val needsArgument =
        params.params.exists(_.api.role == ParamRole.RequiredArgument) || params.sums.exists(_.only)
      val kind = if model.generator then "Generator" else "List"
      val all =
        s"  /** The rows${row.fold(s" with the [[$Default]] selection")(_ => "")}. */\n"
      row match
        case Some(one) =>
          val simple = Option.unless(needsArgument)(
            s"$all  def apply(): ${result(one.name)} = apply($cls())"
          )
          val doc = ScalaText.doc("  ", s"The rows that `params` ask for.$limit")
          simple.toVector :+
            s"$doc\n  def apply(params: $cls): ${result(one.name)} =\n" +
            s"    $Support.fixed$kind[${one.name}]($cls.meta, $sent$place)"
        case None =>
          val simple =
            if needsArgument then Vector.empty
            else
              Vector(
                s"$all  def apply(): ${result(s"$Default.Row")} = apply($Default)",
                "  /** The rows with the fields selected. */\n" +
                  s"  def apply$generic(fields: Fields[N, V]): ${result("RowOf[N, V]")} =\n" +
                  s"    apply(fields, $cls())"
              )
          val doc =
            ScalaText.doc("  ", s"The rows that `params` ask for, with the fields selected.$limit")
          simple :+
            s"$doc\n  def apply$generic(\n      fields: Fields[N, V],\n      params: $cls\n  ): " +
            s"${result("RowOf[N, V]")} =\n    $Support.selected$kind($cls.meta, fields, $sent$place)"
