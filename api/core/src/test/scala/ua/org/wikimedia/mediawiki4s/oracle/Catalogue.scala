package ua.org.wikimedia.mediawiki4s.oracle

/** The states the oracle seeds (the design's catalogue), each the label of the rows made in it. */
object Catalogue:

  /** A page with two revisions, both by the oracle's editor. */
  val OrdinaryPage: StateId = StateId("ordinary page")

  /** Pages outside the main namespace: a talk page and a template. */
  val OtherNamespace: StateId = StateId("other namespace")

  /** A redirect to [[OrdinaryPage]]. */
  val Redirect: StateId = StateId("redirect")

  /** A redirect to a section of [[OrdinaryPage]] ([[SectionFragment]]), so that the page's
    * redirects hold one with a fragment and one without.
    */
  val SectionRedirect: StateId = StateId("section redirect")

  /** The section [[SectionRedirect]] leads to. */
  val SectionFragment: String = "Example section"

  /** A redirect to a page of another wiki, [[InterwikiTarget]] under the run's prefix there,
    * through the interwiki prefix `Seeder.InterwikiPrefix`, so that `allredirects` has a row with
    * an `interwiki`; the row's title, the other wiki's, is labelled with this state too.
    */
  val InterwikiRedirect: StateId = StateId("interwiki redirect")

  /** The page of the other wiki [[InterwikiRedirect]] leads to, after the run's prefix. */
  val InterwikiTarget: String = "Elsewhere"

  /** A page protected against editing and moving. */
  val Protected: StateId = StateId("protected")

  /** A category page without members. */
  val EmptyCategory: StateId = StateId("empty category")

  /** A category with a page ([[Linking]]), a subcategory ([[EmptyCategory]]) and a file
    * ([[FileTwoVersions]]).
    */
  val FullCategory: StateId = StateId("full category")

  /** A page that links (to [[OrdinaryPage]], and to [[Redirect]], so that a backlink through the
    * redirect has a page behind it), transcludes, shows a file, is in a category and has language
    * links.
    */
  val Linking: StateId = StateId("linking")

  /** A page made by an IP address's edit. */
  val IpEdit: StateId = StateId("ip edit")

  /** A revision whose user is hidden (revision deletion, not suppressed). */
  val UserHidden: StateId = StateId("user hidden")

  /** A revision whose comment is hidden. */
  val CommentHidden: StateId = StateId("comment hidden")

  /** A revision whose text is hidden. */
  val TextHidden: StateId = StateId("text hidden")

  /** A revision whose user, comment and text are suppressed. */
  val Suppressed: StateId = StateId("suppressed")

  /** A page of one revision, its creation (`parentid` 0). */
  val Creation: StateId = StateId("creation")

  /** A deleted page of two revisions. */
  val DeletedPage: StateId = StateId("deleted page")

  /** A deleted page of two revisions whose first revision's text was hidden before the deletion
    * (the archive keeps the hidden bit).
    */
  val DeletedTextHidden: StateId = StateId("deleted text hidden")

  /** The same as [[DeletedTextHidden]] with the text suppressed: a reader with `deletedtext` but
    * without `viewsuppressed` cannot see it.
    */
  val DeletedTextSuppressed: StateId = StateId("deleted text suppressed")

  /** A deleted page of two revisions whose first revision is an IP address's edit (`anon`). */
  val DeletedIpEdit: StateId = StateId("deleted ip edit")

  /** A deleted page of two revisions whose first revision's user and comment were hidden before the
    * deletion (`userhidden`, `commenthidden`).
    */
  val DeletedPartsHidden: StateId = StateId("deleted parts hidden")

  /** The same as [[DeletedPartsHidden]] with the user and comment suppressed (`suppressed`): a
    * reader with `deletedhistory` but without `viewsuppressed` sees neither.
    */
  val DeletedPartsSuppressed: StateId = StateId("deleted parts suppressed")

  /** A file with two versions. */
  val FileTwoVersions: StateId = StateId("file with two versions")

  /** A file with two versions of which the old one is deleted. */
  val OldVersionDeleted: StateId = StateId("old version deleted")

  /** A file with two versions whose old version has its file, uploader and comment hidden by
    * revision deletion (`type=oldimage`), not suppressed.
    */
  val OldVersionHidden: StateId = StateId("old version hidden")

  /** The same as [[OldVersionHidden]] with the parts suppressed (`suppressed`): a reader with
    * `deletedhistory` but without `viewsuppressed` sees neither the uploader nor the comment.
    */
  val OldVersionSuppressed: StateId = StateId("old version suppressed")

  /** A deleted page whose deletion log entry has its performer hidden. */
  val PerformerHidden: StateId = StateId("performer hidden")

  /** A deleted page whose deletion log entry has its action (the title and the parameters) hidden.
    */
  val ActionHidden: StateId = StateId("action hidden")

  /** A deleted page whose deletion log entry has its comment hidden. */
  val LogCommentHidden: StateId = StateId("log comment hidden")

  /** A deleted page whose deletion log entry has its action and comment suppressed. */
  val LogSuppressed: StateId = StateId("log suppressed")

  /** A title without a page. */
  val Missing: StateId = StateId("missing")

  /** A title MediaWiki refuses. */
  val Invalid: StateId = StateId("invalid")

  /** A special page. */
  val Special: StateId = StateId("special")

  /** A title of another wiki (an interwiki prefix). */
  val Interwiki: StateId = StateId("interwiki")

  /** The oracle's account that edits (`ExampleOracle`). */
  val Editor: StateId = StateId("editor")

  /** The oracle's blocked account (`ExampleOracleBlocked`). */
  val Blocked: StateId = StateId("blocked")

  /** The oracle's account blocked with its name hidden (`ExampleOracleHidden`). */
  val HiddenUser: StateId = StateId("hidden user")

  /** A user name that is valid and has no account. */
  val MissingUser: StateId = StateId("missing user")

  /** A user name MediaWiki refuses. */
  val InvalidUser: StateId = StateId("invalid user")

  /** The oracle's account blocked from one page and one namespace, until a date
    * (`ExampleOraclePartial`).
    */
  val PartialBlock: StateId = StateId("partial block")

  /** A blocked range of IP addresses (`Seeder.BlockedRange`), until a date. */
  val RangeBlock: StateId = StateId("range block")

  /** A block without an end: that of the blocked account. */
  val EndlessBlock: StateId = Blocked

  /** A page on the watchlist of the oracle's watcher, not changed since. */
  val Watched: StateId = StateId("watched")

  /** A page on the same watchlist until a date. */
  val WatchedUntil: StateId = StateId("watched until")

  /** A page on the same watchlist that the editor changed after it was put there. */
  val WatchedChanged: StateId = StateId("watched changed")

  /** A title without a page that only sysops may create. */
  val TitleProtected: StateId = StateId("title protected")

  /** The same until a date. */
  val TitleProtectedUntil: StateId = StateId("title protected until")

  /** A deleted file of one version. */
  val DeletedFile: StateId = StateId("deleted file")

  /** A deleted file of two versions whose old version had its file, uploader and comment hidden
    * before the deletion.
    */
  val DeletedFilePartsHidden: StateId = StateId("deleted file parts hidden")

  /** The same with the old version's parts suppressed, which only a suppressor sees. */
  val DeletedFilePartsSuppressed: StateId = StateId("deleted file parts suppressed")

  /** A page on the watcher's watchlist whose current revision has its user and comment suppressed:
    * the watcher, a sysop, is sent neither.
    */
  val WatchedSuppressed: StateId = StateId("watched suppressed")

  /** The states seeded for the modules without a binding ([[RecordedModules]]), each of which must
    * label a row of one of them. The bound modules' requests name none of their pages, revisions
    * and accounts, though their lists hold rows of them.
    */
  val Recorded: Set[StateId] = Set(
    PartialBlock,
    RangeBlock,
    Watched,
    WatchedUntil,
    WatchedChanged,
    TitleProtected,
    TitleProtectedUntil,
    DeletedFile,
    DeletedFilePartsHidden,
    DeletedFilePartsSuppressed,
    WatchedSuppressed
  )

  /** The states that label no kept row of a module with rows, each with the reason: their absences
    * are observed in a fixed row (`parse`, `compare`, `siteinfo`) or nowhere.
    */
  val Unobserved: Map[StateId, String] = Map(
    Interwiki -> ("an interwiki title is answered under query.interwiki, beside the pages, and no " +
      "module's rows are there (QueryRunSpec reads it as PageResult.Interwiki)")
  )

  /** The states of the oracle's own accounts. */
  val Accounts: Set[StateId] = Set(Editor, Blocked, HiddenUser)

  val all: Vector[StateId] = Vector(
    OrdinaryPage,
    OtherNamespace,
    Redirect,
    SectionRedirect,
    InterwikiRedirect,
    Protected,
    EmptyCategory,
    FullCategory,
    Linking,
    IpEdit,
    UserHidden,
    CommentHidden,
    TextHidden,
    Suppressed,
    Creation,
    DeletedPage,
    DeletedTextHidden,
    DeletedTextSuppressed,
    DeletedIpEdit,
    DeletedPartsHidden,
    DeletedPartsSuppressed,
    FileTwoVersions,
    OldVersionDeleted,
    OldVersionHidden,
    OldVersionSuppressed,
    PerformerHidden,
    ActionHidden,
    LogCommentHidden,
    LogSuppressed,
    Missing,
    Invalid,
    Special,
    Interwiki,
    Editor,
    Blocked,
    HiddenUser,
    MissingUser,
    InvalidUser,
    PartialBlock,
    RangeBlock,
    Watched,
    WatchedUntil,
    WatchedChanged,
    TitleProtected,
    TitleProtectedUntil,
    DeletedFile,
    DeletedFilePartsHidden,
    DeletedFilePartsSuppressed,
    WatchedSuppressed
  )

  /** The states a run that observes only the bound modules, such as a version scan, looks for. */
  val bound: Vector[StateId] = all.filterNot(Recorded)
