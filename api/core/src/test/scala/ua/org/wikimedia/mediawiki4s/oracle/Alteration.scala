package ua.org.wikimedia.mediawiki4s.oracle

enum Alteration:
  case Remove, SetNull, SetZero, SetEmpty, OtherType, Change

object Alteration:

  /** What [[Change]] appends to a string. */
  val Changed = "x"

  /** A copy of body with the alteration applied at every match of path; None when nothing matches.
    * SetEmpty: "" for a string, [] for an array, {} for an object, 0 otherwise. OtherType: a string
    * becomes 1, a number true, a boolean "x", an array {}, an object []. Change: a scalar gets
    * another value of its own type (a number plus one, a boolean negated, a string with [[Changed]]
    * appended), so a key whose every sample holds 0, false or one text is still seen read by a
    * decoder that reads the other alterations as that same value; null, an array and an object stay
    * as they are.
    */
  def apply(body: ujson.Value, path: KeyPath, alteration: Alteration): Option[ujson.Value] =
    if path.segments.isEmpty then None
    else walk(body, path.segments, alteration).flatMap(identity)

  /** None when nothing matched; else the replacement, itself None for a removed value. */
  private def walk(
      value: ujson.Value,
      segments: Vector[String],
      alteration: Alteration
  ): Option[Option[ujson.Value]] =
    val last = segments.sizeIs == 1
    def below(child: ujson.Value): Option[Option[ujson.Value]] =
      if last then Some(alter(child, alteration)) else walk(child, segments.tail, alteration)
    (value, segments.head) match
      case (ujson.Arr(items), KeyPath.Elements) =>
        val results = items.toVector.map(below)
        if results.forall(_.isEmpty) then None
        else
          val kept = items.toVector.zip(results).flatMap { case (item, result) =>
            result.getOrElse(Some(item))
          }
          Some(Some(ujson.Arr.from(kept)))
      case (ujson.Obj(fields), KeyPath.Values) =>
        val results = fields.toVector.map { case (name, child) => name -> below(child) }
        if results.forall { case (_, result) => result.isEmpty } then None
        else
          val kept = fields.toVector.zip(results).flatMap { case ((name, child), (_, result)) =>
            result.getOrElse(Some(child)).map(name -> _).toVector
          }
          Some(Some(ujson.Obj.from(kept)))
      case (ujson.Obj(fields), key) if !KeyPath.Wildcards(key) && fields.contains(key) =>
        below(fields(key)).map { result =>
          val entries = fields.toVector.flatMap { case (name, child) =>
            if name != key then Vector(name -> child)
            else result.map(name -> _).toVector
          }
          Some(ujson.Obj.from(entries))
        }
      case _ => None

  /** The replacement of value; None removes it. */
  private def alter(value: ujson.Value, alteration: Alteration): Option[ujson.Value] =
    alteration match
      case Remove    => None
      case SetNull   => Some(ujson.Null)
      case SetZero   => Some(ujson.Num(0))
      case SetEmpty  => Some(emptied(value))
      case OtherType => Some(otherType(value))
      case Change    => Some(changed(value))

  private def emptied(value: ujson.Value): ujson.Value = value match
    case ujson.Str(_) => ujson.Str("")
    case ujson.Arr(_) => ujson.Arr()
    case ujson.Obj(_) => ujson.Obj()
    case _            => ujson.Num(0)

  private def changed(value: ujson.Value): ujson.Value = value match
    case ujson.Str(text)   => ujson.Str(text + Changed)
    case ujson.Num(number) => ujson.Num(number + 1)
    case ujson.True        => ujson.False
    case ujson.False       => ujson.True
    case other             => other

  private def otherType(value: ujson.Value): ujson.Value = value match
    case ujson.Str(_)             => ujson.Num(1)
    case ujson.Num(_)             => ujson.True
    case ujson.True | ujson.False => ujson.Str("x")
    case ujson.Arr(_)             => ujson.Obj()
    case ujson.Obj(_)             => ujson.Arr()
    case ujson.Null               => ujson.Str("x")
