package ua.org.wikimedia.mediawiki4s.oracle

/** The observed shapes of one module as a JSON Schema (a trial: kept plain, with the oracle's
  * findings as `x-` annotations).
  */
object SchemaRenderer:

  val Draft: String = "https://json-schema.org/draft/2020-12/schema"

  private val AbsentNone = "absent"
  private val ZeroOrEmptyNone = "0-or-empty"
  private val Items = "items"
  private val MapValues = "additionalProperties"
  private val Properties = "properties"

  /** One schema of the module's observed shapes: "$schema", "title" (the module path), nested
    * "properties", "items" and "additionalProperties" (the values of a map), "type" from the facts
    * (a sorted array when several were seen), "required" for keys no reader's row lacked and no
    * entry accepts as omitted in a state the run did not seed (`OmissionNotSeeded`), and the
    * annotations "x-gate" (presentWith), "x-none" ("absent", "0-or-empty" as the probes found),
    * "x-absent-in" ([{"state", "reader"}]), "x-accepted" (an array of {"kind", "reason"}, with
    * "state" for an entry that names the state it was not seeded in) and "x-examples-only".
    *
    * "required" is one list for all readers, not one per reader: the facts keep the readers of an
    * absence ("x-absent-in"), not those of a presence, so a reader that never saw the key's parent
    * cannot be told from one that saw the key each time. A key one reader's rows lack is not
    * required, and "x-absent-in" names that reader.
    */
  def apply(observed: Observed, probes: Seq[ProbeResult], accepted: Seq[Acceptance]): ujson.Obj =
    val absent = probes.flatMap(_.absentAsNone).toSet
    val zero = probes.flatMap(_.zeroOrEmptyAsNone).toSet
    def accepting(path: KeyPath): Seq[Acceptance] =
      accepted.filter(a => pathOf(a.finding, observed.module).contains(path))
    def omittable(path: KeyPath): Boolean =
      accepting(path).exists(_.entry match
        case _: Accepted.OmissionNotSeeded => true
        case _                             => false)

    def node(path: KeyPath): ujson.Obj =
      val out = ujson.Obj()
      val facts = observed.keys.get(path)
      facts.foreach(f => annotate(out, f, absent, zero, accepting(path)))
      val children = observed.keys.keys
        .filter(k => k.segments.size == path.segments.size + 1 && path.isPrefixOf(k))
        .toVector
        .sortBy(_.segments.last)
      val (elements, keyed) = children.partition(_.segments.last == KeyPath.Elements)
      val (values, named) = keyed.partition(_.segments.last == KeyPath.Values)
      if facts.isEmpty && path == KeyPath.Root then out("type") = "object"
      elements.headOption.foreach(child => out(Items) = node(child))
      values.headOption.foreach(child => out(MapValues) = node(child))
      if named.nonEmpty then
        val props = ujson.Obj()
        named.foreach(child => props(child.segments.last) = node(child))
        out(Properties) = props
        val required =
          named.filter(child => observed.keys(child).absentIn.isEmpty && !omittable(child))
        if required.nonEmpty then out("required") = ujson.Arr.from(required.map(_.segments.last))
      out

    val root = node(KeyPath.Root)
    val result = ujson.Obj("$schema" -> Draft, "title" -> observed.module)
    root.value.foreach((key, value) => result(key) = value)
    result

  private def annotate(
      out: ujson.Obj,
      facts: KeyFacts,
      absent: Set[KeyPath],
      zero: Set[KeyPath],
      accepted: Seq[Acceptance]
  ): Unit =
    val types = facts.types.toVector.map(typeName).sorted
    if types.size == 1 then out("type") = types.head
    else if types.nonEmpty then out("type") = ujson.Arr.from(types)
    val gate = facts.presentWith.toVector.sorted
    if gate.nonEmpty && facts.presentWith != Set("") then out("x-gate") = ujson.Arr.from(gate)
    val none =
      Vector(AbsentNone).filter(_ => absent.contains(facts.path)) ++
        Vector(ZeroOrEmptyNone).filter(_ => zero.contains(facts.path))
    if none.nonEmpty then out("x-none") = ujson.Arr.from(none)
    if facts.absentIn.nonEmpty then
      val entries = facts.absentIn.toVector
        .map { case (state, reader) => (state.name, reader.toString) }
        .sorted
        .map { case (state, reader) => ujson.Obj("state" -> state, "reader" -> reader) }
      out("x-absent-in") = ujson.Arr.from(entries)
    val notes = accepted.map(note).sortBy(n => n("kind").str + n("reason").str)
    if notes.nonEmpty then out("x-accepted") = ujson.Arr.from(notes)
    if facts.fromExamplesOnly then out("x-examples-only") = true

  private def note(acceptance: Acceptance): ujson.Obj =
    val (reason, state) = acceptance.entry match
      case Accepted.OmissionNotSeeded(_, _, _, state, php) => (php, Some(state))
      case Accepted.NoneByValue(_, _, _, php)              => (php, None)
      case Accepted.Lenient(_, _, _, why)                  => (why, None)
      case Accepted.PresenceNotSeeded(_, _, _, state)      => (state, Some(state))
      case Accepted.Unread(_, _, why)                      => (why, None)
    val out = ujson.Obj("kind" -> acceptance.entry.productPrefix, "reason" -> reason)
    state.foreach(name => out("state") = name)
    out

  private def pathOf(finding: Finding, module: String): Option[KeyPath] = finding match
    case f: Finding.OptionNeverAbsent if f.module == module => Some(f.path)
    case f: Finding.NeverSent if f.module == module         => Some(f.path)
    case f: Finding.Unread if f.module == module            => Some(f.path)
    case _                                                  => None

  def typeName(jsonType: JsonType): String = jsonType match
    case JsonType.Null    => "null"
    case JsonType.Bool    => "boolean"
    case JsonType.Integer => "integer"
    case JsonType.Number  => "number"
    case JsonType.Text    => "string"
    case JsonType.List    => "array"
    case JsonType.Object  => "object"
