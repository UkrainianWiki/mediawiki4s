# A JSON-free model: implementation plan

**Goal:** `mediawiki4s-model` without upickle; `PageId`'s codec in `core`'s `json.IdCodecs`, and
`siteinfo` parsed in `core`'s `SiteInfo` binding.

**Spec:** docs/superpowers/specs/2026-12-23-json-free-model-design.md

## Global constraints

- No change to what is sent or read; the full build (`scalafmtCheckAll`, `"scalafixAll --check"`,
  `test`, `compatCheck`) stays green.

### Task 1: the codec in `core`

- `core/src/test/scala/ua/org/wikimedia/mediawiki4s/id/PageIdSpec.scala` reads and writes a
  `PageId` with `import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given` (RED: not found).
- `core/src/main/scala/ua/org/wikimedia/mediawiki4s/json/IdCodecs.scala`:
  `object IdCodecs { given ReadWriter[PageId] }`, read and written as the number.
- Remove the codec from `model`'s `PageId`; add the import where the compiler asks (core, its
  tests, the packs, `cli`, the bots).

### Task 2: `siteinfo` parsed in `core`

- `SiteInfoSpec` and `TitleCodecSpec` parse through `modules.SiteInfo.read(query)`; the `raw`
  assertion goes (RED: `read` not found).
- Move `title.SiteInfo.fromJson` and its helpers to `modules.SiteInfo.read`
  (`private[mediawiki4s]`); drop `General.raw`.
- Drop upickle from `model` in `build.sbt`.

### Task 3: documents

- CLAUDE.md (`model` depends on nothing; `json.IdCodecs`), README's module table if it names
  upickle, `docs/compatibility.md` (the import a caller adds), the shared-tables design's note
  that `model` brings upickle.
