package ua.org.wikimedia.mediawiki4s.oracle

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

  /** Whether an entry of the table may accept the finding: only what the seeding could not show. */
  def acceptable: Boolean = this match
    case _: Finding.OptionNeverAbsent | _: Finding.NeverSent | _: Finding.Unread => true
    case _                                                                       => false
