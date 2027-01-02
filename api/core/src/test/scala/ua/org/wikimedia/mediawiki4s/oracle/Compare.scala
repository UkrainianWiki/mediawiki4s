package ua.org.wikimedia.mediawiki4s.oracle

import ua.org.wikimedia.mediawiki4s.query.Gate

/** A finding and the entry of the table that accepts it. */
final case class Acceptance(finding: Finding, entry: Accepted)

/** The failing findings, the accepted ones with their entries, and the lines of the report that
  * fail nothing.
  */
final case class Verdict(
    failing: Vector[Finding],
    accepted: Vector[Acceptance],
    notes: Vector[Note]
)

object Verdict:
  def apply(failing: Vector[Finding], accepted: Vector[Acceptance]): Verdict =
    Verdict(failing, accepted, Vector.empty)

/** The judge: what the decoder probe found of each unit against what the answers showed. It can
  * contradict a plain field but never confirm one; what it cannot settle fails unless an entry of
  * the table accepts it.
  */
object Compare:

  /** The `presentWith` of a fixed row's key: one value, so no gate to check. */
  private val FixedRow: Set[String] = Set("")

  /** The findings of the units of `observed.module` and of its unread keys, each accepted by the
    * first entry of `table` that matches it or failing. Per unit with samples:
    *   - goal 1: a `requires` path some row lacked, one finding per state and reader; for a unit
    *     over `query.pages` ([[ClaimUnit.overPages]]) a row of a found page (`absentInFound`),
    *     since the engine decodes nothing of a missing, invalid or special page with `decode`;
    *   - goal 2: an `absentAsNone` path never seen absent (no `absentIn`), and a
    *     `zeroOrEmptyAsNone` path seen neither absent nor 0 or "" (`zeroOrEmptySeen`); a path
    *     without facts is goal 3;
    *   - goal 3: a key the decoder looked up that no answer held (`lookups`, [[Lookups]]: the probe
    *     alters only keys an answer holds, so its reads never show one); else, when the reads hold
    *     no key leaf (a leaf that does not end in "[]"), the deepest read path (the root when
    *     nothing was read): the field's key never appeared, and a decoder whose lookups cannot be
    *     recorded (one that walks its objects) is named by that path;
    *   - goal 4, on the key leaves only (containers carry no gate) and not for a fixed row: for
    *     `Gate.AnyOf(ps)` a value of `ps` the key did not come with (the selection may send that
    *     value alone, and the field would be missing; other values bringing the key too is fine);
    *     for `Gate.Always` a `presentWith` that is a strict part of the values the module's keys
    *     came with; a fixed row's `{""}` is skipped;
    *   - goal 5: each failure of an unaltered sample.
    *
    * A unit without samples gives `NoSample` alone. Goal 6: each topmost own path that no unit
    * reads at or under and that not only examples held.
    */
  def apply(observed: Observed, probes: Seq[ProbeResult], table: Seq[Accepted]): Verdict =
    val units = probes.toVector.filter(_.unit.module == observed.module)
    val findings = (units.flatMap(claims(observed, _)) ++ unread(observed, units)).distinct
    val entries = table.toVector.filter(_.module == observed.module)
    val accepted =
      for
        finding <- findings
        entry <- entries.find(accepts(_, finding, units)).toVector
      yield Acceptance(finding, entry)
    Verdict(
      findings.filterNot(finding => accepted.exists(_.finding == finding)),
      accepted,
      units.flatMap(gateNotes(observed, _)).distinct
    )

  /** Entries no finding used, or naming a module, label or path that no longer exists; an `Unread`
    * entry is stale also when some unit reads a path at or under it.
    */
  def stale(
      table: Seq[Accepted],
      used: Seq[Accepted],
      observed: Seq[Observed],
      probes: Seq[ProbeResult]
  ): Vector[Finding] =
    val modules = observed.map(_.module).toSet
    table.toVector
      .filter(entry =>
        !used.contains(entry) || !modules(entry.module) || readUnder(entry, probes.toVector)
      )
      .distinct
      .map(Finding.Stale(_))

  private def claims(observed: Observed, probe: ProbeResult): Vector[Finding] =
    val unit = probe.unit
    if probe.samples == 0 then Vector(Finding.NoSample(unit.module, unit.label))
    else
      omitted(observed, probe) ++ neverAbsent(observed, probe) ++ neverSent(observed, probe) ++
        gates(observed, probe) ++
        probe.failures.map(Finding.DecodeFailed(unit.module, unit.label, _))

  /** Goal 1. */
  private def omitted(observed: Observed, probe: ProbeResult): Vector[Finding] =
    for
      path <- sorted(probe.requires)
      facts <- observed.keys.get(path).toVector
      absent = if probe.unit.overPages then facts.absentInFound else facts.absentIn
      (state, reader) <- absent.toVector.sortBy((state, reader) => (state.name, reader.ordinal))
    yield Finding.PlainOmitted(probe.unit.module, probe.unit.label, path, state, reader)

  /** Goal 2. Observed keeps no values, only whether a 0 or "" was seen (`zeroOrEmptySeen`). */
  private def neverAbsent(observed: Observed, probe: ProbeResult): Vector[Finding] =
    val absent =
      probe.absentAsNone.filter(path => observed.keys.get(path).exists(_.absentIn.isEmpty))
    val zero = probe.zeroOrEmptyAsNone.filter(path =>
      observed.keys.get(path).exists(facts => facts.absentIn.isEmpty && !facts.zeroOrEmptySeen)
    )
    sorted(absent ++ zero).map(Finding.OptionNeverAbsent(probe.unit.module, probe.unit.label, _))

  /** Goal 3. */
  private def neverSent(observed: Observed, probe: ProbeResult): Vector[Finding] =
    val missed = sorted(probe.lookups.filterNot(observed.keys.contains))
    val noKey =
      if keyLeaves(observed, probe.reads).isEmpty && missed.isEmpty then
        Vector(deepest(probe.reads))
      else Vector.empty
    (missed ++ noKey).distinct.map(Finding.NeverSent(probe.unit.module, probe.unit.label, _))

  /** Goal 4. */
  private def gates(observed: Observed, probe: ProbeResult): Vector[Finding] =
    probe.unit.gate.fold(Vector.empty[Finding]) { gate =>
      val values = observed.keys.values.flatMap(_.presentWith).toSet -- FixedRow
      for
        path <- sorted(keyLeaves(observed, probe.reads))
        facts <- observed.keys.get(path).toVector
        seen = facts.presentWith
        if seen.nonEmpty && seen != FixedRow
        sends <- mismatch(gate, seen, values).toVector
      yield Finding.GateMismatch(probe.unit.module, probe.unit.label, path, sends, seen)
    }

  /** The gate checks of goal 4 that rest on the fallback of `presentWith` (no single-value answer
    * held the key: `KeyFacts.singleValued` false), one line of the report each.
    */
  private def gateNotes(observed: Observed, probe: ProbeResult): Vector[Note] =
    probe.unit.gate.fold(Vector.empty[Note]) { _ =>
      for
        path <- sorted(keyLeaves(observed, probe.reads))
        facts <- observed.keys.get(path).toVector
        if facts.presentWith.nonEmpty && facts.presentWith != FixedRow && !facts.singleValued
      yield Note.GateWithoutSingleValue(
        probe.unit.module,
        probe.unit.label,
        path,
        facts.presentWith
      )
    }

  /** What the gate sends when `seen` contradicts it. */
  private def mismatch(gate: Gate, seen: Set[String], values: Set[String]): Option[Set[String]] =
    gate match
      case Gate.AnyOf(props) =>
        val sends = props.toSet
        Option.when(!sends.subsetOf(seen))(sends)
      case Gate.AllOf(props) =>
        // all of them are sent, so a key the field reads needs only one of them to come
        val sends = props.toSet
        Option.when(!sends.exists(seen))(sends)
      case Gate.Parts(parts) =>
        // a part alone brings some of it, or none
        val sends = parts.flatten.toSet
        Option.when(!sends.exists(seen))(sends)
      case Gate.Always =>
        Option.when(seen.subsetOf(values) && seen != values)(Set.empty)

  /** Goal 6. */
  private def unread(observed: Observed, units: Vector[ProbeResult]): Vector[Finding] =
    val reads = units.flatMap(_.reads).toSet
    val paths = observed.own.filter(path =>
      !reads.exists(path.isPrefixOf) && !observed.keys.get(path).exists(_.fromExamplesOnly)
    )
    sorted(paths.filterNot(path => parent(path).exists(paths))).map(
      Finding.Unread(observed.module, _)
    )

  private def accepts(entry: Accepted, finding: Finding, units: Vector[ProbeResult]): Boolean =
    finding.acceptable && matches(entry, finding, units)

  /** Whether the entry names the finding (an `Unread` entry also the paths under it). */
  private def matches(entry: Accepted, finding: Finding, units: Vector[ProbeResult]): Boolean =
    (finding, entry) match
      case (
            Finding.OptionNeverAbsent(module, label, path),
            Accepted.OmissionNotSeeded(entryModule, entryLabel, entryPath, _, _)
          ) =>
        module == entryModule && label == entryLabel && path.show == entryPath
      case (
            Finding.OptionNeverAbsent(module, label, path),
            Accepted.NoneByValue(entryModule, entryLabel, entryPath, _)
          ) =>
        module == entryModule && label == entryLabel && path.show == entryPath
      case (
            Finding.OptionNeverAbsent(module, label, path),
            Accepted.Lenient(entryModule, entryLabel, entryPath, _)
          ) =>
        module == entryModule && label == entryLabel && path.show == entryPath
      case (
            Finding.NeverSent(module, label, path),
            Accepted.PresenceNotSeeded(entryModule, entryLabel, entryPath, _)
          ) =>
        module == entryModule && label == entryLabel && path.show == entryPath
      case (Finding.Unread(module, path), Accepted.Unread(entryModule, entryPath, _)) =>
        module == entryModule && KeyPath.parse(entryPath).isPrefixOf(path) &&
        !readUnder(entry, units)
      case _ => false

  /** An `Unread` entry under which some unit of its module reads a path. */
  private def readUnder(entry: Accepted, units: Vector[ProbeResult]): Boolean = entry match
    case Accepted.Unread(module, path, _) =>
      val subtree = KeyPath.parse(path)
      units.exists(probe => probe.unit.module == module && probe.reads.exists(subtree.isPrefixOf))
    case _ => false

  /** The read paths with no read path below them. */
  private def leaves(reads: Set[KeyPath]): Set[KeyPath] =
    reads.filterNot(path => reads.exists(other => other != path && path.isPrefixOf(other)))

  /** The leaves that name a key; a leaf `x[]` (or a map's `x{}`) whose elements are all scalars
    * stands for the key `x` (an array of strings is read element by element), one of objects (rows)
    * for none.
    */
  private def keyLeaves(observed: Observed, reads: Set[KeyPath]): Set[KeyPath] =
    leaves(reads).flatMap { leaf =>
      if leaf.segments.lastOption.exists(!KeyPath.Wildcards(_)) then Set(leaf)
      else if scalarElements(observed, leaf) then parent(leaf).toSet
      else Set.empty
    }

  private def scalarElements(observed: Observed, elements: KeyPath): Boolean =
    observed.keys
      .get(elements)
      .exists(facts =>
        facts.types.nonEmpty &&
          facts.types.forall(kind => kind != JsonType.Object && kind != JsonType.List)
      )

  private def deepest(reads: Set[KeyPath]): KeyPath =
    reads.toVector
      .sortBy(path => (-path.segments.size, path.show))
      .headOption
      .getOrElse(KeyPath.Root)

  private def parent(path: KeyPath): Option[KeyPath] =
    Option.when(path.segments.nonEmpty)(KeyPath(path.segments.dropRight(1)))

  private def sorted(paths: Set[KeyPath]): Vector[KeyPath] = paths.toVector.sortBy(_.show)
