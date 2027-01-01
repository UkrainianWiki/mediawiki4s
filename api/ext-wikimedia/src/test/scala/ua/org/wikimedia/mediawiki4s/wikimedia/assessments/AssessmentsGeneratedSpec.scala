package ua.org.wikimedia.mediawiki4s.wikimedia.assessments

import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.modules.GeneratedSetBehaviours
import ua.org.wikimedia.mediawiki4s.wikimedia.assessments.generated.*

/** Every generated class of the assessments set, checked against `snapshots/assessments/`: the
  * cases every set shares (`GeneratedSetBehaviours`), and those that name a module of
  * PageAssessments.
  */
class AssessmentsGeneratedSpec
    extends GeneratedSetBehaviours(
      "assessments",
      AssessmentsRegistry,
      AssessmentsRegistryExamples.all,
      // PageAssessments has no action, so none that writes.
      Map.empty
    ):

  "the request sides of PageAssessments" should "ask for a project's pages with their ratings" in {
    ProjectPagesParams(Seq("Example")).assessments().limitMax().toParams shouldBe Vector(
      "wppprojects" -> Multi(Seq("Example")),
      "wppassessments" -> Flag,
      "wpplimit" -> Single("max")
    )
    ProjectPagesParams(Seq("Example")).toGeneratorParams shouldBe
      Vector("generator" -> Single("projectpages"), "gwppprojects" -> Multi(Seq("Example")))
  }
