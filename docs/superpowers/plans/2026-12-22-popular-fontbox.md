# The cards' text measured with FontBox Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The popular bot's cards measure text without `java.awt`, with the same widths as today, so the cards stay byte for byte what they are and the bot can later be built as a native image.

**Architecture:** `FontMeasure` keeps its signature (`FontMeasure(fonts: Map[Face, Array[Byte]])`, `Measure.width`) and is rebuilt on Apache FontBox (the `cmap`, `hmtx` and `head` tables) plus a reader of GPOS pair kerning written here (`Kerning`), since FontBox reads no GPOS and the six pinned fonts kern only through GPOS. Text is split into script runs (`ScriptRuns`) because the JDK's shaper (HarfBuzz) kerns only inside a run of one script and takes the kern lookups of that script. The AWT measurer moves to the test sources as the oracle the new one is compared with.

**Tech Stack:** Scala 3.9.0, Apache FontBox 3.0.8 (`org.apache.pdfbox:fontbox`, Apache-2.0), scalatest.

**Spec:** `docs/superpowers/specs/2026-12-22-popular-desktop-design.md`, "1. Text measurement with FontBox".

## Global Constraints

- The cards are byte for byte what the AWT measurer gives. If a width differs, the builder records which text, which face, which size and by how much, and stops for the owner before any expected output changes (the spec: "the owner decides before the golden files change").
- No `java.awt` import in the bot's main sources once Task 2 is done; the AWT measurer lives only in the test sources.
- The bot's code style: no `var`, `null` or `return`, no tuple accessors, no qualified names, no magic numbers (named constants for table offsets and formats), no default arguments, `.toString` in s-interpolations (`-Wtostring-interpolated`); scalafix and scalafmt clean.
- No font is committed: the specs measure the six pinned fonts as the bot loads them (`Fonts.load`: fetched once from the pinned addresses, checked against their SHA-256, kept in the bot's default cache under `fonts`). Without them (no network and an empty cache) the font specs cancel with the reason, except under `CI`, where they fail; CI keeps the folder in an `actions/cache` keyed on `Fonts.scala`.
- The design's FontBox paragraph is corrected in this pull request: the bot measures with kerning on (`TextAttribute.KERNING_ON`), which the fonts hold in GPOS.

## What the probe showed (2026-12-22, throwaway)

FontBox's advances plus GPOS pair kerning (lookup type 2, formats 1 and 2, and type 9 extensions; the `kern` feature's lookups of the run's script from its default LangSys, `DFLT` when the font has none for it; lookups applied in index order, each a pass over the run, the first subtable that covers a pair winning, a pair whose second value record has a format skipping the second glyph) gave exactly AWT's `TextLayout.getAdvance` at size 1000 for all six pinned fonts on 18,260 lines: the 2026 list's titles, the cards' texts and every pair of Ukrainian and Latin letters, digits and punctuation. Montserrat matched only once kerning stopped at a change of script (`АA`, Cyrillic then Latin, is not kerned). Characters of no script (`Common`, `Inherited`) join the run before them, or the run after them at the start of a text.

## Review Focus

1. A text of no script at all (`1 512 000`, a period of digits and spaces): measured without failing, equal to AWT. The probe failed on exactly this.
2. Characters the font lacks (an emoji, a CJK character, a supplementary code point): the `.notdef` glyph's advance, equal to AWT; code points, never UTF-16 chars.
3. A decomposed letter (`й` as `и` + U+0306): equal to AWT. If the oracle test fails here, the reader honours the lookup flag `IgnoreMarks` through the GDEF glyph classes (class 3, mark), skipping marks when it looks for a pair.
4. The empty text: width 0 without reading a font.
5. Fractional sizes (the cards fit names by shrinking them, `57.97`): within 0.001 px of AWT, and the cards written by both measurers identical.

---

### Task 1: Script runs

**Files:**
- Create: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cards/ScriptRuns.scala`
- Test: `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cards/ScriptRunsSpec.scala`

**Interfaces:**
- Produces: `object ScriptRuns { def tags(codePoints: Vector[Int]): Vector[String] }`, one OpenType script tag per code point: `cyrl`, `latn`, `grek` for those scripts, `DFLT` for any other script, and a `Common` or `Inherited` code point takes the tag before it, else the first tag after it, else `DFLT`.

- [ ] **Step 1: Write the failing tests**

```scala
class ScriptRunsSpec extends AnyFlatSpec with Matchers:
  private def tags(text: String) = ScriptRuns.tags(text.codePoints.toArray.toVector)

  "tags" should "give each letter its script" in {
    tags("Аb") shouldBe Vector("cyrl", "latn")
  }
  it should "join a character of no script to the run before it" in {
    tags("А 1") shouldBe Vector("cyrl", "cyrl", "cyrl")
  }
  it should "join leading characters of no script to the first run" in {
    tags("«Аb»") shouldBe Vector("cyrl", "cyrl", "latn", "latn")
  }
  it should "give DFLT to a text of no script and to other scripts" in {
    tags("1 512") shouldBe Vector.fill(5)("DFLT")
    tags("漢") shouldBe Vector("DFLT")
  }
  it should "give a combining mark its letter's tag" in {
    tags("и\u0306") shouldBe Vector("cyrl", "cyrl")
  }
```

- [ ] **Step 2: Run them to see them fail**

Run: `sbt --client "botsPopular/testOnly *ScriptRunsSpec"`
Expected: compilation fails, `ScriptRuns` not found.

- [ ] **Step 3: Implement `ScriptRuns.tags` in `cards/ScriptRuns.scala`**

`Character.UnicodeScript.of` per code point; the tag map as a named `Map[UnicodeScript, String]`; two folds (forward for "before", backward for "after"), no `var`.

- [ ] **Step 4: Run them to see them pass**

Run: `sbt --client "botsPopular/testOnly *ScriptRunsSpec"`
Expected: 5 tests pass.

- [ ] **Step 5: Commit**

```bash
git add bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cards/ScriptRuns.scala bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cards/ScriptRunsSpec.scala
git commit -m "Popular bot: script runs for measuring text as the JDK's shaper does"
```

### Task 2: GPOS kerning and FontMeasure on FontBox

**Files:**
- Modify: `build.sbt` (botsPopular: `"org.apache.pdfbox" % "fontbox" % "3.0.8"`)
- Create: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cards/Kerning.scala`
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cards/Measure.scala` (FontMeasure rebuilt; no `java.awt`)
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/Main.scala` (`FontsFolder` from `private` to `private[popular]`, so the tests resolve the same folder)
- Modify: `.github/workflows/build.yml` (an `actions/cache` step before "Test" for the fonts folder under `~/.cache/mediawiki4s/pageviews/fonts`, keyed on `hashFiles('bots/popular/src/main/scala/**/cards/Fonts.scala')`)
- Create: `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cards/TestFonts.scala`, `AwtMeasure.scala` (today's `FontMeasure` body, moved), `KerningCorpus.scala`
- Modify: `FontMeasureSpec.scala`, `CardsSpec.scala` (from `SystemFont` to `TestFonts`)
- Delete: `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cards/SystemFont.scala`

**Interfaces:**
- Consumes: `ScriptRuns.tags` (Task 1).
- Produces:
  - `final class Kerning` with `def deltas(glyphs: Vector[Int], tags: Vector[String]): Vector[Int]` (per glyph, in font units, the advance each pair adds; 0 across a change of tag) and `object Kerning { def read(gpos: Array[Byte]): Kerning; val Empty: Kerning }`; a font without GPOS or without a `kern` feature gets `Empty`.
  - `FontMeasure(fonts: Map[Face, Array[Byte]])` unchanged in signature: `width = (Σ advance + Σ delta) × size / unitsPerEm`, the font parsed once per face (`TTFParser().parse(RandomAccessReadBuffer(bytes))`, `getUnicodeCmapLookup`, `getHorizontalMetrics`, `getHeader.getUnitsPerEm`; the GPOS bytes cut from `bytes` at the table's offset and length); the empty text 0 without a lookup; an unknown face refused as today.
  - Test helpers: `TestFonts.pinned: Map[Face, Array[Byte]]` (a `lazy val`: `Fonts.load(SliceStore.defaultFolder(sys.env).resolve(Main.FontsFolder), HttpFetch(DefaultSyncBackend(), UserAgent.Default))`, so a host that ran the bot already has them), `TestFonts.require(): Map[Face, Array[Byte]]` (the fonts, or `cancel` with the failure's message, or `fail` when `CI` is set), `AwtMeasure(fonts)` (a `Measure`), `KerningCorpus.lines: Vector[String]`.

- [ ] **Step 1: Add the test helpers, with the specs moved off `SystemFont`**

`CardsSpec` takes `TestFonts.require()` (the real six faces, no longer one host font for all) and `FontMeasureSpec` its faces from it. `KerningCorpus.lines`: every pair of `АБВГҐДЕЄЖЗИІЇЙКЛМНОПРСТУФХЦЧШЩЬЮЯ`, its lower case, `A`–`Z`, `a`–`z` and `.,-'«»0123456789 `, plus `1 512 000`, `19 грудня 2026`, `Найпопулярніші статті 2026 року`, `Георгій Т. «Ястреб»`, `Назва 🙂 漢`, `и\u0306а`, `Т\u0306а`. Run `sbt --client "botsPopular/testOnly *FontMeasureSpec *CardsSpec"`: they pass as before, now on the pinned fonts (fetched on the first run).

- [ ] **Step 2: Write the failing oracle tests in `FontMeasureSpec`**

```scala
  "width" should "equal AWT's for every line of the corpus, at the em size" in {
    for (face, bytes) <- TestFonts.require()
    do
      val fonts = Map(face -> bytes)
      val (mine, awt) = (FontMeasure(fonts), AwtMeasure(fonts))
      val em = TestFonts.unitsPerEm(bytes)
      val wrong = KerningCorpus.lines.filter(line => mine.width(line, face, em) != awt.width(line, face, em))
      wrong shouldBe empty
  }
  it should "be within 0.001 px of AWT's at the cards' sizes" in { /* sizes 12, 13.5, 24, 57.97, 60 over the corpus */ }
  it should "not kern across a change of script" in {
    val m = FontMeasure(TestFonts.require())
    m.width("АA", Look.Blue.regular, 100) shouldBe (m.width("А", Look.Blue.regular, 100) + m.width("A", Look.Blue.regular, 100))
    m.width("AV", Look.Blue.regular, 100) should be < (m.width("A", Look.Blue.regular, 100) + m.width("V", Look.Blue.regular, 100))
  }
  it should "give 0 for the empty text" in { FontMeasure(Map.empty).width("", Look.Blue.regular, 10) shouldBe 0 }
```

(`TestFonts.unitsPerEm` may read the `head` table through FontBox in the test.) In `CardsSpec`: "cards measured by FontMeasure should equal those measured by AwtMeasure", rendering every look and shape with `CardSvg.render` for a card of ten corpus titles and comparing the strings.

- [ ] **Step 3: Move the AWT body to `AwtMeasure` and make `FontMeasure` sum FontBox's advances alone, then run the tests to see them fail**

Run: `sbt --client "botsPopular/testOnly *FontMeasureSpec *CardsSpec"`
Expected: the corpus test fails listing kerned lines (`AV` among them), "not kern across a change of script" fails on `AV`, and the cards test fails; the empty-text test passes.

- [ ] **Step 4: Implement `Kerning.read` and `deltas`, and add the deltas in `FontMeasure`**

The algorithm is the probe's (above): ScriptList → each script's default LangSys → its features tagged `kern` → their lookup indices, sorted; LookupList → type 2 subtables, type 9 unwrapped to its type-2 subtable; PairPos format 1 (coverage index → PairSet, the record whose second glyph matches) and format 2 (ClassDef 1 and 2, class 0 for a glyph not listed; the record at `class1 × class2Count + class2`); a value record's XAdvance read by its format's bits (XPlacement 1, YPlacement 2, XAdvance 4), the record's size 2 bytes per set bit of the low byte. Offsets and formats as named constants. Read with `java.nio.ByteBuffer` over the table's bytes.

- [ ] **Step 5: Run them to see them pass**

Run: `sbt --client "botsPopular/testOnly *ScriptRunsSpec *FontMeasureSpec *CardsSpec"`
Expected: all pass. If the corpus test still lists the decomposed lines (Review Focus 3), add `IgnoreMarks` through GDEF's glyph class definitions and run again. If the cards test differs, stop and report (Global Constraints).

- [ ] **Step 6: Check that nothing in main imports AWT, then run the bot's checks**

Run: `grep -rn "java.awt" bots/popular/src/main` → nothing. Then `sbt --client "botsPopular/test; botsPopular/scalafmtCheckAll; scalafixAll --check"`.
Expected: no output from the grep; all tests pass, the checks are clean.

- [ ] **Step 7: Commit**

```bash
git add build.sbt bots/popular/src .github/workflows/build.yml
git commit -m "Popular bot: the cards' text measured with FontBox and GPOS kerning instead of AWT"
```

### Task 3: The jar on a real run, and the documents

**Files:**
- Modify: `CLAUDE.md` (the `botsPopular` entry: `FontMeasure` "text widths through FontBox and the fonts' GPOS kerning, by script run, as the JDK's shaper measures them" instead of "through `java.awt.Font`")
- Modify: `docs/superpowers/specs/2026-12-22-popular-desktop-design.md` ("1. Text measurement with FontBox": kerning on, read from GPOS by `Kerning`, script runs; the probe's result)
- Modify: `bots/popular/README.md` only if it names AWT (today it does not)

- [ ] **Step 1: Run the jar on the 2026 period and compare the cards**

Build `sbt --client botsPopular/assembly` on this branch and on `origin/main` (a second worktree, or the jar of main built first and kept aside), run each with the same `--wiki uk.wikipedia --from 2026-01-01 --to 2026-12-19 --top 12 --spare 8 --cards {folder}` and the same cache, and `cmp` every file of the two card folders.
Expected: every file identical. A difference stops the task (Global Constraints).

- [ ] **Step 2: With a native-image kit at hand, build the jar as an image and write the cards without a Java home**

Only when `GRAALVM_HOME` names a kit: the spike's command (`native-image --no-fallback -H:IncludeLocales=uk,en -H:ConfigurationFileDirectories={agent output} -jar …`, the agent run first on the new jar), then the image run without `-Djava.home`. Expected: exit 0, the cards written and identical to the jar's. Record the outcome in the pull request's description either way; nothing of this is committed (the native build is pull request 4).

- [ ] **Step 3: Update the documents and commit**

```bash
git add CLAUDE.md docs/superpowers/specs/2026-12-22-popular-desktop-design.md
git commit -m "Popular bot: the documents follow the FontBox measurer"
```
