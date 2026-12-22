package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ScriptRunsSpec extends AnyFlatSpec with Matchers:

  private val Cyrillic = "cyrl"
  private val Latin = "latn"

  private def runsOf(text: String) =
    ScriptRuns.runs(text.codePoints.toArray.toVector).map(run => (run.start, run.end, run.tag))

  "runs" should "give each script a run" in {
    runsOf("Аb") shouldBe Vector((0, 1, Cyrillic), (1, 2, Latin))
  }

  it should "join a character of no script to the run before it" in {
    runsOf("А 1") shouldBe Vector((0, 3, Cyrillic))
  }

  it should "join leading characters of no script to the first run" in {
    runsOf("1 Аb") shouldBe Vector((0, 3, Cyrillic), (3, 4, Latin))
  }

  it should "cut a run at a closing bracket or quote whose opening one is in another script" in {
    // The closing one ends its pair, so the run it starts takes the script of the letters after it.
    runsOf("«Аb»") shouldBe Vector((0, 2, Cyrillic), (2, 3, Latin), (3, 4, ScriptRuns.Default))
    runsOf("Я (f) Т") shouldBe Vector((0, 3, Cyrillic), (3, 4, Latin), (4, 7, Cyrillic))
    runsOf("Я “A” b") shouldBe Vector((0, 3, Cyrillic), (3, 4, Latin), (4, 7, Latin))
  }

  it should "keep a closing bracket or quote in the run of its opening one" in {
    runsOf("(Я) b") shouldBe Vector((0, 4, Cyrillic), (4, 5, Latin))
    runsOf("Я (Т) f") shouldBe Vector((0, 6, Cyrillic), (6, 7, Latin))
  }

  it should "drop the opening bracket below a pair closed inside its run, as the JDK does" in {
    // The JDK's ScriptRun.next pops the matched pair while it searches and once more after it.
    runsOf("А(Б(В)T)А") shouldBe Vector((0, 6, Cyrillic), (6, 8, Latin), (8, 9, Cyrillic))
  }

  it should "match a closing bracket with its own kind, past unclosed ones" in {
    runsOf("Я (f [b) Т") shouldBe Vector((0, 3, Cyrillic), (3, 7, Latin), (7, 10, Cyrillic))
    runsOf("Я (f [b] Т") shouldBe Vector((0, 3, Cyrillic), (3, 9, Latin), (9, 10, Cyrillic))
  }

  it should "join a closing bracket without an opening one to the run before it" in {
    runsOf("Аb)") shouldBe Vector((0, 1, Cyrillic), (1, 3, Latin))
  }

  it should "give DFLT to a text of no script and to other scripts" in {
    runsOf("1 512") shouldBe Vector((0, 5, ScriptRuns.Default))
    runsOf("漢") shouldBe Vector((0, 1, ScriptRuns.Default))
  }

  it should "keep two scripts apart when neither has a tag" in {
    runsOf("漢ا") shouldBe Vector((0, 1, ScriptRuns.Default), (1, 2, ScriptRuns.Default))
  }

  it should "give a combining mark its letter's run" in {
    runsOf("и\u0306") shouldBe Vector((0, 2, Cyrillic))
  }

  it should "give no run to the empty text" in {
    runsOf("") shouldBe empty
  }
