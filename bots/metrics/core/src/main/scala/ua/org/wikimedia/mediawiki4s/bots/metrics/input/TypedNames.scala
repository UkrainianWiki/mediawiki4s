package ua.org.wikimedia.mediawiki4s.bots.metrics.input

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, SiteInfo, TitleCodec}

/** The names of accounts in the files that people write, read by what the wikis call their user
  * pages: `Користувачка:ExampleUser` is `ExampleUser` when one of the wikis has that name for them.
  */
private[metrics] final class TypedNames private (codec: TitleCodec):

  /** The account's name without the prefix; `None` when nothing is left. */
  def name(typed: String): Option[String] = codec.userName(typed).map(_.value)

  /** `register` with every account that a file of it names. */
  def register(register: Register): Register =
    Register(register.activities.map(activity))

  def activity(activity: Activity): Activity =
    activity.copy(sources = activity.sources.map { source =>
      source.reading match
        case Reading.Accounts(file, names, as) =>
          source.copy(reading = Reading.Accounts(file, names.flatMap(name), as))
        case _ => source
    })

private[metrics] object TypedNames:

  /** The names by what some wikis call the namespace of user pages (`WikiReads.userPages`). */
  def of(userPages: Vector[String]): TypedNames =
    val user = NamespaceInfo(
      Namespace.User,
      Namespace.CanonicalNames(Namespace.User),
      None,
      NamespaceInfo.Case.FirstLetter
    )
    TypedNames(
      TitleCodec(Vector(user), userPages.map(SiteInfo.NamespaceAlias(Namespace.User, _)))
    )

  /** Whether `name` begins with what may be a prefix: a colon that is not of an IP address. */
  def isPrefixed(name: String): Boolean =
    name.contains(':') && !AccountName.isAddress(name)

/** What is not known of the prefixes in the files: how many `names` still have one that none of the
  * wikis asked calls its user pages by, and the wikis that did not answer.
  */
final case class PrefixesLeft(names: Int, silent: Vector[String]):

  /** What a person is told of it, by no name; nothing when every prefix is known. */
  def lines: Vector[String] =
    if names == 0 then Vector.empty
    else
      val asWritten =
        "Names in the input files that begin with a word and a colon by which no wiki " +
          "asked calls its user pages, so they are taken as written, also in the list of names that " +
          s"are not people and in decisions: ${names.toString}."
      asWritten +: Option
        .when(silent.nonEmpty)(
          s"These wikis did not say what they call their user pages: ${silent.mkString(", ")}. " +
            "Run again to ask them."
        )
        .toVector

object PrefixesLeft:
  val Nothing: PrefixesLeft = PrefixesLeft(0, Vector.empty)
