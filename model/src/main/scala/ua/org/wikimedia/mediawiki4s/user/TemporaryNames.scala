package ua.org.wikimedia.mediawiki4s.user

/** How a wiki names its temporary accounts, the ones it makes for people who edit without an
  * account: the `patterns` it gives, each a text with `$1` in the place of what differs (`~2$1`;
  * `$wgAutoCreateTempUser['matchPattern']`). A wiki without temporary accounts has none, and one
  * that made them once and has stopped still gives its patterns.
  *
  * `wiki.site.temporaryNames` asks a wiki for its own.
  */
final case class TemporaryNames(patterns: Vector[String]):

  /** Whether `name` is a temporary account's on this wiki, by the rule of MediaWiki's
    * `RealTempUserConfig::isTempName`: it begins and ends as one of the patterns does. A pattern
    * without `$1`, which MediaWiki refuses, matches no name.
    */
  def matches(name: UserName): Boolean =
    val text = name.value
    patterns.exists { pattern =>
      pattern.indexOf(TemporaryNames.Variable) match
        case -1 => false
        case at =>
          val prefix = pattern.take(at)
          val suffix = pattern.drop(at + TemporaryNames.Variable.length)
          text.length >= prefix.length + suffix.length && text.startsWith(prefix) &&
          text.endsWith(suffix)
    }

object TemporaryNames:

  /** Those of a wiki that has no temporary accounts: no name is one's. */
  val None: TemporaryNames = TemporaryNames(Vector.empty)

  private val Variable = "$1"
