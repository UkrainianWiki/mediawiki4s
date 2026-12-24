package ua.org.wikimedia.mediawiki4s.cli.mwx

import ua.org.wikimedia.mediawiki4s.cli.HelpLayout
import ua.org.wikimedia.mediawiki4s.session.UserInfo

/** `mwx whoami`: the account a session is, as `label: value` lines. */
private[mediawiki4s] object WhoAmI:

  private val Separator = ", "
  private val LabelEnd = ": "
  private val NoneText = "none"
  private val Yes = "yes"
  private val No = "no"

  /** [[lines]] laid out to `Io.DefaultWidth`. */
  def lines(info: UserInfo): Vector[String] = lines(info, Io.DefaultWidth)

  /** The account's name, id (`none` for an anonymous session), whether it is anonymous, its groups
    * and rights (sorted, wrapped to `width`, the following lines under the first), its rate limits
    * (`{action}: {group} {hits}/{seconds}s`, one a line, sorted) and whether it has the high limits
    * (`apihighlimits`: `yes (500)`, else `no (50)`).
    */
  def lines(info: UserInfo, width: Int): Vector[String] =
    val limits = for
      (action, groups) <- info.rateLimits.toVector.sortBy((action, _) => action)
      (group, limit) <- groups.toVector.sortBy((group, _) => group)
    yield s"$action: $group ${limit.hits}/${limit.seconds}s"
    val high = info.multiValueLimit == UserInfo.HighMultiValueLimit
    Vector(
      field("name", Vector(info.user.wire)),
      field("id", Vector(info.id.fold(NoneText)(_.value.toString))),
      field("anonymous", Vector(if info.user.account.isEmpty then Yes else No)),
      listed("groups", info.groups, width),
      listed("rights", info.rights, width),
      field("rate limits", if limits.isEmpty then Vector(NoneText) else limits),
      field("high limits", Vector(s"${if high then Yes else No} (${info.multiValueLimit})"))
    ).flatten

  /** `label: ` and the first line, the others indented under it. */
  private def field(label: String, values: Vector[String]): Vector[String] =
    val head = label + LabelEnd
    val indent = " " * head.length
    values.zipWithIndex.map((value, index) => (if index == 0 then head else indent) + value)

  /** The names sorted and joined, wrapped to `width` after the label; `none` for no name. */
  private def listed(label: String, names: Set[String], width: Int): Vector[String] =
    if names.isEmpty then field(label, Vector(NoneText))
    else
      val room = math.max(1, width - label.length - LabelEnd.length)
      field(label, HelpLayout.wrap(names.toVector.sorted.mkString(Separator), room))
