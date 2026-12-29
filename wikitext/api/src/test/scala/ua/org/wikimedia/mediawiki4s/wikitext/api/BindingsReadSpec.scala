package ua.org.wikimedia.mediawiki4s.wikitext.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiResponse, ParamValue}
import ua.org.wikimedia.mediawiki4s.modules.{ExpandTemplates, Parse}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The answers are read by the library's own bindings, as those of a wiki are. */
class BindingsReadSpec extends AnyFlatSpec with Matchers:

  private def written(value: ParamValue): String = value match
    case ParamValue.Single(one) => one
    case ParamValue.Multi(all)  => all.mkString("|")
    case ParamValue.Flag        => "1"

  private def answered(request: ApiRequest): ApiResponse =
    val fixed = Vector("format" -> "json", "formatversion" -> "2", "errorformat" -> "plaintext")
    val answer = CasesWiki.api.answer(
      ("action" -> request.action) +: (request.params.map((name, value) =>
        name -> written(value)
      ) ++ fixed)
    )
    answer.errorCode shouldBe None
    ApiResponse(answer.json, Nil, None, batchComplete = true)

  "Answers" should "be read by Parse" in:
    val fields = Parse.title ++ Parse.revid ++ Parse.text ++ Parse.wikitext ++
      Parse.categories ++ Parse.links ++ Parse.templates ++ Parse.images ++ Parse.externallinks ++
      Parse.displaytitle ++ Parse.langlinks ++ Parse.iwlinks ++ Parse.tocdata ++ Parse.sections ++
      Parse.showtoc ++ Parse.properties ++ Parse.indicators ++ Parse.modules ++
      Parse.jsconfigvars ++ Parse.categorieshtml ++ Parse.subtitle ++ Parse.parsewarnings ++
      Parse.parsewarningshtml
    val call = Parse.page(PageTitle("Приклад"), fields)
    val row = call.decode(answered(call.request))
    row.title shouldBe PageTitle("Приклад")
    row.categories.map(_.category.value) should contain("Перша")
    row.sections shouldBe row.tocdata
    row.sections should not be empty

  it should "be read by ExpandTemplates" in:
    val call = ExpandTemplates("{{Рядок|1}}")
    val row = call.decode(answered(call.request))
    row.wikitext shouldBe "'''1'''"
