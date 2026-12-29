package ua.org.wikimedia.mediawiki4s.wikitext.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class AnswerJsonSpec extends AnyFlatSpec with Matchers:

  private val told = Told.Fields(
    Vector(
      "text" -> Told.Words("t"),
      "yes" -> Told.Flag(true),
      "no" -> Told.Flag(false),
      "none" -> Told.Rows(Vector.empty),
      "nothing" -> Told.Fields(Vector.empty),
      "rows" -> Told.Rows(Vector(Told.Fields(Vector("ns" -> Told.Plain(0)), Some("title" -> "A")))),
      "pairs" -> Told.Pairs(Vector("a" -> "b")),
      "noPairs" -> Told.Pairs(Vector.empty)
    )
  )

  "An answer" should "write a flag, an empty list and a text in version 1" in:
    told.json(isOld = true) shouldBe ujson.read(
      """{"text": {"*": "t"}, "yes": "", "none": [], "nothing": [], "rows": [{"ns": 0, "*": "A"}],
        | "pairs": [{"name": "a", "*": "b"}], "noPairs": []}""".stripMargin
    )

  it should "write them in version 2" in:
    told.json(isOld = false) shouldBe ujson.read(
      """{"text": "t", "yes": true, "no": false, "none": [], "nothing": [],
        | "rows": [{"ns": 0, "title": "A"}], "pairs": {"a": "b"}, "noPairs": {}}""".stripMargin
    )

  it should "give errors and warnings as MediaWiki does" in:
    for
      one <- ApiCase.saved.of("question")
      if !one.query.contains("errorformat=raw") && one.query.contains("action=parse")
      if one.error.isDefined && Question.read(one.params).outcome.isLeft
    do
      withClue(s"${one.id}: "):
        val ours = CasesWiki.api.answer(one.params)
        ours.errorCode shouldBe one.error
        ours.json shouldBe (if one.query.contains("errorformat=none") then
                              val theirs = ujson.copy(one.answer)
                              theirs("docref") = ours.json("docref")
                              theirs
                            else one.answer)
