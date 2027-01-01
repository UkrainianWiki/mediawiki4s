package ua.org.wikimedia.mediawiki4s.wikibase

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.WikiError
import ua.org.wikimedia.mediawiki4s.api.{ApiCall, ApiRequest, ApiResponse}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.modules.{BindingSupport, ModuleUnavailable}
import ua.org.wikimedia.mediawiki4s.query.Fields.{computed, optional, required}
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, Fields, Gate, KeyFailure, RowOf}
import ua.org.wikimedia.mediawiki4s.session.UserInfo.HighMultiValueLimit
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikibase.model.EntityLookup

import BindingSupport.*

/** The parameters of `action=wbgetentities` (Wikibase), generated from the Wikibase snapshot.
  * https://www.wikidata.org/wiki/Special:ApiHelp/wbgetentities
  *
  * `props` comes from the selected fields; a `props` set here is not sent and does not change what
  * the selection asks for (`BindingSupport.propParameter`).
  */
export generated.WbGetEntitiesParams

/** Response tier: selected.
  *
  * Entities by id (`byIds`) or by sitelink (`WbGetEntitiesParams().sites(…).titles(…)`): one
  * [[EntityLookup]] per entity in the wiki's order, `Found` with the selected fields as a named
  * tuple, `MissingId` or `MissingTitle` for what the wiki does not have. The terms, statements and
  * sitelinks are JSON as Wikibase sends them: this pack has no Wikibase data model. Every other
  * `wb*` module is reachable in the raw tier:
  * `wiki.request(WbEditEntityParams(data).id("Q101").toRequest)`. On a wiki without Wikibase the
  * call fails with `ModuleUnavailable("wbgetentities")`.
  *
  * The fields are decided from Wikibase's `GetEntities`, `ResultBuilder::addEntityRevision`,
  * `AddPageInfo` and the entity serializers on its master branch (commit `6dd7491`, 2026-12-12).
  * The server sends a found entity under the id that was asked for, and a missing one with its id
  * or its site and title. A selection of [[identity]] alone sends no `props`, so the server answers
  * with its default props, the whole entity: add [[info]] for a light check.
  * {{{
  * wiki.call(WbGetEntities.byIds(Seq("Q101"), WbGetEntities.identity ++ WbGetEntities.labels))
  * }}}
  */
object WbGetEntities:

  /** The title that was asked for and not found. */
  private[mediawiki4s] val MissingTitleKey: DeclaredKey[PageTitle] =
    DeclaredKey[PageTitle]("title")

  private val meta = WbGetEntitiesParams.meta

  /** Always sent for a found entity:
    *   - `id` and `entityType` (the key `type`: `item`, `property`, `lexeme`, …), which every
    *     entity serializer writes;
    *   - `redirectedFrom`, the id that was asked for when it redirects to this entity (the server
    *     follows it with the default `redirects=yes` and adds `redirects`, `from` and `to`); `None`
    *     for an id that is not a redirect, for which the server sends no `redirects`.
    */
  val identity: Fields[
    "id" *: "entityType" *: "redirectedFrom" *: EmptyTuple,
    String *: String *: Option[String] *: EmptyTuple
  ] =
    required[String]("id", Gate.Always) ++ required[String]("entityType", Gate.Always, "type") ++
      computed("redirectedFrom", Gate.Always)(entity =>
        optionalKey[ujson.Value](entity, "entity", "redirects").map(redirects =>
          requiredKey[String](objectOf(redirects, "redirects"), "redirects", "from")
        )
      )

  /** `props=info`: the entity's page and latest revision; `AddPageInfo::add` sets all five for
    * every found entity.
    */
  val info: Fields[
    "pageid" *: "ns" *: "title" *: "lastrevid" *: "modified" *: EmptyTuple,
    PageId *: Namespace *: PageTitle *: RevisionId *: Instant *: EmptyTuple
  ] =
    val gate = Gate.anyOf("info")
    required[PageId]("pageid", gate) ++
      required[Namespace]("ns", gate) ++
      required[PageTitle]("title", gate) ++
      required[RevisionId]("lastrevid", gate) ++
      required[Instant]("modified", gate)

  /** `props=labels`: the labels by language, each `{"language", "value"}`; `None` for an entity
    * type without labels (a lexeme's serializer writes `lemmas` instead).
    */
  val labels: Fields["labels" *: EmptyTuple, Option[ujson.Value] *: EmptyTuple] =
    optional[ujson.Value]("labels", Gate.anyOf("labels"))

  /** `props=descriptions`: the descriptions by language, as [[labels]]; `None` for an entity type
    * without descriptions (a lexeme).
    */
  val descriptions: Fields["descriptions" *: EmptyTuple, Option[ujson.Value] *: EmptyTuple] =
    optional[ujson.Value]("descriptions", Gate.anyOf("descriptions"))

  /** `props=aliases`: the aliases by language, each a list of `{"language", "value"}`; `None` for
    * an entity type without aliases (a lexeme, a media file's entity).
    */
  val aliases: Fields["aliases" *: EmptyTuple, Option[ujson.Value] *: EmptyTuple] =
    optional[ujson.Value]("aliases", Gate.anyOf("aliases"))

  /** `props=claims`: the statements by property id; `None` for an entity type that keeps its
    * statements under another key (a media file's entity sends `statements`, whatever the props).
    */
  val claims: Fields["claims" *: EmptyTuple, Option[ujson.Value] *: EmptyTuple] =
    optional[ujson.Value]("claims", Gate.anyOf("claims"))

  /** `props=sitelinks`: the sitelinks by site id, each `{"site", "title", "badges"}`; `None` for an
    * entity type without sitelinks (only an item has them).
    */
  val sitelinks: Fields["sitelinks" *: EmptyTuple, Option[ujson.Value] *: EmptyTuple] =
    optional[ujson.Value]("sitelinks", Gate.anyOf("sitelinks"))

  /** `props=sitelinks/urls`: [[sitelinks]] with each link's `url` as well (the server adds
    * `sitelinks` itself); the same field, so a selection takes one of the two.
    */
  val sitelinksUrls: Fields["sitelinks" *: EmptyTuple, Option[ujson.Value] *: EmptyTuple] =
    optional[ujson.Value]("sitelinks", Gate.anyOf("sitelinks/urls"))

  /** `props=datatype`: a property's data type (`string`, `wikibase-item`, …); `None` for any other
    * entity type, whose serializer has no `datatype`.
    */
  val datatype: Fields["datatype" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("datatype", Gate.anyOf("datatype"))

  /** What the module sends by default:
    * `info|sitelinks|aliases|labels|descriptions|claims|datatype`.
    */
  val default: Fields[
    "id" *: "entityType" *: "redirectedFrom" *: "pageid" *: "ns" *: "title" *: "lastrevid" *:
      "modified" *: "labels" *: "descriptions" *: "aliases" *: "claims" *: "sitelinks" *:
      "datatype" *: EmptyTuple,
    String *: String *: Option[String] *: PageId *: Namespace *: PageTitle *: RevisionId *:
      Instant *: Option[ujson.Value] *: Option[ujson.Value] *: Option[ujson.Value] *:
      Option[ujson.Value] *: Option[ujson.Value] *: Option[String] *: EmptyTuple
  ] = identity ++ info ++ labels ++ descriptions ++ aliases ++ claims ++ sitelinks ++ datatype

  /** The entities with these ids, with [[default]]. One request takes 50 ids, or 500 from an
    * account with `apihighlimits` (`session.UserInfo.multiValueLimit`): split a longer list by the
    * session's limit. The wiki refuses more than the account may send, as an `ApiError`. For no id
    * and for more than 500 the call fails inside `F`, sending nothing.
    */
  def byIds(ids: Seq[String]): ApiCall[Vector[EntityLookup[default.Row]]] = byIds(ids, default)

  /** The entities with these ids, with the selected fields; refused as `byIds(ids)` is. */
  def byIds[N <: Tuple, V <: Tuple](
      ids: Seq[String],
      fields: Fields[N, V]
  ): ApiCall[Vector[EntityLookup[RowOf[N, V]]]] =
    call(fields) {
      val name = wireName(meta, "ids")
      if ids.isEmpty then
        throw IllegalArgumentException(s"$name is empty: give WbGetEntities.byIds at least one id")
      if ids.size > HighMultiValueLimit then
        throw IllegalArgumentException(
          s"$name has ${ids.size} ids, at most $HighMultiValueLimit in one request: " +
            "split them over several requests"
        )
      WbGetEntitiesParams().ids(ids*)
    }

  /** The entities `params` name (`ids`, or `sites` with `titles`); the count is not checked. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: WbGetEntitiesParams
  ): ApiCall[Vector[EntityLookup[RowOf[N, V]]]] =
    call(fields)(params)

  private def call[N <: Tuple, V <: Tuple](fields: Fields[N, V])(
      params: => WbGetEntitiesParams
  ): ApiCall[Vector[EntityLookup[RowOf[N, V]]]] =
    new ApiCall[Vector[EntityLookup[RowOf[N, V]]]]:
      def request: ApiRequest = meta.request(propParameter(meta, "props", fields, params.toParams))
      def decode(response: ApiResponse): Vector[EntityLookup[RowOf[N, V]]] =
        KeyFailure.within(meta.name)(WbGetEntities.decode(fields, response))
      override def mapError(error: WikiError): WikiError = ModuleUnavailable.fromError(meta)(error)

  private def decode[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      response: ApiResponse
  ): Vector[EntityLookup[RowOf[N, V]]] =
    answerOf(response, "entities").value.valuesIterator.map { value =>
      val entity = objectOf(value, "entities")
      if !flagOf(entity, "missing") then EntityLookup.Found(fields.decode(entity))
      else
        optionalKey[String](entity, "entities", "id") match
          case Some(id) => EntityLookup.MissingId(id)
          case None     =>
            EntityLookup.MissingTitle(
              requiredKey[String](entity, "entities", "site"),
              MissingTitleKey.required(entity)
            )
    }.toVector
