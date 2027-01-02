package ua.org.wikimedia.mediawiki4s.cli.mwx
import ua.org.wikimedia.mediawiki4s.session.UserInfo

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.apidocs.{
  AnswerField,
  AnswerKey,
  AnswerKind,
  AnswerSource,
  IdType
}

class StepTemplateSpec extends AnyFlatSpec with Matchers:

  private def words(texts: String*): Vector[Word] = texts.toVector.map(Word.of)

  private def step(action: String, texts: String*): StepTemplate =
    StepTemplate
      .of(action, words(texts*), Facts.default, Map.empty, unknown = false)
      .fold(error => fail(error.toString), identity)

  private def path(text: String): FieldPath =
    FieldPath.parse(text).getOrElse(fail(s"not a path: $text"))

  private def json(text: String, number: Int): Row = Row.Json(ujson.read(text), number)

  /** The pages of X with one prop. */
  private def after(prop: String): RowSource = RowSource.of(
    ApiRequest(
      "query",
      Vector("prop" -> ParamValue.Single(prop), "titles" -> ParamValue.Single("X"))
    ),
    RowMode.Pages,
    Facts.default
  )

  "StepTemplate.of" should "find a multi-value hole and a single-value hole" in {
    val revisions = step("query", "prop=revisions", "revids={revid}")
    revisions.holes.map(hole => (hole.param, hole.multi)) shouldBe Vector(("revids", true))
    revisions.perRow shouldBe false
    step("compare", "fromrev={old_revid}", "torev={revid}").perRow shouldBe true
  }

  it should "find no hole in a plain read" in {
    step("query", "list=allpages").holes shouldBe empty
  }

  it should "send a text parameter's braces as written beside a hole" in {
    val parse = step("parse", "text={{Cite web|title={x}}}", "title={}")
    parse.holes.map(_.param) shouldBe Vector("title")
    parse.request(Vector(Filled(Vector("Example")))).params should contain(
      ("text", ParamValue.Single("{{Cite web|title={x}}}"))
    )
  }

  it should "refuse {} and a field in one step" in {
    StepTemplate
      .of(
        "query",
        words("prop=info", "titles={}", "pageids={pageid}"),
        Facts.default,
        Map.empty,
        false
      )
      .isLeft shouldBe true
  }

  "StepTemplate.request" should "send a value holding | as one value" in {
    val info = step("query", "prop=info", "titles={}")
    val filled = info.fill(Row.Line("A|B", 1)).fold(problem => fail(problem.toString), _.units)
    info.request(filled).params should contain(("titles", ParamValue.Multi(Vector("A|B"))))
  }

  it should "send a batch's values once each, beside the literal values of the parameter" in {
    val info = step("query", "prop=info", "titles=Kyiv|File:{name}")
    val units = Vector(
      Filled(Vector("File:A.jpg")),
      Filled(Vector("File:B.jpg")),
      Filled(Vector("File:A.jpg"))
    )
    info.request(units).params should contain(
      ("titles", ParamValue.Multi(Vector("Kyiv", "File:A.jpg", "File:B.jpg")))
    )
  }

  "StepTemplate.capacity" should "hold a parameter to its own limit on values" in {
    val block = step("block", "user=ExampleUser", "pagerestrictions={}")
    block.capacity(UserInfo.MultiValueLimit) shouldBe 10
    block.capacity(UserInfo.HighMultiValueLimit) shouldBe 10
  }

  it should "keep the session's limit for a parameter without a lower one" in {
    step("query", "prop=info", "titles={}").capacity(UserInfo.HighMultiValueLimit) shouldBe
      UserInfo.HighMultiValueLimit
  }

  "StepTemplate.fill" should "render a field into its value, and the whole line into {}" in {
    step("query", "prop=info", "titles=File:{name}").fill(json("""{"name":"A.jpg"}""", 1)) shouldBe
      Right(Fills(Vector(Filled(Vector("File:A.jpg"))), 0))
    step("query", "prop=info", "titles=User:{}").fill(Row.Line("ExampleUser", 1)) shouldBe
      Right(Fills(Vector(Filled(Vector("User:ExampleUser"))), 0))
  }

  it should "give one filled unit per value of an array path and name a missing field" in {
    val info = step("query", "prop=info", "pageids={revisions[].revid}")
    info
      .fill(json("""{"revisions":[{"revid":1},{"revid":2}]}""", 1))
      .map(_.units.size) shouldBe Right(2)
    info.fill(json("""{"title":"A"}""", 7)) shouldBe
      Left(RowProblem.NoField(7, path("revisions[].revid")))
    info.fill(json("""{"revisions":[]}""", 8)) shouldBe Left(RowProblem.LeftOut)
  }

  it should "leave out a row whose field is an empty array" in {
    step("query", "prop=info", "titles={categories[].title}")
      .fill(json("""{"categories":[]}""", 1)) shouldBe Left(RowProblem.LeftOut)
  }

  it should "count the values a condition drops inside an array" in {
    // No recorded chain links an array of titles under a condition yet (a bare parameter takes the
    // page's own title, or is refused beside a link's), so the linked hole is made by hand over a
    // file title's link.
    val made = later(after("info"), "list=imageusage", "iutitle")
      .fold(e => fail(e.render), identity)
    val inArray = made.copy(holes = made.holes.map { hole =>
      hole.fill match
        case Fill.Linked(field, condition) =>
          hole.copy(fill =
            Fill.Linked(field.copy(paths = Vector(path("links[].title"))), condition)
          )
        case other => fail(s"not a linked hole: $other")
    })
    val row = """{"title":"X","links":[{"ns":6,"title":"File:A.jpg"},{"ns":0,"title":"B"}]}"""
    inArray.fill(json(row, 1)) shouldBe Right(Fills(Vector(Filled(Vector("File:A.jpg"))), 1))
  }

  it should "refuse a bare title after a page's links, naming the page's title and the links'" in {
    later(after("links"), "list=imageusage", "iutitle").left.map(_.render).left.getOrElse("") should
      include("iutitle could take {title}, {links[].title}")
  }

  /** The fields that the bare parameters of a read take after `source`. */
  private def taken(source: RowSource, texts: String*): Vector[String] =
    later(source, texts*).fold(e => fail(e.render), identity).holes.map(_.fill).collect {
      case Fill.Linked(field, _) => field.paths.head.toString
    }

  it should "take a row's own key before one of the same kind nested in it" in {
    val modes = Vector("list" -> RowMode.ListItems("backlinks"), "generator" -> RowMode.Pages)
    for (param, mode) <- modes do
      val request = ApiRequest("query", param -> ParamValue.Single("backlinks"))
      val source = RowSource.of(request, mode, Facts.default)
      taken(source, "prop=info", "titles") shouldBe Vector("title")
      taken(source, "prop=info", "pageids") shouldBe Vector("pageid")
      withClue("a namespace is refused, not taken from redirlinks")(
        later(source, "list=allpages", "apnamespace").isLeft shouldBe true
      )
  }

  it should "not take the source of a page's protection for the page" in {
    val message = later(after("info"), "prop=templates", "tltemplates")
    message.left.map(_.render).left.getOrElse("") should
      include("tltemplates could take {title}: write one")
  }

  it should "take a prop's key from its own array alone, in any order of the props" in {
    val row = """{"title":"A","categories":[{"title":"Category:Example"}],
      "images":[{"title":"File:Example.jpg"}]}"""
    for props <- Vector("categories|images", "images|categories") do
      withClue(props) {
        taken(after(props), "list=allimages", "aifrom") shouldBe Vector("images[].title")
        val made =
          later(after(props), "list=allimages", "aifrom").fold(e => fail(e.render), identity)
        made.fill(json(row, 1)) shouldBe Right(Fills(Vector(Filled(Vector("Example.jpg"))), 0))
      }
  }

  it should "refuse a parameter that the links or the templates of a page could fill" in {
    StepTemplate
      .of("parse", words("page"), Facts.default, Map.empty, false, Some(after("links|templates")))
      .left
      .map(_.render)
      .left
      .getOrElse("") should (include("{links[].title}") and include("{templates[].title}"))
  }

  it should "take a nested key that is the only one of its kind" in {
    val source = RowSource.of(
      ApiRequest("query", "list" -> ParamValue.Single("querypage")),
      RowMode.ListItems("querypage"),
      Facts.default
    )
    taken(source, "prop=info", "titles") shouldBe Vector("results[].title")
  }

  it should "repeat a single value beside each value of an array path" in {
    val compare = step("compare", "fromrev={parent}", "torev={revisions[].revid}")
    compare.fill(json("""{"parent":5,"revisions":[{"revid":6},{"revid":7}]}""", 1)) shouldBe
      Right(Fills(Vector(Filled(Vector("5", "6")), Filled(Vector("5", "7"))), 0))
  }

  it should "refuse two array paths in one row, and a field that holds no value" in {
    val compare = step("compare", "fromrev={a[].x}", "torev={b[].y}")
    compare.fill(json("""{"a":[{"x":1},{"x":2}],"b":[{"y":3},{"y":4}]}""", 3)) shouldBe
      Left(RowProblem.ManyArrays(3, Vector(path("a[].x"), path("b[].y"))))
    step("query", "prop=info", "pageids={revisions}").fill(json("""{"revisions":[]}""", 4)) shouldBe
      Left(RowProblem.NotAValue(4, path("revisions")))
  }

  it should "say that a line of stdin is no JSON for a field" in {
    step("query", "prop=info", "pageids={pageid}").fill(Row.Line("not json", 2)) shouldBe
      Left(RowProblem.NotJson(2))
  }

  private val afterRecentChanges = RowSource.of(
    ApiRequest("query", Vector("list" -> ParamValue.Single("recentchanges"))),
    RowMode.ListItems("recentchanges"),
    Facts.default
  )

  private def later(source: RowSource, texts: String*) =
    StepTemplate.of("query", words(texts*), Facts.default, Map.empty, false, Some(source))

  "StepTemplate.of after a step" should "fill a bare revids with recentchanges' revid, its name winning" in {
    val made = later(afterRecentChanges, "prop=info", "revids").fold(e => fail(e.render), identity)
    made.holes.map(_.fill) match
      case Vector(Fill.Linked(field, None)) =>
        field.paths shouldBe Vector(path("revid"), path("revisions[].revid"))
      case other => fail(s"not one linked hole: $other")
    made.fill(json("""{"revid":7,"old_revid":6}""", 1)) shouldBe
      Right(Fills(Vector(Filled(Vector("7"))), 0))
    made.fill(json("""{"type":"log"}""", 2)) shouldBe Left(RowProblem.LeftOut)
    made.fill(json("""{"pageid":1,"revisions":[{"revid":11},{"revid":12}]}""", 3)) shouldBe
      Right(Fills(Vector(Filled(Vector("11")), Filled(Vector("12"))), 0))
  }

  it should "refuse a bare parameter with two candidates, naming them" in {
    val source = RowSource(
      Vector(
        SourceField(
          AnswerField(
            AnswerSource.Module("query+a"),
            AnswerKey("first", AnswerKind.Id(IdType.PageId))
          ),
          Vector(path("first"))
        ),
        SourceField(
          AnswerField(
            AnswerSource.Module("query+a"),
            AnswerKey("second", AnswerKind.Id(IdType.PageId))
          ),
          Vector(path("second"))
        )
      )
    )
    val message = later(source, "prop=info", "pageids").left.map(_.render).left.getOrElse("")
    message should include("{first}")
    message should include("{second}")
  }

  it should "refuse a {title} into revids, naming its kind" in {
    later(afterRecentChanges, "prop=info", "revids={title}").left.map(_.render) shouldBe
      Left("{title} cannot fill revids: it holds a PageTitle")
  }

  it should "refuse a user alone into a title or an id, and take it within a value" in {
    def refused(texts: String*) = later(afterRecentChanges, texts*).left.map(_.render)
    refused("prop=info", "titles={user}") shouldBe
      Left("{user} cannot fill titles: it holds a user")
    refused("prop=info", "pageids={user}") shouldBe
      Left("{user} cannot fill pageids: it holds a user")
    later(afterRecentChanges, "prop=info", "titles=User:{user}").isRight shouldBe true
  }

  it should "take a path no key names on trust" in {
    later(afterRecentChanges, "prop=info", "revids={comment}").isRight shouldBe true
  }

  it should "refuse a field of another wiki" in {
    val source = RowSource(
      Vector(
        SourceField(
          AnswerField(
            AnswerSource.Module("query+globaluserinfo"),
            AnswerKey("merged[].id", AnswerKind.Id(IdType.UserId))
          ),
          Vector(path("merged[].id"))
        )
      )
    )
    later(source, "list=users", "ususerids={merged[].id}").left
      .map(_.render)
      .left
      .getOrElse("") should
      include("another wiki")
  }

  it should "leave a flag bare" in {
    later(afterRecentChanges, "prop=info", "revids={revid}", "redirects").map(_.holes.size) shouldBe
      Right(1)
  }

  it should "send an escaped brace as a brace, in a value without a placeholder too" in {
    val made = step("query", "list=search", "srsearch=\\{x}", "prop=info", "titles=\\{y}|{}")
    made.request(Vector(Filled(Vector("A")))).params.toMap.get("srsearch") shouldBe
      Some(ParamValue.Single("{x}"))
    made.request(Vector(Filled(Vector("A")))).params.toMap.get("titles") shouldBe
      Some(ParamValue.Multi(Vector("{y}", "A")))
  }

  it should "hold as many rows as the limit leaves beside the literal values" in {
    step("query", "prop=info", "titles=Kyiv|{}").capacity(50) shouldBe 49
    step("query", "prop=info", "titles={a}|{b}").capacity(50) shouldBe 25
    step("query", "prop=info", "titles={}").capacity(500) shouldBe 500
    step("query", "prop=info", "pageids=1|2|3", "titles={}").capacity(50) shouldBe 50
    step("query", "list=allpages", "apfrom={}").capacity(50) shouldBe 1
  }

  /** The rows of a list. */
  private def rowsOf(list: String): RowSource = RowSource.of(
    ApiRequest("query", "list" -> ParamValue.Single(list)),
    RowMode.ListItems(list),
    Facts.default
  )

  /** What a bare parameter of a read after `source` sends of each row; `None` for one left out. */
  private def sent(source: RowSource, texts: String*)(
      rows: String*
  ): Vector[Option[Vector[String]]] =
    val made = later(source, texts*).fold(e => fail(e.render), identity)
    rows.toVector.zipWithIndex.map((text, index) =>
      made.fill(json(text, index + 1)) match
        case Right(fills)             => Some(fills.units.flatMap(_.values))
        case Left(RowProblem.LeftOut) => None
        case Left(problem)            => fail(problem.toString)
    )

  private val Changes = Vector(
    """{"user":"ExampleUser","anon":false,"temp":false}""",
    """{"user":"192.0.2.1","anon":true}""",
    """{"user":"en>Example","anon":true}""",
    """{"userhidden":true}""",
    """{"user":"~2027-1","temp":true}"""
  )

  "A bare user parameter" should "send each change's author, and leave out a hidden one" in {
    sent(afterRecentChanges, "list=usercontribs", "ucuser")(Changes*) shouldBe Vector(
      Some(Vector("ExampleUser")),
      Some(Vector("192.0.2.1")),
      Some(Vector("en>Example")),
      None,
      Some(Vector("~2027-1"))
    )
  }

  it should "send only the forms that the parameter takes" in {
    sent(afterRecentChanges, "list=users", "ususers")(Changes*) shouldBe
      Vector(Some(Vector("ExampleUser")), None, None, None, Some(Vector("~2027-1")))
  }

  it should "tell an address by its text in a row without flags" in {
    sent(rowsOf("usercontribs"), "list=users", "ususers")(
      """{"userid":0,"user":"192.0.2.1"}""",
      """{"userid":5,"user":"ExampleUser"}"""
    ) shouldBe Vector(None, Some(Vector("ExampleUser")))
  }

  it should "take a text only: a watchlist read for ids alone gives the id as user" in {
    sent(rowsOf("watchlist"), "list=usercontribs", "ucuser")("""{"userid":5,"user":5}""") shouldBe
      Vector(None)
  }

  it should "take a user's name after list=users, and not who blocked the user" in {
    taken(rowsOf("users"), "list=usercontribs", "ucuser") shouldBe Vector("name")
    taken(rowsOf("allusers"), "list=logevents", "leuser") shouldBe Vector("name")
  }

  it should "take the blocked user after list=blocks, but no range" in {
    taken(rowsOf("blocks"), "list=usercontribs", "ucuser") shouldBe Vector("user")
    sent(rowsOf("blocks"), "list=usercontribs", "ucuser")(
      """{"user":"ExampleUser","by":"ExampleAdmin"}""",
      """{"user":"192.0.2.0/24","by":"ExampleAdmin"}""",
      """{"by":"ExampleAdmin"}"""
    ) shouldBe Vector(Some(Vector("ExampleUser")), None, None)
  }

  it should "read each revision's flag beside its own user, and drop a hidden one alone" in {
    val source = after("revisions")
    val made = later(source, "list=users", "ususers").fold(e => fail(e.render), identity)
    val row = """{"title":"A","revisions":[{"user":"ExampleUser"},{"user":"~2027-1","temp":true},
      {"user":"192.0.2.1","anon":true},{"userhidden":true},{"user":"Example User"}]}"""
    made.fill(json(row, 1)) shouldBe Right(
      Fills(
        Vector("ExampleUser", "~2027-1", "Example User").map(name => Filled(Vector(name))),
        2
      )
    )
    val hidden = """{"title":"A","revisions":[{"userhidden":true}]}"""
    made.fill(json(hidden, 2)) shouldBe Left(RowProblem.LeftOut)
    sent(source, "list=usercontribs", "ucuser")(row) shouldBe
      Vector(Some(Vector("ExampleUser", "~2027-1", "192.0.2.1", "Example User")))
  }

  it should "send a name with |, a space or a colon whole, in a batch too" in {
    val made =
      later(afterRecentChanges, "list=usercontribs", "ucuser").fold(e => fail(e.render), identity)
    val names = Vector("Example|User", "Example User", "Example: User")
    val units = names.zipWithIndex.flatMap((name, index) =>
      made
        .fill(json(ujson.write(ujson.Obj("user" -> name)), index + 1))
        .fold(problem => fail(problem.toString), _.units)
    )
    made.request(units).params.toMap.get("ucuser") shouldBe Some(ParamValue.Multi(names))
  }

  it should "refuse an id written alone, and take an id written as one" in {
    def refused(text: String) =
      later(afterRecentChanges, "list=usercontribs", text).left.map(_.render)
    refused("ucuser={userid}") shouldBe Left("{userid} cannot fill ucuser: it holds a UserId")
    later(afterRecentChanges, "list=recentchanges", "rcuser=#{userid}").isRight shouldBe true
    later(afterRecentChanges, "list=usercontribs", "ucuser={user}").isRight shouldBe true
  }

  /** The message a bare parameter of a read after `source` is refused with. */
  private def refusal(source: RowSource, texts: String*): String =
    later(source, texts*).fold(_.render, _ => fail(s"not refused: ${texts.mkString(" ")}"))

  /** The pages of a query with these parameters. */
  private def pages(params: (String, String)*): RowSource = RowSource.of(
    ApiRequest("query", params.toVector.map((name, value) => name -> ParamValue.Single(value))),
    RowMode.Pages,
    Facts.default
  )

  /** What this `afluser` sends of a row of `list`; the docs of `core` do not list `abuselog`, so
    * the line needs `--unknown`.
    */
  private def toAbuseLog(list: String, afluser: String, row: ujson.Value): Option[Vector[String]] =
    StepTemplate
      .of(
        "query",
        words("list=abuselog", afluser),
        Facts.default,
        Map.empty,
        unknown = true,
        Some(rowsOf(list))
      )
      .fold(e => fail(e.render), identity)
      .fill(Row.Json(row, 1)) match
      case Right(fills)             => Some(fills.units.flatMap(_.values))
      case Left(RowProblem.LeftOut) => None
      case Left(problem)            => fail(problem.toString)

  "A bare afluser" should "leave out every text that AbuseFilter would answer with everybody's log" in {
    val longest = 85
    val dropped = Vector(
      "192.0.2.xxx",
      "300.300.300.300",
      "192.0.2.1-192.0.2.9",
      "Old/name",
      "Talk:Example",
      "Example#1",
      "Example[1]",
      "Example~~~",
      "a" * (longest + 1)
    )
    for
      (list, key) <- Vector("recentchanges" -> "user", "allusers" -> "name")
      (texts, goes) <- Vector(
        dropped -> false,
        Vector("ExampleUser", "Example User", "A" * longest) -> true
      )
      text <- texts
    do
      withClue(s"$list $text")(
        toAbuseLog(list, "afluser", ujson.Obj(key -> text)) shouldBe Option.when(goes)(Vector(text))
      )
  }

  it should "take an address and a temporary account" in {
    for address <- Vector("192.0.2.1", "2001:DB8::1") do
      toAbuseLog("recentchanges", "afluser", ujson.Obj("user" -> address)) shouldBe Some(
        Vector(address)
      )
    toAbuseLog("recentchanges", "afluser", ujson.Obj("user" -> "~2027-1", "temp" -> true)) shouldBe
      Some(Vector("~2027-1"))
  }

  "A row of list=users" should "be left out when its name is invalid, and stay when missing" in {
    val rows = Vector(
      """{"name":"192.0.2.0/24","invalid":true}""",
      """{"name":"192.0.2.1","invalid":true}""",
      """{"name":"Example missing","missing":true}""",
      """{"name":"ExampleUser","invalid":false}"""
    )
    sent(rowsOf("users"), "list=usercontribs", "ucuser")(rows*) shouldBe
      Vector(None, None, Some(Vector("Example missing")), Some(Vector("ExampleUser")))
  }

  "The pages of a generator" should "give a prop's user, not the generator's" in {
    for (generator, prop) <- Vector("recentchanges" -> "revisions", "allimages" -> "imageinfo") do
      withClue(generator) {
        taken(
          pages("generator" -> generator, "prop" -> prop),
          "list=usercontribs",
          "ucuser"
        ) shouldBe Vector(s"$prop[].user")
      }
  }

  it should "give no user without a prop, nor another key of the generator's rows" in {
    val source = pages("generator" -> "recentchanges")
    refusal(source, "list=usercontribs", "ucuser") should include(
      "no field of the step before's rows"
    )
    source.fields.map(_.field.key.path) should contain noneOf ("user", "old_revid", "rcid")
  }

  it should "give the page's own keys" in {
    val changes = pages("generator" -> "recentchanges")
    taken(changes, "prop=info", "pageids") shouldBe Vector("pageid")
    taken(changes, "prop=info", "titles") shouldBe Vector("title")
    withClue("its name is not the parameter's, so it is to be written")(
      refusal(changes, "list=allpages", "apnamespace") should include("could take {ns}")
    )
    taken(pages("generator" -> "allcategories"), "prop=info", "titles") shouldBe Vector("title")
    withClue("the one generator that adds a title to its pages")(
      pages("generator" -> "search").fields.map(_.field.key.path) should contain("redirecttitle")
    )
  }

  it should "hold a page that uses a file to its namespace, not to the file's title" in {
    val made = later(pages("generator" -> "allfileusages"), "list=imageusage", "iutitle")
      .fold(e => fail(e.render), identity)
    made.fill(json("""{"pageid":1,"ns":0,"title":"Example"}""", 1)) shouldBe Left(
      RowProblem.LeftOut
    )
    val page = StepTemplate.of(
      "parse",
      words("page"),
      Facts.default,
      Map.empty,
      false,
      Some(pages("generator" -> "allfileusages"))
    )
    withClue("and it is still the page that a bare page takes")(page.isRight shouldBe true)
  }

  "Two props with a user" should "be told apart in the refusal" in {
    val source = after("revisions|imageinfo")
    refusal(source, "list=usercontribs", "ucuser") should
      include(
        "ucuser could take {revisions[].user}, {imageinfo[].user}: " +
          "write one, as ucuser={revisions[].user}"
      )
    later(source, "list=usercontribs", "ucuser={imageinfo[].user}").isRight shouldBe true
  }

  private def titled(ns: Int, title: String): String =
    ujson.write(ujson.Obj("pageid" -> 1, "ns" -> ns, "title" -> title))

  "A page's title written into a user parameter" should "send the user of each user page" in {
    sent(rowsOf("embeddedin"), "list=users", "ususers={title}")(
      titled(2, "User:ExampleUser"),
      titled(2, "User:Example User")
    ) shouldBe Vector(Some(Vector("ExampleUser")), Some(Vector("Example User")))
  }

  it should "leave out an article, a talk page, a subpage and a range" in {
    sent(rowsOf("allpages"), "list=usercontribs", "ucuser={title}")(
      titled(0, "Example"),
      titled(0, "User:Example"),
      titled(2, "User:ExampleUser"),
      titled(3, "User talk:ExampleUser"),
      titled(2, "User:ExampleUser/sandbox"),
      titled(2, "User:192.0.2.0/24"),
      titled(2, "User:192.0.2.1"),
      """{"title":"User:ExampleUser"}"""
    ) shouldBe Vector(
      None,
      None,
      Some(Vector("ExampleUser")),
      None,
      None,
      None,
      Some(Vector("192.0.2.1")),
      None
    )
  }

  it should "send only the forms of user that the parameter takes" in {
    sent(rowsOf("allpages"), "list=users", "ususers={title}")(
      titled(2, "User:192.0.2.1"),
      titled(2, "User:2001:DB8:0:0:0:0:0:1"),
      titled(2, "User:ExampleUser")
    ) shouldBe Vector(None, None, Some(Vector("ExampleUser")))
  }

  it should "cut the prefix in the wiki's own language, and only the first" in {
    sent(rowsOf("embeddedin"), "list=users", "ususers={title}")(
      titled(2, "\u041a\u043e\u0440\u0438\u0441\u0442\u0443\u0432\u0430\u0447:ExampleUser"),
      titled(2, "Benutzer:Example: User")
    ) shouldBe Vector(Some(Vector("ExampleUser")), Some(Vector("Example: User")))
  }

  it should "send a batch of several users in one request" in {
    val made =
      later(rowsOf("embeddedin"), "list=users", "ususers=ExampleBot|{title}")
        .fold(e => fail(e.render), identity)
    val units = Vector("User:ExampleUser", "User:Example Admin", "User:ExampleUser").zipWithIndex
      .flatMap((title, index) =>
        made.fill(json(titled(2, title), index + 1)).fold(e => fail(e.toString), _.units)
      )
    made.request(units).params.toMap.get("ususers") shouldBe
      Some(ParamValue.Multi(Vector("ExampleBot", "ExampleUser", "Example Admin")))
  }

  it should "read the namespace beside each title of an array, and count what it drops" in {
    val made = later(after("links"), "list=users", "ususers={links[].title}")
      .fold(e => fail(e.render), identity)
    val row = """{"ns":0,"title":"X","links":[{"ns":2,"title":"User:ExampleUser"},
      {"ns":0,"title":"Example"},{"ns":3,"title":"User talk:ExampleUser"}]}"""
    made.fill(json(row, 1)) shouldBe Right(Fills(Vector(Filled(Vector("ExampleUser"))), 2))
  }

  it should "fill several parameters from one array, each element's values together" in {
    val row = json(
      """{"ns":0,"title":"X","links":[{"ns":2,"title":"User:ExampleUser"},
        {"ns":2,"title":"User:192.0.2.1"},{"ns":0,"title":"Example"},
        {"ns":2,"title":"User:ExampleBot"}]}""",
      1
    )
    def fills(words: String*) =
      later(after("links"), words*).fold(e => fail(e.render), identity).fill(row)
    // The address is no account, so `ususers` leaves its element out for both.
    fills(
      "list=users|usercontribs",
      "ususers={links[].title}",
      "ucuser={links[].title}"
    ) shouldBe Right(
      Fills(Vector("ExampleUser", "ExampleBot").map(user => Filled(Vector(user, user))), 2)
    )
    fills(
      "list=users",
      "ususers={links[].title}",
      "titles={links[].title}"
    ) shouldBe Right(
      Fills(
        Vector("ExampleUser", "ExampleBot").map(user => Filled(Vector(user, s"User:$user"))),
        2
      )
    )
  }

  it should "stop at a row without the title, as another written field does" in {
    later(rowsOf("allpages"), "list=users", "ususers={title}")
      .fold(e => fail(e.render), identity)
      .fill(json("""{"ns":2}""", 4)) shouldBe Left(RowProblem.NoField(4, path("title")))
  }

  it should "be refused where its row does not say the title's namespace" in {
    val search = refusal(rowsOf("search"), "list=users", "ususers={redirecttitle}")
    search should include("{redirecttitle} cannot fill ususers")
    search should include("no ns")
    refusal(after("info"), "list=users", "ususers={protection[].source}") should include("no ns")
  }

  it should "be no candidate of a bare parameter, and leave the other kinds refused" in {
    refusal(rowsOf("allpages"), "list=users", "ususers") should include("no field")
    refusal(rowsOf("allpages"), "list=users", "ususers={pageid}") should include("a PageId")
    refusal(rowsOf("allpages"), "list=users", "ususers={ns}") should include("a Namespace")
    refusal(rowsOf("allimages"), "list=users", "ususers={title}") should include("a FileTitle")
  }

  it should "hold for afluser, of a valid name alone" in {
    def toLog(title: String) =
      toAbuseLog("allpages", "afluser={title}", ujson.read(titled(2, title)))
    toLog("User:ExampleUser") shouldBe Some(Vector("ExampleUser"))
    toLog("User:192.0.2.1") shouldBe Some(Vector("192.0.2.1"))
    toLog("User:192.0.2.xxx") shouldBe None
  }

  it should "leave out a name that the wiki would read as another user's, its prefix doubled" in {
    val doubled = Vector(
      "User:User:Example",
      "User:user : Example",
      "User:USER_:Example",
      "Benutzer:Benutzer:Example",
      "Benutzer:benutzer:Example",
      "Benutzer:User:Example",
      "Example wiki user:Example_wiki  user:Example"
    )
    val own = Vector("User:Users: Example" -> "Users: Example", "User:User" -> "User")
    for title <- doubled do
      withClue(title)(
        sent(rowsOf("allpages"), "list=users", "ususers={title}")(titled(2, title)) shouldBe
          Vector(None)
      )
    for (title, name) <- own do
      withClue(title)(
        sent(rowsOf("allpages"), "list=users", "ususers={title}")(titled(2, title)) shouldBe
          Vector(Some(Vector(name)))
      )
  }
