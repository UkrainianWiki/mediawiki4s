package ua.org.wikimedia.mediawiki4s.wikibase

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki}
import ua.org.wikimedia.mediawiki4s.api.{ApiResponse, ParamValue}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.modules.{
  BindingStyle,
  BindingSupport,
  DeclaredKeyUses,
  IdKeyCheck,
  ModuleMeta,
  ModuleUnavailable,
  SetSnapshot
}
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.wikibase.model.{EntityLookup, WbSearchHit, WbSearchPage}

import java.nio.file.Path
import java.time.Instant
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

/** The response sides of the Wikibase pack, scripted on hand-built answers whose keys follow
  * Wikibase's PHP source (`GetEntities`, `ResultBuilder`, `AddPageInfo`, the entity serializers,
  * `SearchEntities` and its search controllers).
  */
class WikibaseBindingsSpec extends AnyFlatSpec with Matchers:

  private val snapshot = SetSnapshot("wikibase")

  private def wiki(backend: ScriptedBackend[Identity]) = Wiki(TestWiki.config, backend)

  private def response(json: String): ApiResponse = ApiResponse(ujson.read(json), Nil, None, true)

  private def at(text: String) = Instant.parse(text)

  /** The entity of a `Found`; any other lookup fails the spec. */
  private def found[R](lookup: EntityLookup[R]): R = lookup match
    case EntityLookup.Found(entity) => entity
    case other                      => fail(s"not found: $other")

  /** The entity of an answer of one lookup, which must be `Found`. */
  private def onlyFound[R](lookups: Vector[EntityLookup[R]]): R = lookups match
    case Vector(lookup) => found(lookup)
    case other          => fail(s"not one lookup: $other")

  private val unknownAction =
    """{"errors":[{"code":"badvalue","text":"x","module":"main"}]}"""

  // WbGetEntities

  private def get(pairs: (String, String)*)(reply: Reply) =
    Step.api(Seq("action" -> "wbgetentities") ++ pairs*)(reply)

  private val DefaultProps = "aliases|claims|datatype|descriptions|info|labels|sitelinks"

  private val pageInfo =
    """"pageid":101,"ns":0,"title":"Q101","lastrevid":5001,"modified":"2026-01-02T03:04:05Z""""

  "WbGetEntities" should "tell a found entity from a missing one and keep its content as JSON" in {
    val backend = ScriptedBackend.sync(
      get("ids" -> "Q101|Q102", "props" -> "info|labels")(
        Reply.json(
          s"""{"entities":{"Q101":{$pageInfo,"type":"item","id":"Q101",""" +
            """"labels":{"en":{"language":"en","value":"Example item"}}},""" +
            """"Q102":{"id":"Q102","missing":""}},"success":1}"""
        )
      )
    )
    val fields = WbGetEntities.identity ++ WbGetEntities.info ++ WbGetEntities.labels
    val result = wiki(backend).call(WbGetEntities.byIds(Seq("Q101", "Q102"), fields))
    result should have size 2
    val e = found(result.head)
    (e.id, e.entityType, e.redirectedFrom) shouldBe ("Q101", "item", None)
    (e.pageid, e.ns, e.title, e.lastrevid, e.modified) shouldBe
      (PageId(101), Namespace.Main, "Q101", RevisionId(5001), at("2026-01-02T03:04:05Z"))
    e.labels.get("en")("value").str shouldBe "Example item"
    result(1) shouldBe EntityLookup.MissingId("Q102")
    backend.assertExhausted()
  }

  it should "send the default props and read every field of an item and a property" in {
    val backend = ScriptedBackend.sync(
      get("ids" -> "Q101|P101|Q102", "props" -> DefaultProps)(
        Reply.fixture("/wikibase", "entities")
      )
    )
    val result = wiki(backend).call(WbGetEntities.byIds(Seq("Q101", "P101", "Q102")))
    result.map {
      case EntityLookup.Found(e) => e.id
      case other                 => other.toString
    } shouldBe Vector("Q101", "P101", "MissingId(Q102)")
    val item = found(result(0))
    val property = found(result(1))
    (item.entityType, item.datatype, item.lastrevid) shouldBe ("item", None, RevisionId(5001))
    item.descriptions.get("en")("value").str shouldBe "an example"
    item.aliases.get("en")(0)("value").str shouldBe "Example alias"
    item.claims.get("P101")(0)("mainsnak")("datavalue")("value").str shouldBe "Example value"
    item.sitelinks.get("examplewiki")("title").str shouldBe "Example page"
    (property.entityType, property.datatype, property.ns, property.title) shouldBe
      ("property", Some("string"), Namespace(120), PageTitle("Property:P101"))
    property.sitelinks shouldBe None
    property.aliases shouldBe Some(ujson.Obj())
    backend.assertExhausted()
  }

  it should "read a lookup by site and title that found nothing" in {
    val backend = ScriptedBackend.sync(
      get("sites" -> "examplewiki", "titles" -> "Missing page", "props" -> "info")(
        Reply.json(
          """{"entities":{"-1":{"site":"examplewiki","title":"Missing page","missing":""}},"success":1}"""
        )
      )
    )
    val params = WbGetEntitiesParams().sites("examplewiki").titles(PageTitle("Missing page"))
    val result =
      wiki(backend).call(WbGetEntities(WbGetEntities.identity ++ WbGetEntities.info, params))
    result shouldBe Vector(EntityLookup.MissingTitle("examplewiki", PageTitle("Missing page")))
    backend.assertExhausted()
  }

  it should "name the id a redirect was followed from" in {
    val answer = response(
      s"""{"entities":{"Q103":{$pageInfo,"redirects":{"from":"Q103","to":"Q101"},""" +
        """"type":"item","id":"Q101"}},"success":1}"""
    )
    val e = onlyFound(
      WbGetEntities(WbGetEntities.identity ++ WbGetEntities.info, WbGetEntitiesParams().ids("Q103"))
        .decode(answer)
    )
    (e.id, e.redirectedFrom, e.pageid) shouldBe ("Q101", Some("Q103"), PageId(101))
  }

  it should "read as None the terms, statements and sitelinks an entity type does not have" in {
    val lexeme = response(
      """{"entities":{"L101":{"type":"lexeme","id":"L101","lemmas":{"en":{"language":"en",""" +
        """"value":"example"}},"claims":{}},"M101":{"type":"mediainfo","id":"M101",""" +
        """"labels":{},"descriptions":{},"statements":{}}},"success":1}"""
    )
    val terms = WbGetEntities.identity ++ WbGetEntities.labels ++ WbGetEntities.descriptions ++
      WbGetEntities.aliases ++ WbGetEntities.claims ++ WbGetEntities.sitelinks ++
      WbGetEntities.datatype
    val rows = WbGetEntities(terms, WbGetEntitiesParams().ids("L101", "M101")).decode(lexeme)
    rows.collect { case EntityLookup.Found(e) =>
      (e.id, e.labels, e.descriptions, e.aliases, e.claims, e.sitelinks, e.datatype)
    } shouldBe Vector(
      ("L101", None, None, None, Some(ujson.Obj()), None, None),
      ("M101", Some(ujson.Obj()), Some(ujson.Obj()), None, None, None, None)
    )
  }

  it should "read the sitelinks with their addresses for sitelinks/urls" in {
    val backend = ScriptedBackend.sync(
      get("ids" -> "Q101", "props" -> "sitelinks/urls")(
        Reply.json(
          """{"entities":{"Q101":{"type":"item","id":"Q101","sitelinks":{"examplewiki":""" +
            """{"site":"examplewiki","title":"Example page","badges":[],""" +
            """"url":"https://example.org/wiki/Example_page"}}}},"success":1}"""
        )
      )
    )
    val fields = WbGetEntities.identity ++ WbGetEntities.sitelinksUrls
    val e = onlyFound(wiki(backend).call(WbGetEntities.byIds(Seq("Q101"), fields)))
    e.sitelinks.get("examplewiki")("url").str shouldBe "https://example.org/wiki/Example_page"
    backend.assertExhausted()
  }

  it should "not send the caller's own props: the selection decides" in {
    val call = WbGetEntities(
      WbGetEntities.identity ++ WbGetEntities.labels,
      WbGetEntitiesParams().ids("Q101").props(WbGetEntitiesParams.Props.Claims).languages("en")
    )
    call.request.params shouldBe Vector(
      "props" -> ParamValue.Multi(Seq("labels")),
      "ids" -> ParamValue.Multi(Seq("Q101")),
      "languages" -> ParamValue.Multi(Seq("en"))
    )
    call.request.action shouldBe "wbgetentities"
    (call.request.post, call.request.write, call.request.token) shouldBe (false, false, None)
  }

  it should "fail inside F for no id and for more than 500, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val w = wiki(backend)
    val none = WbGetEntities.byIds(Nil)
    val tooMany = WbGetEntities.byIds((1 to 501).map(i => s"Q$i"), WbGetEntities.identity)
    val most = WbGetEntities.byIds((1 to 500).map(i => s"Q$i"))
    (the[IllegalArgumentException] thrownBy w.call(none)).getMessage should startWith(
      "ids is empty"
    )
    (the[IllegalArgumentException] thrownBy w.call(tooMany)).getMessage should
      startWith("ids has 501 ids, at most 500")
    most.request.params.toMap.apply("ids") shouldBe
      ParamValue.Multi((1 to 500).map(i => s"Q$i"))
    backend.sent shouldBe empty
    backend.assertExhausted()
  }

  it should "fail with ModuleUnavailable on a wiki without Wikibase" in {
    val backend = ScriptedBackend.sync(
      get("ids" -> "Q101", "props" -> DefaultProps)(Reply.json(unknownAction))
    )
    val e = the[ModuleUnavailable] thrownBy wiki(backend).call(WbGetEntities.byIds(Seq("Q101")))
    e shouldBe ModuleUnavailable("wbgetentities")
    e.getCause shouldBe an[ApiError]
    backend.assertExhausted()
  }

  it should "keep any other error as it is" in {
    val backend = ScriptedBackend.sync(
      get("ids" -> "X1", "props" -> DefaultProps)(
        Reply.json("""{"errors":[{"code":"no-such-entity","text":"x","module":"wbgetentities"}]}""")
      )
    )
    (the[ApiError] thrownBy wiki(backend).call(WbGetEntities.byIds(Seq("X1")))).code shouldBe
      "no-such-entity"
    backend.assertExhausted()
  }

  it should "fail loudly, naming the field, for an entity without a selected field" in {
    val call = WbGetEntities(
      WbGetEntities.identity ++ WbGetEntities.info,
      WbGetEntitiesParams().ids("Q101")
    )
    val noRevision = the[NoSuchElementException] thrownBy call.decode(
      response(
        """{"entities":{"Q101":{"pageid":101,"ns":0,"title":"Q101",""" +
          """"modified":"2026-01-02T03:04:05Z","type":"item","id":"Q101"}}}"""
      )
    )
    noRevision.getMessage should include("lastrevid")
    val noTitle = the[IllegalArgumentException] thrownBy call.decode(
      response("""{"entities":{"-1":{"site":"examplewiki","missing":""}}}""")
    )
    noTitle.getMessage shouldBe
      """wbgetentities: key title is absent in {"site":"examplewiki","missing":""}"""
    val noAnswer = the[IllegalArgumentException] thrownBy call.decode(response("""{"success":1}"""))
    noAnswer.getMessage should include("entities")
  }

  it should "not compile a read of a field that was not selected or a duplicate selection" in {
    typeCheckErrors(
      """WbGetEntities.byIds(Seq("Q1"), WbGetEntities.identity).decode(response("{}")).collect { case EntityLookup.Found(e) => e.labels }"""
    ).head.message should include("value labels is not a member of")
    typeCheckErrors("WbGetEntities.labels ++ WbGetEntities.labels").head.message should
      include("selected twice")
    typeCheckErrors("WbGetEntities.sitelinks ++ WbGetEntities.sitelinksUrls").head.message should
      include("selected twice")
  }

  // WbSearchEntities

  private def search(pairs: (String, String)*)(reply: Reply) =
    Step.api(
      Seq("action" -> "wbsearchentities", "search" -> "example", "language" -> "en") ++ pairs*
    )(reply)

  "WbSearchEntities" should "decode a page of hits and the continuation value" in {
    val backend = ScriptedBackend.sync(
      search("limit" -> "2")(Reply.fixture("/wikibase", "search"))
    )
    val p = wiki(backend).call(WbSearchEntities(WbSearchEntitiesParams("example", "en").limit(2)))
    p.hits.map(h => (h.id, h.label, h.matchType)) shouldBe Vector(
      ("Q101", Some("Example item"), "label"),
      ("Q103", Some("Example item two"), "label")
    )
    p.hits.head shouldBe WbSearchHit(
      id = "Q101",
      title = PageTitle("Q101"),
      pageId = Some(PageId(101)),
      conceptUri = "http://www.example.org/entity/Q101",
      url = "//www.example.org/wiki/Q101",
      label = Some("Example item"),
      description = Some("an example"),
      matchType = "label",
      matchLanguage = Some("en"),
      matchText = "Example item"
    )
    p.hits(1).description shouldBe None
    p.next shouldBe Some(2L)
    backend.assertExhausted()
  }

  it should "send the limit max, and read a last page without a continuation" in {
    val backend = ScriptedBackend.sync(
      search("limit" -> "max")(
        Reply.json("""{"searchinfo":{"search":"example"},"search":[],"success":1}""")
      )
    )
    wiki(backend).call(WbSearchEntities("example", "en")) shouldBe WbSearchPage(Vector.empty, None)
    backend.assertExhausted()
  }

  it should "read a hit without terms, one matched by its id and one without a page" in {
    val answer = response(
      """{"search":[{"id":"Q104","title":"Q104","pageid":0,""" +
        """"concepturi":"http://www.example.org/entity/Q104","repository":"local",""" +
        """"url":"//www.example.org/wiki/Q104","display":{},"match":{"type":"entityId",""" +
        """"text":"Q104"},"aliases":["Q104"]},{"id":"P104","title":"Property:P104",""" +
        """"pageid":null,"concepturi":"http://www.example.org/entity/P104",""" +
        """"url":"//www.example.org/wiki/Property:P104","display":{},""" +
        """"match":{"type":"alias","language":"en","text":"Example"},"aliases":["Example"]}],""" +
        """"search-continue":50,"success":1}"""
    )
    val p = WbSearchEntities("Q104", "en").decode(answer)
    p.hits.map(h =>
      (h.id, h.pageId, h.label, h.description, h.matchType, h.matchLanguage, h.matchText)
    ) shouldBe Vector(
      ("Q104", None, None, None, "entityId", None, "Q104"),
      ("P104", None, None, None, "alias", Some("en"), "Example")
    )
    p.next shouldBe Some(50L)
  }

  it should "send its own request, without the caller's props" in {
    val call = WbSearchEntities(
      WbSearchEntitiesParams("example", "en")
        .props()
        .`type`(WbSearchEntitiesParams.Type.Property)
        .continue(7L)
    )
    call.request.action shouldBe "wbsearchentities"
    call.request.params shouldBe Vector(
      "search" -> Single("example"),
      "language" -> Single("en"),
      "type" -> Single("property"),
      "continue" -> Single("7"),
      "limit" -> Single("max")
    )
    (call.request.post, call.request.write, call.request.token) shouldBe (false, false, None)
  }

  it should "fail with ModuleUnavailable on a wiki without Wikibase" in {
    val backend = ScriptedBackend.sync(search("limit" -> "max")(Reply.json(unknownAction)))
    the[ModuleUnavailable] thrownBy wiki(backend).call(WbSearchEntities("example", "en")) shouldBe
      ModuleUnavailable("wbsearchentities")
    backend.assertExhausted()
  }

  it should "fail loudly, naming the key, for a hit without an id or an answer without hits" in {
    val noId = the[IllegalArgumentException] thrownBy WbSearchEntities("example", "en").decode(
      response(
        """{"search":[{"title":"Q1","pageid":1,"concepturi":"c","url":"u",""" +
          """"match":{"type":"label","language":"en","text":"x"}}]}"""
      )
    )
    noId.getMessage should include("key id is absent")
    val noText = the[IllegalArgumentException] thrownBy WbSearchEntities("example", "en").decode(
      response(
        """{"search":[{"id":"Q1","title":"Q1","pageid":1,"concepturi":"c","url":"u",""" +
          """"match":{"type":"label"}}]}"""
      )
    )
    noText.getMessage should include("key text is absent")
    val noTitle = the[IllegalArgumentException] thrownBy WbSearchEntities("example", "en").decode(
      response("""{"search":[{"id":"Q1","match":{}}]}""")
    )
    noTitle.getMessage shouldBe
      """wbsearchentities: key search[].title is absent in {"id":"Q1","match":{}}"""
    val noHits = the[IllegalArgumentException] thrownBy
      WbSearchEntities("example", "en").decode(response("""{"success":1}"""))
    noHits.getMessage should include("search")
  }

  // Against the snapshot

  "the bindings" should "send only what the snapshot lists" in {
    def check(path: String, params: Vector[(String, ParamValue)]) =
      withClue(path)(
        ParamInfoOracle.violations(path, params, Seq(snapshot.info(path))) shouldBe empty
      )
    val every = WbGetEntities.identity ++ WbGetEntities.info ++ WbGetEntities.labels ++
      WbGetEntities.descriptions ++ WbGetEntities.aliases ++ WbGetEntities.claims ++
      WbGetEntities.datatype ++ WbGetEntities.sitelinksUrls
    check(
      "wbgetentities",
      WbGetEntities(
        every,
        WbGetEntitiesParams()
          .ids("Q101")
          .redirects(WbGetEntitiesParams.Redirects.No)
          .languages("en")
          .languagefallback()
          .sitefilter("examplewiki")
      ).request.params
    )
    check("wbgetentities", WbGetEntities.byIds(Seq("Q101"), WbGetEntities.default).request.params)
    check(
      "wbgetentities",
      WbGetEntities(
        WbGetEntities.identity ++ WbGetEntities.sitelinks,
        WbGetEntitiesParams().sites("examplewiki").titles(PageTitle("Example page")).normalize()
      ).request.params
    )
    check(
      "wbsearchentities",
      WbSearchEntities(
        WbSearchEntitiesParams("example", "en")
          .limit(2)
          .continue(2L)
          .strictlanguage()
          .`type`(WbSearchEntitiesParams.Type.Lexeme)
          .profile(WbSearchEntitiesParams.Profile.Language)
      ).request.params
    )
    check("wbsearchentities", WbSearchEntities("example", "en").request.params)
    check("query+wbentityusage", WbEntityUsage().params)
    check(
      "query+wbentityusage",
      WbEntityUsage(
        WbEntityUsageParams()
          .aspect(WbEntityUsageParams.Aspect.C)
          .entities("Q101")
          .limit(2)
          .prop(WbEntityUsageParams.Prop.Url)
      ).params
    )
  }

  // The binding style, as BindingStyleSpec checks it for core

  private val files: Vector[Path] = BindingStyle.bindingFiles(
    BindingStyle.sourceDir(
      "api/ext-wikibase",
      "src/main/scala/ua/org/wikimedia/mediawiki4s/wikibase"
    )
  )

  private val objects: Vector[Class[?]] =
    BindingStyle.bindingObjects(files, "ua.org.wikimedia.mediawiki4s.wikibase")

  "Each binding of the pack" should "state its response tier once, on a line of its own" in {
    BindingStyle.statedTiers(files) shouldBe Map(
      "WbEntityUsage" -> "fixed",
      "WbGetEntities" -> "selected",
      "WbSearchEntities" -> "fixed"
    )
  }

  it should "have no default argument: overloads instead" in {
    BindingStyle.defaultArguments(objects) shouldBe empty
  }

  private val limitForms: Map[String, () => Vector[(String, ParamValue)]] = Map(
    "WbEntityUsage.apply()" -> (() => WbEntityUsage().params),
    "WbEntityUsage.apply(WbEntityUsageParams)" ->
      (() => WbEntityUsage(WbEntityUsageParams().entities("Q101")).params),
    "WbSearchEntities.apply(String, String)" ->
      (() => WbSearchEntities("example", "en").request.params),
    "WbSearchEntities.apply(WbSearchEntitiesParams)" ->
      (() =>
        WbSearchEntities(WbSearchEntitiesParams("example", "en").strictlanguage()).request.params
      )
  )

  it should "send the limit max from every entry point of a module with a limit" in {
    def hasLimit(meta: ModuleMeta) = meta.parameters.exists(_.name == "limit")
    val withLimit = BindingStyle
      .entryPoints(objects)
      .filter(e =>
        objects
          .find(BindingStyle.simpleName(_) == e.objectName)
          .flatMap(BindingStyle.metaOf)
          .exists(hasLimit)
      )
      .map(_.key)
      .toSet
    withLimit shouldBe limitForms.keySet
    val wrong = limitForms.toSeq.flatMap { (label, sent) =>
      val meta = BindingStyle
        .metaOf(objects.find(c => label.startsWith(BindingStyle.simpleName(c) + ".")).get)
        .get
      val name = BindingSupport.wireName(meta, "limit")
      val limit = sent().collectFirst { case (`name`, value) => value }
      Option.when(limit != Some(Single("max")))(s"$label: $name is $limit")
    }
    wrong shouldBe empty
  }

  it should "list the other entry points: WbGetEntities', whose module has no limit" in {
    BindingStyle.entryPoints(objects).map(_.key).toSet -- limitForms.keySet shouldBe Set(
      "WbGetEntities.apply(Fields, WbGetEntitiesParams)",
      "WbGetEntities.byIds(Seq)",
      "WbGetEntities.byIds(Seq, Fields)"
    )
  }

  it should "read every id key as the kind id-keys.tsv gives it" in {
    val fields = IdKeyCheck.fields(objects)
    val modules = snapshot.paths.toSet
    fields.map(_.module).toSet should not be empty
    IdKeyCheck.mismatches(fields, IdKeyCheck.lines, IdKeyCheck.LeftOut) shouldBe empty
    IdKeyCheck.unused(fields, IdKeyCheck.lines, modules, wildcards = false) shouldBe empty
    IdKeyCheck.staleLeftOut(fields, IdKeyCheck.LeftOut, modules) shouldBe empty
  }

  it should "read no key that it does not declare, the pack's models too" in {
    DeclaredKeyUses.problems(
      Seq(
        BindingStyle
          .sourceDir("api/ext-wikibase", "src/main/scala/ua/org/wikimedia/mediawiki4s/wikibase")
      ),
      objects
    ) shouldBe empty
  }
