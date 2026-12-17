package ua.org.wikimedia.mediawiki4s.oracle

/** A request the server is expected to refuse: its module, reader, shape and the `ApiError` code,
  * with the reason.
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

  /** `alldeletedrevisions` needs `deletedhistory`, which an anonymous reader lacks
    * (`ApiQueryAllDeletedRevisions::run`, `checkUserRightsAny`).
    */
  private val DeletedHistory = "an anonymous reader lacks deletedhistory"

  /** `parsetree` beside the slots the binding sends (`ApiQueryRevisionsBase::parseParameters`). */
  private val ParseTree = "parsetree is refused beside {prefix}slots"

  /** `inprop=preloadcontent` and `editintro` over several pages (`ApiQueryInfo.php:262-269`). */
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

  val entries: Vector[ExpectedRefusal] = Vector(
    each("query+alldeletedrevisions", PermissionDenied, DeletedHistory)(Reader.Anonymous)(
      Shape.AllValues,
      Shape.Example(0),
      Shape.Example(1),
      Shape.PropValue("comment"),
      Shape.PropValue("content"),
      Shape.PropValue("parsedcomment"),
      Shape.Unit("comment"),
      Shape.Unit("commenthidden"),
      Shape.Unit("content"),
      Shape.Unit("parsedcomment"),
      Shape.Unit("slots"),
      Shape.Unit("texthidden")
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
