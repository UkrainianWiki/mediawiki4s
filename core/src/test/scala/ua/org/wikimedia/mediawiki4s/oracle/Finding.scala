package ua.org.wikimedia.mediawiki4s.oracle

/** A line of the report that fails nothing.
  *
  *   - `GateWithoutSingleValue`: the key's gate was checked on the values of the answers with the
  *     fewest (`KeyFacts.singleValued` false: no answer that sent one value alone held the key), so
  *     the check passes more easily than on single-value evidence.
  *   - `Tolerated`: a goal-1 finding the decoder did without (`OracleRun.judge`), with the sample
  *     that decoded although a row of its state lacked the key.
  */
enum Note:
  case GateWithoutSingleValue(module: String, label: String, path: KeyPath, seenWith: Set[String])
  case Tolerated(finding: Finding, sample: String)

/** A difference between what a binding's decoder claims and what the seeded wiki answered. Every
  * finding fails, except the kinds `acceptable` names, which an entry of the table may accept with
  * a reason. A finding carries the unit's plain label: units of one label under different gates
  * give the same finding, which one entry accepts.
  */
enum Finding:

  /** Goal 1: the decoder requires the key, but a row of `state` lacked it for `reader`. */
  case PlainOmitted(module: String, label: String, path: KeyPath, state: StateId, reader: Reader)

  /** Goal 2: the decoder reads the key's absence (or its 0 or "") as none, but no answer showed it
    * absent (or 0 or "").
    */
  case OptionNeverAbsent(module: String, label: String, path: KeyPath)

  /** Goal 3: the decoder reads the key, but no answer held it; or no sample held the field's key at
    * all (the path is then the deepest one read).
    */
  case NeverSent(module: String, label: String, path: KeyPath)

  /** Goal 4: a prop value of the field's gate did not bring the key, or a field sent always
    * (`sends` empty) came only with some values; `seenWith` is the values that brought it.
    */
  case GateMismatch(
      module: String,
      label: String,
      path: KeyPath,
      sends: Set[String],
      seenWith: Set[String]
  )

  /** Goal 5: the decoder failed on an unaltered sample. */
  case DecodeFailed(module: String, label: String, message: String)

  /** Goal 6: the module's own key (the topmost of an unread subtree) that no unit reads. */
  case Unread(module: String, path: KeyPath)

  /** Goal 7: an entry of the table that no longer accepts anything. */
  case Stale(entry: Accepted)

  /** The unit was given no sample, so nothing of it was checked. */
  case NoSample(module: String, label: String)

  /** The server refused a request no entry of [[OracleRefusals]] expects: its answer is lost, and
    * with it the evidence it would have given (an unaligned pair and a shadow's refusal included).
    */
  case Refused(module: String, reader: Reader, shape: Shape, code: String)

  /** An entry of [[OracleRefusals]] that no refusal used. */
  case StaleRefusal(entry: ExpectedRefusal)

  /** The module of the finding. */
  def inModule: String = this match
    case f: PlainOmitted      => f.module
    case f: OptionNeverAbsent => f.module
    case f: NeverSent         => f.module
    case f: GateMismatch      => f.module
    case f: DecodeFailed      => f.module
    case f: Unread            => f.module
    case f: Stale             => f.entry.module
    case f: NoSample          => f.module
    case f: Refused           => f.module
    case f: StaleRefusal      => f.entry.module

  /** Whether an entry of the table may accept the finding: only what the seeding could not show. */
  def acceptable: Boolean = this match
    case _: Finding.OptionNeverAbsent | _: Finding.NeverSent | _: Finding.Unread => true
    case _                                                                       => false
