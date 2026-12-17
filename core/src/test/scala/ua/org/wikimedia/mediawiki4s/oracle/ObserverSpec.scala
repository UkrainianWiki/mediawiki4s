package ua.org.wikimedia.mediawiki4s.oracle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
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
    Observer.plan(selected, seeded, Reader.Sysop, Values, Documented).map(_.shape) shouldBe Vector(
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
      .plan(selected, seeded, Reader.Anonymous, Values, Documented)
      .map(_.shape) should not contain Shape.PropValue(Restricted)
  }

  it should "ask a value left out of every AllValues request alone, for the report" in {
    Observer
      .plan(selected, seeded, Reader.Anonymous, Values, Documented)
      .map(_.shape) should contain(Shape.PropValue(Excluded))
  }

  it should "give each answer the prop values its request sent" in {
    val props = Observer
      .plan(selected, seeded, Reader.Sysop, Values, Documented)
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
      .plan(selected, seeded, Reader.Sysop, Values, Documented)
      .collectFirst { case Planned(Shape.PropValue("ids"), request, _) => request }
    alone shouldBe Some(allValues(Values.filterNot(_ == Excluded)).param(Prop, Multi(Seq("ids"))))
  }

  it should "give a fixed row's answers one empty value and a baseline none" in {
    val planned = Observer.plan(fixed, seeded, Reader.Anonymous, Vector.empty, Documented)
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

  it should "fail when the continuation takes more than the cap" in {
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
  private val Restricted = "patrolled"
  private val Excluded = "preload"
  private val Values = Vector("ids", "user", Restricted, Excluded)
  private val ExampleIndex = 2
  private val RefusalCode = "permissiondenied"
  private val Title = "Oracle 1/A"
  private val Ordinary = StateId("ordinary page")

  private val seeded = Seeded(
    "1",
    "Oracle 1/",
    Map(Title -> Ordinary),
    Map(5L -> Ordinary, 6L -> Ordinary),
    Map.empty,
    Map.empty,
    Map(Ordinary -> Vector(Title))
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
    targets = _ => Vector(titles),
    targetParams = OracleModules.PageSetParams,
    exampleTarget = _ => Title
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

  private def wiki(backend: ScriptedBackend[Identity]): Wiki[Identity] =
    Wiki(TestWiki.config, backend)

  private def observer(readers: (Reader, Wiki[Identity])*): Observer =
    new Observer(readers.toMap, _ => Vector.empty, _ => Vector.empty)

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
