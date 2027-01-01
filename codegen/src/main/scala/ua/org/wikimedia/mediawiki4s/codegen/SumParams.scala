package ua.org.wikimedia.mediawiki4s.codegen

/** A hand-written sum that several modules' groups share, by the name a line of `sum-params.tsv`
  * gives it and its type's qualified name.
  */
enum SharedSum(val typeName: String):
  case PageRef extends SharedSum("ua.org.wikimedia.mediawiki4s.title.PageRef")
  case DiffTo extends SharedSum("ua.org.wikimedia.mediawiki4s.modules.DiffTo")
  case CompareSide extends SharedSum("ua.org.wikimedia.mediawiki4s.modules.Compare.Side")
  case UserFilter extends SharedSum("ua.org.wikimedia.mediawiki4s.modules.UserFilter")
  case PageSelection extends SharedSum("ua.org.wikimedia.mediawiki4s.modules.PageSelection")

  /** The type's own name, its last segment: `PageRef`, `Side`. */
  def simpleName: String = typeName.substring(typeName.lastIndexOf('.') + 1)

/** A group's sum: an enum of the module's own, generated in its companion, or a shared one. */
enum SumType:
  case Own
  case Shared(sum: SharedSum)

/** The kind of a string member's field: an id type or an instant, with the encoding it is sent in
  * (none: the parameter's own, an ISO 8601 timestamp for an instant).
  */
final case class FieldKind(typeName: String, encoding: Option[String])

/** What a case sends for one member of its group. */
enum CaseMember:

  /** A field of the case, sent as the member's value. */
  case Field(wire: String, optional: Boolean, kind: Option[FieldKind])

  /** A value the case always sends. */
  case Fixed(wire: String, value: String)

  /** A boolean the case always sends, as a flag. */
  case Flag(wire: String)

  /** A field that is a shared sum over these members. */
  case Nested(sum: SharedSum, members: Vector[String])

/** A line of `sum-params.tsv`, with the module it is about and its line number. */
enum SumLine:
  def module: String
  def number: Int

  /** A group's sum, under `setter`: its type and its members; `alone` is the check of a group no
    * probe finds, which then needs a reason.
    */
  case Group(
      module: String,
      setter: String,
      sum: SumType,
      members: Vector[String],
      alone: Option[GroupCheck],
      reason: Option[String],
      number: Int
  )

  /** A case of the sum under `setter`, and what it sends; `note`, the line's reason, is written
    * after what the case sends in its scaladoc.
    */
  case Case(
      module: String,
      setter: String,
      name: String,
      sends: Vector[CaseMember],
      note: Option[String],
      number: Int
  )

  /** A group the recording lacks and MediaWiki's code shows, at `source`. */
  case Php(
      module: String,
      check: GroupCheck,
      members: Vector[String],
      trigger: Option[String],
      source: String,
      reason: String,
      number: Int
  )

  /** A recorded group that gets no sum, and why. */
  case LeftOut(
      module: String,
      check: GroupCheck,
      members: Vector[String],
      trigger: Option[String],
      reason: String,
      number: Int
  )

/** The lines of `sum-params.tsv`, read and checked line by line (`codegen/CLAUDE.md`, "What is kept
  * by hand"); whether they fit the recording is [[Sums]]' to check.
  */
final case class SumParams(lines: Vector[SumLine])

object SumParams:

  /** What ends a scaladoc, which a case's note is written into. */
  private val CommentEnd = "*/"

  /** The fields of a line: module, setter, line, what, reason. */
  private val Fields = 5

  /** An empty field. */
  private val Dash = "-"

  /** The kinds a string member's field may take. */
  private val Kinds = Set("RevisionId", "PageId", "LogId", "FileArchiveId", "Instant")

  /** The instant kind, the only one with an encoding. */
  private val InstantKind = "Instant"

  /** The encodings an instant may be sent in. */
  private val Encodings = Set("yyyyMMddHHmmss")

  private val Wire = "[a-z][a-z0-9-]*"
  private val Identifier = "[a-z][A-Za-z0-9]*".r
  private val CaseName = "[A-Z][A-Za-z0-9]*".r
  private val WireName = Wire.r
  private val NestedMember = s"([A-Za-z]+)\\(($Wire(?:,$Wire)*)\\)".r
  private val FixedMember = s"($Wire)=([A-Za-z0-9-]+)".r
  private val FlagMember = s"($Wire)!".r
  private val FieldMember = s"($Wire)(?::([A-Za-z]+)(?:/([A-Za-z]+))?)?(\\?)?".r
  private val Source = "[A-Za-z0-9/_.-]+\\.php:[0-9]+".r

  def parse(text: String): SumParams =
    SumParams(TsvFile.entries(text, Fields).map {
      case TsvFile.Entry(number, _, Vector(module, setter, kind, what, reason)) =>
        line(
          number,
          module,
          setter,
          kind,
          what.split(" ").toVector,
          Option.unless(reason == Dash)(reason)
        )
      // entries has checked the count; never reached.
      case TsvFile.Entry(number, line, _) =>
        throw TsvFile.bad(number, s"expected $Fields fields: $line")
    })

  def load(): SumParams = parse(TsvFile.read("/sum-params.tsv"))

  /** No line: every module without a sum. */
  val Empty: SumParams = SumParams(Vector.empty)

  private def line(
      number: Int,
      module: String,
      setter: String,
      kind: String,
      what: Vector[String],
      reason: Option[String]
  ): SumLine =
    def bad(message: String) = TsvFile.bad(number, message)
    def needed: String = reason.getOrElse(throw bad(s"a $kind line needs a reason"))
    def named: String = setter match
      case Identifier() => setter
      case _            => throw bad(s"a $kind line needs a setter, an identifier: '$setter'")
    def unnamed(): Unit =
      if setter != Dash then throw bad(s"a $kind line has no setter: '$setter'")
    kind match
      case "group" =>
        what match
          case Vector(sum, members) => group(number, module, named, sum, members, None, reason)
          case Vector(sum, members, check) =>
            group(number, module, named, sum, members, Some(checkOf(number, check)), Some(needed))
          case _ =>
            throw bad(s"a group is a sum, its members and maybe a check: ${what.mkString(" ")}")
      case "case" =>
        what match
          case CaseName() +: sends if sends.nonEmpty =>
            if reason.exists(_.contains(CommentEnd)) then
              throw bad(s"a case's note may not hold $CommentEnd, which would end its scaladoc")
            SumLine.Case(module, named, what.head, sends.map(member(number, _)), reason, number)
          case _ =>
            throw bad(s"a case is a name with a capital and its members: ${what.mkString(" ")}")
      case "php" =>
        what match
          case Vector(check, members, source @ Source()) =>
            val (names, trigger) = membersOf(number, members)
            SumLine.Php(module, checkOf(number, check), names, trigger, source, needed, number)
          case _ =>
            throw bad(
              s"a php line is a check, its members and {file}:{line}: ${what.mkString(" ")}"
            )
      case "left-out" =>
        unnamed()
        what match
          case Vector(check, members) =>
            val (names, trigger) = membersOf(number, members)
            SumLine.LeftOut(module, checkOf(number, check), names, trigger, needed, number)
          case _ => throw bad(s"a left-out line is a check and its members: ${what.mkString(" ")}")
      case other => throw bad(s"no line kind '$other' (group, case, php, left-out)")

  private def group(
      number: Int,
      module: String,
      setter: String,
      sum: String,
      members: String,
      alone: Option[GroupCheck],
      reason: Option[String]
  ): SumLine =
    val names = members.split(",").toVector
    names.foreach(wire(number, _))
    SumLine.Group(module, setter, sumTypeOf(number, sum), names, alone, reason, number)

  private def sumTypeOf(number: Int, name: String): SumType =
    if name == "own" then SumType.Own else SumType.Shared(sharedOf(number, name))

  private def sharedOf(number: Int, name: String): SharedSum =
    SharedSum.values
      .find(_.toString == name)
      .getOrElse(
        throw TsvFile.bad(
          number,
          s"no shared sum '$name' (${SharedSum.values.mkString(", ")}, or own)"
        )
      )

  private def checkOf(number: Int, wire: String): GroupCheck =
    GroupCheck.values
      .find(_.wire == wire)
      .getOrElse(throw TsvFile.bad(number, s"no check '$wire' (only, max, least, conflict)"))

  private def wire(number: Int, name: String): String = name match
    case WireName() => name
    case _          => throw TsvFile.bad(number, s"'$name' is not a parameter's name")

  /** `a,b,c` or `a,b<trigger`: the members and the trigger. */
  private def membersOf(number: Int, text: String): (Vector[String], Option[String]) =
    text.split("<", -1).toVector match
      case Vector(members)          => (members.split(",").toVector.map(wire(number, _)), None)
      case Vector(members, trigger) =>
        (members.split(",").toVector.map(wire(number, _)), Some(wire(number, trigger)))
      case _ => throw TsvFile.bad(number, s"one trigger at most: $text")

  private def member(number: Int, text: String): CaseMember = text match
    case NestedMember(sum, members) =>
      CaseMember.Nested(sharedOf(number, sum), members.split(",").toVector)
    case FixedMember(name, value)                    => CaseMember.Fixed(name, value)
    case FlagMember(name)                            => CaseMember.Flag(name)
    case FieldMember(name, kind, encoding, optional) =>
      CaseMember.Field(
        name,
        Option(optional).isDefined,
        Option(kind).map(kindOf(number, _, Option(encoding)))
      )
    case _ =>
      throw TsvFile.bad(
        number,
        s"'$text' is not a member (wire, wire?, wire:Kind, wire=value, wire!, Sum(a,b))"
      )

  private def kindOf(number: Int, kind: String, encoding: Option[String]): FieldKind =
    if !Kinds(kind) then
      throw TsvFile.bad(number, s"no kind '$kind' (${Kinds.toVector.sorted.mkString(", ")})")
    encoding.foreach { e =>
      if !Encodings(e) then
        throw TsvFile.bad(number, s"no encoding '$e' (${Encodings.mkString(", ")})")
      if kind != InstantKind then
        throw TsvFile.bad(number, s"only an $InstantKind has an encoding: $kind/$e")
    }
    FieldKind(kind, encoding)
