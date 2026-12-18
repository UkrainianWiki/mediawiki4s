package ua.org.wikimedia.mediawiki4s.codegen

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ScanFixtures.*

class ScanTiersSpec extends AnyFlatSpec with Matchers:

  private def tiersOf(ratings: Vector[Rating]): Vector[Option[Tier]] = ratings.map(_.tier)

  // the request layer

  "ScanTiers.request" should "rate a refusal for a missing target as works" in {
    val probe =
      probeJson("1.35", result("compare", "body", "refused", codes = Vector("nosuchrevid")))

    tiersOf(ScanTiers.request(Some(diffJson("1.35")), Some(probe), None)) shouldBe
      Vector(Some(Tier.Works))
  }

  it should "rate older-form warnings as a pipeline change" in {
    val legacy = Vector("main" -> "Unrecognized parameter: 'errorformat'")
    val probe = probeJson("1.27", result("query+info", "row", "warned", legacy = legacy))

    val ratings = ScanTiers.request(Some(diffJson("1.27")), Some(probe), None)

    tiersOf(ratings) shouldBe Vector(Some(Tier.Pipeline))
    ratings.head.module shouldBe Some("query+info")
    ratings.head.detail should include("Unrecognized parameter: 'errorformat'")
  }

  it should "rate a refusal the diff cannot explain as undetermined" in {
    val probe = probeJson("1.27", result("compare", "body", "refused", codes = Vector("baddiff")))

    val ratings = ScanTiers.request(Some(diffJson("1.27")), Some(probe), None)

    tiersOf(ratings) shouldBe Vector(None)
    ratings.head.detail should include("baddiff")
  }

  it should "rate a refusal as a request change when the diff marks its module" in {
    val probe = probeJson("1.27", result("compare", "body", "refused", codes = Vector("baddiff")))
    val diff = diffJson(
      "1.27",
      library = Vector(mark("parameter-missing", "compare", parameter = Some("fromslots")))
    )

    tiersOf(ScanTiers.request(Some(diff), Some(probe), None)) should contain only
      Some(Tier.Request)
  }

  it should "rate a validation code, in its older prefixed form too, as a request change" in {
    val probe = probeJson(
      "1.27",
      result("query+users", "row", "refused", codes = Vector("usbaduser_ususers")),
      result("query+users", "gender", "refused", codes = Vector("unknown_usprop")),
      result("query+users", "block", "refused", codes = Vector("badvalue"))
    )

    tiersOf(ScanTiers.request(Some(diffJson("1.27")), Some(probe), None)) shouldBe
      Vector.fill(3)(Some(Tier.Request))
  }

  it should "rate permissiondenied, and its older prefixed form, as works" in {
    val probe = probeJson(
      "1.27",
      result("query+recentchanges", "patrolled", "refused", codes = Vector("permissiondenied")),
      result("query+recentchanges", "row", "refused", codes = Vector("rcpermissiondenied"))
    )

    tiersOf(ScanTiers.request(Some(diffJson("1.27")), Some(probe), None)) shouldBe
      Vector.fill(2)(Some(Tier.Works))
  }

  it should "rate an outcome equal to 1.47's as works" in {
    val same = result("query+users", "row", "refused", codes = Vector("weird"))
    val baseline = probeJson("1.47", same)
    val probe = probeJson("1.35", same)

    val ratings = ScanTiers.request(Some(diffJson("1.35")), Some(probe), Some(baseline))

    tiersOf(ratings) shouldBe Vector(Some(Tier.Works))
    ratings.head.detail should include("1.47")
  }

  it should "rate permissiondenied and a missing target as works only where 1.47 refused alike" in {
    val baseline = probeJson(
      "1.47",
      result("query+recentchanges", "patrolled", "refused", codes = Vector("permissiondenied")),
      result("query+users", "row", "accepted"),
      result("compare", "body", "accepted"),
      result("query+info", "row", "refused", codes = Vector("badvalue"))
    )
    val probe = probeJson(
      "1.35",
      result("query+recentchanges", "patrolled", "refused", codes = Vector("rcpermissiondenied")),
      result("query+users", "row", "refused", codes = Vector("permissiondenied")),
      result("compare", "body", "refused", codes = Vector("nosuchrevid")),
      result("query+info", "row", "refused", codes = Vector("permissiondenied")),
      result("query+allpages", "row", "refused", codes = Vector("permissiondenied"))
    )

    ScanTiers
      .request(Some(diffJson("1.35")), Some(probe), Some(baseline))
      .map(r => (r.module, r.tier)) shouldBe Vector(
      (Some("query+recentchanges"), Some(Tier.Works)),
      (Some("query+users"), Some(Tier.Request)),
      (Some("compare"), Some(Tier.Request)),
      (Some("query+info"), None),
      (Some("query+allpages"), Some(Tier.Works))
    )
  }

  it should "rate a refusal of a family as works when any of 1.47's codes is of that family" in {
    val baseline = probeJson(
      "1.47",
      result("query+users", "row", "refused", codes = Vector("badvalue", "permissiondenied"))
    )
    val probe = probeJson(
      "1.35",
      result("query+users", "row", "refused", codes = Vector("permissiondenied"))
    )

    ScanTiers
      .request(Some(diffJson("1.35")), Some(probe), Some(baseline))
      .map(_.tier) shouldBe Vector(Some(Tier.Works))
  }

  it should "rate a warned outcome with neither codes nor older-form warnings as undetermined" in {
    val probe = probeJson("1.35", result("query+info", "row", "warned"))

    tiersOf(ScanTiers.request(Some(diffJson("1.35")), Some(probe), None)) shouldBe Vector(None)
  }

  it should "rate warning codes as a request change and an unreadable answer as pipeline" in {
    val probe = probeJson(
      "1.32",
      result("compare", "fromtimestamp", "warned", codes = Vector("unrecognizedvalues")),
      result("compare", "body", "unreadable", detail = Some("DecodeError: not JSON"))
    )

    tiersOf(ScanTiers.request(Some(diffJson("1.32")), Some(probe), None)) shouldBe
      Vector(Some(Tier.Request), Some(Tier.Pipeline))
  }

  it should "rate assertuser missing as a session change" in {
    val diff = diffJson(
      "1.27",
      library = Vector(mark("session-param-missing", "main", parameter = Some("assertuser")))
    )

    val ratings = ScanTiers.request(Some(diff), None, None)

    tiersOf(ratings) shouldBe Vector(Some(Tier.Session))
    ratings.head.module shouldBe None
  }

  it should "rate a fixed parameter missing as a pipeline change of the version" in {
    val labels = Vector.tabulate(180)(n => s"unit$n")
    val diff = diffJson(
      "1.27",
      library = Vector(
        mark("fixed-missing", "main", parameter = Some("errorformat"), labels = labels)
      )
    )

    val ratings = ScanTiers.request(Some(diff), None, None)

    tiersOf(ratings) shouldBe Vector(Some(Tier.Pipeline))
    ratings.head.module shouldBe None
    ratings.head.detail should not include "unit17"
  }

  it should "rate the request marks of a binding's module and a write's" in {
    val diff = diffJson(
      "1.27",
      library = Vector(
        mark("value-missing", "parse", parameter = Some("prop"), value = Some("parsewarnings")),
        mark("write-parameter-missing", "edit", parameter = Some("baserevid")),
        mark("token-changed", "edit", parameter = Some("token"))
      )
    )

    ScanTiers.request(Some(diff), None, None).map(r => (r.tier, r.module)) shouldBe Vector(
      (Some(Tier.Request), Some("parse")),
      (Some(Tier.Request), Some("edit")),
      (Some(Tier.Session), Some("edit"))
    )
  }

  it should "rate a crawl failure as undetermined for its module, the whole crawl's as main's" in {
    val diff = diffJson(
      "1.30",
      failures = Vector("paraminfo of query+revisions" -> "HttpError 500", "siteinfo" -> "no")
    )

    ScanTiers.request(Some(diff), None, None).map(r => (r.tier, r.module)) shouldBe Vector(
      (None, Some("query+revisions")),
      (None, Some("main"))
    )
  }

  // the response layer

  "ScanTiers.response" should
    "rate every binding blocked at the session layer when the run was blocked" in {
      val response = responseJson(
        "1.27",
        blocked = Some(blockedJson("session", "readers' logins", Some("badtoken")))
      )

      val ratings = ScanTiers.response(response, Vector.empty)

      ratings.map(r => (r.tier, r.kind, r.module)) shouldBe
        Vector((Some(Tier.Session), ScanTiers.BlockedKind, None))
      ratings.head.detail should include("blocked at the session layer")
      ratings.head.detail should include("action=login")
      ratings.head.detail should not include "secret-body"
    }

  it should "rate a run blocked at the write or the seeding layer as undetermined" in {
    val response =
      responseJson("1.27", blocked = Some(blockedJson("seeding", "seeding", None)))

    ScanTiers.response(response, Vector.empty).map(r => (r.tier, r.kind)) shouldBe
      Vector((None, ScanTiers.BlockedKind))
  }

  it should "rate a missing key as undetermined when the seeding had gaps" in {
    val module = observed("query+info", finding("NeverSent", "touched"))
    val withGap = responseJson(
      "1.27",
      gaps = Vector(gap("ordinary page", "pipeline")),
      modules = Vector(module)
    )
    val withoutGap = responseJson("1.27", modules = Vector(module))

    val gapRatings = ScanTiers.response(withGap, Vector.empty)
    gapRatings.filter(_.module.contains("query+info")).map(_.tier) shouldBe Vector(None)
    ScanTiers.response(withoutGap, Vector.empty).map(_.tier) shouldBe Vector(Some(Tier.Binding))
  }

  it should "quote a setup finding as the evidence of an undetermined gap" in {
    val response = responseJson("1.27", gaps = Vector(gap("suppressed", "write")))
    val setup = Vector("grant-missing" -> "oversight", "botpassword-made-by-eval" -> "ExampleAdmin")

    val ratings = ScanTiers.response(response, setup)

    ratings.map(_.tier) shouldBe Vector(None)
    ratings.head.detail should include("grant-missing oversight")
    ratings.head.detail should not include "ExampleAdmin"
  }

  it should "rate a write's seeding gap with a validation code as a request change of the write" in {
    val response =
      responseJson("1.27", gaps = Vector(gap("suppressed", "write", Some("badvalue"), "block")))

    ScanTiers.response(response, Vector.empty).map(r => (r.tier, r.module)) shouldBe
      Vector((Some(Tier.Request), Some("block")))
  }

  it should "rate a decode failure on an older-form answer as undetermined" in {
    val legacy = observed("paraminfo", finding("DecodeFailed", "row", legacyForm = true))
    val current = observed("paraminfo", finding("DecodeFailed", "row"))

    ScanTiers
      .response(responseJson("1.27", modules = Vector(legacy)), Vector.empty)
      .map(_.tier) shouldBe Vector(None)
    ScanTiers
      .response(responseJson("1.27", modules = Vector(current)), Vector.empty)
      .map(_.tier) shouldBe Vector(Some(Tier.Binding))
  }

  it should "rate a decode failure by its error alone, without the sample that met it" in {
    def located(index: Int, reader: String) = ujson.Obj(
      "kind" -> "DecodeFailed",
      "label" -> "row",
      "path" -> ujson.Null,
      "state" -> ujson.Null,
      "reader" -> ujson.Null,
      "detail" -> (s"paraminfo: row: decode failed: sample $index ($reader, Unit(row,main), " +
        "ApiRequest(paraminfo,Vector((modules,Multi(Vector(main, query+info)))),Vector(),false," +
        "false,None)): java.util.NoSuchElementException: key not found: index"),
      "legacyForm" -> false,
      "accepted" -> ujson.Null
    )
    val withError = located(2, "Suppressor")
    withError("error") = "java.util.NoSuchElementException: key not found: index"
    val module =
      observed("paraminfo", located(0, "Anonymous"), located(1, "Sysop"), withError)

    val ratings =
      ScanTiers.response(responseJson("1.35", modules = Vector(module)), Vector.empty)

    ratings.map(_.detail).distinct shouldBe Vector(
      "paraminfo: row: decode failed: java.util.NoSuchElementException: key not found: index"
    )
  }

  it should "rate a refusal by its code, whichever reader met it" in {
    val module = observed("query+users").copy(refusals =
      Vector("Anonymous", "Sysop", "Suppressor").map(refusal(_, "unaligned"))
    )

    val ratings = ScanTiers.response(responseJson("1.35", modules = Vector(module)), Vector.empty)

    ScanTiers.undetermined(ratings) shouldBe 1
  }

  it should "quote a gap by its layer, step, class and request, never its listed titles" in {
    def awaited(titles: String) =
      val failed = gap("await purge", "seeding")
      failed("detail") = "IllegalStateException: rows of recentchanges of deleted pages still " +
        s"left after PT30S: $titles"
      failed
    def detail(titles: String) = ScanTiers
      .response(responseJson("1.35", gaps = Vector(awaited(titles))), Vector.empty)
      .map(_.detail)

    detail("Oracle {run}/B, Oracle {run}/A") shouldBe detail("Oracle {run}/A")
    detail("Oracle {run}/A").head should include("seeding layer")
    detail("Oracle {run}/A").head should include("step await purge")
    detail("Oracle {run}/A").head should include("IllegalStateException")
    detail("Oracle {run}/A").head should not include "Oracle {run}/A"
  }

  it should "keep of a failure's message what names no seeded title" in {
    ScanTiers.failure(
      "IllegalStateException: rows still left after PT30S: Oracle {run}/B, Oracle {run}/A"
    ) shouldBe "IllegalStateException: rows still left after PT30S"
    ScanTiers.failure(
      "DecodeError: page \"Oracle {run}/Ordinary\": the main slot has no readable text"
    ) shouldBe "DecodeError: page \"{title}\": the main slot has no readable text"
    ScanTiers.failure("IllegalStateException: no target in state ordinary page") shouldBe
      "IllegalStateException: no target in state ordinary page"
    ScanTiers.failure("IllegalStateException: Oracle {run}/A") shouldBe "IllegalStateException"
  }

  it should "never quote the answer data a decode error carries" in {
    ScanTiers.failure(
      "DecodeError: expected string got int at index 12 (data: {\"title\":\"A page\",\"n\":1})"
    ) shouldBe "DecodeError: expected string got int at index 12"
    ScanTiers.failure("DecodeError: cannot read (data: 42) at the top") shouldBe
      "DecodeError: cannot read"
  }

  it should "rate an anonymous older permissiondenied by 1.47's refusal of the unit" in {
    val refused = observed("query+alldeletedrevisions").copy(refusals =
      Vector(refusal("Anonymous", "adrpermissiondenied"))
    )
    val response = responseJson("1.27", modules = Vector(refused))
    val refusedOn147 = responseJson(
      "1.47",
      modules = Vector(
        observed("query+alldeletedrevisions").copy(refusals =
          Vector(refusal("Anonymous", "permissiondenied", expected = true))
        )
      )
    )
    val acceptedOn147 =
      responseJson("1.47", modules = Vector(observed("query+alldeletedrevisions")))

    ScanTiers.response(response, Vector.empty, Some(refusedOn147)).map(_.tier) shouldBe
      Vector(Some(Tier.Works))
    ScanTiers.response(response, Vector.empty, Some(acceptedOn147)).map(_.tier) shouldBe
      Vector(Some(Tier.Request))
    ScanTiers.response(response, Vector.empty, None).map(_.tier) shouldBe Vector(Some(Tier.Works))
  }

  it should "rate a refusal of a family by any code 1.47 refused the unit with" in {
    val refused = observed("query+alldeletedrevisions").copy(refusals =
      Vector(refusal("Anonymous", "permissiondenied"))
    )
    val response = responseJson("1.27", modules = Vector(refused))
    // sorted, 1.47's codes put badvalue first
    val twoCodesOn147 = responseJson(
      "1.47",
      modules = Vector(
        observed("query+alldeletedrevisions").copy(refusals =
          Vector(
            refusal("Anonymous", "permissiondenied", expected = true),
            refusal("Anonymous", "badvalue", expected = true)
          )
        )
      )
    )

    ScanTiers.response(response, Vector.empty, Some(twoCodesOn147)).map(_.tier) shouldBe
      Vector(Some(Tier.Works))
  }

  it should "rate a stale entry whose state was not seeded as undetermined" in {
    val withGap = responseJson(
      "1.27",
      gaps = Vector(gap("deleted page", "pipeline")),
      modules = Vector(observed("query+info")),
      stale = Vector(staleJson("Stale", "query+info"))
    )
    val withoutGap = responseJson(
      "1.27",
      modules = Vector(observed("query+info")),
      stale = Vector(staleJson("Stale", "query+info"))
    )

    ScanTiers
      .response(withGap, Vector.empty)
      .filter(_.module.contains("query+info"))
      .map(r => (r.tier, r.kind)) shouldBe Vector((None, "Stale"))
    // without a gap the entry is listed as not holding, and gives no tier
    ScanTiers.response(withoutGap, Vector.empty) shouldBe empty
  }

  it should "rate the stale entries of a module not observed as undetermined" in {
    val response = responseJson(
      "1.27",
      modules = Vector(notObserved("compare")),
      stale = Vector(staleJson("StaleRefusal", "compare"))
    )

    ScanTiers.response(response, Vector.empty).map(r => (r.tier, r.kind, r.module)) shouldBe
      Vector((None, "NotObserved", Some("compare")), (None, "StaleRefusal", Some("compare")))
  }

  it should "rate an accepted finding as works, with its entry" in {
    val module = observed(
      "query+info",
      finding("OptionNeverAbsent", "touched", accepted = Some("NoneByValue(query+info,touched)"))
    )

    val ratings = ScanTiers.response(responseJson("1.47", modules = Vector(module)), Vector.empty)

    ratings.map(_.tier) shouldBe Vector(Some(Tier.Works))
    ratings.head.detail should include("NoneByValue(query+info,touched)")
  }

  it should "rate the findings of a binding and an unread key by the table" in {
    val module = observed(
      "query+info",
      finding("PlainOmitted", "length"),
      finding("GateMismatch", "touched"),
      finding("NoSample", "watched"),
      finding("Unread", "new")
    )

    ScanTiers
      .response(responseJson("1.35", modules = Vector(module)), Vector.empty)
      .map(r => (r.kind, r.tier)) shouldBe Vector(
      ("PlainOmitted", Some(Tier.Binding)),
      ("GateMismatch", Some(Tier.Binding)),
      ("NoSample", None),
      ("Unread", Some(Tier.Works))
    )
  }

  it should "rate unexpected refusals by their code, and leave the expected ones alone" in {
    val module = observed("query+users").copy(
      refusals = Vector(
        refusal("Anonymous", "usbaduser_ususers"),
        refusal("Anonymous", "adrpermissiondenied"),
        refusal("Sysop", "unaligned"),
        refusal("Sysop", "nosuchrevid", expected = true)
      )
    )

    ScanTiers
      .response(responseJson("1.27", modules = Vector(module)), Vector.empty)
      .map(_.tier) shouldBe Vector(Some(Tier.Request), Some(Tier.Works), None)
  }

  // a binding's tier

  "ScanTiers.binding" should "give the highest determined tier with the undetermined count" in {
    ScanTiers.binding(Vector(rating(Some(Tier.Binding)), rating(None))) shouldBe
      "binding (+1 undetermined)"
  }

  it should "give works only with nothing above works and nothing undetermined" in {
    ScanTiers.binding(Vector.empty) shouldBe "works"
    ScanTiers.binding(Vector(rating(Some(Tier.Works)))) shouldBe "works"
    ScanTiers.binding(Vector(rating(Some(Tier.Works)), rating(None))) shouldBe
      "undetermined (1)"
  }

  it should "rank pipeline and session above request, and count each undetermined once" in {
    val ratings = Vector(
      rating(Some(Tier.Request)),
      rating(Some(Tier.Session)),
      rating(Some(Tier.Pipeline)),
      rating(None, "a"),
      rating(None, "a"),
      rating(None, "b")
    )

    ScanTiers.binding(ratings) shouldBe "pipeline and session (+2 undetermined)"
  }

  "ScanTiers.Rules" should "name every layer of the table, and the amendments" in {
    ScanTiers.Rules.map(_.layer).distinct shouldBe Vector("request", "response", "setup")
    ScanTiers.Rules.map(_.condition).mkString("\n") should include("1.47")
    ScanTiers.Rules.map(_.condition).mkString("\n") should include("oracle")
    ScanTiers.Rules.map(_.condition).mkString("\n") should not include "1.43"
  }

  "ScanTiers.ContainerGroups" should "hold only the container's own group, not the stock suppress" in {
    // `suppress` is a stock group from MediaWiki 1.34 (REL1_47's MainConfigSchema GroupPermissions)
    ScanTiers.ContainerGroups shouldBe Set("oracle")
  }

  "ScanTiers.Baseline" should "be 1.47, the control, which the shapes take as their reference" in {
    ScanTiers.Baseline shouldBe "1.47"
    ScanShapes.Reference shouldBe ScanTiers.Baseline
  }
