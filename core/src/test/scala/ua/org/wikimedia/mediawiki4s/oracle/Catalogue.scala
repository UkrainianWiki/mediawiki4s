package ua.org.wikimedia.mediawiki4s.oracle

/** The states the oracle seeds (the design's catalogue), each the label of the rows made in it. */
object Catalogue:

  /** A page with two revisions, both by the oracle's editor. */
  val OrdinaryPage: StateId = StateId("ordinary page")

  /** Pages outside the main namespace: a talk page and a template. */
  val OtherNamespace: StateId = StateId("other namespace")

  /** A redirect to [[OrdinaryPage]]. */
  val Redirect: StateId = StateId("redirect")

  /** A page protected against editing and moving. */
  val Protected: StateId = StateId("protected")

  /** A category page without members. */
  val EmptyCategory: StateId = StateId("empty category")

  /** A category with a page ([[Linking]]), a subcategory ([[EmptyCategory]]) and a file
    * ([[FileTwoVersions]]).
    */
  val FullCategory: StateId = StateId("full category")

  /** A page that links, transcludes, shows a file, is in a category and has language links. */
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

  /** A file with two versions. */
  val FileTwoVersions: StateId = StateId("file with two versions")

  /** A file with two versions of which the old one is deleted. */
  val OldVersionDeleted: StateId = StateId("old version deleted")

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

  val all: Vector[StateId] = Vector(
    OrdinaryPage,
    OtherNamespace,
    Redirect,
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
    FileTwoVersions,
    OldVersionDeleted,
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
    HiddenUser
  )
