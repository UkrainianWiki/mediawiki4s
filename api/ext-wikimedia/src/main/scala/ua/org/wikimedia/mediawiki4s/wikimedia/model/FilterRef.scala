package ua.org.wikimedia.mediawiki4s.wikimedia.model

import ua.org.wikimedia.mediawiki4s.id.AbuseFilterId

/** The filter an AbuseFilter log entry names: one kept on the wiki asked or a global filter kept on
  * the central wiki, which AbuseFilter writes `global-{id}` (`GlobalNameUtils::buildGlobalName`,
  * read by `QueryAbuseLog::execute` on master:
  * https://gerrit.wikimedia.org/r/plugins/gitiles/mediawiki/extensions/AbuseFilter/+/refs/heads/master/includes/Api/QueryAbuseLog.php).
  * The two are told apart because their numbers belong to different wikis: a global filter's id
  * names a filter of the central wiki, not one of the wiki whose log holds the entry. A tagged sum
  * of case classes, distinct at run time, rather than a union of opaque ids, which would not be.
  */
enum FilterRef:

  /** A filter of the wiki whose log holds the entry. */
  case Local(id: AbuseFilterId)

  /** A global filter, kept on the central wiki. */
  case Global(id: AbuseFilterId)

  /** The form AbuseFilter writes and `aflfilter` takes: `3`, or `global-3` for a global filter. */
  def wire: String = this match
    case Local(id)  => id.value.toString
    case Global(id) => s"${FilterRef.GlobalPrefix}${id.value}"

object FilterRef:

  /** The prefix of a global filter's name. */
  val GlobalPrefix: String = "global-"

  private val Digits = "[0-9]+".r

  /** The filter `text` names in [[FilterRef.wire]]'s form, `None` for any other text: digits only
    * after the optional prefix, within a `Long`.
    */
  def of(text: String): Option[FilterRef] =
    val (number, make) =
      if text.startsWith(GlobalPrefix) then (text.drop(GlobalPrefix.length), Global(_))
      else (text, Local(_))
    Option
      .when(Digits.matches(number))(number)
      .flatMap(_.toLongOption)
      .map(n => make(AbuseFilterId(n)))
