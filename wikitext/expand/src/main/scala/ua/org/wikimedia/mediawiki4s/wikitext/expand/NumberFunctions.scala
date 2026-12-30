package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.Locale

import Problem.Kind

/** What a wiki counts of itself (`action=query&meta=siteinfo&siprop=statistics|usergroups`).
  *
  * @param articles
  *   the pages that MediaWiki counts as articles
  * @param admins
  *   the members of the group `sysop`
  * @param inGroups
  *   the members of each group, by MediaWiki's names in small letters; a group that is not among
  *   them has none
  */
final case class WikiNumbers(
    pages: Long,
    articles: Long,
    edits: Long,
    files: Long,
    users: Long,
    activeUsers: Long,
    admins: Long,
    inGroups: Map[String, Long]
):

  /** The members of `group`, in any case. */
  private[wikitext] def inGroup(group: String): Long =
    inGroups.getOrElse(group.toLowerCase(Locale.ROOT), 0L)

/** The functions and variables that give them. */
private[expand] object NumberFunctions:

  private val OfWiki: Map[String, WikiNumbers => Long] = Map(
    "numberofpages" -> (_.pages),
    "numberofarticles" -> (_.articles),
    "numberofedits" -> (_.edits),
    "numberoffiles" -> (_.files),
    "numberofusers" -> (_.users),
    "numberofactiveusers" -> (_.activeUsers),
    "numberofadmins" -> (_.admins)
  )

  private val InGroup = "numberingroup"

  val ById: Map[String, PlainCall => Result] =
    OfWiki.map: (id, number) =>
      id -> ((call: PlainCall) =>
        shown(call, number(of(call.run, Kind.NoFunction(id))), call.first)
      )
    + (InGroup -> (call =>
      shown(call, of(call.run, Kind.NoFunction(InGroup)).inGroup(call.first), call(1))
    ))

  val Variables: Map[String, Run => String] =
    OfWiki.map: (id, number) =>
      id -> ((run: Run) => run.numbers.written(number(of(run, Kind.NoVariable(id))).toString))

  private def of(run: Run, unknown: Kind): WikiNumbers =
    run.pages.numbers.getOrElse(throw Unsupported(unknown))

  /** `number` in the page's language, or plain when `form` is the word for that. */
  private def shown(call: PlainCall, number: Long, form: String): Result =
    val run = call.run
    Result.Text(
      if run.site.syntax.isWord("rawsuffix", form) then number.toString
      else run.numbers.written(number.toString)
    )
