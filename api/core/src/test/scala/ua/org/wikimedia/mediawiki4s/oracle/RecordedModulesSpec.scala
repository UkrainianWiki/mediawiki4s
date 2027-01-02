package ua.org.wikimedia.mediawiki4s.oracle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.modules.ModuleMeta
import ua.org.wikimedia.mediawiki4s.modules.generated.ExtLinksParams

class RecordedModulesSpec extends AnyFlatSpec with Matchers:

  private val seeded = OracleCoverageSpec.seeded

  private def byPath(path: String): OracleModule =
    RecordedModules.all.find(_.path == path).getOrElse(fail(s"no module $path"))

  private def plan(module: OracleModule, reader: Reader): Vector[Planned] =
    Observer.plan(
      module,
      seeded,
      reader,
      RecordedModules.propValues(module),
      Vector.empty,
      Vector.empty
    )

  private def single(planned: Vector[Planned]): Vector[String] =
    planned.map(_.shape).collect { case Shape.PropValue(value) => value }

  private def sent(request: ApiRequest, name: String): Option[ParamValue] =
    request.params.toMap.get(name)

  private val BlockProps = Vector(
    "by",
    "byid",
    "expiry",
    "flags",
    "id",
    "parsedreason",
    "range",
    "reason",
    "restrictions",
    "timestamp",
    "user",
    "userid"
  )

  "RecordedModules" should "be the six lists without a binding, in path order" in {
    RecordedModules.all.map(_.path) shouldBe Vector(
      "query+allimages",
      "query+blocks",
      "query+filearchive",
      "query+protectedtitles",
      "query+querypage",
      "query+watchlist"
    )
  }

  it should "hold no module that has a binding" in {
    RecordedModules.all.map(_.path).intersect(OracleModules.all.map(_.path)) shouldBe empty
  }

  it should "ask each prop value of blocks alone, and all of them together" in {
    val planned = plan(byPath("query+blocks"), Reader.Sysop)
    single(planned) shouldBe BlockProps
    planned.filter(_.shape == Shape.AllValues).map(_.props) shouldBe Vector(BlockProps.toSet)
    planned.size shouldBe BlockProps.size + 1
    planned.foreach { one =>
      one.request.action shouldBe "query"
      sent(one.request, "list") shouldBe Some(Multi(Seq("blocks")))
      sent(one.request, "bklimit") shouldBe Some(Single("max"))
    }
  }

  it should "not ask an anonymous reader for the values filearchive refuses it" in {
    val module = byPath("query+filearchive")
    val refused = Set("description", "parseddescription", "metadata")
    val anonymous = plan(module, Reader.Anonymous)
    single(anonymous).filter(refused) shouldBe empty
    anonymous.flatMap(_.props).filter(refused) shouldBe empty
    single(plan(module, Reader.Sysop)).filter(refused).toSet shouldBe refused
  }

  it should "ask a module without a prop parameter once" in {
    val planned = plan(byPath("query+querypage"), Reader.Anonymous)
    planned.map(_.shape) shouldBe Vector(Shape.AllValues)
    planned.map(_.props) shouldBe Vector(Observer.FixedProps)
    planned.flatMap(one => sent(one.request, "qppage")) should have size 1
  }

  it should "name for each state made for them the module that shows it" in {
    RecordedModules.shownBy.keySet shouldBe Catalogue.Recorded + Catalogue.EndlessBlock
    RecordedModules.shownBy.values.toSet.diff(RecordedModules.all.map(_.path).toSet) shouldBe empty
  }

  it should "write the keys of allimages that are data as one path" in {
    byPath("query+allimages").maps.map(_.show) shouldBe
      Set("query.allimages[].extmetadata", "query.allimages[].thumburls")
  }

  it should "claim nothing" in {
    RecordedModules.all.flatMap(_.units(seeded)) shouldBe empty
  }

  "RecordedModules.of" should "ask a prop module over the seeded titles, and the titles alone" in {
    val meta: ModuleMeta = ExtLinksParams.meta
    val module = RecordedModules.of(
      meta,
      RecordedModules.ByHand(
        KeyPath.parse("query.pages[].extlinks[]"),
        Set.empty,
        Set.empty,
        Set.empty,
        Set.empty,
        _ => Vector.empty
      )
    )
    val planned = plan(module, Reader.Sysop)
    planned.map(_.shape) shouldBe Vector(Shape.AllValues, Shape.Baseline)
    planned.flatMap(one => sent(one.request, "titles")).distinct should have size 1
    planned.flatMap(one => sent(one.request, "prop")) shouldBe Vector(Multi(Seq("extlinks")))
  }

  "The bound modules" should "name no page, revision or account of a state of the recorded ones" in {
    val more = seeded.copy(
      titles = seeded.titles + ("Oracle 1/Watched" -> Catalogue.Watched),
      revisions = seeded.revisions + (987654L -> Catalogue.Watched),
      users = seeded.users + ("198.51.100.0/24" -> Catalogue.RangeBlock)
    )
    OracleModules.all.foreach { module =>
      withClue(module.path) {
        module.units(more).map(_.request) shouldBe module.units(seeded).map(_.request)
        module.baseline(more) shouldBe module.baseline(seeded)
        module.targets(more) shouldBe module.targets(seeded)
      }
    }
  }
