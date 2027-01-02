package ua.org.wikimedia.mediawiki4s.oracle

import java.nio.file.Files
import java.nio.file.Path
import java.util.Comparator
import java.util.Locale
import scala.concurrent.duration.FiniteDuration
import ua.org.wikimedia.mediawiki4s.RepositoryRoot
import ua.org.wikimedia.mediawiki4s.query.Gate

final case class Timings(
    seeding: FiniteDuration,
    observing: FiniteDuration,
    probing: FiniteDuration,
    waits: Seq[Waited] = Seq.empty
)

object Report:

  private val Schemas = "schema"
  private val FolderName = "response-oracle"

  /** The summary's file name in the report folder. */
  val Summary = "summary.md"

  /** `{repository root}/target/response-oracle`: the root is the nearest ancestor of the working
    * folder (itself included) that holds `build.sbt`.
    */
  def directory: Path = RepositoryRoot.find().resolve("target").resolve(FolderName)

  /** Writes {module}.json, schema/{module}.schema.json and summary.md (timings, then failing
    * findings, then accepted ones with their entries, then the notes that fail nothing: the goal-1
    * findings the decoder did without, each with its sample, and the gates checked without
    * single-value evidence; then every request the server refused, an unexpected one also among the
    * failing findings; then how many kept rows each state of the catalogue labels), replacing an
    * earlier run's files.
    */
  def write(
      dir: Path,
      observed: Seq[Observed],
      probes: Seq[ProbeResult],
      verdict: Verdict,
      timings: Timings,
      refusals: Seq[Refusal],
      states: Seq[(StateId, Int)]
  ): Unit =
    require(
      Option(dir.getFileName).map(_.toString).contains(FolderName),
      s"the report folder must be named $FolderName"
    )
    observed.foreach(o =>
      require(
        !o.module.contains("/") && !o.module.contains(".."),
        "a module path must not contain a slash or .."
      )
    )
    clear(dir)
    Files.createDirectories(dir.resolve(Schemas))
    observed.sortBy(_.module).foreach { o =>
      val own = probes.filter(_.unit.module == o.module)
      Files.writeString(dir.resolve(s"${o.module}.json"), ujson.write(moduleJson(o, own), 2))
      val schema = SchemaRenderer(o, own, verdict.accepted)
      Files.writeString(
        dir.resolve(Schemas).resolve(s"${o.module}.schema.json"),
        ujson.write(schema, 2)
      )
    }
    Files.writeString(dir.resolve(Summary), summary(verdict, timings, refusals, states))

  private def clear(dir: Path): Unit =
    if Files.isDirectory(dir) then
      val stream = Files.walk(dir)
      try
        stream.sorted(Comparator.reverseOrder[Path]()).filter(_ != dir).forEach(Files.delete(_))
      finally stream.close()

  private def paths(set: Set[KeyPath]): ujson.Arr = ujson.Arr.from(set.toVector.map(_.show).sorted)

  private def moduleJson(o: Observed, probes: Seq[ProbeResult]): ujson.Obj =
    val keys = o.keys.values.toVector.sortBy(_.path.show).map { f =>
      val absent = f.absentIn.toVector
        .map { case (state, reader) => (state.name, reader.toString) }
        .sorted
        .map { case (state, reader) => ujson.Obj("state" -> state, "reader" -> reader) }
      ujson.Obj(
        "path" -> f.path.show,
        "types" -> ujson.Arr.from(f.types.toVector.map(SchemaRenderer.typeName).sorted),
        "presentWith" -> ujson.Arr.from(f.presentWith.toVector.sorted),
        "absentIn" -> ujson.Arr.from(absent),
        "fromExamplesOnly" -> f.fromExamplesOnly,
        "zeroOrEmptySeen" -> f.zeroOrEmptySeen,
        "falseSeen" -> f.falseSeen,
        "timesSeen" -> f.timesSeen,
        "timesOnly" -> f.timesOnly,
        "singleValued" -> f.singleValued,
        "matches" -> ujson.Arr.from(f.matches.toVector.sorted),
        "someMatches" -> ujson.Arr.from(f.someMatches.toVector.sorted)
      )
    }
    val units = probes.sortBy(_.unit.label).map { p =>
      ujson.Obj(
        "label" -> p.unit.label,
        "gate" -> gate(p.unit.gate),
        "reads" -> paths(p.reads),
        "requires" -> paths(p.requires),
        "absentAsNone" -> paths(p.absentAsNone),
        "zeroOrEmptyAsNone" -> paths(p.zeroOrEmptyAsNone),
        "failures" -> ujson.Arr.from(p.failures),
        "samples" -> p.samples
      )
    }
    ujson.Obj(
      "module" -> o.module,
      "rows" -> o.rows.fold[ujson.Value](ujson.Null)(rows => ujson.Str(rows.show)),
      "keptRows" -> o.keptRows,
      "keptByReader" -> byReader(o.keptByReader)(count => ujson.Num(count)),
      "notAnswered" -> byReader(o.notAnswered)(values => ujson.Arr.from(values.toVector.sorted)),
      "own" -> paths(o.own),
      "keys" -> ujson.Arr.from(keys),
      "probes" -> ujson.Arr.from(units)
    )

  private def byReader[A](facts: Map[Reader, A])(written: A => ujson.Value): ujson.Obj =
    ujson.Obj.from(
      Reader.values.toVector.flatMap(reader =>
        facts.get(reader).map(fact => reader.toString -> written(fact))
      )
    )

  private def gate(gate: Option[Gate]): ujson.Value = gate match
    case None                 => ujson.Null
    case Some(Gate.Always)    => ujson.Str("always")
    case Some(Gate.AnyOf(ps)) => ujson.Arr.from(ps.sorted)
    case Some(Gate.AllOf(ps)) => ujson.Obj("all" -> ujson.Arr.from(ps.sorted))
    case Some(Gate.Parts(ps)) =>
      ujson.Obj("parts" -> ujson.Arr.from(ps.map(part => ujson.Arr.from(part.sorted))))

  /** One line per kind of wait, in the order of its first wait: how many, their total and the
    * longest.
    */
  private def waitLines(waits: Seq[Waited]): Vector[String] =
    waits.map(_.kind).distinct.toVector.map { kind =>
      val took = waits.filter(_.kind == kind).map(_.took.toMillis)
      s"- $kind: ${took.size} waits, ${secondsOfMillis(took.sum)} in all, the longest ${secondsOfMillis(took.max)}"
    }

  private def secondsOfMillis(millis: Long): String =
    "%.1f s".formatLocal(Locale.ROOT, millis / MillisPerSecond)

  private val MillisPerSecond = 1000.0

  private def seconds(duration: FiniteDuration): String =
    secondsOfMillis(duration.toMillis)

  private def sortKey(finding: Finding): String = describe(finding)

  private def labelPath(finding: Finding): String = finding match
    case f: Finding.PlainOmitted      => s"${f.label} ${f.path.show}"
    case f: Finding.OptionNeverAbsent => s"${f.label} ${f.path.show}"
    case f: Finding.NeverSent         => s"${f.label} ${f.path.show}"
    case f: Finding.GateMismatch      => s"${f.label} ${f.path.show}"
    case f: Finding.DecodeFailed      => s"${f.label} "
    case f: Finding.Unread            => s" ${f.path.show}"
    case f: Finding.Stale             => s" ${f.entry.toString}"
    case f: Finding.NoSample          => s"${f.label} "
    case f: Finding.Refused           => s"${f.reader} ${f.shape}"
    case f: Finding.StaleRefusal      => s"${f.entry.reader} ${f.entry.shape}"

  /** The finding as one line of the summary: its module, label and path, and what differs. */
  private[oracle] def describe(finding: Finding): String = finding match
    case f: Finding.PlainOmitted =>
      s"${f.module}: ${f.label}: ${f.path.show} is required but a row of '${f.state.name}' lacked it for ${f.reader}"
    case f: Finding.OptionNeverAbsent =>
      s"${f.module}: ${f.label}: ${f.path.show} is read as none but never seen absent"
    case f: Finding.NeverSent =>
      s"${f.module}: ${f.label}: ${f.path.show} is read but never sent"
    case f: Finding.GateMismatch =>
      s"${f.module}: ${f.label}: ${f.path.show} sends with [${f.sends.toVector.sorted.mkString(", ")}] but was seen with [${f.seenWith.toVector.sorted.mkString(", ")}]"
    case f: Finding.DecodeFailed =>
      s"${f.module}: ${f.label}: decode failed: ${f.message}"
    case f: Finding.Unread =>
      s"${f.module}: ${f.path.show} is sent but no unit reads it"
    case f: Finding.Stale =>
      s"${f.entry.module}: table entry accepts nothing: ${f.entry}"
    case f: Finding.NoSample =>
      s"${f.module}: ${f.label}: no sample"
    case f: Finding.Refused =>
      s"${f.module}: ${f.reader}, ${f.shape}: refused (${f.code}), and no entry expects it"
    case f: Finding.StaleRefusal =>
      s"${f.entry.module}: expected refusal never came: ${f.entry}"

  private def ordered[A](items: Seq[A])(finding: A => Finding): Vector[A] =
    items.toVector.sortBy(a => (finding(a).inModule, labelPath(finding(a)), sortKey(finding(a))))

  private def refusalLine(refusal: Refusal): String =
    s"- ${refusal.module}: ${refusal.reader}, ${refusal.shape}: ${refusal.code}"

  private def summary(
      verdict: Verdict,
      timings: Timings,
      refusals: Seq[Refusal],
      states: Seq[(StateId, Int)]
  ): String =
    val failing = ordered(verdict.failing)(identity).map(f => s"- ${describe(f)}")
    val accepted = ordered(verdict.accepted)(_.finding).map(a =>
      s"- ${describe(a.finding)} (accepted: ${a.entry})"
    )
    val lines = Vector(
      "# Response oracle",
      "",
      "## Timings",
      "",
      s"- seeding: ${seconds(timings.seeding)}",
      s"- observing: ${seconds(timings.observing)}",
      s"- probing: ${seconds(timings.probing)}",
      "",
      s"## Seeding waits (${waitLines(timings.waits).size})",
      ""
    ) ++ waitLines(timings.waits) ++ Vector(
      "",
      s"## Failing findings (${failing.size})",
      ""
    ) ++ failing ++ Vector("", s"## Accepted findings (${accepted.size})", "") ++ accepted
    val tolerated = verdict.notes
      .collect { case Note.Tolerated(finding, sample) => finding -> sample }
      .sortBy((finding, sample) =>
        (finding.inModule, labelPath(finding), describe(finding), sample)
      )
      .map((finding, sample) => s"- ${describe(finding)} (decoded: $sample)")
    val unevidenced = verdict.notes
      .collect { case note: Note.GateWithoutSingleValue => note }
      .sortBy(note => (note.module, note.label, note.path.show))
      .map(note =>
        s"- ${note.module}: ${note.label}: ${note.path.show} seen with " +
          s"[${note.seenWith.toVector.sorted.mkString(", ")}] only together"
      )
    val refused = refusals.toVector
      .sortBy(refusal =>
        (refusal.module, refusal.reader.ordinal, refusal.shape.toString, refusal.code)
      )
      .map(refusalLine)
    val tail =
      Vector("", s"## Tolerated (${tolerated.size})", "") ++ tolerated ++
        Vector(
          "",
          s"## Gates checked without single-value evidence (${unevidenced.size})",
          ""
        ) ++ unevidenced ++
        Vector("", s"## Refusals (${refused.size})", "") ++ refused ++
        Vector("", s"## Rows per state (${states.size})", "") ++
        states.map((state, count) => s"- ${state.name}: $count")
    (lines ++ tail).mkString("", "\n", "\n")
