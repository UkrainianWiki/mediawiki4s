package ua.org.wikimedia.mediawiki4s.wikimedia.assessments

import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiResponse, ParamValue}
import ua.org.wikimedia.mediawiki4s.model.PageKeys
import ua.org.wikimedia.mediawiki4s.model.PageKeys.{NsKey, PageIdKey, TitleKey}
import ua.org.wikimedia.mediawiki4s.modules.{BindingSupport, ModuleUnavailable}
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, GeneratorModule, KeyFailure, ListModule}
import ua.org.wikimedia.mediawiki4s.wikimedia.model.{Assessment, ProjectPage}

import BindingSupport.{answerObjectOf, objectOf, propGenerator, requiredKey, sized}

/** The parameters of `list=projectpages` (PageAssessments), generated from the assessments
  * snapshot. https://www.mediawiki.org/wiki/Extension:PageAssessments
  */
export generated.ProjectPagesParams

/** Response tier: fixed ([[ProjectPage]]).
  *
  * The pages of every namespace that a project of the wiki has marked as its own, each with the
  * project's rating, in the order of their ids, `wpplimit=max`. A project is named as the wiki
  * writes it (`Chess`, not `chess`). One that the wiki does not know has no pages: the server says
  * so in a warning alone (`WikiConfig.onWarning`). On a wiki without PageAssessments the pager
  * fails with `ModuleUnavailable("query+projectpages")`.
  *
  * One value is a call for `wiki.pager` and the page set of `wiki.query.generator`. As a generator
  * it asks for no ratings, which the server cannot give there and would warn of.
  * {{{
  * wiki.pager(ProjectPages("Chess")).all.map(_.map(page => page.title -> page.assessment))
  * }}}
  */
object ProjectPages:

  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = PageKeys.keys

  private val meta = ProjectPagesParams.meta
  private val ProjectsKey = "projects"
  private val AssessmentKey = "assessment"

  def apply(project: String): ListModule[ProjectPage] & GeneratorModule =
    val asked = ProjectPagesParams(Seq(project))
    val generator = propGenerator(meta, asked.toParams)
    new ListModule[ProjectPage] with GeneratorModule:
      def name: String = meta.name
      def params: Vector[(String, ParamValue)] = sized(meta, asked.assessments().toParams)
      def request: ApiRequest = ApiRequest("query", ("list" -> Single(name)) +: params)
      def generatorParams: Vector[(String, ParamValue)] = generator.generatorParams
      def decodeBatch(response: ApiResponse): Vector[ProjectPage] =
        ModuleUnavailable.check(meta, response)
        KeyFailure.within(meta.name)(pagesOf(response))

  /** The answer has the pages under the name of their project, not in an array of its own. */
  private def pagesOf(response: ApiResponse): Vector[ProjectPage] =
    val projects = for
      query <- response.body.obj.get("query")
      found <- query.obj.get(ProjectsKey)
    yield answerObjectOf(found, ProjectsKey)
    projects.toVector.flatMap(_.value.values).flatMap(_.arr).map(pageOf)

  private def pageOf(row: ujson.Value): ProjectPage =
    val page = objectOf(row, meta.name)
    ProjectPage(
      PageIdKey.required(page),
      NsKey.required(page),
      TitleKey.required(page),
      page.value.get(AssessmentKey).map { value =>
        val rating = objectOf(value, AssessmentKey)
        Assessment(
          requiredKey[String](rating, AssessmentKey, "class"),
          requiredKey[String](rating, AssessmentKey, "importance")
        )
      }
    )
