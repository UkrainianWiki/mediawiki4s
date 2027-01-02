package ua.org.wikimedia.mediawiki4s.modules

import java.util.concurrent.atomic.AtomicInteger

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.{Wiki, WikiError}
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, PropModule}
import ua.org.wikimedia.mediawiki4s.testkit.{ScriptedBackend, TestWiki}
import ua.org.wikimedia.mediawiki4s.title.{File, Namespace, PageRef, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

import BindingSupport.{
  FixedRows,
  SelectedRows,
  optionalText,
  propParameter,
  selectedGenerator,
  selectedList,
  sized
}

class BindingSupportSpec extends AnyFlatSpec with Matchers:

  private val meta = CategoriesParams.meta

  private def obj(json: String): ujson.Obj = ujson.read(json).obj

  "sized" should "append the module's limit at max unless the params set one" in {
    sized(meta, Vector.empty) shouldBe Vector("cllimit" -> Single("max"))
    sized(meta, CategoriesParams().show(CategoriesParams.Show.Hidden).toParams) shouldBe
      Vector("clshow" -> Multi(Seq("hidden")), "cllimit" -> Single("max"))
    sized(meta, CategoriesParams().limit(5).toParams) shouldBe Vector("cllimit" -> Single("5"))
    sized(meta, CategoriesParams().limitMax().show(CategoriesParams.Show.Hidden).toParams) shouldBe
      Vector("cllimit" -> Single("max"), "clshow" -> Multi(Seq("hidden")))
  }

  it should "name the module when it has no limit" in {
    val e = the[IllegalStateException] thrownBy sized(CategoryInfoParams.meta, Vector.empty)
    e.getMessage should (include("query+categoryinfo") and include("limit"))
  }

  "propParameter" should "leave the prop out for a selection of fields that are always sent" in {
    propParameter(meta, Categories.title, Vector.empty) shouldBe empty
    propParameter(meta, Categories.title, CategoriesParams().limit(2).toParams) shouldBe
      Vector("cllimit" -> Single("2"))
  }

  it should "send one value, and many sorted, before the caller's parameters" in {
    propParameter(meta, Categories.title ++ Categories.timestamp, Vector.empty) shouldBe
      Vector("clprop" -> Multi(Seq("timestamp")))
    val many = Categories.timestamp ++ Categories.sortkey ++ Categories.hidden
    propParameter(meta, many, CategoriesParams().limit(2).toParams) shouldBe Vector(
      "clprop" -> Multi(Seq("hidden", "sortkey", "timestamp")),
      "cllimit" -> Single("2")
    )
  }

  it should "drop the caller's own prop, whatever the selection" in {
    val own = CategoriesParams().limit(2).prop(CategoriesParams.Prop.Hidden).toParams
    propParameter(meta, Categories.timestamp, own) shouldBe
      Vector("clprop" -> Multi(Seq("timestamp")), "cllimit" -> Single("2"))
    propParameter(meta, Categories.title, own) shouldBe Vector("cllimit" -> Single("2"))
  }

  "SelectedRows" should "decode the rows under its key through the fields, a slice alike" in {
    val module: PropModule["categories", Vector[Categories.title.Row], Vector[
      Categories.title.Row
    ]] =
      SelectedRows("categories", "categories", meta, Categories.title, () => Vector("a" -> Flag))
    module.name shouldBe "categories"
    module.params shouldBe Vector("a" -> Flag)
    val rows = module.decode(obj("""{"categories":[{"ns":14,"title":"Category:A"}]}"""))
    rows.map(r => (r.ns, r.title)) shouldBe Vector((Namespace.Category, "Category:A"))
    module.decode(obj("""{"title":"Example"}""")) shouldBe empty
    module.decodeSlice(obj("""{"categories":[{"ns":14,"title":"Category:A"}]}""")) shouldBe rows
  }

  it should "build its parameters on every access" in {
    val built = AtomicInteger(0)
    val module = SelectedRows(
      "categories",
      "categories",
      meta,
      Categories.title,
      () =>
        built.incrementAndGet()
        Vector.empty
    )
    built.get shouldBe 0
    module.params
    module.params
    built.get shouldBe 2
  }

  "FixedRows" should "read the rows under its key, a slice alike" in {
    val module: PropModule["links", Vector[PageLink], Vector[PageLink]] =
      FixedRows("links", "links", LinksParams.meta, () => Vector("pllimit" -> Single("max")))
    module.params shouldBe Vector("pllimit" -> Single("max"))
    val rows = module.decode(obj("""{"links":[{"ns":0,"title":"A"},{"ns":12,"title":"Help:B"}]}"""))
    rows shouldBe Vector(
      PageLink(Namespace.Main, PageTitle("A")),
      PageLink(Namespace.Help, PageTitle("Help:B"))
    )
    module.decodeSlice(
      obj("""{"links":[{"ns":0,"title":"A"},{"ns":12,"title":"Help:B"}]}""")
    ) shouldBe rows
  }

  it should "read no rows for an absent or null key" in {
    val module: PropModule["links", Vector[PageLink], Vector[PageLink]] =
      FixedRows("links", "links", LinksParams.meta, () => Vector.empty)
    module.decode(obj("""{"title":"Example"}""")) shouldBe empty
    module.decode(obj("""{"links":null}""")) shouldBe empty
  }

  it should "name the key for every malformed shape" in {
    val module: PropModule["links", Vector[PageLink], Vector[PageLink]] =
      FixedRows("links", "links", LinksParams.meta, () => Vector.empty)
    def failure(json: String): String =
      (the[IllegalArgumentException] thrownBy module.decode(obj(json))).getMessage
    failure("""{"links":5}""") shouldBe "links is not an array: 5"
    failure("""{"links":{"ns":0}}""") should startWith("links is not an array: ")
    failure("""{"links":[{"ns":0,"title":"A"},7]}""") shouldBe "links: $[1]: not an object: 7"
    failure("""{"links":[{"ns":0}]}""") shouldBe
      "links: $[0]: key title is absent in {\"ns\":0}"
    val mistyped = failure("""{"links":[{"ns":"zero","title":"A"}]}""")
    mistyped should startWith("links: $[0]: key ns: ")
    mistyped should endWith("""in {"ns":"zero","title":"A"}""")
  }

  "selectedList" should "send the selection's prop and decode each item through the fields" in {
    val list = selectedList(
      AllUsersParams.meta,
      Users.identity ++ Users.editcount,
      AllUsersParams().limit(2).prop(AllUsersParams.Prop.Groups).toParams
    )
    list.name shouldBe "allusers"
    list.params shouldBe Vector("auprop" -> Multi(Seq("editcount")), "aulimit" -> Single("2"))
    val response = ApiResponse(
      ujson.read(
        """{"query":{"allusers":[{"userid":7,"name":"ExampleUser","editcount":3}]}}"""
      ),
      Nil,
      None,
      true
    )
    list.decodeBatch(response).map(r => (r.userid, r.name, r.editcount)) shouldBe
      Vector((UserId(7), "ExampleUser", 3L))
  }

  it should "fail naming the list for an item that is not an object" in {
    val list = selectedList(AllUsersParams.meta, Users.identity, Vector.empty)
    val response = ApiResponse(ujson.read("""{"query":{"allusers":[5]}}"""), Nil, None, true)
    (the[IllegalArgumentException] thrownBy list.decodeBatch(response)).getMessage shouldBe
      "allusers: not an object: 5"
  }

  it should "build its parameters on every access" in {
    val built = AtomicInteger(0)
    val list = selectedList(
      AllUsersParams.meta,
      Users.identity, {
        built.incrementAndGet()
        Vector.empty
      }
    )
    built.get shouldBe 0
    list.params
    list.request
    built.get shouldBe 2
  }

  "propParameter" should "refuse a value the module's prop does not take, naming it and the module" in {
    val e = the[IllegalArgumentException] thrownBy
      propParameter(AllUsersParams.meta, Users.identity ++ Users.emailable, Vector.empty)
    e.getMessage shouldBe
      "query+allusers: auprop has no value emailable, which the selection needs; it takes " +
      "blockinfo, centralids, editcount, groups, implicitgroups, registration, rights, " +
      "tempexpired. Name a value the snapshot lacks (an extension's) in the params' own prop too: " +
      "param(\"auprop\", ParamValue.Multi(Seq(\"emailable\")))"
  }

  /** A field that an extension's prop value brings. */
  private val extension = Fields.optional[String]("exampleid", Gate.anyOf("exampleext"))

  it should "accept a value the params name in their own prop, and still send the selection" in {
    val selection = Users.identity ++ Users.editcount ++ extension
    val named = UsersParams()
      .param("usprop", Multi(Seq("exampleext")))
      .which(UsersParams.Which.Names(Seq("ExampleUser")))
    propParameter(UsersParams.meta, selection, named.toParams) shouldBe Vector(
      "usprop" -> Multi(Seq("editcount", "exampleext")),
      "ususers" -> Multi(Seq("ExampleUser"))
    )
    val single = UsersParams().param("usprop", Single("gender|exampleext"))
    propParameter(UsersParams.meta, selection, single.toParams) shouldBe
      Vector("usprop" -> Multi(Seq("editcount", "exampleext")))
    an[IllegalArgumentException] should be thrownBy
      propParameter(
        UsersParams.meta,
        selection,
        UsersParams().which(UsersParams.Which.Names(Seq("ExampleUser"))).toParams
      )
  }

  it should "accept any value of an open prop" in {
    val open = meta.copy(parameters =
      meta.parameters.map(p => if p.name == "prop" then p.copy(open = true) else p)
    )
    propParameter(open, Categories.title ++ extension, Vector.empty) shouldBe
      Vector("clprop" -> Multi(Seq("exampleext")))
  }

  it should "take the prop parameter by another name, as a module whose prop is props" in {
    val props = meta.copy(parameters =
      meta.parameters.map(p =>
        if p.name == "prop" then p.copy(name = "props", wireName = "clprops") else p
      )
    )
    val own = CategoriesParams().param("clprops", Multi(Seq("hidden"))).limit(2).toParams
    propParameter(props, "props", Categories.title ++ Categories.timestamp, own) shouldBe
      Vector("clprops" -> Multi(Seq("timestamp")), "cllimit" -> Single("2"))
    propParameter(props, "props", Categories.title, own) shouldBe Vector("cllimit" -> Single("2"))
    val e = the[IllegalArgumentException] thrownBy
      propParameter(props, "props", Categories.title ++ extension, Vector.empty)
    e.getMessage should startWith("query+categories: clprops has no value exampleext")
    (the[IllegalStateException] thrownBy
      propParameter(meta, "props", Categories.timestamp, Vector.empty)).getMessage shouldBe
      "query+categories has no parameter props"
  }

  it should "refuse an unknown value inside F on every path into it, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config, backend)
    val bogus = Fields.optional[String]("bogus", Gate.anyOf("nosuchprop"))
    def pages[R, P](module: PropModule[?, R, P]) =
      () => wiki.query.titles(Seq(PageTitle("File:A.png"))).prop(module).pages.all
    val paths: Seq[(String, () => Any)] = Seq(
      "categories" -> pages(Categories(bogus)),
      "langlinks" -> pages(LangLinks(bogus)),
      "info" -> pages(Info(bogus)),
      "revisions" -> pages(Revisions(bogus)),
      "imageinfo" -> pages(ImageInfo(bogus)),
      "revisions" -> (() => wiki.pager(Revisions.history(PageTitle("A"), bogus)).all),
      "imageinfo" -> (() => wiki.pager(ImageInfo.history(File("A.png"), bogus)).all),
      "users" -> (() => wiki.pager(Users.byNames(Seq(UserName("ExampleUser")), bogus)).all),
      "users" -> (() =>
        wiki.pager(Users(bogus, UsersParams().which(UsersParams.Which.Ids(Seq(UserId(1)))))).all
      ),
      "allusers" -> (() => wiki.pager(AllUsers(bogus)).all),
      "allusers" -> (() => wiki.pager(AllUsers.active(bogus)).all),
      "usercontribs" -> (() => wiki.pager(UserContribs.byUser(UserName("ExampleUser"), bogus)).all)
    )
    paths.foreach { (module, run) =>
      val e = the[IllegalArgumentException] thrownBy run()
      withClue(s"$module: ") {
        e.getMessage should (include(s"+$module:") and include("no value nosuchprop"))
      }
    }
    backend.sent shouldBe empty
    backend.assertExhausted()
  }

  "SelectedRows and FixedRows" should "refuse a continue the caller set, naming it" in {
    val rows = SelectedRows(
      "categories",
      "categories",
      meta,
      Categories.title,
      () => CategoriesParams().continue("1|A").toParams
    )
    (the[IllegalArgumentException] thrownBy rows.params).getMessage shouldBe
      "clcontinue is set: the query engine continues prop=categories itself; resume a query " +
      "from its pager's continuation instead"
    val fixed: PropModule["links", Vector[PageLink], Vector[PageLink]] =
      FixedRows("links", "links", LinksParams.meta, () => LinksParams().continue("1|0|A").toParams)
    (the[IllegalArgumentException] thrownBy fixed.params).getMessage should
      startWith("plcontinue is set: ")
  }

  "selectedGenerator" should "be the selected list, and a generator without the prop" in {
    val selection = Users.identity ++ Users.editcount
    val own = AllUsersParams().limit(2).prop(AllUsersParams.Prop.Groups).toParams
    val module = selectedGenerator(AllUsersParams.meta, selection, own)
    val list = selectedList(AllUsersParams.meta, selection, own)
    module.name shouldBe "allusers"
    module.params shouldBe list.params
    module.request shouldBe list.request
    module.generatorParams shouldBe
      Vector("generator" -> Single("allusers"), "gaulimit" -> Single("2"))
    val response = ApiResponse(
      ujson.read("""{"query":{"allusers":[{"userid":7,"name":"ExampleUser","editcount":3}]}}"""),
      Nil,
      None,
      true
    )
    module.decodeBatch(response).map(r => (r.userid, r.name, r.editcount)) shouldBe
      Vector((UserId(7), "ExampleUser", 3L))
  }

  it should "build both forms' parameters on every access" in {
    val built = AtomicInteger(0)
    val module = selectedGenerator(
      AllUsersParams.meta,
      Users.identity, {
        built.incrementAndGet()
        Vector("aulimit" -> Single("2"))
      }
    )
    built.get shouldBe 0
    module.params
    module.generatorParams
    built.get shouldBe 2
  }

  it should "refuse an unknown value of the selection in the list form only" in {
    val bogus = Fields.optional[String]("bogus", Gate.anyOf("nosuchprop"))
    val module = selectedGenerator(AllUsersParams.meta, bogus, Vector.empty)
    (the[IllegalArgumentException] thrownBy module.params).getMessage should
      include("no value nosuchprop")
    module.generatorParams shouldBe
      Vector("generator" -> Single("allusers"), "gaulimit" -> Single("max"))
  }

  "optionalText" should "read a string, and an absent, null or empty one as None" in {
    val field = optionalText("snippet", Gate.anyOf("snippet"), "snippet")
    field.values shouldBe Set("snippet")
    field.decode(obj("""{"snippet":"An example"}""")).snippet shouldBe Some("An example")
    field.decode(obj("""{"snippet":""}""")).snippet shouldBe None
    field.decode(obj("""{"snippet":null}""")).snippet shouldBe None
    field.decode(obj("""{}""")).snippet shouldBe None
  }

  it should "fail naming the field for a value that is not a string" in {
    val field = optionalText("label", Gate.Always, "key")
    (the[IllegalArgumentException] thrownBy field.decode(obj("""{"key":5}"""))).getMessage should
      startWith("field label: ")
  }

  "wholeNumber" should "read a whole number sent as a JSON number or as a string of digits" in {
    val values = Seq("201", "\"201\"", "\"-4\"", "0", "\"9007199254740993\"")
    values.map(v => BindingSupport.wholeNumber.read(ujson.read(v))) shouldBe
      Seq(201L, 201L, -4L, 0L, 9007199254740993L)
    BindingSupport.wholeInt.read(ujson.read("\"4\"")) shouldBe 4
  }

  it should "refuse a fraction, text, another JSON type and an Int out of range, showing the value" in {
    for value <- Seq("1.5", "\"1.5\"", "\"\"", "\"x1\"", "true", "null", "[]", "{}", "1e300") do
      val e =
        the[IllegalArgumentException] thrownBy BindingSupport.wholeNumber.read(ujson.read(value))
      withClue(value)(e.getMessage should startWith("not a whole number: "))
    val e = the[IllegalArgumentException] thrownBy BindingSupport.wholeInt.read(
      ujson.read("\"3000000000\"")
    )
    e.getMessage should startWith("not a whole number within the range of an Int: ")
  }

  it should "name the field when a selection reads it" in {
    val field = Fields.required[Long]("pageid", Gate.Always)(using BindingSupport.wholeNumber)
    field.decode(obj("""{"pageid":"201"}""")).pageid shouldBe 201L
    (the[IllegalArgumentException] thrownBy field.decode(
      obj("""{"pageid":"x"}""")
    )).getMessage should
      startWith("field pageid: key pageid: ")
  }

  "answerOf" should "give the action's object and name it when it is absent or not an object" in {
    def response(json: String) = ApiResponse(ujson.read(json), Nil, None, true)
    BindingSupport.answerOf(response("""{"move":{"from":"A"}}"""), "move") shouldBe
      obj("""{"from":"A"}""")
    (the[IllegalArgumentException] thrownBy BindingSupport.answerOf(
      response("{}"),
      "move"
    )).getMessage should include("no move")
    (the[IllegalArgumentException] thrownBy BindingSupport.answerOf(
      response("""{"move":[]}"""),
      "move"
    )).getMessage should startWith("move: not an object")
  }

  "requiredKey" should "read a key and name the object and the key when it is absent, null or mistyped" in {
    val o = obj("""{"title":"A","logid":21,"none":null}""")
    BindingSupport.requiredKey[String](o, "delete", "title") shouldBe "A"
    BindingSupport.requiredKey[Long](o, "delete", "logid") shouldBe 21L
    for key <- Seq("absent", "none", "title") do
      val e = the[IllegalArgumentException] thrownBy
        (if key == "title" then BindingSupport.requiredKey[Long](o, "delete", key)
         else BindingSupport.requiredKey[String](o, "delete", key))
      withClue(key)(e.getMessage should startWith(s"delete: key $key"))
  }

  "optionalKey" should "read a key, None for an absent or null one, and name a mistyped one" in {
    val o = obj("""{"method":"new","none":null,"count":5}""")
    BindingSupport.optionalKey[String](o, "merged", "method") shouldBe Some("new")
    BindingSupport.optionalKey[String](o, "merged", "none") shouldBe None
    BindingSupport.optionalKey[String](o, "merged", "absent") shouldBe None
    (the[IllegalArgumentException] thrownBy BindingSupport.optionalKey[Long](
      o,
      "merged",
      "method"
    )).getMessage should startWith("merged: key method")
  }

  "optionalBy" should "read a present value that may stand for none, and a slice only when its key is present" in {
    val field = BindingSupport.optionalBy("width", Gate.anyOf("size"), "w") {
      case ujson.Num(0) => None
      case value        => Some(value.num.toInt)
    }
    field.values shouldBe Set("size")
    Seq("""{"w":4}""", """{"w":0}""", """{"w":null}""", "{}").map(j =>
      field.decode(obj(j)).width
    ) shouldBe Seq(Some(4), None, None, None)
    Seq("""{"w":4}""", """{"w":0}""", """{"w":null}""", "{}").map(j =>
      field.decodeSlice(obj(j)).width
    ) shouldBe Seq(Some(Some(4)), Some(None), None, None)
    (the[IllegalArgumentException] thrownBy field.decode(obj("""{"w":"x"}"""))).getMessage should
      startWith("field width: key w: ")
  }

  it should "refuse a label every named tuple has" in {
    (the[IllegalArgumentException] thrownBy BindingSupport.optionalBy[Int](
      "head",
      Gate.Always,
      "x"
    )(_ => None)).getMessage should include("member of every named tuple")
  }

  "flagOf" should "be true for a present key that is neither false nor null" in {
    val o = obj("""{"a":true,"b":"","c":false,"d":null}""")
    Seq("a", "b", "c", "d", "e").map(BindingSupport.flagOf(o, _)) shouldBe
      Seq(true, true, false, false, false)
  }

  "singleValue" should "give the single value of a parameter, if set" in {
    val params = DeleteParams(PageRef.page(PageTitle("A"))).deletetalk().toParams
    BindingSupport.singleValue(params, "title") shouldBe Some("A")
    BindingSupport.singleValue(params, "deletetalk") shouldBe None
    BindingSupport.singleValue(params, "pageid") shouldBe None
  }

  "writeError" should "map an API error and exhausted retries, keep the cause, and leave the rest" in {
    import ua.org.wikimedia.mediawiki4s.{ApiError, DecodeError, HttpError, RetriesExhausted}
    def map(error: WikiError) =
      BindingSupport.writeError(error)(
        e => MoveError.NotAllowed(e.code, e.info),
        MoveError.RateLimited(_),
        MoveError.ReadOnly(_)
      )
    val api = ApiError("cantmove", "no")
    val mapped = map(api)
    mapped shouldBe MoveError.NotAllowed("cantmove", "no")
    mapped.getCause should be theSameInstanceAs api
    val limited = RetriesExhausted(3, ApiError("ratelimited", "slow down"))
    map(limited) shouldBe MoveError.RateLimited(3)
    map(limited).getCause should be theSameInstanceAs limited
    map(RetriesExhausted(2, ApiError("readonly", "locked"))) shouldBe MoveError.ReadOnly(2)
    val other = MoveError.Other(api)
    BindingSupport
      .writeError(api)(_ => other, MoveError.RateLimited(_), MoveError.ReadOnly(_))
      .getCause should be theSameInstanceAs api
    val untouched = Seq(
      HttpError(503, None, ""),
      DecodeError("bad", new RuntimeException("x")),
      RetriesExhausted(2, ApiError("maxlag", "lag"))
    )
    untouched.foreach(e => map(e) should be theSameInstanceAs e)
  }

  "requiredActorByFlags" should "read a user by its flags, and fail without one" in {
    val fields = BindingSupport.requiredActorByFlags("user", Gate.Always)
    fields.decode(obj("""{"user":"192.0.2.1","anon":true}""")).user shouldBe
      UserTarget.Ip("192.0.2.1")
    fields.decode(obj("""{"user":"ExampleUser","anon":false}""")).user shouldBe
      UserTarget.Name(UserName("ExampleUser"))
    (the[NoSuchElementException] thrownBy fields.decode(
      obj("""{"user":null}""")
    )).getMessage shouldBe
      "field user: key user is absent"
  }

  "optionalFilled" should "read an empty text as none, and refuse what is no text" in {
    val fields = BindingSupport.optionalFilled[PageTitle]("on", Gate.Always, "target")
    fields.decode(obj("""{"target":"Example"}""")).on shouldBe Some(PageTitle("Example"))
    Vector("""{"target":""}""", """{"target":null}""", "{}").foreach { json =>
      fields.decode(obj(json)).on shouldBe None
    }
    (the[IllegalArgumentException] thrownBy fields.decode(
      obj("""{"target":5}""")
    )).getMessage should include("field on: key target")
  }
