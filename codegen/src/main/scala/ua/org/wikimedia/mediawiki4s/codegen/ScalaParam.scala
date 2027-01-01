package ua.org.wikimedia.mediawiki4s.codegen

import ScalaText.{code, define}

/** A required argument of `apply`: its declaration, its entry in the initial parameters, and its
  * `@param` line for the scaladoc of `apply` when the help describes it. A sum's argument is
  * `spread`: its entry is the vector of the pairs its case sends, and its `help` the paragraphs of
  * its members' help, which the scaladoc of `apply` has before the `@param` lines.
  */
private[codegen] final case class ApplyArgument(
    declaration: String,
    entry: String,
    doc: Option[String],
    evidence: Option[String],
    spread: Boolean = false,
    help: Vector[String] = Vector.empty
)

/** A value written in an example, `code`, and the wire text it sends. */
private[codegen] final case class SampleValue(code: String, wire: String)

/** The Scala form of one parameter of a generated class `cls`: its setters (or its argument of
  * `apply`), its line in `meta`, its enum and its sample call.
  *
  * What a setter takes, by the kind of the parameter; there is no second overload with the bare
  * `String` or `Long` of a typed one, and never a default argument:
  *   - a boolean: nothing (on), or `on: Boolean`, whose `false` leaves the parameter out;
  *   - an integer: the id type that `id-params.tsv` names, else `Long`;
  *   - a limit: an `Int`, and `{name}Max()` sends `max`;
  *   - a namespace: a `Namespace`;
  *   - a user: a bare `UserName` where a name is allowed, and the cases of `UserTarget` that its
  *     `subtypes` allow, `UserTarget.Actor` in place of the four that act
  *     ([[ScalaParam.userUnion]]); one without `subtypes` stays a `String`;
  *   - a title: by its form in `title-params.tsv`, any type with a `PageForm`, `FileForm` or
  *     `CategoryForm`, or a `TitleText`;
  *   - a timestamp: an `Instant`; an expiry: a `String` or an `Instant`;
  *   - a closed enumeration: its enum; an open one: a `String` too;
  *   - a file: its name, content type and bytes;
  *   - anything else: a `String`.
  *
  * A parameter with an all specifier also has `{name}All()`. A templated one takes its variables
  * first. One of several values is variadic, with `@varargs` for a Java caller, but not a title
  * setter: Scala 3.9.0 refuses the annotation before a `using` clause.
  *
  * A member of a group's sum (`inSum`) has no setter and no argument of its own: the sum's setter
  * or argument sends it ([[SumCode]]), and it gives that sum the type and the wire of its field.
  */
private[codegen] final class ScalaParam(
    module: ApiModule,
    cls: String,
    val api: ApiParam,
    classOf: String => Option[String],
    inSum: Boolean = false
):

  private def guarded[A](body: => A): A =
    Renderer.guarded(module.path, s"parameter ${Naming.stringLiteral(api.name)}")(body)

  private val method = guarded(Naming.method(api.name, api.templateVars))

  /** The method name before backticks, which collisions are judged by. */
  val name: String = method.name
  private val ident = guarded(Naming.identifier(name))

  /** The name as the argument of `apply`, which may differ from the method's (`using`). */
  private val argumentIdent = guarded(Naming.argument(name))

  if api.templated && api.templateVars.isEmpty then
    throw GenerationError(
      s"${module.path}: parameter ${Naming.stringLiteral(api.name)} is templated but has no " +
        "template variables"
    )

  /** The names of the variables the snapshot declares (`templatevars`), as `Naming` makes them. */
  private val variableNames = method.variables
  private val variables = guarded(variableNames.map(Naming.argument))

  val enumeration: Option[ScalaEnum] = api.kind match
    case ParamKind.Enumeration(values, openness) =>
      val typeName = guarded(Naming.identifier(Naming.enumType(api.name, api.templateVars)))
      Some(ScalaEnum(module, cls, api, typeName, values, openness.isOpen, classOf))
    case _ => None

  /** The wire name: one literal, or for a templated parameter literals joined to its variables. */
  private val wire =
    if !api.templated then Naming.stringLiteral(api.wireName)
    else guarded(ScalaText.templatedWire(module.prefix, api.name, api.templateVars, variables))

  /** Whether the parameter is a required argument of `apply`, which has no setter; a member of a
    * sum never is.
    */
  val isArgument: Boolean = api.role == ParamRole.RequiredArgument && !inSum

  /** Whether the parameter has setters of its own. */
  private def hasSetters: Boolean = !isArgument && !inSum

  ScalaParam.bodyNames(cls).intersect(variableNames.toSet).headOption.foreach { v =>
    throw GenerationError(
      s"${module.path}: parameter ${Naming.stringLiteral(api.name)}: its variable `$v` is a name " +
        "the setter uses"
    )
  }

  /** Whether the setter takes the cases of `UserTarget` its `subtypes` allow. */
  private def isUser: Boolean = api.userForms.nonEmpty

  /** The type class of `title.TitleForms` the setter asks for, for a title parameter that takes any
    * of several forms; `None` for any other parameter (a `text` one takes a `TitleText`).
    */
  private def titleClass: Option[String] = api.titleForm.flatMap(_.formType)

  /** Whether the parameter takes a title in any of the forms of a type class: its setter, or its
    * argument of `apply`, has a type parameter of its own.
    */
  def takesTitleForm: Boolean = titleClass.isDefined

  /** The wire text of the title `x` given through the evidence `form`. */
  private def titleWire(form: String, x: String): String = api.titleForm match
    case Some(TitleForm.FileName | TitleForm.CategoryName) => s"$form.name($x).value"
    case _                                                 => s"$form.title($x).value"

  /** The type of one value, as a setter takes it. */
  private def valueType: String = (api.kind, enumeration) match
    case _ if isUser                                 => ScalaParam.userUnion(api.userForms)
    case _ if api.titleForm.contains(TitleForm.Text) => "TitleText"
    case (ParamKind.Integer, _)                      => api.idKind.fold("Long")(_.modelName)
    case (ParamKind.Namespace, _)                    => "Namespace"
    case (ParamKind.Limit, _)                        => "Int"
    case (ParamKind.Timestamp, _)                    => "Instant"
    case (_, Some(e)) if e.open                      => s"String | $cls.${e.typeName}"
    case (_, Some(e))                                => s"$cls.${e.typeName}"
    case _                                           => "String"

  /** The wire text of one value `x`. */
  private def single(x: String): String = (api.kind, enumeration) match
    case _ if isUser                                    => s"UserTarget.wire($x)"
    case _ if api.titleForm.contains(TitleForm.Text)    => s"$x.value"
    case (ParamKind.Integer, _) if api.idKind.isDefined => s"$x.value.toString"
    case (ParamKind.Integer | ParamKind.Limit, _)       => s"$x.toString"
    case (ParamKind.Namespace, _)                       => s"$x.value.toString"
    case (ParamKind.Timestamp, _)                       => s"ParamsSupport.instant($x)"
    case (_, Some(e)) if e.open                         => s"ParamsSupport.wire($x)"
    case (_, Some(_))                                   => s"$x.wire"
    case _                                              => x

  /** The wire texts of the values `xs`. */
  private def multi(xs: String): String = (api.kind, enumeration) match
    case _ if isUser                                    => s"$xs.map(UserTarget.wire)"
    case _ if api.titleForm.contains(TitleForm.Text)    => s"$xs.map(_.value)"
    case (ParamKind.Integer, _) if api.idKind.isDefined => s"$xs.map(_.value.toString)"
    case (ParamKind.Integer, _)                         => s"$xs.map(_.toString)"
    case (ParamKind.Namespace, _)                       => s"$xs.map(_.value.toString)"
    case (ParamKind.Timestamp, _)                       => s"$xs.map(ParamsSupport.instant)"
    case (_, Some(e)) if e.open                         => s"$xs.map(ParamsSupport.wire)"
    case (_, Some(_))                                   => s"$xs.map(_.wire)"
    case _                                              => xs

  private def isMultiSetter: Boolean = api.multi && (api.kind match
    case ParamKind.Limit | ParamKind.Bool | ParamKind.Upload => false
    case _                                                   => true)

  def usesInstant: Boolean = !inSum && (api.kind == ParamKind.Timestamp ||
    (api.kind == ParamKind.Expiry && !isArgument && !api.multi))

  /** The qualified names of the types of the shared model the setter or argument takes; none for a
    * member of a sum, whose field brings its own ([[fieldImports]]).
    */
  def typeImports: Vector[String] =
    if inSum then Vector.empty
    else
      api.titleForm
        .map(f => ScalaParam.titleType(f.formType.getOrElse("TitleText")))
        .toVector ++ valueImports

  /** The qualified names of the types one value is written with, but a title's. */
  private def valueImports: Vector[String] =
    api.idKind.map(ScalaParam.idType).toVector ++
      Option.when(api.kind == ParamKind.Namespace)(ScalaParam.NamespaceType) ++
      Option.when(api.userForms.contains(UserForm.Name))(ScalaParam.UserNameType) ++
      Option.when(isUser)(ScalaParam.UserTargetType)

  // The field of a sum's case

  /** The type of one value of a case's field that sends this parameter: what a setter takes, but a
    * title already in its form (the case is built from a converted title, so it has no type
    * parameter).
    */
  def fieldType: String = api.titleForm.fold(valueType)(ScalaParam.titleFieldType)

  /** The wire text of one value `x` of [[fieldType]]. */
  def fieldWire(x: String): String = if api.titleForm.isDefined then s"$x.value" else single(x)

  /** The qualified names of the types [[fieldType]] is written with, and its wire uses. */
  def fieldImports: Vector[String] =
    api.titleForm.fold(valueImports)(f =>
      Vector(ScalaParam.titleType(ScalaParam.titleFieldType(f)))
    )

  /** Whether [[fieldType]] is an `Instant`, which the file imports. */
  def fieldUsesInstant: Boolean = api.kind == ParamKind.Timestamp && api.titleForm.isEmpty

  /** One value of [[fieldType]] for the examples, with the wire text it sends. */
  def fieldSample: SampleValue = api.titleForm match
    case Some(f) => ScalaParam.titleFieldSample(f)
    case None    =>
      api.kind match
        case _ if isUser       => ScalaParam.userFieldSample(api.userForms)
        case ParamKind.Integer => SampleValue(api.idKind.fold("7L")(k => s"${k.modelName}(7)"), "7")
        case ParamKind.Namespace => SampleValue(ScalaParam.SampleNamespace, "0")
        case ParamKind.Limit     => SampleValue("7", "7")
        case ParamKind.Timestamp =>
          SampleValue(ScalaParam.SampleInstant, ScalaParam.SampleInstantWire)
        case ParamKind.Enumeration(_, _) =>
          enumeration
            .flatMap(e =>
              e.sampleCase.zip(e.sampleWire).map((c, w) => SampleValue(s"$cls.${e.typeName}.$c", w))
            )
            .getOrElse(SampleValue("\"x\"", "x"))
        case _ => SampleValue("\"x\"", "x")

  /** The qualified names of the types [[fieldSample]] is written with. */
  def fieldSampleImports: Vector[String] = api.titleForm match
    case Some(f)        => Vector(ScalaParam.titleType(ScalaParam.titleSampleType(f)))
    case None if isUser => ScalaParam.userSampleImports(api.userForms)
    case None           => valueImports

  /** The qualified names of the types the example passes for this parameter: a user's sample is a
    * name when its subtypes allow one, else a case of `UserTarget`.
    */
  def sampleImports: Vector[String] =
    if sampleCall.isEmpty && sampleArgument.isEmpty then Vector.empty
    else if isUser then ScalaParam.userSampleImports(api.userForms)
    else
      api.titleForm.fold(typeImports)(f => Vector(ScalaParam.titleType(ScalaParam.titleSample(f))))

  def usesVarargs: Boolean = hasSetters && isMultiSetter && !takesTitleForm

  def isFlag: Boolean = hasSetters && api.kind == ParamKind.Bool

  def isUpload: Boolean = api.kind == ParamKind.Upload

  private def hasAll: Boolean = hasSetters && isMultiSetter && api.allSpecifier.isDefined

  private def hasMax: Boolean = hasSetters && api.kind == ParamKind.Limit

  /** The name of the setter `{name}Max()` of a limit, before backticks. */
  def maxSetter: Option[String] = Option.when(hasMax)(name + "Max")

  /** The name of the setter `{name}All()` of a parameter with an all specifier, before backticks.
    */
  def allSetter: Option[String] = Option.when(hasAll)(name + "All")

  /** The names this parameter gives to members of the class (an argument's name included); none for
    * a member of a sum.
    */
  def memberNames: Vector[String] =
    if inSum then Vector.empty else Vector(name) ++ maxSetter ++ allSetter

  // Setters

  /** One member with its scaladoc and annotations. A setter always has `()`, also without arguments
    * (it changes the request); so have `limitMax` and `namespaceAll`, which are setters too. The
    * signature stays on one line.
    */
  private def member(
      doc: String,
      method: String,
      args: Seq[String],
      body: String,
      variadic: Boolean = false
  ): String =
    val all = variables.map(v => s"$v: String") ++ args
    val generic = titleClass.filter(_ => args.nonEmpty)
    val typeParameter = generic.fold("")(_ => s"[${ScalaParam.TitleTypeParameter}]")
    val evidence = generic.fold("")(c => s"(using form: $c[${ScalaParam.TitleTypeParameter}])")
    val definition =
      define("  ", s"def $method$typeParameter(${all.mkString(", ")})$evidence: $cls", body)
    (Vector(ScalaText.doc("  ", doc)) ++
      Option.when(api.deprecated)(s"  ${ScalaText.Deprecated}") ++
      Option.when(variadic)("  @varargs") :+ definition).mkString("\n")

  /** The setters of an optional parameter, each with its scaladoc; empty for an argument. */
  def setters: Vector[String] =
    if !hasSetters then Vector.empty
    else
      val put = (value: String) => s"withParam($wire, $value)"
      def setter(doc: String, args: Seq[String], body: String, variadic: Boolean = false) =
        member(doc, ident, args, body, variadic)
      val main: Vector[String] = api.kind match
        case ParamKind.Bool =>
          Vector(
            setter(describe, Nil, put("ParamValue.Flag")),
            setter(
              s"${code(api.wireName)} when `on`, else left out.",
              Seq("on: Boolean"),
              s"if on then ${put("ParamValue.Flag")} else without($wire)"
            )
          )
        case ParamKind.Limit =>
          Vector(setter(describe, Seq("n: Int"), put("ParamValue.Single(n.toString)")))
        case ParamKind.Upload =>
          val part = s"FilePart($wire, fileName, contentType, bytes)"
          Vector(
            setter(
              describe,
              Seq("fileName: String", "contentType: String", "bytes: Array[Byte]"),
              s"new $cls(\n      underlying,\n" +
                s"      fileParts.filterNot(_.name == $wire) :+ $part\n    )"
            )
          )
        case ParamKind.Expiry if !api.multi =>
          Vector(
            setter(describe, Seq("value: String"), put("ParamValue.Single(value)")),
            setter(
              s"${code(api.wireName)} at a time, in whole seconds.",
              Seq("at: Instant"),
              put("ParamValue.Single(ParamsSupport.instant(at))")
            )
          )
        case _ if takesTitleForm && isMultiSetter =>
          val a = ScalaParam.TitleTypeParameter
          Vector(
            setter(
              describe,
              Seq(s"values: $a*"),
              put(s"ParamValue.Multi(values.map(v => ${titleWire("form", "v")}))")
            )
          )
        case _ if takesTitleForm =>
          Vector(
            setter(
              describe,
              Seq(s"value: ${ScalaParam.TitleTypeParameter}"),
              put(s"ParamValue.Single(${titleWire("form", "value")})")
            )
          )
        case _ if isMultiSetter =>
          val many = if valueType.contains('|') then s"($valueType)*" else s"$valueType*"
          Vector(
            setter(
              describe,
              Seq(s"values: $many"),
              put(s"ParamValue.Multi(${multi("values")})"),
              variadic = true
            )
          )
        case _ =>
          Vector(
            setter(
              describe,
              Seq(s"value: $valueType"),
              put(s"ParamValue.Single(${single("value")})")
            )
          )
      val max = maxSetter.map { setter =>
        member(
          s"${code(api.wireName)} = `max`: the highest limit the user may use.",
          Naming.identifier(setter),
          Nil,
          put("ParamValue.Single(\"max\")")
        )
      }
      val all = for
        setter <- allSetter
        spec <- api.allSpecifier
      yield member(
        s"${code(api.wireName)} = ${code(spec)}: every value.",
        Naming.identifier(setter),
        Nil,
        put(s"ParamValue.Single(${Naming.stringLiteral(spec)})")
      )
      main ++ max ++ all

  /** The scaladoc of the main setter: the help's description, the texts of the values an open enum
    * leaves out of its cases (they have no case to carry them), the type line, then each of the
    * help's notes, each a paragraph of its own. A sum's setter and `apply` write it for each member
    * of the sum, which has no setter of its own.
    */
  def describe: String =
    (description.toVector.map(help) ++ leftOutTexts ++ Vector(typeLine) ++
      api.info.map(i => help(i.text))).mkString("\n\n")

  /** `{wire}, through Other: {text}` for each value left out of the enum's cases that has a text,
    * in the order the enum names them.
    */
  private def leftOutTexts: Vector[String] =
    for
      out <- enumeration.toVector.flatMap(_.leftOut)
      value <- out.values
      text <- api.valueText.get(value.wire).toVector
    yield s"${code(value.wire)}, through `Other`: ${help(text)}"

  /** The help's description; when the values' texts go to the enum's cases, a description that
    * ended by introducing them (`Which properties to get:`) ends with a full stop instead.
    */
  private def description: Option[DocText] =
    if api.valueText.isEmpty then api.description
    else api.description.map(HelpText.endingWithFullStop)

  private def help(text: DocText): String = HelpText.scaladoc(text, classOf)

  /** Wire name, type and the constraints the snapshot keeps. */
  private def typeLine: String =
    val parts = Vector.newBuilder[String]
    val high = api.highMax.map(h => s" ($h with `apihighlimits`)").getOrElse("")
    (api.min, api.max) match
      case (Some(lo), Some(hi)) => parts += s"from $lo to $hi$high"
      case (Some(lo), None)     => parts += s"at least $lo"
      case (None, Some(hi))     => parts += s"at most $hi$high"
      case (None, None) => api.highMax.foreach(h => parts += s"at most $h with `apihighlimits`")
    api.lowLimit.foreach { low =>
      val more = api.highLimit.map(h => s" ($h with `apihighlimits`)").getOrElse("")
      parts += s"at most $low values$more"
    }
    api.maxBytes.foreach(n => parts += s"at most $n bytes")
    api.maxChars.foreach(n => parts += s"at most $n characters")
    if api.subtypes.nonEmpty then parts += s"subtypes ${api.subtypes.map(code).mkString(", ")}"
    api.default.foreach(d =>
      parts += (if d.isEmpty then "default empty" else s"default ${code(d)}")
    )
    api.idKind.foreach { k =>
      parts += (if api.multi then s"each a ${code(k.modelName)}" else s"a ${code(k.modelName)}")
    }
    api.titleForm.foreach(f => parts += s"title form ${code(f.wire)}")
    if api.sensitive then parts += "sensitive"
    if api.role == ParamRole.FilledBySession then
      parts += "the session supplies it when it is not set"
    // A known type name is the generator's own word; an unknown one is snapshot text.
    val typeName = api.kind match
      case ParamKind.Unknown(name) => code(name)
      case _                       => api.typeName
    val kind = typeName + (if api.multi then ", multi-value" else "")
    s"${code(api.wireName)}: $kind${parts.result().map("; " + _).mkString}."

  // The argument of `apply`

  /** For a required argument: its declaration and its entry in the initial parameters. An argument
    * that takes a title in any of several forms is of the type parameter `typeParameter` of
    * `apply`, with its evidence `{name}Form` in the `using` clause.
    */
  def argument(typeParameter: String): Option[ApplyArgument] =
    Option.when(isArgument) {
      val a = argumentIdent
      titleClass match
        case Some(c) =>
          val form = Naming.identifier(name + ScalaParam.EvidenceSuffix)
          val evidence = Some(s"$form: $c[$typeParameter]")
          if api.multi then
            ApplyArgument(
              s"$a: Seq[$typeParameter]",
              s"$wire -> ParamValue.Multi($a.map(v => ${titleWire(form, "v")}))",
              paramDoc,
              evidence
            )
          else
            ApplyArgument(
              s"$a: $typeParameter",
              s"$wire -> ParamValue.Single(${titleWire(form, a)})",
              paramDoc,
              evidence
            )
        case None =>
          if api.multi then
            ApplyArgument(
              s"$a: Seq[$valueType]",
              s"$wire -> ParamValue.Multi(${multi(a)})",
              paramDoc,
              None
            )
          else
            ApplyArgument(
              s"$a: $valueType",
              s"$wire -> ParamValue.Single(${single(a)})",
              paramDoc,
              None
            )
    }

  /** `@param {name} {text}`: the first block of the help's description, so that it stays one tag; a
    * list item is written as a paragraph, so the tag does not read `@param x - text`. The name is
    * the argument's without backticks, as scaladoc names it.
    */
  private def paramDoc: Option[String] =
    description.flatMap(_.blocks.headOption).map { block =>
      val paragraph = block match
        case DocBlock.Item(parts) => DocBlock.Paragraph(parts)
        case other                => other
      s"@param ${argumentIdent.stripPrefix("`").stripSuffix("`")} ${help(DocText(Vector(paragraph)))}"
    }

  // `meta`

  def meta: String =
    val flags = Vector(
      "required" -> api.required,
      "multi" -> api.multi,
      "deprecated" -> api.deprecated,
      "sensitive" -> api.sensitive,
      "templated" -> api.templated
    ).collect { case (flag, true) => s", $flag = true" }
    val strings = Vector(api.name, api.wireName, api.typeName).map(Naming.stringLiteral)
    val values = api.kind match
      case ParamKind.Enumeration(vs, _) if vs.nonEmpty =>
        Vector(s", values = Vector(${vs.map(v => Naming.stringLiteral(v.wire)).mkString(", ")})")
      case _ => Vector.empty
    val open = if enumeration.exists(_.open) then Vector(", open = true") else Vector.empty
    s"ParamMeta(${strings.mkString(", ")}${flags.mkString}${values.mkString}${open.mkString})"

  /** For an enumeration: its wire name with the wire values of all its generated cases, read from
    * the generated enum itself (`values` of a closed one, `known` of an open one).
    */
  def exampleEnum: Option[String] = enumeration.map { e =>
    val cases = if e.open then "known" else "values.toVector"
    s"${Naming.stringLiteral(api.wireName)} -> $cls.${e.typeName}.$cases.map(_.wire)"
  }

  // The example

  private def sampleValue: Option[String] = api.kind match
    case _ if isUser                 => Some(ScalaParam.userSample(api.userForms))
    case _ if api.titleForm.nonEmpty =>
      api.titleForm.map(f => s"${ScalaParam.titleSample(f)}(\"x\")")
    case ParamKind.Integer           => Some(api.idKind.fold("7L")(k => s"${k.modelName}(7)"))
    case ParamKind.Namespace         => Some(ScalaParam.SampleNamespace)
    case ParamKind.Limit             => Some("7")
    case ParamKind.Timestamp         => Some(ScalaParam.SampleInstant)
    case ParamKind.Enumeration(_, _) =>
      enumeration.flatMap(e => e.sampleCase.map(c => s"$cls.${e.typeName}.$c"))
    case _ => Some("\"x\"")

  /** The sample of a required argument. */
  def sampleArgument: Option[String] =
    Option.when(isArgument) {
      val one = sampleValue.getOrElse("\"x\"")
      if api.multi then s"Seq($one)" else one
    }

  /** Whether the example calls something deprecated for this parameter: its setter, or the case of
    * its enum that it passes.
    */
  def sampleDeprecated: Boolean =
    val passed = sampleCall.nonEmpty || sampleArgument.nonEmpty
    (sampleCall.nonEmpty && api.deprecated) || (passed && enumeration.exists(_.sampleDeprecated))

  /** One call of the main setter; none for an argument or an open enum without a case. */
  def sampleCall: Option[String] =
    if !hasSetters then None
    else
      val leading = variables.map(_ => "\"main\"")
      val rest: Option[Seq[String]] = api.kind match
        case ParamKind.Bool   => Some(Nil)
        case ParamKind.Upload =>
          Some(Seq("\"example.bin\"", "\"application/octet-stream\"", "Array[Byte](1)"))
        case _ => sampleValue.map(Seq(_))
      rest.map(r => s".$ident(${(leading ++ r).mkString(", ")})")

private[codegen] object ScalaParam:

  /** The `timestamp` value of an example; its file imports `java.time.Instant`. */
  val SampleInstant: String = "Instant.parse(\"2026-01-02T03:04:05Z\")"

  /** What [[SampleInstant]] sends as a `timestamp`. */
  val SampleInstantWire: String = "2026-01-02T03:04:05Z"

  /** The type of a case's field of a title parameter of `form`: the title itself in that form. */
  def titleFieldType(form: TitleForm): String = form match
    case TitleForm.Page          => "PageTitle"
    case TitleForm.FileTitle     => "FileTitle"
    case TitleForm.CategoryTitle => "CategoryTitle"
    case TitleForm.FileName      => "FileName"
    case TitleForm.CategoryName  => "CategoryName"
    case TitleForm.Text          => "TitleText"

  /** The type a sample of [[titleFieldType]] is built from. */
  def titleSampleType(form: TitleForm): String = form match
    case TitleForm.FileTitle     => "FileName"
    case TitleForm.CategoryTitle => "CategoryName"
    case other                   => titleFieldType(other)

  /** A value of [[titleFieldType]] for the examples, with its wire text. */
  def titleFieldSample(form: TitleForm): SampleValue = form match
    case TitleForm.FileTitle     => SampleValue("FileName(\"x\").title", "File:x")
    case TitleForm.CategoryTitle => SampleValue("CategoryName(\"x\").title", "Category:x")
    case other                   => SampleValue(s"${titleFieldType(other)}(\"x\")", "x")

  /** The example's value of a `user` field, as [[userSample]], with its wire text. */
  def userFieldSample(forms: Vector[UserForm]): SampleValue =
    val wire = sampleForm(forms) match
      case UserForm.Name      => "x"
      case UserForm.Ip        => "192.0.2.1"
      case UserForm.Temp      => "~2026-1"
      case UserForm.Interwiki => "imported>x"
      case UserForm.Cidr      => "192.0.2.0/24"
      case UserForm.Id        => "#7"
    SampleValue(userSample(forms), wire)

  /** The `namespace` value of an example; its file imports `NamespaceType`. */
  val SampleNamespace: String = "Namespace.Main"

  /** The type a namespace setter takes, qualified (the generator depends on no project of the
    * build, so it names the type as text).
    */
  val NamespaceType: String = "ua.org.wikimedia.mediawiki4s.title.Namespace"

  /** The type of an account's name, qualified. */
  val UserNameType: String = "ua.org.wikimedia.mediawiki4s.user.UserName"

  /** The sum of what a `user` parameter names, qualified. */
  val UserTargetType: String = "ua.org.wikimedia.mediawiki4s.user.UserTarget"

  /** The type a `user` setter takes for `forms` (none empty): `UserName | UserTarget` for all six,
    * else the union of their cases in `UserForm`'s order, `UserTarget.Actor` in place of the four
    * actor forms and a bare `UserName` before `UserTarget.Name`.
    */
  def userUnion(forms: Vector[UserForm]): String =
    val allowed = forms.toSet
    if allowed == UserForm.values.toSet then "UserName | UserTarget"
    else
      val actor = UserForm.Actor.subsetOf(allowed)
      val cases = UserForm.values.toVector
        .filter(allowed)
        .filterNot(f => actor && UserForm.Actor(f))
        .map(f => s"UserTarget.${f.targetCase}")
      val named = Option.when(allowed(UserForm.Name))("UserName").toVector
      (named ++ Option.when(actor)("UserTarget.Actor") ++ cases).mkString(" | ")

  /** The form the example of a `user` parameter passes: a name, else its first form. */
  private def sampleForm(forms: Vector[UserForm]): UserForm =
    if forms.contains(UserForm.Name) then UserForm.Name else forms.head

  /** The qualified names of the types the example of a `user` parameter passes. */
  def userSampleImports(forms: Vector[UserForm]): Vector[String] = sampleForm(forms) match
    case UserForm.Name => Vector(UserNameType)
    case UserForm.Temp => Vector(UserNameType, UserTargetType)
    case UserForm.Id   => Vector(idType(IdKind.User), UserTargetType)
    case _             => Vector(UserTargetType)

  /** The example's value of a `user` parameter: a name, else a sample of its first form. */
  def userSample(forms: Vector[UserForm]): String =
    sampleForm(forms) match
      case UserForm.Name      => "UserName(\"x\")"
      case UserForm.Ip        => "UserTarget.Ip(\"192.0.2.1\")"
      case UserForm.Temp      => "UserTarget.Temp(UserName(\"~2026-1\"))"
      case UserForm.Interwiki => "UserTarget.Interwiki(\"imported>x\")"
      case UserForm.Cidr      => "UserTarget.Range(\"192.0.2.0/24\")"
      case UserForm.Id        => "UserTarget.Id(UserId(7))"

  /** The type parameter of a setter that takes a title in any of several forms. */
  val TitleTypeParameter: String = "A"

  /** What the name of an argument of `apply` takes to name its title form's evidence. */
  val EvidenceSuffix: String = "Form"

  /** The package of the shared model's titles. */
  val TitlePackage: String = "ua.org.wikimedia.mediawiki4s.title"

  /** The qualified name of a type of the titles' package. */
  def titleType(name: String): String = s"$TitlePackage.$name"

  /** The type the example of a title parameter passes: a `PageTitle` for any page, the name for a
    * file or a category, a `TitleText` for a title's text.
    */
  def titleSample(form: TitleForm): String = form match
    case TitleForm.Page                                   => "PageTitle"
    case TitleForm.FileTitle | TitleForm.FileName         => "FileName"
    case TitleForm.CategoryTitle | TitleForm.CategoryName => "CategoryName"
    case TitleForm.Text                                   => "TitleText"

  /** The package of the shared model's ids. */
  val IdPackage: String = "ua.org.wikimedia.mediawiki4s.id"

  /** The qualified name of the type of an id. */
  def idType(kind: IdKind): String = s"$IdPackage.${kind.modelName}"

  /** Names the bodies of setters and of `apply` use: a template variable may not take one. */
  def bodyNames(cls: String): Set[String] = Set(
    "value",
    "values",
    "on",
    "n",
    "at",
    "fileName",
    "contentType",
    "bytes",
    "withParam",
    "without",
    "underlying",
    "fileParts",
    "ParamValue",
    "ParamsSupport",
    "FilePart",
    "UserTarget",
    "form",
    "v",
    TitleTypeParameter,
    cls
  )
