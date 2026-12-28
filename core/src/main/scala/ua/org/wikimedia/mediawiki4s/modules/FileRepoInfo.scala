package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.api.{ApiCall, ApiRequest, ApiResponse}
import ua.org.wikimedia.mediawiki4s.model.FileRepositoryInfo
import ua.org.wikimedia.mediawiki4s.title.{FileRepository, FileRules}

/** The parameters of `meta=filerepoinfo`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Filerepoinfo
  */
export generated.FileRepoInfoParams

/** Response tier: fixed (`model.FileRepositoryInfo`).
  *
  * There is no `FileRepoInfo(params)`: a row needs the names and the addresses, which another
  * `friprop` may leave out. The raw tier has them (`FileRepoInfoParams`).
  */
object FileRepoInfo:

  /** Every place where the wiki finds files, in its order. */
  def apply(): ApiCall[Vector[FileRepositoryInfo]] =
    ApiCall(ApiRequest("query", Vector("meta" -> Single("filerepoinfo"))))(repositories)

  /** Where the wiki has its files and in which sizes it shows them, for pages without a wiki
    * (`meta=filerepoinfo|siteinfo`, `siprop=general|defaultoptions`). No wiki tells in which widths
    * it makes pictures (`$wgThumbnailSteps`): a place on the servers of Wikimedia, Commons for a
    * wiki elsewhere too, has those of Wikimedia, any other one MediaWiki's own rules. Nor does a
    * wiki tell its page for uploads.
    */
  def rules(): ApiCall[FileRules] =
    val props =
      SiteInfoParams().prop(SiteInfoParams.Prop.General, SiteInfoParams.Prop.Defaultoptions)
    ApiCall(
      ApiRequest("query", ("meta" -> Multi(Seq("filerepoinfo", "siteinfo"))) +: props.toParams)
    ): response =>
      val places = repositories(response)
      val isWikimedia = places.exists(place => place.isLocal && isOnWikimedia(place))
      FileRules(
        repositories = places.map(place => place.name -> repositoryOf(place)).toMap,
        defaultWidth = defaultWidth(ujson.Obj(response.body("query").obj)),
        largestDrawing =
          if isWikimedia then FileRules.WikimediaLargestDrawing else FileRules.LargestDrawing,
        uploadPage = None
      )

  private def repositoryOf(place: FileRepositoryInfo): FileRepository =
    if isOnWikimedia(place) then FileRepository.ofWikimedia(place.url, place.thumbUrl)
    else FileRepository(place.url, place.thumbUrl)

  private def isOnWikimedia(place: FileRepositoryInfo): Boolean =
    OnWikimedia.findPrefixOf(place.thumbUrl).isDefined

  private val OnWikimedia = """(?:https?:)?//[\w.-]+\.wikimedia\.org/""".r

  /** `$wgThumbLimits` at the option `thumbsize`, as MediaWiki comes. */
  private val DefaultWidth = 250

  /** The width of the option `thumbsize` among those that the wiki offers. */
  private def defaultWidth(query: ujson.Obj): Int =
    val width = for
      options <- query.value.get("defaultoptions").flatMap(_.objOpt)
      chosen <- options.get("thumbsize").flatMap(wholeOf)
      offered <- query("general").obj.get("thumblimits")
      width <- offered match
        case ujson.Arr(widths) => widths.lift(chosen)
        case byKey             => byKey.objOpt.flatMap(_.get(chosen.toString))
    yield width.num.toInt
    width.getOrElse(DefaultWidth)

  private def wholeOf(value: ujson.Value): Option[Int] =
    value.numOpt.map(_.toInt).orElse(value.strOpt.flatMap(_.toIntOption))

  private def repositories(response: ApiResponse): Vector[FileRepositoryInfo] =
    response
      .body("query")("repos")
      .arr
      .toVector
      .map: place =>
        // The two addresses that a repository may leave out are those that it then uses.
        val url = present(place, "url").getOrElse(place("rootUrl").str)
        FileRepositoryInfo(
          name = place("name").str,
          displayName = place("displayname").str,
          isLocal = place("local").bool,
          url = url,
          thumbUrl = present(place, "thumbUrl").getOrElse(s"$url/thumb")
        )

  private def present(place: ujson.Value, key: String): Option[String] =
    place.obj.get(key).flatMap(_.strOpt)
