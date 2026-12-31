package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, FilePart}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Single}

class ModuleMetaSpec extends AnyFlatSpec with Matchers:

  private val title = ParamMeta("title", "title", "string")
  private val token = ParamMeta("token", "token", "string")
  private val secret = ParamMeta("password", "lgpassword", "password", sensitive = true)

  private def meta(
      group: ModuleGroup,
      mustBePosted: Boolean,
      writeRights: Boolean,
      tokenType: Option[String],
      params: ParamMeta*
  ): ModuleMeta = named("edit", group, mustBePosted, writeRights, tokenType, params*)

  private def named(
      name: String,
      group: ModuleGroup,
      mustBePosted: Boolean,
      writeRights: Boolean,
      tokenType: Option[String],
      params: ParamMeta*
  ): ModuleMeta =
    ModuleMeta(
      path = name,
      name = name,
      prefix = "",
      group = group,
      source = "MediaWiki",
      generator = false,
      mustBePosted = mustBePosted,
      readRights = false,
      writeRights = writeRights,
      deprecated = false,
      dynamicParameters = false,
      tokenType = tokenType,
      parameters = params.toVector
    )

  "request" should "derive post, write and token from the module" in {
    meta(ModuleGroup.Action, true, true, Some("csrf"), title, token).request(
      Vector("title" -> Single("A"))
    ) shouldBe ApiRequest(
      "edit",
      Vector("title" -> Single("A")),
      Vector.empty,
      post = true,
      write = true,
      token = Some("csrf")
    )
  }

  it should "post a read only when it carries a sensitive parameter" in {
    val m = meta(ModuleGroup.Action, false, false, None, title, secret)
    m.request(Vector("lgpassword" -> Single("x"))).post shouldBe true
    val r = m.request(Vector("title" -> Single("A")))
    (r.post, r.write, r.token) shouldBe (false, false, None)
  }

  it should "carry files" in {
    val m = meta(ModuleGroup.Action, false, false, None, title, secret)
    m.request(Vector.empty, Vector(FilePart("file", "Example.png", "image/png", Array[Byte](1))))
      .files
      .map(_.name) shouldBe Vector("file")
  }

  it should "refuse a module that is not an action" in {
    an[IllegalArgumentException] should be thrownBy
      meta(ModuleGroup.List, false, false, None).request(Vector.empty)
    an[IllegalArgumentException] should be thrownBy
      meta(ModuleGroup.Other("command"), false, false, None).request(Vector.empty)
  }

  it should "not treat login and logout as writes" in {
    val login = named("login", ModuleGroup.Action, true, true, Some("login"), secret)
    val r = login.request(Vector("lgpassword" -> Single("x")))
    (r.post, r.write) shouldBe (true, false)
    val logout = named("logout", ModuleGroup.Action, false, true, Some("csrf"), token)
    logout.request(Vector.empty).write shouldBe false
  }

  it should "ask for a token only when the module has a parameter named token" in {
    val lgtoken = ParamMeta("token", "lgtoken", "string")
    val createtoken = ParamMeta("token", "createtoken", "string")
    val edit = named("edit", ModuleGroup.Action, true, true, Some("csrf"), title, token)
    edit.request(Vector.empty).token shouldBe Some("csrf")
    val create =
      named("createaccount", ModuleGroup.Action, true, true, Some("createaccount"), createtoken)
    create.request(Vector.empty).token shouldBe None
    val login = named("login", ModuleGroup.Action, true, true, Some("login"), lgtoken, secret)
    login.request(Vector.empty).token shouldBe None
    val logout = named("logout", ModuleGroup.Action, false, true, Some("csrf"), token)
    logout.request(Vector.empty).token shouldBe None
    val noParam = named("other", ModuleGroup.Action, true, true, Some("csrf"), title)
    noParam.request(Vector.empty).token shouldBe None
  }

  it should "send a write module without a token type as a write with no token" in {
    val purge = named("purge", ModuleGroup.Action, true, true, None, title)
    val r = purge.request(Vector("titles" -> Single("A")))
    (r.post, r.write, r.token) shouldBe (true, true, None)
  }

  it should "send a plain read action as a GET read" in {
    val q = named("query", ModuleGroup.Action, false, false, None, title)
    val r = q.request(Vector("title" -> Single("A")))
    (r.post, r.write, r.token) shouldBe (false, false, None)
  }

  "ModuleSet" should "find a module by path" in {
    val set = new ModuleSet:
      val modules = Vector(
        meta(ModuleGroup.Action, true, true, Some("csrf"), title),
        named("login", ModuleGroup.Action, true, true, None, secret)
      )
    set.get("login").map(_.path) shouldBe Some("login")
    set.get("nosuch") shouldBe None
  }

  it should "give the first of two modules with one path" in {
    val first = named("login", ModuleGroup.Action, true, true, None, secret)
    val second = named("login", ModuleGroup.Main, false, false, None, title)
    val set = new ModuleSet:
      val modules = Vector(first, second)
    set.get("login") shouldBe Some(first)
  }

  it should "not read the modules before the first lookup, and only once" in {
    val reads = AtomicInteger(0)
    val set = new ModuleSet:
      def modules: Vector[ModuleMeta] =
        reads.incrementAndGet()
        Vector(named("login", ModuleGroup.Action, true, true, None, secret))
    reads.get shouldBe 0
    set.get("login") should not be empty
    set.get("nosuch") shouldBe None
    reads.get shouldBe 1
  }

  "sensitiveNames" should "hold the wire names of the sensitive parameters" in {
    meta(ModuleGroup.Action, false, false, None, title, secret).sensitiveNames shouldBe
      Set("lgpassword")
  }

  "ModuleGroup" should "match and compare" in {
    (ModuleGroup.Other("command"): ModuleGroup) match
      case ModuleGroup.Other(n) => n shouldBe "command"
      case _                    => fail()
    ModuleGroup.Other("a") shouldBe ModuleGroup.Other("a")
    ModuleGroup.Other("a") should not be ModuleGroup.Other("b")
    ModuleGroup.Action should not be ModuleGroup.Other("Action")
  }

  "ParamsSupport.put" should "replace in place and append" in {
    val v = ParamsSupport.put(
      ParamsSupport.put(ParamsSupport.put(Vector.empty, "a", Single("1")), "b", Flag),
      "a",
      Single("2")
    )
    v shouldBe Vector("a" -> Single("2"), "b" -> Flag)
    ParamsSupport.drop(v, "a") shouldBe Vector("b" -> Flag)
  }

  "ParamsSupport.dropAll" should "drop every name given" in {
    val v = Vector("a" -> Single("1"), "b" -> Flag, "c" -> Single("3"))
    ParamsSupport.dropAll(v, Vector("a", "c", "d")) shouldBe Vector("b" -> Flag)
  }

  "ParamsSupport.archiveTimestamp" should "write a whole second as MediaWiki names it" in {
    ParamsSupport.archiveTimestamp(Instant.parse("2026-01-02T03:04:05Z")) shouldBe
      "20260102030405"
  }

  it should "refuse an instant with a fraction of a second" in {
    (the[IllegalArgumentException] thrownBy
      ParamsSupport.archiveTimestamp(Instant.parse("2026-01-02T03:04:05.5Z"))).getMessage should
      include("not a whole second")
  }

  "ParamsSupport.instant" should "write whole seconds in UTC" in {
    ParamsSupport.instant(Instant.parse("2026-01-02T03:04:05.678Z")) shouldBe
      "2026-01-02T03:04:05Z"
  }

  "ParamsSupport.wire" should "pass a string through and unwrap a value" in {
    ParamsSupport.wire("a") shouldBe "a"
    ParamsSupport.wire(new WireValue { def wire = "b" }) shouldBe "b"
  }

  "ParamMeta" should "keep the values of an enumeration, closed unless it says it is open" in {
    title.values shouldBe empty
    title.open shouldBe false
    val closed = ParamMeta("type", "cmtype", "enum", values = Vector("file", "page"))
    closed.values shouldBe Vector("file", "page")
    closed.open shouldBe false
    val suggestions = ParamMeta("tags", "tags", "enum", multi = true, open = true)
    suggestions.values shouldBe empty
    suggestions.open shouldBe true
  }
