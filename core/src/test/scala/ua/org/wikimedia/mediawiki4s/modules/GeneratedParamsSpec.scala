package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.modules.generated.{ModuleRegistry, ModuleRegistryExamples}

/** Every generated class of the core set, checked against the snapshot it was generated from: the
  * cases every set shares (`GeneratedSetBehaviours`), and those that name a core module or its
  * size.
  */
class GeneratedParamsSpec
    extends GeneratedSetBehaviours(
      "core",
      ModuleRegistry,
      ModuleRegistryExamples.all,
      GeneratedParamsSpec.WriteActions
    ):

  "ModuleRegistry" should "list a hundred modules or more" in {
    CoreSnapshot.generatedPaths.size should be > 100
    ModuleRegistryExamples.all.count(_.request().isDefined) should be > 30
  }

  "the core snapshot" should "be recorded with its help" in {
    CoreSnapshot.hasHelp shouldBe true
  }

  "a session action" should "take its token as the caller gives it, never from the session" in {
    val logout = generated.LogoutParams("x")
    logout.toParams shouldBe Vector("token" -> Single("x"))
    logout.toRequest.token shouldBe None
    logout.toRequest.write shouldBe false
    CoreSnapshot.info("logout").parameters.find(_.name == "token").map(_.required) shouldBe
      Some(true)
    generated.LogoutParams.meta.parameters.map(p => (p.wireName, p.required)) shouldBe
      Vector("global" -> false, "token" -> true)
    // paraminfo says login and logout need write rights; the pipeline treats them as session actions
    CoreSnapshot.info("login").writerights shouldBe true
    CoreSnapshot.info("logout").writerights shouldBe true
    generated.LoginParams().toRequest.write shouldBe false
    generated.LoginParams().toRequest.token shouldBe None
    val sent = generated.LogoutParams.meta.request(Vector("token" -> Single("x")))
    sent.write shouldBe false
    sent.token shouldBe None
    // login's password is marked sensitive: a secret to the pipeline, and its request a POST
    CoreSnapshot
      .info("login")
      .parameters
      .filter(_.sensitive)
      .map(p => "lg" + p.name) should contain("lgpassword")
    ApiRequest.isSecret("lgpassword") shouldBe true
    generated.LoginParams().toRequest.post shouldBe true
  }

  /** The module at `path` with `open` of its parameter `wireName` turned the other way. */
  private def flipped(path: String, wireName: String): ModuleMeta =
    val m = ModuleRegistry.get(path).get
    m.parameters.exists(_.wireName == wireName) shouldBe true
    m.copy(parameters = m.parameters.map { p =>
      if p.wireName == wireName then p.copy(open = !p.open) else p
    })

  "ParamMeta.open" should "fail the pin when a closed enumeration is generated open" in {
    val mismatches = GeneratedSetBehaviours.openMismatches(
      Seq(flipped("query+categorymembers", "cmtype")),
      CoreSnapshot.info
    )
    mismatches shouldBe Vector(
      "query+categorymembers cmtype: generated open, the rule gives closed"
    )
  }

  it should "fail the pin when open-enums.tsv or a submodule list opens an enumeration generated closed" in {
    GeneratedSetBehaviours.openMismatches(
      Seq(flipped("edit", "contentmodel"), flipped("query", "prop")),
      CoreSnapshot.info
    ) shouldBe Vector(
      "edit contentmodel: generated closed, the rule gives open",
      "query prop: generated closed, the rule gives open"
    )
  }

object GeneratedParamsSpec:

  /** Every action of the core set whose request is a write, with the token type its `toRequest`
    * carries. Kept by hand on purpose: a write is paced, skipped under dry run and needs a login,
    * and the session fills the token, so a snapshot refresh that flips `writerights` or drops a
    * token type changes what the library does without changing a line of hand-written code. Such a
    * refresh must edit this list in a reviewed commit. The session actions (`login`, `clientlogin`,
    * `logout`), which paraminfo also marks as needing write rights, are not writes to the pipeline.
    */
  val WriteActions: Map[String, Option[String]] = Map(
    "acquiretempusername" -> None,
    "block" -> Some("csrf"),
    "changeauthenticationdata" -> None,
    "changecontentmodel" -> Some("csrf"),
    "clearhasmsg" -> None,
    "createaccount" -> None,
    "delete" -> Some("csrf"),
    "edit" -> Some("csrf"),
    "emailuser" -> Some("csrf"),
    "filerevert" -> Some("csrf"),
    "imagerotate" -> Some("csrf"),
    "import" -> Some("csrf"),
    "linkaccount" -> None,
    "managetags" -> Some("csrf"),
    "mergehistory" -> Some("csrf"),
    "move" -> Some("csrf"),
    "options" -> Some("csrf"),
    "patrol" -> Some("patrol"),
    "protect" -> Some("csrf"),
    "purge" -> None,
    "removeauthenticationdata" -> Some("csrf"),
    "resetpassword" -> Some("csrf"),
    "revisiondelete" -> Some("csrf"),
    "rollback" -> Some("rollback"),
    "setnotificationtimestamp" -> Some("csrf"),
    "setpagelanguage" -> Some("csrf"),
    "tag" -> Some("csrf"),
    "unblock" -> Some("csrf"),
    "undelete" -> Some("csrf"),
    "unlinkaccount" -> Some("csrf"),
    "upload" -> Some("csrf"),
    "userrights" -> Some("userrights"),
    "watch" -> Some("watch")
  )
