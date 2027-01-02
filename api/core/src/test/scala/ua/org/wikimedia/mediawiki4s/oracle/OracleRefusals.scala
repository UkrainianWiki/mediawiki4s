package ua.org.wikimedia.mediawiki4s.oracle

import ua.org.wikimedia.mediawiki4s.modules.Compare
import ua.org.wikimedia.mediawiki4s.modules.generated.WatchlistParams

/** A request the server is expected to refuse: its module, reader, shape and the `ApiError` code,
  * with the reason. A unit's shape names its form ([[Shape.Unit]]), so an entry expects the refusal
  * of one form only: the same label refused in another form (the main one) is unexpected.
  */
final case class ExpectedRefusal(
    module: String,
    reader: Reader,
    shape: Shape,
    code: String,
    reason: String
):
  /** Whether the refusal is this one. A shadow's refusal and an unaligned pair never are. */
  def matches(refusal: Refusal): Boolean =
    !OracleRefusals.neverExpected(refusal.code) && refusal.module == module &&
      refusal.reader == reader && refusal.shape == shape && refusal.code == code

/** The hand-kept table of the requests the server refuses, checked both ways: a refusal no entry
  * expects fails its module's test (its answer, and the evidence it would have given, is lost), and
  * an entry no refusal used fails as stale. A shadow's refusal and an unaligned pair (another
  * spec's write between a request and its shadow, after one retry) are never expected.
  */
object OracleRefusals:

  /** Whether a refusal's code is one no entry may expect: [[Observer.Unaligned]] and the codes of a
    * shadow's refusal ([[Observer.ShadowPrefix]]).
    */
  def neverExpected(code: String): Boolean =
    code == Observer.Unaligned || code.startsWith(Observer.ShadowPrefix)

  private val PermissionDenied = "permissiondenied"
  private val InvalidParamMix = "invalidparammix"
  private val MissingContent = "missingcontent"
  private val NoSuchRevId = "nosuchrevid"

  /** `alldeletedrevisions` needs `deletedhistory`, which an anonymous reader lacks
    * (`ApiQueryAllDeletedRevisions::run`, `checkUserRightsAny`).
    */
  private val DeletedHistory = "an anonymous reader lacks deletedhistory"

  /** `parsetree` beside the slots the binding sends (`ApiQueryRevisionsBase::parseParameters`). */
  private val ParseTree = "parsetree is refused beside {prefix}slots"

  /** `inprop=preloadcontent` and `editintro` over several pages (`ApiQueryInfo::execute`,
    * `invalidparammix`).
    */
  private val SinglePage = "refused for a request of several pages"

  /** `rcprop=patrolled` and its flags need `patrol` or `patrolmarks`. */
  private val PatrolFlag = "an anonymous reader may not see the patrol flags"

  /** `siprop=dbrepllag&sishowalldb` with `$wgShowHostnames` off. */
  private val ShowAllDb = "sishowalldb needs $wgShowHostnames, off in the container"

  private def each(module: String, code: String, reason: String)(
      readers: Reader*
  )(shapes: Shape*): Vector[ExpectedRefusal] =
    for
      reader <- readers.toVector
      shape <- shapes.toVector
    yield ExpectedRefusal(module, reader, shape, code, reason)

  private val AllReaders = Reader.values.toVector

  /** `compare` of a revision whose text the reader may not see: the text hidden from an anonymous
    * reader, the text suppressed from a sysop (`ApiComparePages::execute`, `missingcontent`, for
    * every selection: the binding does not ask for a side's text, the server loads it for the diff
    * whatever the props).
    */
  private val HiddenText = "a side's text is hidden from the reader (TextHidden, Suppressed)"

  /** `compare` of a deleted revision, which only a reader with `deletedtext` or `undelete` finds
    * (`ApiComparePages::getRevisionById`).
    */
  private val Archived = "a side is a deleted revision, which an anonymous reader cannot find"

  /** `parse` of a revision whose text is hidden from the reader (`ApiParse::execute`, its `oldid`
    * branch, `permissiondenied`): hidden from an anonymous reader, suppressed from a sysop.
    */
  private val ParsedHidden =
    "the revision's text is hidden from the reader (TextHidden, Suppressed)"

  /** Every unit of `compare` in the form of `from` against `to`, and the reverse. */
  private def compared(from: StateId, to: StateId): Vector[Shape] =
    for
      form <- Vector(OracleModules.comparedForm(from, to), OracleModules.comparedForm(to, from))
      label <- OracleModules.labelsOf(Compare)
    yield Shape.Unit(label, form)

  /** The visibility units of `parse` in the form of the `oldid` of `state`'s revision. */
  private def parsedVisibility(state: StateId): Vector[Shape] =
    OracleModules.ParsedVisibility.toVector.sorted
      .map(Shape.Unit(_, OracleModules.oldidForm(state)))

  /** `list=watchlist` is a user's own (`ApiBase::getWatchlistUser`, `notloggedin`). */
  private val OwnWatchlist = "an anonymous reader has no watchlist"

  /** MediaWiki's example of another user's watchlist names an account the container lacks
    * (`ApiBase::getWatchlistUser`, `bad_wlowner`).
    */
  private val OtherWatchlist = "the example's wlowner has no account"
  private val OtherWatchlistExample = 6

  /** The refusals of the modules without a binding ([[RecordedModules]]), apart from [[entries]]
    * because a version scan does not observe them and would find these stale.
    */
  lazy val recorded: Vector[ExpectedRefusal] =
    val watchlist = WatchlistParams.meta.path
    val own = Shape.AllValues +:
      (OracleModules.snapshotPropValues(watchlist).toVector.flatten.map(Shape.PropValue(_)) ++
        (0 until OtherWatchlistExample).map(Shape.Example(_)))
    each(watchlist, "notloggedin", OwnWatchlist)(Reader.Anonymous)(own*) ++
      each(watchlist, "bad_wlowner", OtherWatchlist)(AllReaders*)(
        Shape.Example(OtherWatchlistExample)
      )

  val entries: Vector[ExpectedRefusal] = Vector(
    each("compare", MissingContent, HiddenText)(Reader.Anonymous, Reader.Sysop)(
      compared(Catalogue.TextHidden, Catalogue.Suppressed)*
    ),
    each("compare", NoSuchRevId, Archived)(Reader.Anonymous)(
      compared(Catalogue.DeletedPage, Catalogue.DeletedTextHidden)*
    ),
    each("parse", PermissionDenied, ParsedHidden)(Reader.Anonymous)(
      parsedVisibility(Catalogue.TextHidden)*
    ),
    each("parse", PermissionDenied, ParsedHidden)(Reader.Anonymous, Reader.Sysop)(
      parsedVisibility(Catalogue.Suppressed)*
    ),
    each("query+alldeletedrevisions", PermissionDenied, DeletedHistory)(Reader.Anonymous)(
      Shape.AllValues,
      Shape.Example(0),
      Shape.Example(1),
      Shape.PropValue("comment"),
      Shape.PropValue("content"),
      Shape.PropValue("parsedcomment")
    ),
    // The units that ask for a deleted revision's comment or content, in both forms (the editor's
    // rows and the run's pages).
    each("query+alldeletedrevisions", PermissionDenied, DeletedHistory)(Reader.Anonymous)(
      (for
        form <- Vector(Shape.MainForm, OracleModules.RunPrefixForm)
        label <- Vector(
          "comment",
          "commenthidden",
          "content",
          "parsedcomment",
          "slots",
          "texthidden"
        )
      yield Shape.Unit(label, form))*
    ),
    each("query+alldeletedrevisions", InvalidParamMix, ParseTree)(AllReaders*)(
      Shape.PropValue("parsetree")
    ),
    each("query+allrevisions", InvalidParamMix, ParseTree)(AllReaders*)(
      Shape.PropValue("parsetree")
    ),
    each("query+revisions", InvalidParamMix, ParseTree)(AllReaders*)(Shape.PropValue("parsetree")),
    each("query+info", InvalidParamMix, SinglePage)(AllReaders*)(
      Shape.PropValue("editintro"),
      Shape.PropValue("preloadcontent")
    ),
    each("query+recentchanges", PermissionDenied, PatrolFlag)(Reader.Anonymous)(
      Shape.Example(1),
      Shape.Unit("autopatrolled"),
      Shape.Unit("patrolled"),
      Shape.Unit("unpatrolled")
    ),
    each("query+siteinfo", "includeAllDenied", ShowAllDb)(AllReaders*)(Shape.Example(2))
  ).flatten
