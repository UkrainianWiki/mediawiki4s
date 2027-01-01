package ua.org.wikimedia.mediawiki4s.wikitext.api

import org.scalatest.Assertion
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Compares the answers to requests of one kind with MediaWiki's. */
abstract class AnswerCases(
    kind: String,
    saved: => ApiCases = ApiCase.saved,
    api: => WikitextApi = CasesWiki.api
) extends AnyFlatSpec
    with Matchers:

  protected def answered(params: (String, String)*): ApiAnswer = api.answer(params.toVector)

  protected def allAnswerAsMediaWiki(leastCases: Int): Assertion =
    val cases = saved.of(kind)
    cases.size should be >= leastCases
    val known = Differs.all.filter(_.id.startsWith(s"$kind-")).map(one => (one.id, one.part)).toSet
    val found =
      for
        one <- cases
        ours = api.answer(one.params)
        part <- Differs.between(one.answer, ours.json) ++
          Option.when(ours.errorCode != one.error)("code")
      yield (one, part, ours)
    val unexpected =
      found.filterNot((one, part, _) => known((one.id, part)) || known((one.id, "*")))
    val shown = unexpected.map: (one, part, ours) =>
      s"${one.id} $part\n  ${one.query.take(200)}\n  ${at(one.answer, part)}\n  ${at(ours.json, part)}"
    withClue(shown.mkString("\n", "\n", "\n"))(unexpected shouldBe empty)
    val stale = known -- found.flatMap((one, part, _) => Vector((one.id, part), (one.id, "*")))
    withClue("differs.tsv has what is the same: ")(stale shouldBe empty)

  private def at(answer: ujson.Value, part: String): String =
    val shown = part
      .split("\\.", 2)
      .foldLeft(Option(answer))((now, key) => now.flatMap(_.objOpt).flatMap(_.get(key)))
    shown.fold("nothing")(_.render().take(1500))
