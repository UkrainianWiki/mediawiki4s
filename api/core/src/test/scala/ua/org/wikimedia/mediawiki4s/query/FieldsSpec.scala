package ua.org.wikimedia.mediawiki4s.query

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.{typeCheckErrors, typeChecks}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.id.{GlobalUserId, LogId, PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.modules.{BindingSupport, CategoryInfo, Info}
import ua.org.wikimedia.mediawiki4s.testkit.{ScriptedBackend, TestWiki}
import ua.org.wikimedia.mediawiki4s.title.Namespace
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given

class FieldsSpec extends AnyFlatSpec with Matchers:

  private def o(pairs: (String, ujson.Value)*): ujson.Obj = ujson.Obj.from(pairs)
  private val t = Instant.parse("2026-01-01T00:00:00Z")

  private val user = Fields.optional[String]("user")

  "a gate of parts" should "ask for one of each part, one that is asked for anyway before the first" in {
    val hidden =
      Fields.flag("hidden", Gate.parts(Seq("ids", "title"), Seq("user", "userid"), Seq("sha1")))
    hidden.values shouldBe Set("ids", "user", "sha1")
    def beside(other: Fields[?, ?]) =
      new Fields[EmptyTuple, EmptyTuple](hidden.specs ++ other.specs).values
    beside(Fields.optional[String]("title")) shouldBe Set("title", "user", "sha1")
    beside(Fields.flag("one", Gate.allOf("title", "userid"))) shouldBe
      Set("title", "userid", "sha1")
    // the first of other alternatives counts too, when it is chosen before
    (Fields.flag("first", Gate.anyOf("title", "ids")) ++ hidden).values shouldBe
      Set("title", "user", "sha1")
    Vector(Gate.Parts(Seq.empty), Gate.parts(Seq("ids"), Seq.empty)).foreach { gate =>
      intercept[IllegalArgumentException](Fields.flag("none", gate)).getMessage should include(
        "at least one prop value"
      )
    }
  }

  "a field" should "take its gate and key from its label" in {
    (user.labels, user.values) shouldBe (Vector("user"), Set("user"))
    user.decode(o("user" -> "ExampleUser")).user shouldBe Some("ExampleUser")
  }

  "optional" should "be None for an absent and for a null key" in {
    user.decode(o()).user shouldBe None
    user.decode(o("user" -> ujson.Null)).user shouldBe None
  }

  "required" should "fail naming the label when the key is absent" in {
    intercept[NoSuchElementException](
      Fields.required[Long]("revid", Gate.anyOf("ids")).decode(o())
    ).getMessage should include("revid")
  }

  "flag" should "be true only for a present key that is not false" in {
    val f = Fields.flag("minor", Gate.anyOf("flags"))
    f.decode(o("minor" -> true)).minor shouldBe true
    f.decode(o()).minor shouldBe false
    f.decode(o("minor" -> false)).minor shouldBe false
  }

  "decodeArray" should "read an absent or null key as empty and an array item by item" in {
    user.decodeArray(o(), "items") shouldBe empty
    user.decodeArray(o("items" -> ujson.Null), "items") shouldBe empty
    user
      .decodeArray(o("items" -> ujson.Arr(o("user" -> "A"), o())), "items")
      .map(_.user) shouldBe Vector(Some("A"), None)
  }

  it should "fail naming the key for a value that is not an array or an item that is not an object" in {
    intercept[IllegalArgumentException](user.decodeArray(o("items" -> "x"), "items")).getMessage
      .should(include("items"))
    intercept[IllegalArgumentException](
      user.decodeArray(o("items" -> ujson.Arr("x")), "items")
    ).getMessage should include("items")
  }

  "optionalId" should "read an absent, a null and a 0 id as None, and a positive id as Some" in {
    val parent = Fields.optionalId[Long]("parentid", Gate.anyOf("ids"))
    val id: Fields["parentid" *: EmptyTuple, Option[Long] *: EmptyTuple] = parent
    (id.labels, id.values) shouldBe (Vector("parentid"), Set("ids"))
    parent.decode(o()).parentid shouldBe None
    parent.decode(o("parentid" -> ujson.Null)).parentid shouldBe None
    parent.decode(o("parentid" -> 0)).parentid shouldBe None
    parent.decode(o("parentid" -> 42)).parentid shouldBe Some(42L)
    Fields.optionalId[Long]("logid").decode(o("logid" -> 7)).logid shouldBe Some(7L)
    val renamed = Fields.optionalId[Long]("owner", Gate.anyOf("ids"), "ownerid")
    renamed.decode(o("ownerid" -> 3)).owner shouldBe Some(3L)
    val wrong = intercept[IllegalArgumentException](renamed.decode(o("ownerid" -> "abc")))
    wrong.getMessage should (include("field owner") and include("key ownerid"))
  }

  it should "read a page id the same way, as a PageId" in {
    val page = Fields.optionalId[PageId]("pageid", Gate.Always)
    val typed: Fields["pageid" *: EmptyTuple, Option[PageId] *: EmptyTuple] = page
    typed.decode(o("pageid" -> 7)).pageid shouldBe Some(PageId(7))
    page.decode(o("pageid" -> 0)).pageid shouldBe None
    page.decode(o("pageid" -> ujson.Null)).pageid shouldBe None
    page.decode(o()).pageid shouldBe None
  }

  it should "read a revision id the same way, as a RevisionId" in {
    val parent = Fields.optionalId[RevisionId]("parentid", Gate.Always)
    val typed: Fields["parentid" *: EmptyTuple, Option[RevisionId] *: EmptyTuple] = parent
    typed.decode(o("parentid" -> 7)).parentid shouldBe Some(RevisionId(7))
    parent.decode(o("parentid" -> 0)).parentid shouldBe None
    parent.decode(o()).parentid shouldBe None
  }

  "a renamed field" should "read its key and keep its label" in {
    val b = Fields.optional[Long]("bytes", Gate.anyOf("size"), "size")
    b.decode(o("size" -> 7)).bytes shouldBe Some(7L)
    b.values shouldBe Set("size")
  }

  "++" should "join several fields of one prop" in {
    val ids = Fields.required[Long]("revid", Gate.anyOf("ids")) ++
      Fields.optional[Long]("parentid", Gate.anyOf("ids"))
    (ids.values, ids.labels) shouldBe (Set("ids"), Vector("revid", "parentid"))
    val r = ids.decode(o("revid" -> 5))
    (r.revid, r.parentid) shouldBe (5L, None)
  }

  "a field gated by either of two props" should "add the first only when neither is selected" in {
    val hidden = Fields.flag("userhidden", Gate.anyOf("user", "userid"))
    val uid = Fields.optional[Long]("userid")
    hidden.values shouldBe Set("user")
    (uid ++ hidden).values shouldBe Set("userid")
    (hidden ++ uid).values shouldBe Set("userid")
  }

  "a field gated by all of two props" should "ask for every one of them" in {
    val both = Fields.computed("both", Gate.allOf("ids", "loginfo"))(_ => 0)
    both.values shouldBe Set("ids", "loginfo")
    (both ++ Fields.optional[Long]("x", Gate.anyOf("ids"))).values shouldBe Set("ids", "loginfo")
  }

  it should "be refused with no prop value" in {
    an[IllegalArgumentException] should be thrownBy
      Fields.computed("none", Gate.AllOf(Seq.empty))(_ => 0)
  }

  "an always-present field" should "add no prop value" in {
    Fields.optional[String]("contentmodel", Gate.Always).values shouldBe empty
  }

  "computed" should "take its type from the reader" in {
    val c: Fields["content" *: EmptyTuple, Option[String] *: EmptyTuple] =
      Fields.computed("content", Gate.anyOf("content"))(r =>
        r.value.get("slots").map(_("main")("content").str)
      )
    c.decode(o("slots" -> o("main" -> o("content" -> "x")))).content shouldBe Some("x")
  }

  "FieldReader" should "read instants, vectors, maps and upickle types" in {
    Fields
      .required[Instant]("timestamp")
      .decode(o("timestamp" -> "2026-01-01T00:00:00Z"))
      .timestamp shouldBe t
    Fields
      .optional[Vector[String]]("tags")
      .decode(o("tags" -> ujson.Arr("a", "b")))
      .tags shouldBe Some(Vector("a", "b"))
    Fields
      .optional[Map[String, Int]]("counts")
      .decode(o("counts" -> o("a" -> 1)))
      .counts shouldBe Some(Map("a" -> 1))
  }

  "decodeSlice" should "give None for an absent key and Some for a present one" in {
    val f = Fields.required[Int]("a") ++ Fields.optional[String]("b") ++
      Fields.optionalId[PageId]("c") ++ Fields.flag("d", Gate.Always)
    val none = f.decodeSlice(o())
    (none.a, none.b, none.c, none.d) shouldBe (None, None, None, None)
    val some = f.decodeSlice(o("a" -> 1, "b" -> "x", "c" -> 0, "d" -> true))
    (some.a, some.b, some.c, some.d) shouldBe (Some(1), Some(Some("x")), Some(None), Some(true))
  }

  it should "type every cell as an Option, ids included" in {
    val s = Fields.required[RevisionId]("r").decodeSlice(o("r" -> 7))
    val r: Option[RevisionId] = s.r
    r shouldBe Some(RevisionId(7))
  }

  it should "read a null key as absent and always read a computed field" in {
    val f = Fields.required[Int]("a") ++ Fields.computed("n", Gate.Always)(_.value.size)
    val s = f.decodeSlice(o("a" -> ujson.Null))
    (s.a, s.n) shouldBe (None, Some(1))
  }

  "selecting a field twice" should "not compile and name the field" in {
    typeCheckErrors(
      """Fields.optional[String]("user") ++ Fields.optional[Long]("userid") ++ Fields.optional[String]("user")"""
    ).map(_.message) shouldBe List("selected twice: user. A field or prop may be selected once.")
    val a = Fields.optional[String]("a")
    val b = Fields.optional[String]("b")
    val c = Fields.optional[String]("c")
    typeCheckErrors("""(a ++ b) ++ (c ++ b)""").map(_.message) shouldBe
      List("selected twice: b. A field or prop may be selected once.")
    typeCheckErrors("""a ++ (c ++ a)""").map(_.message) shouldBe
      List("selected twice: a. A field or prop may be selected once.")
  }

  "Fields.Distinct" should "say what to declare when the row type is abstract" in {
    val abstractRow = List(
      "cannot check that fields are selected once for an abstract row type: declare (using " +
        "Fields.Distinct[N, M]) on the generic method, with N and M as your method names them."
    )
    typeCheckErrors(
      """def both[N <: Tuple, V <: Tuple, S <: Tuple](q: QueryBuilder[Identity, N, V, S]) = q.prop(Info())"""
    ).map(_.message) shouldBe abstractRow
    typeCheckErrors(
      """def join[N <: Tuple, V <: Tuple](f: Fields[N, V]) = f ++ Fields.optional[String]("user")"""
    ).map(_.message) shouldBe abstractRow
  }

  it should "accept a generic method that declares the evidence" in {
    val wiki = Wiki(TestWiki.config, ScriptedBackend.sync())
    typeCheckErrors(
      """def both[N <: Tuple, V <: Tuple, S <: Tuple](q: QueryBuilder[Identity, N, V, S])(using
           Fields.Distinct[N, "info" *: EmptyTuple]
         ) = q.prop(Info())"""
    ) shouldBe empty
    def both[N <: Tuple, V <: Tuple, S <: Tuple](q: QueryBuilder[Identity, N, V, S])(using
        Fields.Distinct[N, "info" *: EmptyTuple]
    ) = q.prop(Info())
    typeCheckErrors(
      """both(wiki.query.titles(Seq(ua.org.wikimedia.mediawiki4s.title.PageTitle("A"))))"""
    ) shouldBe empty
    typeCheckErrors("""both(wiki.query.prop(CategoryInfo()))""") shouldBe empty
    typeCheckErrors("""both(wiki.query.prop(CategoryInfo()).prop(Info()))""")
      .map(_.message) shouldBe List("selected twice: info. A field or prop may be selected once.")
  }

  "reading a field that was not selected" should "not compile" in {
    typeCheckErrors(
      """Fields.optional[String]("user").decode(ujson.Obj()).comment"""
    ).head.message should include("value comment is not a member of")
  }

  "a reserved label" should "be rejected when the field is defined" in {
    an[IllegalArgumentException] should be thrownBy Fields.optional[Long]("size")
    Fields.Reserved should contain allOf ("size", "head", "map")
    typeChecks("""Fields.optional[String]("user").decode(ujson.Obj()).size""") shouldBe true
  }

  "toSeqMap" should "be a reserved label, a member Scala 3.9 adds to every named tuple" in {
    an[IllegalArgumentException] should be thrownBy Fields.optional[String]("toSeqMap")
    typeChecks("""Fields.optional[String]("user").decode(ujson.Obj()).toSeqMap""") shouldBe true
  }

  "a gate with no prop values" should "be rejected when the field is defined" in {
    an[IllegalArgumentException] should be thrownBy Fields.optional[String]("user", Gate.AnyOf(Nil))
    an[IllegalArgumentException] should be thrownBy Fields.flag("minor", Gate.AnyOf(Nil))
  }

  "a value of the wrong JSON type" should "fail naming the label, the key and the cause" in {
    def failure(decode: => Any): IllegalArgumentException =
      intercept[IllegalArgumentException](decode)
    failure(Fields.optional[Long]("revid").decode(o("revid" -> "x"))).getMessage should
      include("revid")
    val instant = failure(Fields.required[Instant]("timestamp").decode(o("timestamp" -> 5)))
    instant.getMessage should (include("timestamp") and include("Expected ujson.Str"))
    instant.getCause shouldBe a[ujson.Value.InvalidData]
    failure(Fields.optional[Vector[String]]("tags").decode(o("tags" -> "a"))).getMessage should
      include("tags")
    val renamed = Fields.optional[Long]("bytes", Gate.anyOf("size"), "size")
    failure(renamed.decode(o("size" -> "x"))).getMessage should
      (include("bytes") and include("size"))
    val content = Fields.computed("content", Gate.Always)(r => r("slots").str)
    failure(content.decode(o())).getMessage should include("content")
  }

  private def kind(fields: Fields[?, ?]): Option[String] = fields.specs.head.kind

  "a field" should "record the kind of the id or namespace it reads" in {
    kind(Fields.required[PageId]("pageid")) shouldBe Some("PageId")
    kind(Fields.optionalId[RevisionId]("parentid")) shouldBe Some("RevisionId")
    kind(Fields.optional[UserId]("userid")) shouldBe Some("UserId")
    kind(Fields.required[GlobalUserId]("id")) shouldBe Some("GlobalUserId")
    kind(Fields.required[LogId]("logid")) shouldBe Some("LogId")
    kind(Fields.required[Namespace]("ns")) shouldBe Some("Namespace")
    kind(Fields.required[Long]("rcid")) shouldBe None
    kind(Fields.optionalId[Long]("rcid")) shouldBe None
    kind(Fields.required[String]("title")) shouldBe None
    kind(Fields.flag("minor", Gate.Always)) shouldBe None
    kind(Fields.computed("computed", Gate.Always)(_ => 1)) shouldBe None
  }

  it should "record an account's name and whoever did something" in {
    kind(Fields.required[UserName]("name")) shouldBe Some("UserName")
    summon[ValueKind[UserTarget.Actor]].name shouldBe Some("Actor")
    kind(BindingSupport.actorByFlags("user", Gate.anyOf("user"))) shouldBe Some("Actor")
    kind(BindingSupport.actorById("touser", Gate.anyOf("user"), "touserid")) shouldBe Some("Actor")
    kind(BindingSupport.requiredActorById("user", Gate.Always, "userid")) shouldBe Some("Actor")
    kind(BindingSupport.actorByAddress("user", Gate.anyOf("user"))) shouldBe Some("Actor")
    ValueKind.Names should contain allOf ("UserName", "Actor")
  }

  it should "keep its kind when its reader is given explicitly" in {
    val fields = Fields.required[PageId]("pageid", Gate.Always)(using
      BindingSupport.wholeNumber.map(PageId(_))
    )
    kind(fields) shouldBe Some("PageId")
  }

  it should "record the kind of a field read by optionalBy" in {
    val revid = BindingSupport.optionalBy[RevisionId]("revid", Gate.anyOf("revid"), "revid")(
      value => Some(RevisionId(value.num.toLong))
    )
    kind(revid) shouldBe Some("RevisionId")
  }
