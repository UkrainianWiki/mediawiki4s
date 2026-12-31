package ua.org.wikimedia.mediawiki4s.codegen

/** A group's sum, resolved over its module: one setter (or `apply` argument, for an `only` group)
  * that takes a case and sends exactly that case's parameters.
  *
  * @param check
  *   `only` when it covers a recorded `only` group, else `max`; an `alone` group's own check
  * @param alone
  *   whether the group is no probe's (`alone` in the table): its members are sent together or taken
  *   by the server's own order, so it only defines the cases
  * @param members
  *   the group's parameters, in the table's order
  * @param uncased
  *   the members no case sends, reached through `.param`
  * @param covers
  *   the recorded groups (and `php` lines) it covers, `least` sets never among them
  * @param deprecated
  *   whether every member is deprecated
  */
final case class ScalaSum(
    module: String,
    setter: String,
    check: GroupCheck,
    alone: Boolean,
    sum: SumType,
    members: Vector[ApiParam],
    uncased: Vector[ApiParam],
    cases: Vector[ScalaCase],
    covers: Vector[RecordedGroup],
    deprecated: Boolean
):

  /** The sum's type: its own enum's name in the companion (the setter's, capitalised), or the
    * shared sum's own name.
    */
  def typeName: String = sum match
    case SumType.Own          => ScalaSum.ownName(setter)
    case SumType.Shared(sums) => sums.simpleName

object ScalaSum:

  /** The name of an own sum's enum: its setter's, capitalised. */
  def ownName(setter: String): String = setter.capitalize

/** A case of a sum, what it sends, and the note of its table line, if any. */
final case class ScalaCase(name: String, sends: Vector[ScalaSend], note: Option[String])

/** What a case sends for a member: a field (`field` is its name in the case), a fixed value, a
  * flag, or a field of a shared sum over several members.
  */
enum ScalaSend:
  case Field(param: ApiParam, field: String, optional: Boolean, kind: Option[FieldKind])
  case Fixed(param: ApiParam, value: String)
  case Flag(param: ApiParam)
  case Nested(sum: SharedSum, params: Vector[ApiParam])

  /** The parameters the send takes its values for. */
  def sent: Vector[ApiParam] = this match
    case Field(param, _, _, _) => Vector(param)
    case Fixed(param, _)       => Vector(param)
    case Flag(param)           => Vector(param)
    case Nested(_, params)     => params

/** Resolves the lines of `sum-params.tsv` of a module over its parameters and its recorded groups.
  * What does not fit is a `GenerationError` naming the module and the table's line.
  */
object Sums:

  /** The words of `Compare.Relative`, which `torelative` must have. */
  private val RelativeWords = Set("cur", "next", "prev")

  /** The words of `DiffTo` other than an id, with their cases. */
  private val DiffWords = Vector("Prev" -> "prev", "Next" -> "next", "Cur" -> "cur")

  /** The members of a `UserFilter`: the users kept, and those left out. */
  private val UserMember = "user"
  private val ExceptMember = "excludeuser"

  /** The plain `string` type a member with a kind of its own must have. */
  private val PlainString = ParamKind.Text("string")

  /** The forms of a title a `PageRef` or a compare side takes. */
  private val TitleForms = Set(TitleForm.Page, TitleForm.FileTitle, TitleForm.CategoryTitle)

  /** The groups the table's `php` lines give `model`, the probe could not find, in the table's
    * order; their members are sorted, as a recorded group's are.
    */
  def php(model: ApiModule, table: SumParams): Vector[RecordedGroup] =
    table.lines.collect {
      case l: SumLine.Php if l.module == model.path =>
        RecordedGroup(l.check, l.members.sorted, l.trigger)
    }

  /** The sums of `model`, in the table's order of their group lines. */
  def resolve(model: ApiModule, table: SumParams): Vector[ScalaSum] =
    val lines = table.lines.filter(_.module == model.path)
    val byName = model.allParameters.map(p => p.name -> p).toMap
    def error(number: Int, message: String) =
      GenerationError(s"${Shown(model.path)}: sum-params.tsv line $number: $message")
    val php = lines.collect { case l: SumLine.Php =>
      l.members.filterNot(byName.contains).foreach { n =>
        throw error(l.number, s"no parameter ${Naming.stringLiteral(n)}")
      }
      RecordedGroup(l.check, l.members.sorted, l.trigger)
    }
    val recorded =
      (model.groups.toVector.flatMap(_.groups) ++ php).filterNot(_.check == GroupCheck.Least)
    val cases = lines.collect { case c: SumLine.Case => c }
    val groups = lines.collect { case g: SumLine.Group => g }
    cases.find(c => !groups.exists(_.setter == c.setter)).foreach { c =>
      throw error(c.number, s"a case of the setter ${c.setter}, which no group line has")
    }
    val sums = groups.map { g =>
      Resolver(model, byName, g, error(g.number, _))
        .sum(recorded, cases.filter(_.setter == g.setter))
    }
    val owners = groups.zip(sums).flatMap { (line, sum) =>
      sum.members.map(m => Owner(m.name, sum.setter, line.number))
    }
    owners.zipWithIndex
      .collectFirst {
        case (second, index) if owners.take(index).exists(_.param == second.param) => second
      }
      .foreach { second =>
        val first = owners.find(_.param == second.param).getOrElse(second)
        throw error(
          second.number,
          s"the parameter ${Naming.stringLiteral(second.param)} is in the sum ${second.setter} " +
            s"and in the sum ${first.setter}"
        )
      }
    sums

  /** A member of a sum, with the group line that made it. */
  private final case class Owner(param: String, setter: String, number: Int)

  /** The resolution of one group line. */
  private final class Resolver(
      model: ApiModule,
      byName: Map[String, ApiParam],
      line: SumLine.Group,
      error: String => GenerationError
  ):
    private val members = line.members.map { n =>
      byName.getOrElse(n, throw error(s"no parameter ${Naming.stringLiteral(n)}"))
    }
    private val names = line.members.toSet

    private def caseError(number: Int, message: String) =
      GenerationError(s"${Shown(model.path)}: sum-params.tsv line $number: $message")

    def sum(recorded: Vector[RecordedGroup], caseLines: Vector[SumLine.Case]): ScalaSum =
      val covers =
        recorded.filter(r => r.members.forall(names) && r.trigger.forall(names))
      if line.alone.isEmpty && covers.isEmpty then
        throw error(
          s"no recorded group, php line or alone check has only members of ${line.members.mkString(",")}"
        )
      val check = line.alone.getOrElse(
        if covers.exists(_.check == GroupCheck.Only) then GroupCheck.Only else GroupCheck.Max
      )
      val cases = line.sum match
        case SumType.Own =>
          if caseLines.isEmpty then throw error(s"the own sum ${line.setter} has no case line")
          val own = caseLines.map(c => caseOf(c))
          refuseShadows(own, caseLines)
          own.zip(caseLines).foreach((c, l) => refuseBreaches(c, covers, caseError(l.number, _)))
          own
        case SumType.Shared(shared) =>
          caseLines.headOption.foreach { c =>
            throw caseError(c.number, s"the cases of the shared sum $shared come from its members")
          }
          val made = sharedCases(shared, members, error)
          made.foreach(refuseBreaches(_, covers, error))
          made
      val sent = cases.flatMap(_.sends).flatMap(_.sent).map(_.name).toSet
      ScalaSum(
        module = model.path,
        setter = line.setter,
        check = check,
        alone = line.alone.isDefined,
        sum = line.sum,
        members = members,
        uncased = members.filterNot(m => sent(m.name)),
        cases = cases,
        covers = covers,
        deprecated = members.forall(_.deprecated)
      )

    /** Refuses `c` when one of the sets of members it may send breaks a group the sum covers: more
      * than one member of a `max` or `only` group, none of an `only` group, or a `conflict`'s
      * trigger with one of its members. MediaWiki would refuse such a request.
      */
    private def refuseBreaches(
        c: ScalaCase,
        covers: Vector[RecordedGroup],
        fail: String => GenerationError
    ): Unit =
      for
        sent <- sentSets(c, error)
        group <- covers
      do
        val inGroup = group.members.filter(sent)
        val shown = group.members.mkString(",")
        val trigger = group.trigger.filter(sent)
        group.check match
          case GroupCheck.Only if inGroup.isEmpty =>
            throw fail(s"the case ${c.name} may send none of the only group $shown")
          case GroupCheck.Only | GroupCheck.Max if inGroup.size > 1 =>
            throw fail(
              s"the case ${c.name} may send ${inGroup.mkString(",")} together, which the " +
                s"${group.check.wire} group $shown refuses"
            )
          case GroupCheck.Conflict if trigger.nonEmpty && inGroup.nonEmpty =>
            throw fail(
              s"the case ${c.name} may send ${trigger.mkString} with ${inGroup.mkString(",")}, " +
                s"which the conflict group $shown refuses"
            )
          case _ => ()

    private def member(number: Int, wire: String): ApiParam =
      if !names(wire) then
        throw caseError(number, s"${Naming.stringLiteral(wire)} is not a member of the group")
      byName(wire)

    private def caseOf(c: SumLine.Case): ScalaCase =
      def bad(message: String) = caseError(c.number, message)
      ScalaCase(
        c.name,
        c.sends.map {
          case CaseMember.Field(wire, optional, kind) =>
            val p = member(c.number, wire)
            kind.foreach { k =>
              if p.kind != PlainString || p.idKind.isDefined || p.titleForm.isDefined then
                throw bad(
                  s"the kind ${k.typeName} on ${Naming.stringLiteral(wire)}, which is not a plain " +
                    "string (or id-params.tsv or title-params.tsv names it)"
                )
            }
            ScalaSend.Field(p, Naming.method(p.name, Vector.empty).name, optional, kind)
          case CaseMember.Fixed(wire, value) =>
            val p = member(c.number, wire)
            p.kind match
              case ParamKind.Enumeration(values, _) if !values.exists(_.wire == value) =>
                throw bad(s"the value $value is not one of ${Naming.stringLiteral(wire)}'s")
              case ParamKind.Enumeration(_, _) | ParamKind.Text(_) => ScalaSend.Fixed(p, value)
              case _                                               =>
                throw bad(s"a fixed value on ${Naming.stringLiteral(wire)}, a ${p.typeName}")
          case CaseMember.Flag(wire) =>
            val p = member(c.number, wire)
            if p.kind != ParamKind.Bool then
              throw bad(s"a flag on ${Naming.stringLiteral(wire)}, which is not a boolean")
            ScalaSend.Flag(p)
          case CaseMember.Nested(shared, wires) =>
            val ps = wires.map(member(c.number, _))
            if sharedCases(shared, ps, bad).isEmpty then
              throw bad(s"the nested $shared over ${wires.mkString(",")} has no case")
            ScalaSend.Nested(shared, ps)
        },
        c.note
      )

    /** A case named like a type a field of the enum uses, or like the enum, shadows it. */
    private def refuseShadows(cases: Vector[ScalaCase], caseLines: Vector[SumLine.Case]): Unit =
      val used = cases.flatMap(_.sends).flatMap(typeNames).toSet
      val enumName = ScalaSum.ownName(line.setter)
      cases.zip(caseLines).foreach { (c, l) =>
        if c.name == enumName then
          throw caseError(l.number, s"the case ${c.name} has the name of its enum")
        if used(c.name) then
          throw caseError(l.number, s"the case ${c.name} shadows the type ${c.name} a field uses")
      }

  /** The cases of a shared sum over `params`, by their kinds. */
  /** Every set of parameter names `c` may send: each choice of its optional fields, and of the
    * cases of a shared sum it holds.
    */
  private[codegen] def sentSets(
      c: ScalaCase,
      error: String => GenerationError
  ): Vector[Set[String]] =
    c.sends.foldLeft(Vector(Set.empty[String])) { (sets, send) =>
      val choices = send match
        case ScalaSend.Field(p, _, true, _)   => Vector(Set.empty[String], Set(p.name))
        case ScalaSend.Nested(shared, nested) =>
          sharedCases(shared, nested, error).flatMap(sentSets(_, error))
        case other => Vector(other.sent.map(_.name).toSet)
      for
        set <- sets
        choice <- choices
      yield set ++ choice
    }

  private[codegen] def sharedCases(
      shared: SharedSum,
      params: Vector[ApiParam],
      error: String => GenerationError
  ): Vector[ScalaCase] =
    def titled = params.filter(_.titleForm.isDefined)
    def withId(kind: IdKind) = params.filter(_.idKind.contains(kind))
    def one(found: Vector[ApiParam], what: String): Option[ApiParam] = found match
      case Vector()  => None
      case Vector(p) => Some(p)
      case _         =>
        throw error(s"two $what members for $shared: ${found.map(_.name).mkString(", ")}")
    def field(name: String, p: ApiParam, kind: Option[FieldKind] = None) =
      Vector(ScalaSend.Field(p, name, false, kind))
    val title = one(titled, "title")
    title.foreach { p =>
      if !p.titleForm.exists(TitleForms) then
        throw error(
          s"the title member ${Naming.stringLiteral(p.name)} takes the form " +
            s"${p.titleForm.map(_.wire).getOrElse("")}, not a page's, file's or category's title"
        )
    }
    def fit(used: Vector[ApiParam]): Unit =
      params.find(p => !used.contains(p)).foreach { p =>
        throw error(
          s"the member ${Naming.stringLiteral(p.name)} fits no case of $shared (a title member " +
            "is one that title-params.tsv names, an id member one that id-params.tsv names)"
        )
      }
    shared match
      case SharedSum.PageRef =>
        val id = one(withId(IdKind.Page), "page id")
        fit(title.toVector ++ id)
        title.map(p => ScalaCase("Title", field("title", p), None)).toVector ++
          id.map(p => ScalaCase("Id", field("id", p), None))
      case SharedSum.CompareSide =>
        val id = one(withId(IdKind.Page), "page id")
        val rev = one(withId(IdKind.Revision), "revision id")
        val relative = one(
          params.filter(p =>
            p.kind match
              case ParamKind.Enumeration(_, _) => true
              case _                           => false
          ),
          "relative"
        )
        relative.foreach { p =>
          val words = p.kind match
            case ParamKind.Enumeration(values, _) => values.map(_.wire).toSet
            case _                                => Set.empty
          if words != RelativeWords then
            throw error(
              s"the relative member ${Naming.stringLiteral(p.name)} has the values " +
                s"${words.toVector.sorted.mkString(", ")}, not Compare.Relative's " +
                RelativeWords.toVector.sorted.mkString(", ")
            )
        }
        fit(title.toVector ++ id ++ rev ++ relative)
        title.map(p => ScalaCase("Title", field("title", p), None)).toVector ++
          id.map(p => ScalaCase("Id", field("id", p), None)) ++
          rev.map(p => ScalaCase("Rev", field("id", p), None)) ++
          relative.map(p => ScalaCase("Relative", field("to", p), None))
      case SharedSum.UserFilter =>
        (params.find(_.name == UserMember), params.find(_.name == ExceptMember)) match
          case (Some(user), Some(except))
              if params.forall(p => p == user || p == except) && user.userForms.nonEmpty =>
            if user.userForms.toSet != except.userForms.toSet then
              throw error(
                s"the member ${Naming.stringLiteral(except.name)} takes the users " +
                  s"${except.userForms.mkString(", ")}, and ${Naming.stringLiteral(user.name)} " +
                  s"${user.userForms.mkString(", ")}: a UserFilter takes one union for both"
              )
            Vector(
              ScalaCase("Only", field(UserMember, user), None),
              ScalaCase("Except", field(UserMember, except), None)
            )
          case _ =>
            throw error(
              s"$shared is over the user members $UserMember and $ExceptMember, not " +
                params.map(_.name).mkString(", ")
            )
      case SharedSum.PageSelection =>
        val id = one(withId(IdKind.Page), "page id")
        val rev = one(withId(IdKind.Revision), "revision id")
        fit(title.toVector ++ id ++ rev)
        (title, id, rev) match
          case (Some(t), Some(i), Some(r)) =>
            Vector(t, i, r).find(!_.multi).foreach { p =>
              throw error(
                s"the member ${Naming.stringLiteral(p.name)} takes one value, not several"
              )
            }
            Vector(
              ScalaCase("Titles", field("titles", t), None),
              ScalaCase("Ids", field("ids", i), None),
              ScalaCase("Revisions", field("ids", r), None)
            )
          case _ =>
            throw error(
              s"$shared is over a title, a page id and a revision id member, not " +
                params.map(_.name).mkString(", ")
            )
      case SharedSum.DiffTo =>
        params match
          case Vector(p) if p.kind == PlainString && p.idKind.isEmpty && p.titleForm.isEmpty =>
            ScalaCase(
              "Revision",
              field("id", p, Some(FieldKind(IdKind.Revision.modelName, None))),
              None
            ) +:
              DiffWords.map((name, word) => ScalaCase(name, Vector(ScalaSend.Fixed(p, word)), None))
          case _ =>
            throw error(
              s"$shared is over one plain string member, not ${params.map(_.name).mkString(", ")}"
            )

  /** The unqualified names of the types a send's field is written with; an enumeration of the
    * companion is written qualified and names none.
    */
  private def typeNames(send: ScalaSend): Vector[String] = send match
    case ScalaSend.Field(p, _, optional, kind) =>
      val base = kind.map(k => Vector(k.typeName)).getOrElse(paramTypeNames(p))
      base ++ Option.when(p.multi)("Seq") ++ Option.when(optional)("Option")
    case ScalaSend.Nested(shared, ps) =>
      Vector(shared.simpleName) ++ ps.flatMap(paramTypeNames)
    case ScalaSend.Fixed(_, _) | ScalaSend.Flag(_) => Vector.empty

  private def paramTypeNames(p: ApiParam): Vector[String] = (p.titleForm, p.kind) match
    case (Some(TitleForm.Page), _)           => Vector("PageTitle")
    case (Some(TitleForm.FileTitle), _)      => Vector("FileTitle")
    case (Some(TitleForm.CategoryTitle), _)  => Vector("CategoryTitle")
    case (Some(TitleForm.FileName), _)       => Vector("FileName")
    case (Some(TitleForm.CategoryName), _)   => Vector("CategoryName")
    case (Some(TitleForm.Text), _)           => Vector("TitleText")
    case (None, ParamKind.Integer)           => Vector(p.idKind.fold("Long")(_.modelName))
    case (None, ParamKind.Namespace)         => Vector("Namespace")
    case (None, ParamKind.Limit)             => Vector("Int")
    case (None, ParamKind.Timestamp)         => Vector("Instant")
    case (None, ParamKind.Bool)              => Vector("Boolean")
    case (None, ParamKind.Enumeration(_, _)) => Vector.empty
    case (None, _) if p.userForms.nonEmpty   => Vector("UserName", "UserTarget")
    case (None, _)                           => Vector("String")
