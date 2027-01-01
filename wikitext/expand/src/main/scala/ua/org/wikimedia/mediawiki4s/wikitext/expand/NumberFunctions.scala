package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.title.SiteInfo.Numbers as Counted

import Problem.Kind

/** The functions and variables that give what a wiki counts. */
private[wikitext] object NumberFunctions:

  /** The members of `group`, in any case; a group that is not among `numbers` has none. MediaWiki
    * counts the rows that put an account in a group, and has none for the group of all accounts,
    * for which its API tells their number.
    */
  def membersOf(group: String, numbers: Counted): Long =
    val name = group.toLowerCase(Locale.ROOT)
    if name == AllAccounts then 0L else numbers.inGroups.getOrElse(name, 0L)

  private val AllAccounts = "user"

  private val OfWiki: Map[String, Counted => Long] = Map(
    "numberofpages" -> (_.pages),
    "numberofarticles" -> (_.articles),
    "numberofedits" -> (_.edits),
    "numberoffiles" -> (_.files),
    "numberofusers" -> (_.users),
    "numberofactiveusers" -> (_.activeUsers),
    "numberofadmins" -> (_.admins)
  )

  private val InGroup = "numberingroup"

  private[expand] val ById: Map[String, PlainCall => Result] =
    OfWiki.map: (id, number) =>
      id -> ((call: PlainCall) =>
        shown(call, number(of(call.run, Kind.NoFunction(id))), call.first)
      )
    + (InGroup -> (call =>
      shown(call, membersOf(call.first, of(call.run, Kind.NoFunction(InGroup))), call(1))
    ))

  private[expand] val Variables: Map[String, Run => String] =
    OfWiki.map: (id, number) =>
      id -> ((run: Run) => run.numbers.written(number(of(run, Kind.NoVariable(id))).toString))

  private def of(run: Run, unknown: Kind): Counted =
    run.pages.numbers.getOrElse(throw Unsupported(unknown))

  /** `number` in the page's language, or plain when `form` is the word for that. */
  private[expand] def shown(call: PlainCall, number: Long, form: String): Result =
    val run = call.run
    Result.Text(
      if run.site.syntax.isWord("rawsuffix", form) then number.toString
      else run.numbers.written(number.toString)
    )
