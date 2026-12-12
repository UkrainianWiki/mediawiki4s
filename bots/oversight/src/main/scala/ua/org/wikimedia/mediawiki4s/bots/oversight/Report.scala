package ua.org.wikimedia.mediawiki4s.bots.oversight

/** The three texts the operator sees: the run report, the hand-off list and the saved plan. They
  * show wiki ids, item types with numeric ids, part names, reason names, outcome codes and the two
  * link forms of a hand-off (`index.php?curid={pageId}&action=delete`, `Special:AbuseLog/{id}`);
  * never a title, a text, a summary, a preview or an account name.
  */
object Report:

  /** The run report: the global lock, then per wiki its state (`rerun`: something planned is not
    * hidden or the account acted during the run; `check`: something matched is still visible or a
    * planned block did not stop the account; `handed off`: hand-offs remain; `clean`; `not
    * verified`: no verification), what was done and what failed with the wiki's code.
    */
  def render(
      plan: Plan,
      global: Option[Outcome],
      outcomes: Vector[SiteOutcome],
      checks: Vector[Verification]
  ): String =
    val head = plan.global match
      case None       => "global lock: none"
      case Some(lock) =>
        val done = global.fold("not applied")(outcome)
        s"global lock (hide name ${yesNo(lock.hide)}): $done"
    val sites = plan.sites.flatMap { sp =>
      val out = outcomes.find(_.site.id == sp.site.id)
      val check = checks.find(_.site.id == sp.site.id)
      val handOffs = sp.handOffs ++ out.fold(Vector.empty[HandOff])(_.handOffs)
      val state = check match
        case None                                              => "not verified"
        case Some(c) if c.rerun                                => "rerun"
        case Some(c) if c.stillVisible.nonEmpty                => "check"
        case Some(c) if sp.stop.isDefined && !c.accountStopped => "check"
        case Some(_) if handOffs.nonEmpty                      => "handed off"
        case Some(_)                                           => "clean"
      val cleanLine = out.fold(s"clean edits: ${sp.clean.size} planned, not applied") { o =>
        val failed = o.clean.collect {
          case (e, r) if r != Outcome.Done => s"page ${e.pageId}: ${outcome(r)}"
        }
        s"clean edits: ${sp.clean.size} planned, ${o.clean.count(_._2 == Outcome.Done)} done" +
          failed.map("; " + _).mkString
      }
      val planned = sp.suppressions.map(_.ids.size).sum
      val itemLine = out.fold(s"suppressed items: $planned planned, not applied") { o =>
        val failed = o.items.collect {
          case i if i.outcome != Outcome.Done => s"${item(i.item)}: ${outcome(i.outcome)}"
        }
        s"suppressed items: $planned planned, ${o.items.count(_.outcome == Outcome.Done)} done" +
          failed.map("; " + _).mkString
      }
      val stop = sp.stop.fold("stop: none") { b =>
        s"stop: block (hide name ${yesNo(b.hideName)}): " +
          out.flatMap(_.stop).fold("not applied")(outcome)
      }
      val reasons = handOffs
        .groupMapReduce(h => reason(h.reason))(_ => 1)(_ + _)
        .toVector
        .sorted
        .map((r, n) => s"$r $n")
      val verified = check.toVector.flatMap { c =>
        Vector(
          s"not hidden: ${c.notHidden.size}" + list(c.notHidden),
          s"still visible: ${c.stillVisible.size}" + list(c.stillVisible),
          s"new activity since the search: ${c.newActivity}",
          s"account stopped: ${yesNo(c.accountStopped)}"
        )
      }
      Vector(s"wiki ${sp.site.id}: $state") ++ (Vector(
        s"oversighters: ${sp.oversighters}",
        stop,
        cleanLine,
        itemLine,
        s"hand-offs: ${handOffs.size}" +
          (if reasons.isEmpty then "" else reasons.mkString(" (", ", ", ")"))
      ) ++ verified ++ Option.when(sp.sweepTruncated)("window sweep truncated")).map("  " + _)
    }
    (head +: sites).mkString("", "\n", "\n")

  /** One line per hand-off, the plan's first, then those of the apply: wiki, item, parts to hide,
    * reason and link.
    */
  def handOffs(plan: Plan, outcomes: Vector[SiteOutcome]): String =
    val all = plan.sites.flatMap { sp =>
      sp.handOffs ++ outcomes.filter(_.site.id == sp.site.id).flatMap(_.handOffs)
    }
    if all.isEmpty then "no hand-offs\n"
    else
      all
        .map { h =>
          val what = h.item.fold("-")(item)
          s"wiki ${h.site.id}: $what; hide ${parts(h.parts, ", ")}; reason ${reason(h.reason)}; " +
            s"link ${h.link.getOrElse("-")}"
        }
        .mkString("", "\n", "\n")

  /** The plan as lines, one action a line, ids and part names only (no title, no preview), for the
    * operator to keep. Fields are separated by one space; `key=value` values hold no space; a list
    * is comma-separated, `-` when empty or absent; `yes`/`no` for booleans. The lines, in order:
    *
    * {{{
    * oversight-plan 1
    * global lock hide={yes|no}                         (only with a global lock)
    * then, per wiki, its line followed by its actions:
    * site {wiki} oversighters={n} truncated={yes|no}
    * block {wiki} hide-name={yes|no}
    * clean {wiki} page={pageId} base={revId} kind={restore:{revId} | undo:{revId,...} | redact}
    * suppress {wiki} type={Revision|Archive|Logging} ids={id,...} hide={part,...}
    * handoff {wiki} reason={reason} item={type:id | -} hide={part,... | -} link={link | -}
    * }}}
    *
    * Parts are `Text`, `Summary`, `Author`, `Target`, in that order. Reasons are the
    * `HandOffReason` names, `NoRight:{right}` for a missing right and `HideLimit:1000` for the edit
    * limit of a name hide. An archive suppression's target title is left out, so a deleted
    * revision's line names its id alone.
    */
  def planFile(plan: Plan): String =
    val head = Vector("oversight-plan 1") ++
      plan.global.map(g => s"global lock hide=${yesNo(g.hide)}")
    val sites = plan.sites.flatMap { sp =>
      val id = sp.site.id
      Vector(s"site $id oversighters=${sp.oversighters} truncated=${yesNo(sp.sweepTruncated)}") ++
        sp.stop.map(b => s"block $id hide-name=${yesNo(b.hideName)}") ++
        sp.clean.map { e =>
          val kind = e.kind match
            case CleanKind.Restore(rev) => s"restore:$rev"
            case CleanKind.Undo(revs)   => s"undo:${revs.mkString(",")}"
            case CleanKind.Redact       => "redact"
          s"clean $id page=${e.pageId} base=${e.baseRevId} kind=$kind"
        } ++
        sp.suppressions.map { s =>
          s"suppress $id type=${s.itemType} ids=${s.ids.mkString(",")} hide=${parts(s.hide, ",")}"
        } ++
        sp.handOffs.map { h =>
          val what = h.item.fold("-")(i => s"${i.itemType}:${i.id}")
          s"handoff $id reason=${reason(h.reason)} item=$what hide=${parts(h.parts, ",")} " +
            s"link=${h.link.getOrElse("-")}"
        }
    }
    (head ++ sites).mkString("", "\n", "\n")

  private def outcome(o: Outcome): String = o match
    case Outcome.Done              => "done"
    case Outcome.Refused(code)     => s"refused $code"
    case Outcome.Failed(described) => s"failed $described"

  private def item(ref: ItemRef): String = s"${ref.itemType} ${ref.id}"

  private def list(refs: Vector[ItemRef]): String =
    if refs.isEmpty then "" else refs.map(item).mkString(" (", ", ", ")")

  private def parts(ps: Set[Part], sep: String): String =
    if ps.isEmpty then "-" else ps.toVector.sortBy(_.ordinal).mkString(sep)

  private def reason(r: HandOffReason): String = r match
    case HandOffReason.NoRight(right) => s"NoRight:$right"
    case HandOffReason.HideLimit      => s"HideLimit:${Planner.HideLimit}"
    case other                        => other.toString

  private def yesNo(b: Boolean): String = if b then "yes" else "no"
