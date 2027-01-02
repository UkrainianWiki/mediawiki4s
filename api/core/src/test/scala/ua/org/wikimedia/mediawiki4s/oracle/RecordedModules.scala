package ua.org.wikimedia.mediawiki4s.oracle

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.modules.generated.{
  AllImagesParams,
  BlocksParams,
  FileArchiveParams,
  ProtectedTitlesParams,
  QueryPageParams,
  WatchlistParams
}

/** The read modules the oracle observes without a binding, whose facts go to
  * `target/response-oracle/{path}.json` as a bound module's do: each built from its generated
  * metadata and the few things that metadata does not say ([[ByHand]]). Nothing is claimed of them
  * and nothing judged, so a run finds only a module without a kept row, an unexpected refusal and a
  * state that labels nothing ([[OracleRun.RecordedRun]]).
  *
  * A module leaves this table when it gets a binding, whose entry in [[OracleModules]] takes over;
  * `RecordedModulesSpec` fails while it is in both.
  */
object RecordedModules:

  /** What a module's metadata does not say.
    *
    * @param rows
    *   where its rows sit in an answer
    * @param identityValues
    *   the prop values that make a row tell its own seeded state ([[OracleModule.identityValues]])
    * @param excludedValues
    *   the prop values the server refuses together with the others, for every reader
    * @param restrictedValues
    *   the prop values the server refuses to an anonymous reader, the whole request with them
    * @param maps
    *   the objects keyed by data, whose keys are written as `{}` ([[OracleModule.maps]])
    * @param params
    *   the parameters that find the seeded rows
    */
  final case class ByHand(
      rows: KeyPath,
      identityValues: Set[String],
      excludedValues: Set[String],
      restrictedValues: Set[String],
      maps: Set[KeyPath],
      params: Seeded => Vector[(String, ParamValue)]
  )

  private val Query = "query"
  private val LimitName = "limit"
  private val MaxLimit = "max"

  /** The module's entry: no units, and its one request with every prop value it may be asked, or as
    * it is when it has no prop parameter, with the limit at its most. A prop module is asked over
    * the seeded titles, and the same titles without it are its baseline. MediaWiki's examples of
    * any other module are sent as they are. A module that is neither a prop, a list nor a meta
    * module is refused.
    */
  def of(meta: ModuleMeta, byHand: ByHand): OracleModule =
    val submodule = meta.group match
      case ModuleGroup.Prop => "prop"
      case ModuleGroup.List => "list"
      case ModuleGroup.Meta => "meta"
      case other => throw IllegalArgumentException(s"${meta.path} is no query module: $other")
    val overPages = meta.group == ModuleGroup.Prop
    val propParameter = OracleModules.snapshotPropParameter(meta.path)
    val limit = meta.parameters.find(_.name == LimitName).map(_.wireName -> Single(MaxLimit))
    def pageSet(seeded: Seeded): Vector[(String, ParamValue)] =
      if overPages then Vector(OracleModules.titleSet(seeded)) else Vector.empty
    def request(seeded: Seeded, reader: Reader): ApiRequest =
      val values = valuesOf(meta.path).filterNot(value =>
        byHand.excludedValues(value) ||
          reader == Reader.Anonymous && byHand.restrictedValues(value)
      )
      ApiRequest(
        Query,
        Vector(submodule -> Multi(Seq(meta.name))) ++ pageSet(seeded) ++ byHand.params(seeded) ++
          limit ++ propParameter.map(_ -> Multi(values))
      )
    OracleModule(
      path = meta.path,
      rows = Some(byHand.rows),
      propParameter = propParameter,
      units = _ => Vector.empty,
      baseline = seeded => Option.when(overPages)(ApiRequest(Query, pageSet(seeded))),
      allValues = (seeded, reader) => Some(request(seeded, reader)),
      restrictedValues = byHand.restrictedValues,
      excludedValues = byHand.excludedValues,
      identityValues = byHand.identityValues,
      propDefaults = OracleModules.defaultsOf(meta.path),
      targets = pageSet,
      targetParams = if overPages then OracleModules.PageSetParams else Set.empty,
      exampleTarget = OracleModules.exampleTargetOf(meta),
      maps = byHand.maps
    )

  private def valuesOf(path: String): Vector[String] =
    OracleModules.snapshotPropValues(path).getOrElse(Vector.empty)

  /** The prop parameter's values in the snapshot; empty for a module without one. */
  def propValues(module: OracleModule): Vector[String] = valuesOf(module.path)

  private val User = "user"

  /** The values that bring a change's `revid`, or the `logid` of a log row, whose `revid` is 0. */
  private val ChangeIdentity = Set("ids", "loginfo")

  /** `faprop` of what an anonymous reader may not see of any deleted file: the request is refused
    * (`ApiQueryFilearchive::execute`, `deletedhistory`, and `deletedtext` or `undelete`).
    */
  private val DeletedFileRights = Set("description", "parseddescription", "metadata")

  /** A special page whose rows come with a timestamp, and whose rows the seeding's pages are. The
    * container computes it at the request: a wiki with `$wgMiserMode` answers it from a cache.
    */
  private val LiveSpecialPage = "Ancientpages"

  /** The start of the run's file names, which both file lists take with its spaces. */
  private def filePrefix(seeded: Seeded): ParamValue =
    Single(Seeder.fileNamePrefix(seeded.prefix))

  /** The seeding's start, where a list from the newest row back ends. */
  private def since(seeded: Seeded): ParamValue = Single(ParamsSupport.instant(seeded.since))

  private def rows(path: String): KeyPath = KeyPath.parse(path)

  /** The states made for these modules, each with the path of the module whose rows must show it: a
    * row of another one (a page that `querypage` lists too) is no evidence that the seeding worked.
    */
  val shownBy: Map[StateId, String] = Map(
    Catalogue.PartialBlock -> BlocksParams.meta.path,
    Catalogue.RangeBlock -> BlocksParams.meta.path,
    Catalogue.EndlessBlock -> BlocksParams.meta.path,
    Catalogue.Watched -> WatchlistParams.meta.path,
    Catalogue.WatchedUntil -> WatchlistParams.meta.path,
    Catalogue.WatchedChanged -> WatchlistParams.meta.path,
    Catalogue.WatchedSuppressed -> WatchlistParams.meta.path,
    Catalogue.TitleProtected -> ProtectedTitlesParams.meta.path,
    Catalogue.TitleProtectedUntil -> ProtectedTitlesParams.meta.path,
    Catalogue.DeletedFile -> FileArchiveParams.meta.path,
    Catalogue.DeletedFilePartsHidden -> FileArchiveParams.meta.path,
    Catalogue.DeletedFilePartsSuppressed -> FileArchiveParams.meta.path
  )

  /** The modules, in path order. */
  val all: Vector[OracleModule] = Vector(
    of(
      AllImagesParams.meta,
      ByHand(
        rows("query.allimages[]"),
        identityValues = Set.empty,
        excludedValues = Set.empty,
        restrictedValues = Set.empty,
        maps = Set(rows("query.allimages[].extmetadata"), rows("query.allimages[].thumburls")),
        params = seeded => Vector("aiprefix" -> filePrefix(seeded))
      )
    ),
    of(
      BlocksParams.meta,
      ByHand(
        rows("query.blocks[]"),
        identityValues = Set(User),
        excludedValues = Set.empty,
        restrictedValues = Set.empty,
        maps = Set.empty,
        params = seeded => Vector("bkend" -> since(seeded))
      )
    ),
    of(
      FileArchiveParams.meta,
      ByHand(
        rows("query.filearchive[]"),
        identityValues = Set.empty,
        excludedValues = Set.empty,
        restrictedValues = DeletedFileRights,
        maps = Set.empty,
        params = seeded => Vector("faprefix" -> filePrefix(seeded))
      )
    ),
    of(
      ProtectedTitlesParams.meta,
      ByHand(
        rows("query.protectedtitles[]"),
        identityValues = Set.empty,
        excludedValues = Set.empty,
        restrictedValues = Set.empty,
        maps = Set.empty,
        params = seeded => Vector("ptend" -> since(seeded))
      )
    ),
    of(
      QueryPageParams.meta,
      ByHand(
        rows("query.querypage.results[]"),
        identityValues = Set.empty,
        excludedValues = Set.empty,
        restrictedValues = Set.empty,
        maps = Set.empty,
        params = _ => Vector("qppage" -> Single(LiveSpecialPage))
      )
    ),
    of(
      WatchlistParams.meta,
      ByHand(
        rows("query.watchlist[]"),
        identityValues = ChangeIdentity,
        excludedValues = Set.empty,
        restrictedValues = Set.empty,
        maps = Set.empty,
        params = seeded => Vector("wlend" -> since(seeded))
      )
    )
  )
