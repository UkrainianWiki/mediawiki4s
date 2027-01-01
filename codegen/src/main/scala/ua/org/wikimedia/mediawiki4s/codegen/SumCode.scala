package ua.org.wikimedia.mediawiki4s.codegen

import ScalaText.{code, define}

/** A case's sample in an example: its expression and the members it sends, each with the
  * `ParamValue` expression the class must hold for it.
  */
private[codegen] final case class CaseSample(code: String, sends: Vector[(String, String)])

/** The Scala of one group's sum in the generated class `cls`, whose parameters are `params`.
  *
  *   - An `only` sum is an argument of `apply`, unless every member is deprecated: then it is a
  *     deprecated setter, so that no caller must pass something deprecated to build the class.
  *   - Any other sum is one setter: it takes every member out, then sends what its case sends, so a
  *     second call replaces the first.
  *   - An own sum is an enum of the companion, named by [[ScalaSum.typeName]]; a case without
  *     fields (only fixed members and flags) is a simple case.
  *   - What each case sends is a private function of the companion, `{setter}Pairs`, which the
  *     setter and `apply` call; a shared sum nested in a case has one of its own,
  *     `{setter}{Case}Pairs`.
  */
private[codegen] final class SumCode(val sum: ScalaSum, cls: String, params: Vector[ScalaParam]):

  private val byName = params.map(p => p.api.name -> p).toMap

  private def of(p: ApiParam): ScalaParam = byName(p.name)

  private def fail(message: String) =
    GenerationError(s"${Shown(sum.module)}: the sum ${sum.setter}: $message")

  sum.members.find(_.templated).foreach { p =>
    throw fail(s"the member ${Naming.stringLiteral(p.name)} is templated")
  }

  /** Whether the sum is an argument of `apply`. */
  val isArgument: Boolean = sum.check == GroupCheck.Only && !sum.deprecated

  /** The name of the setter or the argument, before backticks. */
  val name: String = sum.setter

  private val ident = Renderer.guarded(sum.module, s"the sum $name")(Naming.identifier(name))
  private val argumentIdent =
    Renderer.guarded(sum.module, s"the sum $name")(Naming.argument(name))
  private val pairs = name + "Pairs"

  /** The type the setter or argument takes, as the class and `apply` write it: a compare side
    * without one of `Compare.Side`'s cases (the `from` side, which has no relative revision) takes
    * the union of those it has.
    */
  val typeText: String = sum.sum match
    case SumType.Own => s"$cls.${sum.typeName}"
    case SumType.Shared(SharedSum.CompareSide) if sum.cases.size < SumCode.CompareSideCases =>
      sum.cases.map(c => s"${SumCode.written(SharedSum.CompareSide)}.${c.name}").mkString(" | ")
    case SumType.Shared(shared) => SumCode.sharedType(shared, sum.members)

  /** The shared sums nested in the cases of an own sum, each with the name of its function. */
  private val nested: Vector[(String, ScalaSend.Nested)] = sum.cases.flatMap { c =>
    c.sends.collect { case n: ScalaSend.Nested => s"$name${c.name}Pairs" -> n }
  }

  /** The names this sum gives to members of the companion. */
  def companionNames: Vector[String] =
    Option.when(sum.sum == SumType.Own)(sum.typeName).toVector ++ Vector(pairs) ++
      nested.map((helper, _) => helper)

  /** The names of the shared types the file imports for this sum, which no member of the companion
    * may shadow.
    */
  def importedNames: Vector[String] = shareds.map(SumCode.head)

  private def shareds: Vector[SharedSum] = (sum.sum match
    case SumType.Shared(shared) => Vector(shared)
    case SumType.Own            => Vector.empty
  ) ++ nested.map((_, n) => n.sum)

  /** The qualified names the class's file imports for this sum. */
  def imports: Vector[String] =
    (sum.sum match
      case SumType.Shared(shared) => SumCode.sharedImports(shared, sum.members)
      case SumType.Own            =>
        sum.cases.flatMap(_.sends).flatMap {
          case ScalaSend.Field(p, _, _, kind) => kind.fold(of(p).fieldImports)(SumCode.kindImports)
          case ScalaSend.Nested(shared, ps)   => SumCode.sharedImports(shared, ps)
          case _                              => Vector.empty
        }
    ) ++ sum.cases.flatMap(_.sends).collect {
      case ScalaSend.Field(p, _, _, None) if p.userForms.nonEmpty => ScalaParam.UserTargetType
    }

  /** Whether the file must import `java.time.Instant` for this sum. */
  def usesInstant: Boolean = sum.cases.flatMap(_.sends).exists {
    case ScalaSend.Field(p, _, _, kind) =>
      kind.fold(of(p).fieldUsesInstant)(_.typeName == SumCode.InstantKind)
    case _ => false
  }

  private def members: String = sum.members.map(m => code(m.wireName)).mkString(", ")

  private def uncasedText: Option[String] = Option.when(sum.uncased.nonEmpty) {
    val names = sum.uncased.map(m => code(m.wireName)).mkString(", ")
    s"$names, with no case, can be set by `param`."
  }

  /** Each member's help, as its own setter had it: its description, its type line, its notes. */
  private def memberHelp: Vector[String] = sum.members.map(of(_).describe)

  /** The setter of a sum that is no argument. */
  def setter(rebuild: String => String): String =
    val head = (Vector(
      s"Sets $members: the case given sends its own, and the others are taken out."
    ) ++ uncasedText).mkString(" ")
    val doc = (head +: memberHelp).mkString("\n\n")
    val wires = sum.members.map(m => Naming.stringLiteral(m.wireName)).mkString(", ")
    (Vector(ScalaText.doc("  ", doc)) ++
      Option.when(sum.deprecated)(s"  ${ScalaText.Deprecated}") :+
      define(
        "  ",
        s"def $ident(value: $typeText): $cls",
        rebuild(s"ParamsSupport.dropAll(underlying, Vector($wires)) ++ $cls.$pairs(value)")
      )).mkString("\n")

  /** The argument of `apply` of an `only` sum. */
  def argument: ApplyArgument =
    val doc = (Vector(s"sets $members: the case given sends its own.") ++ uncasedText).mkString(" ")
    ApplyArgument(
      s"$argumentIdent: $typeText",
      s"$pairs($argumentIdent)",
      Some(s"@param ${argumentIdent.stripPrefix("`").stripSuffix("`")} $doc"),
      None,
      spread = true,
      help = memberHelp
    )

  /** The own enum and the private functions of the companion. */
  def companion: Vector[String] =
    val own = Option.when(sum.sum == SumType.Own)(enumDefinition).toVector
    val main = function(
      pairs,
      typeText,
      sum.sum match
        case SumType.Own            => sum.cases.map(ownCase)
        case SumType.Shared(shared) => sum.cases.map(sharedCase(shared, _))
    )
    val inner = nested.map { (helper, n) =>
      function(
        helper,
        SumCode.sharedType(n.sum, n.params),
        Sums.sharedCases(n.sum, n.params, fail).map(sharedCase(n.sum, _))
      )
    }
    own ++ Vector(main) ++ inner

  private def function(helper: String, valueType: String, cases: Vector[String]): String =
    s"  /** The parameters each case of `$valueType` sends. */\n" +
      s"  private def $helper(value: $valueType): Vector[(String, ParamValue)] = value match\n" +
      cases.map("    " + _).mkString("\n")

  /** A field of a case: its name and its type. */
  private def fields(c: ScalaCase): Vector[(String, String)] =
    val all = c.sends.collect {
      case ScalaSend.Field(p, field, optional, kind) =>
        val one = kind.fold(of(p).fieldType)(_.typeName)
        val many = if p.multi then s"Seq[$one]" else one
        field -> (if optional then s"Option[$many]" else many)
      case ScalaSend.Nested(shared, ps) =>
        SumCode.nestedField(shared) -> SumCode.sharedType(shared, ps)
    }
    all
      .groupBy((field, _) => field)
      .collectFirst { case (field, twice) if twice.size > 1 => field }
      .foreach(field => throw fail(s"the case ${c.name} has two fields named $field"))
    all

  private def enumDefinition: String =
    val head = s"  /** What ${code(name)} takes: each case sends its parameters. */\n" +
      s"  enum ${sum.typeName}:"
    val cases = sum.cases.map { c =>
      // A nested sum sends one of its members, and an optional field its member only if given.
      val sent = c.sends
        .map {
          case ScalaSend.Nested(_, ps) =>
            ps.map(m => code(m.wireName)).mkString("one of ", ", ", "")
          case ScalaSend.Field(p, _, true, _) => s"${code(p.wireName)} if given"
          case send                           => send.sent.map(m => code(m.wireName)).mkString(", ")
        }
        .mkString(", ")
      val fs = fields(c)
      val declaration =
        if fs.isEmpty then c.name
        else fs.map((f, t) => s"${Naming.identifier(f)}: $t").mkString(s"${c.name}(", ", ", ")")
      val note = c.note.fold("")(n => s" $n")
      s"    /** Sends $sent.$note */\n    case $declaration"
    }
    (head +: cases).mkString("\n")

  private def ownCase(c: ScalaCase): String =
    val enumName = sum.typeName
    val pattern =
      if fields(c).isEmpty then s"case $enumName.${c.name}" else s"case c: $enumName.${c.name}"
    def access(field: String) = s"c.${Naming.identifier(field)}"
    val pieces = c.sends.map {
      case ScalaSend.Nested(shared, _) =>
        val helper = s"$name${c.name}Pairs"
        SumCode.Piece.Spread(s"$helper(${access(SumCode.nestedField(shared))})")
      case send => piece(send, access, seq = true)
    }
    s"$pattern => ${SumCode.join(pieces)}"

  private def sharedCase(shared: SharedSum, c: ScalaCase): String =
    val binders = c.sends.collect { case f: ScalaSend.Field => f.field }
    val pattern =
      if binders.isEmpty then s"case ${SumCode.written(shared)}.${c.name}"
      else s"case ${SumCode.written(shared)}.${c.name}(${binders.mkString(", ")})"
    val seq = SumCode.holdsSeqs(shared)
    s"$pattern => ${SumCode.join(c.sends.map(piece(_, identity, seq)))}"

  /** What one send of a case contributes: a pair, an optional pair or several. `seq` is whether a
    * field of a multi-value member holds a `Seq` (an own case's) or one value (a shared case's).
    */
  private def piece(send: ScalaSend, access: String => String, seq: Boolean): SumCode.Piece =
    send match
      case ScalaSend.Field(p, field, optional, kind) =>
        val wire = Naming.stringLiteral(p.wireName)
        def one(v: String) = kind.fold(of(p).fieldWire(v))(SumCode.kindWire(_, v))
        def value(x: String) =
          if p.multi && seq then s"ParamValue.Multi($x.map(v => ${one("v")}))"
          else if p.multi then s"ParamValue.Multi(Seq(${one(x)}))"
          else s"ParamValue.Single(${one(x)})"
        if optional then
          SumCode.Piece.Optional(s"${access(field)}.map(x => $wire -> ${value("x")})")
        else SumCode.Piece.Pair(s"$wire -> ${value(access(field))}")
      case ScalaSend.Fixed(p, fixed) =>
        SumCode.Piece.Pair(s"${Naming.stringLiteral(p.wireName)} -> ${SumCode.literal(p, fixed)}")
      case ScalaSend.Flag(p) =>
        SumCode.Piece.Pair(s"${Naming.stringLiteral(p.wireName)} -> ParamValue.Flag")
      case ScalaSend.Nested(_, _) => throw fail("a shared sum nested in a shared sum")

  // The examples

  /** The samples of the sum: one for each case, and for a case that holds a shared sum one for each
    * of that sum's cases, so that the examples send every member.
    */
  private lazy val samples: Vector[CaseSample] = sum.sum match
    case SumType.Own            => sum.cases.flatMap(ownSamples)
    case SumType.Shared(shared) => sum.cases.map(sharedSample(shared, _))

  /** The `i`th sample. */
  def sample(i: Int): CaseSample = samples(i)

  /** The number of samples. */
  def caseCount: Int = samples.size

  /** The qualified names the samples are written with. */
  def sampleImports: Vector[String] =
    shareds.map(SumCode.importOf) ++ sum.cases.flatMap(_.sends).flatMap(sendSampleImports)

  /** The qualified names the sample of one send is written with; a nested sum's are those of its
    * cases' fields.
    */
  private def sendSampleImports(send: ScalaSend): Vector[String] = send match
    case ScalaSend.Field(p, _, _, kind) => kind.fold(of(p).fieldSampleImports)(SumCode.kindImports)
    case ScalaSend.Nested(shared, ps)   =>
      for
        c <- Sums.sharedCases(shared, ps, fail)
        inner <- c.sends
        name <- sendSampleImports(inner)
      yield name
    case _ => Vector.empty

  /** Whether calling the sum in an example calls something deprecated. */
  def sampleDeprecated: Boolean = !isArgument && sum.deprecated

  private def fieldSample(p: ApiParam, kind: Option[FieldKind]): SampleValue =
    kind.fold(of(p).fieldSample)(SumCode.kindSample)

  /** What the class holds for `p` when a sample sends `wire`: one value, or a multi-value member's
    * only one.
    */
  private def sent(p: ApiParam, wire: String): String = SumCode.literal(p, wire)

  /** The samples of an own case: one, or one for each case of the largest shared sum it holds. */
  private def ownSamples(c: ScalaCase): Vector[CaseSample] =
    val nestedCases = c.sends.collect { case ScalaSend.Nested(shared, ps) =>
      Sums.sharedCases(shared, ps, fail).size
    }
    (0 until nestedCases.maxOption.getOrElse(1)).toVector.map(ownSample(c, _))

  /** The sample of an own case whose nested sums take their `nestedCase`th case, or their last when
    * they have fewer.
    */
  private def ownSample(c: ScalaCase, nestedCase: Int): CaseSample =
    val parts = c.sends.map {
      case ScalaSend.Field(p, _, optional, kind) =>
        val one = fieldSample(p, kind)
        val many = if p.multi then s"Seq(${one.code})" else one.code
        Some(if optional then s"Some($many)" else many) ->
          Vector(p.wireName -> sent(p, one.wire))
      case ScalaSend.Nested(shared, ps) =>
        val cases = Sums.sharedCases(shared, ps, fail)
        val inner = sharedSample(shared, cases(nestedCase.min(cases.size - 1)))
        Some(inner.code) -> inner.sends
      case ScalaSend.Fixed(p, fixed) => None -> Vector(p.wireName -> SumCode.literal(p, fixed))
      case ScalaSend.Flag(p)         => None -> Vector(p.wireName -> "ParamValue.Flag")
    }
    val arguments = parts.flatMap((argument, _) => argument)
    val head = s"$cls.${sum.typeName}.${c.name}"
    CaseSample(
      if arguments.isEmpty then head else arguments.mkString(s"$head(", ", ", ")"),
      parts.flatMap((_, sends) => sends)
    )

  private def sharedSample(shared: SharedSum, c: ScalaCase): CaseSample =
    val parts = c.sends.map {
      case ScalaSend.Field(p, _, _, _) if shared == SharedSum.CompareSide && c.name == "Relative" =>
        Some(SumCode.RelativeSample) -> Vector(p.wireName -> sent(p, SumCode.RelativeWire))
      case ScalaSend.Field(p, _, _, kind) =>
        val one = fieldSample(p, kind)
        val code = if p.multi && SumCode.holdsSeqs(shared) then s"Seq(${one.code})" else one.code
        Some(code) -> Vector(p.wireName -> sent(p, one.wire))
      case ScalaSend.Fixed(p, fixed) => None -> Vector(p.wireName -> SumCode.literal(p, fixed))
      case ScalaSend.Flag(p)         => None -> Vector(p.wireName -> "ParamValue.Flag")
      case ScalaSend.Nested(_, _)    => throw fail("a shared sum nested in a shared sum")
    }
    val arguments = parts.flatMap((argument, _) => argument)
    val head = s"${SumCode.written(shared)}.${c.name}"
    CaseSample(
      if arguments.isEmpty then head else arguments.mkString(s"$head(", ", ", ")"),
      parts.flatMap((_, sends) => sends)
    )

  /** The call of the setter with the `i`th case, for an example. */
  def sampleCall(i: Int): String = s".$ident(${sample(i).code})"

private[codegen] object SumCode:

  /** The kind of a field that is an `Instant`. */
  val InstantKind: String = "Instant"

  /** The sample of `Compare.Relative`, and its wire. */
  val RelativeSample: String = "Compare.Relative.Prev"
  val RelativeWire: String = "prev"

  /** The encoding of an instant as MediaWiki names an archived revision or an old file. */
  private val ArchiveEncoding = "yyyyMMddHHmmss"

  /** What a case's send contributes to its pairs. */
  enum Piece:
    case Pair(expression: String)
    case Optional(expression: String)
    case Spread(expression: String)

  /** The pairs of a case: runs of pairs in a `Vector`, joined with `++` to the others. */
  def join(pieces: Vector[Piece]): String =
    if pieces.isEmpty then "Vector.empty"
    else
      // Each piece that is not a pair ends a run of pairs; the runs keep the pieces' order.
      val parts = Vector.newBuilder[String]
      val run = Vector.newBuilder[String]
      def endRun(): Unit =
        val pairs = run.result()
        if pairs.nonEmpty then parts += pairs.mkString("Vector(", ", ", ")")
        run.clear()
      pieces.foreach {
        case Piece.Pair(e)     => run += e
        case Piece.Optional(e) => endRun(); parts += s"$e.toVector"
        case Piece.Spread(e)   => endRun(); parts += e
      }
      endRun()
      parts.result().mkString(" ++ ")

  /** The `ParamValue` of a fixed value of `p`. */
  def literal(p: ApiParam, value: String): String =
    if p.multi then s"ParamValue.Multi(Seq(${Naming.stringLiteral(value)}))"
    else s"ParamValue.Single(${Naming.stringLiteral(value)})"

  /** The name a shared type is imported by. */
  def head(shared: SharedSum): String = shared match
    case SharedSum.CompareSide => "Compare"
    case other                 => other.simpleName

  /** The shared type as the code writes it. */
  def written(shared: SharedSum): String = shared match
    case SharedSum.CompareSide => "Compare.Side"
    case other                 => other.simpleName

  /** The cases of `Compare.Side`: `Title`, `Id`, `Rev` and `Relative`. */
  val CompareSideCases: Int = 4

  /** The qualified name the file imports for a shared sum. */
  def importOf(shared: SharedSum): String = shared match
    case SharedSum.CompareSide => "ua.org.wikimedia.mediawiki4s.modules.Compare"
    case other                 => other.typeName

  /** The field a shared sum nested in an own case is held in. */
  def nestedField(shared: SharedSum): String = shared match
    case SharedSum.PageRef       => "page"
    case SharedSum.DiffTo        => "diff"
    case SharedSum.CompareSide   => "side"
    case SharedSum.UserFilter    => "users"
    case SharedSum.PageSelection => "pages"

  /** Whether a case of `shared` holds a `Seq` for a multi-value member, as `PageSelection`'s do,
    * rather than one value.
    */
  def holdsSeqs(shared: SharedSum): Boolean = shared == SharedSum.PageSelection

  /** A shared sum's type over `members`: a `PageRef` of the form of its title member, a
    * `UserFilter` of its members' union.
    */
  def sharedType(shared: SharedSum, members: Vector[ApiParam]): String = shared match
    case SharedSum.PageRef    => s"PageRef[${titleOf(members)}]"
    case SharedSum.UserFilter => s"UserFilter[${ScalaParam.userUnion(usersOf(members))}]"
    case other                => written(other)

  def sharedImports(shared: SharedSum, members: Vector[ApiParam]): Vector[String] =
    shared match
      case SharedSum.PageRef =>
        Vector(importOf(shared), ScalaParam.titleType(titleOf(members)))
      case SharedSum.UserFilter =>
        Vector(importOf(shared), ScalaParam.UserTargetType) ++
          Option.when(usersOf(members).contains(UserForm.Name))(ScalaParam.UserNameType)
      case other => Vector(importOf(other))

  /** The users the members of a `UserFilter` take, which [[Sums.sharedCases]] found equal. */
  private def usersOf(members: Vector[ApiParam]): Vector[UserForm] =
    members.headOption.fold(Vector.empty)(_.userForms)

  private def titleOf(members: Vector[ApiParam]): String =
    members.flatMap(_.titleForm).headOption.fold("PageTitle")(ScalaParam.titleFieldType)

  /** The wire text of a value `x` of a field of its own kind. */
  def kindWire(kind: FieldKind, x: String): String = kind match
    case FieldKind(InstantKind, Some(ArchiveEncoding)) => s"ParamsSupport.archiveTimestamp($x)"
    case FieldKind(InstantKind, _)                     => s"ParamsSupport.instant($x)"
    case _                                             => s"$x.value.toString"

  def kindImports(kind: FieldKind): Vector[String] =
    if kind.typeName == InstantKind then Vector.empty
    else Vector(s"${ScalaParam.IdPackage}.${kind.typeName}")

  def kindSample(kind: FieldKind): SampleValue = kind match
    case FieldKind(InstantKind, Some(ArchiveEncoding)) =>
      SampleValue(ScalaParam.SampleInstant, "20260102030405")
    case FieldKind(InstantKind, _) =>
      SampleValue(ScalaParam.SampleInstant, ScalaParam.SampleInstantWire)
    case FieldKind(typeName, _) => SampleValue(s"$typeName(7)", "7")
