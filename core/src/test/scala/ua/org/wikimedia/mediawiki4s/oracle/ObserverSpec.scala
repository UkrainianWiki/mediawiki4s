package ua.org.wikimedia.mediawiki4s.oracle

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.testkit.*

/** The observer over scripted answers: what it asks, the props of each answer, continuation and
  * refusals.
  */
class ObserverSpec extends AnyFlatSpec with Matchers:
  import ObserverSpec.*

  "Observer.plan" should "ask the units, all values, each value alone, the baseline and examples" in {
    Observer
      .plan(selected, seeded, Reader.Sysop, Values, Vector.empty, Documented)
      .map(_.shape) shouldBe Vector(
      Shape.Unit("user"),
      Shape.AllValues,
      Shape.PropValue("ids"),
      Shape.PropValue("user"),
      Shape.PropValue(Restricted),
      Shape.PropValue(Excluded),
      Shape.Baseline,
      Shape.Example(ExampleIndex)
    )
  }

  it should "not ask an anonymous reader a restricted value alone" in {
    Observer
      .plan(selected, seeded, Reader.Anonymous, Values, Vector.empty, Documented)
      .map(_.shape) should not contain Shape.PropValue(Restricted)
  }

  it should "ask a value left out of every AllValues request alone, for the report" in {
    Observer
      .plan(selected, seeded, Reader.Anonymous, Values, Vector.empty, Documented)
      .map(_.shape) should contain(Shape.PropValue(Excluded))
  }

  it should "give each answer the prop values its request sent" in {
    val props = Observer
      .plan(selected, seeded, Reader.Sysop, Values, Vector.empty, Documented)
      .map(planned => planned.shape -> planned.props)
      .toMap
    props(Shape.Unit("user")) shouldBe Set("user")
    props(Shape.AllValues) shouldBe Set("ids", "user", Restricted)
    props(Shape.PropValue("ids")) shouldBe Set("ids")
    props(Shape.Baseline) shouldBe empty
    props(Shape.Example(ExampleIndex)) shouldBe Set("ids", "user")
  }

  it should "send each value alone on the AllValues request" in {
    val alone = Observer
      .plan(selected, seeded, Reader.Sysop, Values, Vector.empty, Documented)
      .collectFirst { case Planned(Shape.PropValue("ids"), request, _) => request }
    alone shouldBe Some(allValues(Values.filterNot(_ == Excluded)).param(Prop, Multi(Seq("ids"))))
  }

  "plan" should "ask each newer value alone, in its own shape, after 1.47's values" in {
    val planned = Observer.plan(selected, seeded, Reader.Sysop, Values, Newer, Documented)
    planned.map(_.shape).filter(isNewer) shouldBe Vector(Shape.NewerPropValue(NewerValue))
    val shapes = planned.map(_.shape)
    shapes.indexOf(Shape.NewerPropValue(NewerValue)) should be > shapes.indexOf(
      Shape.PropValue(Excluded)
    )
    val newer = planned.collectFirst { case Planned(Shape.NewerPropValue(_), request, props) =>
      request -> props
    }
    newer shouldBe Some(
      allValues(Values.filterNot(_ == Excluded)).param(Prop, Multi(Seq(NewerValue))) ->
        Set(NewerValue)
    )
  }

  it should "leave the AllValues request without the newer values" in {
    def all(newer: Vector[String]) = Observer
      .plan(selected, seeded, Reader.Sysop, Values, newer, Documented)
      .collectFirst { case Planned(Shape.AllValues, request, _) => request }
    all(Newer) shouldBe all(Vector.empty)
  }

  it should "not ask a newer value that is restricted, as the anonymous reader" in {
    Observer
      .plan(selected, seeded, Reader.Anonymous, Values, Vector(Restricted), Documented)
      .map(_.shape) should not contain Shape.NewerPropValue(Restricted)
  }

  it should "ask a fixed row's newer value alone on its unit's request, by its prop parameter" in {
    Observer.plan(
      siteInfo,
      seeded,
      Reader.Anonymous,
      Vector.empty,
      Vector(Sbom),
      Vector.empty
    ) shouldBe
      Vector(
        Planned(Shape.Unit(Claims.Row), siteInfoRequest, Observer.FixedProps),
        Planned(
          Shape.NewerPropValue(Sbom),
          siteInfoRequest.param(SiProp, Multi(Seq(Sbom))),
          Set(Sbom)
        )
      )
  }

  it should "ask no newer value of a fixed row whose 1.47 snapshot has no prop parameter" in {
    val paramInfo = siteInfo.copy(
      path = ParamInfoPath,
      units = _ => Vector(ClaimUnit(ParamInfoPath, Claims.Row, None, siteInfoRequest, _ => ()))
    )
    Observer
      .plan(paramInfo, seeded, Reader.Sysop, Vector.empty, Vector(Sbom), Vector.empty)
      .map(_.shape) shouldBe Vector(Shape.Unit(Claims.Row))
  }

  it should "give a fixed row's answers one empty value and a baseline none" in {
    val planned =
      Observer.plan(fixed, seeded, Reader.Anonymous, Vector.empty, Vector.empty, Documented)
    planned.map(_.shape) shouldBe
      Vector(Shape.Unit(Claims.Row), Shape.Baseline, Shape.Example(ExampleIndex))
    planned.map(_.props) shouldBe Vector(Observer.FixedProps, Set.empty, Observer.FixedProps)
  }

  "Observer.observe" should "merge the continuation before it keeps the seeded rows" in {
    val backend = ScriptedBackend.sync(
      Step.api(UnitParams*)(Reply.json(FirstFragment)),
      Step
        .api(UnitParams :+ (Continue -> "5|6") :+ ("continue" -> "||")*)(Reply.json(SecondFragment))
    )
    val observation = observer(Reader.Anonymous -> wiki(backend)).observe(fixedUnit, seeded)
    observation.refusals shouldBe empty
    observation.answers shouldBe Vector(
      Answer(
        Path,
        Reader.Anonymous,
        Shape.Unit(Claims.Row),
        unitRequest,
        Observer.FixedProps,
        ujson.read(Merged)
      )
    )
    backend.assertExhausted()
  }

  it should "record a refused request and go on" in {
    val backend = ScriptedBackend.sync(
      Step.api(UnitParams*)(Reply.json(Refused)),
      Step.api(UnitParams*)(Reply.json(Answered))
    )
    val twice = fixedUnit.copy(units = seeded => fixedUnit.units(seeded) ++ fixedUnit.units(seeded))
    val observation = observer(Reader.Anonymous -> wiki(backend)).observe(twice, seeded)
    observation.refusals shouldBe Vector(
      Refusal(Path, Reader.Anonymous, Shape.Unit(Claims.Row), unitRequest, RefusalCode)
    )
    observation.answers.map(_.shape) shouldBe Vector(Shape.Unit(Claims.Row))
    backend.assertExhausted()
  }

  it should "ask every reader with its own wiki, in the order of the readers" in {
    val anonymous = ScriptedBackend.sync(Step.api(UnitParams*)(Reply.json(Answered)))
    val sysop = ScriptedBackend.sync(Step.api(UnitParams*)(Reply.json(Answered)))
    val observation = observer(
      Reader.Sysop -> wiki(sysop),
      Reader.Anonymous -> wiki(anonymous)
    ).observe(fixedUnit, seeded)
    observation.answers.map(_.reader) shouldBe Vector(Reader.Anonymous, Reader.Sysop)
    anonymous.assertExhausted()
    sysop.assertExhausted()
  }

  it should "label a unit's rows by their shadow's ids and keep the seeded ones" in {
    val backend = ScriptedBackend.sync(
      Step.api(UserUnit*)(Reply.json(Unlabelled)),
      Step.api(UserShadow*)(Reply.json(Shadow))
    )
    val observation = observer(Reader.Anonymous -> wiki(backend)).observe(identified, seeded)
    observation.refusals shouldBe empty
    observation.answers shouldBe Vector(
      Answer(
        Path,
        Reader.Anonymous,
        Shape.Unit("user"),
        userRequest,
        Set("user"),
        ujson.read(Labelled)
      )
    )
    backend.assertExhausted()
  }

  it should "ask an unaligned pair once more and keep it when it then pairs" in {
    val backend = ScriptedBackend.sync(
      Step.api(UserUnit*)(Reply.json(Unlabelled)),
      Step.api(UserShadow*)(Reply.json(ShortShadow)),
      Step.api(UserUnit*)(Reply.json(Unlabelled)),
      Step.api(UserShadow*)(Reply.json(Shadow))
    )
    val observation = observer(Reader.Anonymous -> wiki(backend)).observe(identified, seeded)
    observation.refusals shouldBe empty
    observation.answers.map(_.body) shouldBe Vector(ujson.read(Labelled))
    backend.assertExhausted()
  }

  it should "refuse as unaligned an answer whose shadow holds another count of rows twice" in {
    val backend = ScriptedBackend.sync(
      Step.api(UserUnit*)(Reply.json(Unlabelled)),
      Step.api(UserShadow*)(Reply.json(ShortShadow)),
      Step.api(UserUnit*)(Reply.json(Unlabelled)),
      Step.api(UserShadow*)(Reply.json(ShortShadow))
    )
    val observation = observer(Reader.Anonymous -> wiki(backend)).observe(identified, seeded)
    observation.answers shouldBe empty
    observation.refusals shouldBe Vector(
      Refusal(Path, Reader.Anonymous, Shape.Unit("user"), userRequest, Observer.Unaligned)
    )
    backend.assertExhausted()
  }

  it should "send no shadow for a request that sends the identity values" in {
    val withIds = userRequest.param(Prop, Multi(Seq("user", "ids")))
    val module =
      identified.copy(units = _ => Vector(ClaimUnit(Path, "user", None, withIds, _ => ())))
    val backend = ScriptedBackend.sync(Step.api(UserShadow*)(Reply.json(Shadow)))
    val observation = observer(Reader.Anonymous -> wiki(backend)).observe(module, seeded)
    observation.answers.map(_.body) shouldBe Vector(ujson.read(KeptShadow))
    backend.assertExhausted()
  }

  it should "refuse as unaligned a shadow whose row differs in a key the answer holds" in {
    val differs = Shadow.replace("ExampleUser", "ExampleBot")
    val backend = ScriptedBackend.sync(
      Step.api(UserUnit*)(Reply.json(Unlabelled)),
      Step.api(UserShadow*)(Reply.json(differs)),
      Step.api(UserUnit*)(Reply.json(Unlabelled)),
      Step.api(UserShadow*)(Reply.json(differs))
    )
    val observation = observer(Reader.Anonymous -> wiki(backend)).observe(identified, seeded)
    observation.answers shouldBe empty
    observation.refusals.map(_.code) shouldBe Vector(Observer.Unaligned)
    backend.assertExhausted()
  }

  it should "mark a refusal of the shadow as the shadow's" in {
    val backend = ScriptedBackend.sync(
      Step.api(UserUnit*)(Reply.json(Unlabelled)),
      Step.api(UserShadow*)(Reply.json(Refused))
    )
    val observation = observer(Reader.Anonymous -> wiki(backend)).observe(identified, seeded)
    observation.answers shouldBe empty
    observation.refusals shouldBe Vector(
      Refusal(
        Path,
        Reader.Anonymous,
        Shape.Unit("user"),
        userRequest,
        s"${Observer.ShadowPrefix}$RefusalCode"
      )
    )
    backend.assertExhausted()
  }

  it should "label the rows of a flat list by their shadow's log ids" in {
    val backend = ScriptedBackend.sync(
      Step.api(LogUnit*)(Reply.json(LogRows)),
      Step.api(LogShadow*)(Reply.json(LogShadowRows))
    )
    val observation = observer(Reader.Anonymous -> wiki(backend)).observe(logList, seeded)
    observation.refusals shouldBe empty
    observation.answers.map(_.body) shouldBe Vector(ujson.read(LogLabelled))
    backend.assertExhausted()
  }

  it should "fail on a failed assertion or an internal error, never refuse it" in {
    for code <- Seq("assertnameduserfailed", "internal_api_error_TypeError") do
      val failed = s"""{"errors":[{"code":"$code","text":"Failed.","module":"main"}]}"""
      val backend = ScriptedBackend.sync(Step.api(UnitParams*)(Reply.json(failed)))
      val error = intercept[ApiError](
        observer(Reader.Anonymous -> wiki(backend)).observe(fixedUnit, seeded)
      )
      error.code shouldBe code
      backend.assertExhausted()
  }

  it should "refuse, never fail on, a newer value's internal error or failed read" in {
    val stuck = """{"continue":{"sicontinue":"1"},"query":{}}"""
    val cases = Seq(
      Vector(Step.api(SiteInfoNewer*)(Reply.json(failure("internal_api_error_TypeError")))) ->
        "internal_api_error_TypeError",
      // A continuation that does not advance: the observer's IllegalStateException.
      Vector(
        Step.api(SiteInfoNewer*)(Reply.json(stuck)),
        Step.api(SiteInfoNewer :+ ("sicontinue" -> "1")*)(Reply.json(stuck))
      ) -> "IllegalStateException"
    )
    for (steps, code) <- cases do
      val backend = ScriptedBackend.sync(Step.api(SiteInfoUnit*)(Reply.json(Answered)) +: steps*)
      val observation = scanObserver(Reader.Anonymous -> wiki(backend)).observe(siteInfo, seeded)
      observation.answers.map(_.shape) shouldBe Vector(Shape.Unit(Claims.Row))
      observation.refusals shouldBe Vector(
        Refusal(
          SiteInfoPath,
          Reader.Anonymous,
          Shape.NewerPropValue(Sbom),
          siteInfoRequest.param(SiProp, Multi(Seq(Sbom))),
          code
        )
      )
      backend.assertExhausted()
  }

  it should "still fail on a newer value's failed assertion" in {
    val backend = ScriptedBackend.sync(
      Step.api(SiteInfoUnit*)(Reply.json(Answered)),
      Step.api(SiteInfoNewer*)(Reply.json(failure("assertnameduserfailed")))
    )
    val error = intercept[ApiError](
      scanObserver(Reader.Anonymous -> wiki(backend)).observe(siteInfo, seeded)
    )
    error.code shouldBe "assertnameduserfailed"
    backend.assertExhausted()
  }

  it should "still fail on an internal error of a request that is not a newer value's" in {
    val backend =
      ScriptedBackend.sync(Step.api(SiteInfoUnit*)(Reply.json(failure("internal_api_error_X"))))
    intercept[ApiError](
      scanObserver(Reader.Anonymous -> wiki(backend)).observe(siteInfo, seeded)
    ).code shouldBe "internal_api_error_X"
    backend.assertExhausted()
  }

  "Observer.labelled" should "pair PHP's empty row, [], with its shadow's row and label it" in {
    val rows = KeyPath.parse("query.pages[].redirects[]")
    val body = ujson.read("""{"query":{"pages":[{"redirects":[[],{"fragment":"F"}]}]}}""")
    val shadow = ujson.read(
      s"""{"query":{"pages":[{"redirects":[{"title":"$Title"},{"title":"$Title","fragment":"F"}]}]}}"""
    )
    val state = ujson.Str(Ordinary.name)
    Observer.labelled(body, shadow, rows, seeded) shouldBe Some(
      ujson.Obj(
        "query" -> ujson.Obj(
          "pages" -> ujson.Arr(
            ujson.Obj(
              "redirects" -> ujson.Arr(
                ujson.Obj(Seeded.StateKey -> state),
                ujson.Obj("fragment" -> "F", Seeded.StateKey -> state)
              )
            )
          )
        )
      )
    )
    val notEmpty = ujson.read("""{"query":{"pages":[{"redirects":[[1],{"fragment":"F"}]}]}}""")
    Observer.labelled(notEmpty, shadow, rows, seeded) shouldBe None
  }

  "Observer.shadowOf" should "send no shadow for a baseline, which asks no module" in {
    Observer.shadowOf(identified, Planned(Shape.Baseline, userRequest, Set.empty)) shouldBe None
    Observer.shadowOf(identified, Planned(Shape.Unit("user"), userRequest, Set("user"))) shouldBe
      Some(userRequest.param(Prop, Multi(Seq("user", "ids"))))
  }

  it should "add loginfo to a request of recentchanges that sends ids alone" in {
    val request =
      ApiRequest("query", "list" -> Multi(Seq("recentchanges")), RcProp -> Multi(Seq("ids")))
    Observer.shadowOf(changes, Planned(Shape.PropValue("ids"), request, Set("ids"))) shouldBe
      Some(request.param(RcProp, Multi(Seq("ids", "loginfo"))))
  }

  it should "start from the parameter's defaults for a request that does not send it" in {
    val request = ApiRequest("query", "list" -> Multi(Seq("recentchanges")))
    Observer.shadowOf(changes, Planned(Shape.Example(0), request, Set.empty)) shouldBe
      Some(request.param(RcProp, Multi(Seq("title", "timestamp", "ids", "loginfo"))))
    Observer.shadowOf(
      changes.copy(identityValues = Set("ids")),
      Planned(Shape.Example(0), request, Set.empty)
    ) shouldBe None
  }

  "Observer.observe" should "fail when the continuation takes more than the cap" in {
    val steps = (0 until Observer.MaxSteps).map { step =>
      val position = if step == 0 then Vector.empty else Vector(Continue -> step.toString)
      Step.api(UnitParams ++ position*)(Reply.json(continuing(step + 1)))
    }
    val backend = ScriptedBackend.sync(steps*)
    val error = intercept[IllegalStateException](
      observer(Reader.Anonymous -> wiki(backend)).observe(fixedUnit, seeded)
    )
    error.getMessage should include(s"more than ${Observer.MaxSteps} answers")
    backend.assertExhausted()
  }

  it should "read an example's first answer only, its continuation not followed" in {
    // An example names no limit and the unfiltered lists (logevents, recentchanges) hold every
    // earlier run's rows: followed to the end, the server's default limit would take more answers
    // than the cap on a container seeded many times. Its first answer shows the example's shape.
    val documented = fixed.copy(units = _ => Vector.empty, baseline = _ => None)
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "prop" -> "revisions",
        "titles" -> Title,
        Prop -> "ids|user"
      )(Reply.json(FirstFragment))
    )
    val observation =
      new Observer(
        Map(Reader.Anonymous -> wiki(backend)),
        _ => Vector.empty,
        _ => Vector.empty,
        _ => Documented
      )
        .observe(documented, seeded)
    observation.answers.map(_.shape) shouldBe Vector(Shape.Example(ExampleIndex))
    observation.refusals shouldBe empty
    backend.assertExhausted()
  }

  it should "fail when the continuation does not advance" in {
    val backend = ScriptedBackend.sync(
      Step.api(UnitParams*)(Reply.json(continuing(1))),
      Step.api(UnitParams :+ (Continue -> "1")*)(Reply.json(continuing(1)))
    )
    val error = intercept[IllegalStateException](
      observer(Reader.Anonymous -> wiki(backend)).observe(fixedUnit, seeded)
    )
    error.getMessage should include("does not advance")
    backend.assertExhausted()
  }

object ObserverSpec:

  private val Path = "query+revisions"
  private val Prop = "rvprop"
  private val Continue = "rvcontinue"
  private val NewerValue = "tempexpired"
  private val Newer = Vector(NewerValue)
  private def isNewer(shape: Shape): Boolean = shape match
    case Shape.NewerPropValue(_) => true
    case _                       => false
  private val Restricted = "patrolled"
  private val Excluded = "preload"
  private val Values = Vector("ids", "user", Restricted, Excluded)
  private val ExampleIndex = 2
  private val RefusalCode = "permissiondenied"
  private val Title = "Oracle 1/A"
  private val Ordinary = StateId("ordinary page")
  private val Hidden = StateId("user hidden")
  private val LogId = 9L
  private val RcProp = "rcprop"

  private val seeded = Seeded(
    "1",
    "Oracle 1/",
    Map(Title -> Ordinary),
    Map(5L -> Ordinary, 6L -> Ordinary, 7L -> Hidden),
    Map(LogId -> Hidden),
    Map.empty,
    Map.empty,
    Map(Ordinary -> Vector(Title)),
    Instant.EPOCH
  )

  private val Documented = Vector(
    ExampleIndex -> Vector(
      "action" -> "query",
      "prop" -> "revisions",
      "titles" -> "Main Page",
      Prop -> "ids|user"
    )
  )

  private def query(params: (String, ParamValue)*): ApiRequest =
    ApiRequest("query", (("prop" -> Multi(Seq("revisions"))) +: params)*)

  private def titles: (String, ParamValue) = "titles" -> Multi(Seq(Title))

  private def allValues(values: Vector[String]): ApiRequest =
    query(titles, Prop -> Multi(values))

  private val selected = OracleModule(
    path = Path,
    rows = Some(KeyPath.parse("query.pages[].revisions[]")),
    propParameter = Some(Prop),
    units = _ =>
      Vector(ClaimUnit(Path, "user", None, query(titles, Prop -> Multi(Seq("user"))), _ => ())),
    baseline = _ => Some(ApiRequest("query", titles)),
    allValues = (_, reader) =>
      Some(
        allValues(
          Values.filterNot(value =>
            value == Excluded || reader == Reader.Anonymous && value == Restricted
          )
        )
      ),
    restrictedValues = Set(Restricted),
    excludedValues = Set(Excluded),
    identityValues = Set.empty,
    propDefaults = Vector.empty,
    targets = _ => Vector(titles),
    targetParams = OracleModules.PageSetParams,
    exampleTarget = _ => Title,
    maps = Set.empty
  )

  private val fixed = selected.copy(
    propParameter = None,
    units = _ => Vector(ClaimUnit(Path, Claims.Row, None, query(titles), _ => ())),
    allValues = (_, _) => None,
    restrictedValues = Set.empty,
    excludedValues = Set.empty
  )

  private val unitRequest =
    ApiRequest("query", "prop" -> Multi(Seq("revisions")), "revids" -> Multi(Seq("5")))

  /** The unit's request as the backend sees it. */
  private val UnitParams = Vector("action" -> "query", "prop" -> "revisions", "revids" -> "5")

  /** A fixed row over `query.pages[]`, one unit and nothing else. */
  private val fixedUnit = fixed.copy(
    rows = Some(KeyPath.parse("query.pages[]")),
    units = _ => Vector(ClaimUnit(Path, Claims.Row, None, unitRequest, _ => ())),
    baseline = _ => None
  )

  private val SiteInfoPath = "query+siteinfo"
  private val ParamInfoPath = "paraminfo"

  /** siteinfo's prop parameter, as its 1.47 snapshot names it. */
  private val SiProp = "siprop"
  private val Sbom = "sbom"

  private val siteInfoRequest =
    ApiRequest("query", "meta" -> Multi(Seq("siteinfo")), SiProp -> Multi(Seq("general")))

  /** A fixed row of a call, siteinfo's: one unit and nothing else. */
  private val siteInfo = fixed.copy(
    path = SiteInfoPath,
    rows = None,
    units = _ => Vector(ClaimUnit(SiteInfoPath, Claims.Row, None, siteInfoRequest, _ => ())),
    baseline = _ => None
  )

  private val SiteInfoUnit = Vector("action" -> "query", "meta" -> "siteinfo", SiProp -> "general")
  private val SiteInfoNewer = Vector("action" -> "query", "meta" -> "siteinfo", SiProp -> Sbom)

  private def failure(code: String): String =
    s"""{"errors":[{"code":"$code","text":"Failed.","module":"main"}]}"""

  /** An observer that asks [[Sbom]] as a newer value of every module. */
  private def scanObserver(readers: (Reader, Wiki[Identity])*): Observer =
    new Observer(readers.toMap, _ => Vector.empty, _ => Vector(Sbom), _ => Vector.empty)

  private def wiki(backend: ScriptedBackend[Identity]): Wiki[Identity] =
    Wiki(TestWiki.config, backend)

  private def observer(readers: (Reader, Wiki[Identity])*): Observer =
    new Observer(readers.toMap, _ => Vector.empty, _ => Vector.empty, _ => Vector.empty)

  /** The first fragment: the seeded page with its first revision, and a page not seeded. */
  private val FirstFragment =
    """{"continue":{"rvcontinue":"5|6","continue":"||"},"query":{"pages":[
      |{"pageid":1,"title":"Oracle 1/A","revisions":[{"revid":5}]},
      |{"pageid":2,"title":"Other","revisions":[{"revid":9}]}]}}""".stripMargin

  /** The second fragment: the seeded page's second revision, its page without a title. */
  private val SecondFragment =
    """{"batchcomplete":true,"query":{"pages":[{"pageid":1,"revisions":[{"revid":6}]}]}}"""

  private val Merged =
    """{"query":{"pages":[{"pageid":1,"title":"Oracle 1/A",
      |"revisions":[{"revid":5},{"revid":6}]}]}}""".stripMargin

  private val Answered = """{"batchcomplete":true,"query":{"pages":[]}}"""

  private val Refused =
    s"""{"errors":[{"code":"$RefusalCode","text":"Not allowed.","module":"query"}]}"""

  /** An answer whose continuation is at `position`. */
  private def continuing(position: Int): String =
    s"""{"continue":{"$Continue":"$position"},"query":{"pages":[]}}"""

  /** A module whose rows need `ids` to be told apart: one unit, `rvprop=user` over revisions. */
  private val userRequest = ApiRequest(
    "query",
    "prop" -> Multi(Seq("revisions")),
    "revids" -> Multi(Seq("5", "7", "9")),
    Prop -> Multi(Seq("user"))
  )

  private val identified = selected.copy(
    units = _ => Vector(ClaimUnit(Path, "user", None, userRequest, _ => ())),
    allValues = (_, _) => None,
    baseline = _ => None,
    identityValues = Set("ids")
  )

  private val UserUnit =
    Vector("action" -> "query", "prop" -> "revisions", "revids" -> "5|7|9", Prop -> "user")

  private val UserShadow = UserUnit.filterNot { case (name, _) => name == Prop } :+
    (Prop -> "user|ids")

  /** The unit's answer: no row carries a revid. */
  private val Unlabelled =
    """{"batchcomplete":true,"query":{"pages":[
      |{"pageid":1,"title":"Oracle 1/A","revisions":[{"user":"ExampleOracle"},{"userhidden":true}]},
      |{"pageid":2,"title":"Other","revisions":[{"user":"ExampleUser"}]}]}}""".stripMargin

  /** The shadow's answer: the same rows with their revids. */
  private val Shadow =
    """{"batchcomplete":true,"query":{"pages":[
      |{"pageid":1,"title":"Oracle 1/A","revisions":[{"revid":5,"user":"ExampleOracle"},
      |{"revid":7,"userhidden":true}]},
      |{"pageid":2,"title":"Other","revisions":[{"revid":9,"user":"ExampleUser"}]}]}}""".stripMargin

  private val ShortShadow =
    """{"batchcomplete":true,"query":{"pages":[
      |{"pageid":1,"title":"Oracle 1/A","revisions":[{"revid":5,"user":"ExampleOracle"}]}]}}""".stripMargin

  /** The unit's answer as kept: each seeded row with its state, the page whose only revision was
    * not seeded dropped.
    */
  private val Labelled =
    s"""{"query":{"pages":[
       |{"pageid":1,"title":"Oracle 1/A","revisions":[
       |{"user":"ExampleOracle","${Seeded.StateKey}":"ordinary page"},
       |{"userhidden":true,"${Seeded.StateKey}":"user hidden"}]}]}}""".stripMargin

  /** The shadow's answer as kept: the unseeded revision and its emptied page dropped. */
  private val KeptShadow =
    """{"query":{"pages":[
      |{"pageid":1,"title":"Oracle 1/A","revisions":[{"revid":5,"user":"ExampleOracle"},
      |{"revid":7,"userhidden":true}]}]}}""".stripMargin

  /** A flat list whose rows need `ids`: one unit, `leprop=comment`. */
  private val logRequest = ApiRequest(
    "query",
    "list" -> Multi(Seq("logevents")),
    "leprop" -> Multi(Seq("comment"))
  )

  private val logList = identified.copy(
    rows = Some(KeyPath.parse("query.logevents[]")),
    propParameter = Some("leprop"),
    units = _ => Vector(ClaimUnit("query+logevents", "comment", None, logRequest, _ => ()))
  )

  private val LogUnit = Vector("action" -> "query", "list" -> "logevents", "leprop" -> "comment")

  private val LogShadow =
    Vector("action" -> "query", "list" -> "logevents", "leprop" -> "comment|ids")

  private val LogRows =
    """{"batchcomplete":true,"query":{"logevents":[{"comment":"seeded"},{"comment":"other"}]}}"""

  private val LogShadowRows =
    s"""{"batchcomplete":true,"query":{"logevents":[{"logid":$LogId,"comment":"seeded"},
       |{"logid":99,"comment":"other"}]}}""".stripMargin

  private val LogLabelled =
    s"""{"query":{"logevents":[{"comment":"seeded","${Seeded.StateKey}":"${Hidden.name}"}]}}"""

  /** recentchanges' identity: `ids` and `loginfo`, its prop parameter's defaults as recorded. */
  private val changes = selected.copy(
    rows = Some(KeyPath.parse("query.recentchanges[]")),
    propParameter = Some(RcProp),
    identityValues = Set("ids", "loginfo"),
    propDefaults = Vector("title", "timestamp", "ids")
  )
