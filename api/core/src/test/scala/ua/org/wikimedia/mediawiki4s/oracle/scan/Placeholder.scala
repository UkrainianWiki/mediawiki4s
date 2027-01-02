package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.oracle.Catalogue
import ua.org.wikimedia.mediawiki4s.oracle.Seeded
import ua.org.wikimedia.mediawiki4s.oracle.StateId

/** The targets the scan's request layer builds the bindings' requests over: what a fresh install
  * holds, with no seeding. A state the install lacks is named by a page it has, or by an id it
  * lacks, which the wiki answers as a missing target (`nosuchrevid` and the like).
  */
object Placeholder:

  val Run = "probe"
  val Page = "Main Page"
  val Template = "Template:Main Page"
  val File = "File:Example.png"

  /** A category state's target: a category title, so that `categorymembers` is asked of a category
    * (one without members) rather than refused for a title that is none.
    */
  val Category = "Category:Main Page"

  /** The start the export and the probe give the lists read back to it (`logevents`,
    * `recentchanges`, `allrevisions`, `usercontribs`, `alldeletedrevisions`): fixed, so that two
    * exports give equal files and the probe sends what the export lists.
    */
  val Started: Instant = Instant.parse("2020-01-01T00:00:00Z")

  /** The oracle's accounts the bound modules' requests name, which `setup.sh` creates, and two
    * names without an account.
    */
  val Users: Map[String, StateId] = Map(
    "ExampleOracle" -> Catalogue.Editor,
    "ExampleOracleBlocked" -> Catalogue.Blocked,
    "ExampleOracleHidden" -> Catalogue.HiddenUser,
    "Probe nobody" -> Catalogue.MissingUser,
    "Probe <invalid>" -> Catalogue.InvalidUser
  )

  /** The revision ids by state, from 1: the install's first revision and the next as the ordinary
    * page's two, then one id of each state the oracle's modules ask a revision of.
    */
  private val RevisionStates: Vector[StateId] = Vector(
    Catalogue.OrdinaryPage,
    Catalogue.OrdinaryPage,
    Catalogue.UserHidden,
    Catalogue.CommentHidden,
    Catalogue.TextHidden,
    Catalogue.Suppressed,
    Catalogue.DeletedPage,
    Catalogue.DeletedTextHidden
  )

  private val FileStates: Set[StateId] = Set(
    Catalogue.FileTwoVersions,
    Catalogue.OldVersionDeleted,
    Catalogue.OldVersionHidden,
    Catalogue.OldVersionSuppressed
  )

  private val CategoryStates: Set[StateId] = Set(Catalogue.EmptyCategory, Catalogue.FullCategory)

  /** The title of a state that is a page. */
  private def titleOf(state: StateId): String =
    if state == Catalogue.OtherNamespace then Template
    else if FileStates(state) then File
    else if CategoryStates(state) then Category
    else Page

  /** Every state's targets, run `probe`, prefix `Main Page`, started `now`. */
  def seeded(now: Instant): Seeded =
    val names = Users.map((name, state) => state -> name)
    Seeded(
      run = Run,
      prefix = Page,
      titles = Map(
        Page -> Catalogue.OrdinaryPage,
        Template -> Catalogue.OtherNamespace,
        File -> Catalogue.FileTwoVersions,
        Category -> Catalogue.FullCategory
      ),
      revisions = RevisionStates.zipWithIndex.map((state, index) => (index + 1L) -> state).toMap,
      logs = Map.empty,
      changes = Map.empty,
      users = Users,
      targets =
        Catalogue.all.map(state => state -> Vector(names.getOrElse(state, titleOf(state)))).toMap,
      started = now
    )
