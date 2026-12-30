# apps/monument-lists

`apps/monument-lists` ([its README](README.md), [the design](../../docs/superpowers/specs/2026-12-26-monument-lists-editor-design.md)): an editor of the Wiki Loves Monuments and Wiki Loves Earth lists as tables, an npm project (Vue, Codex, TypeScript) and no part of the sbt build; not on any wiki yet. `editor/` knows no country and reaches a wiki only through `WikiApi`; what a country's lists are is in `config/`. `gadget/` is the script of a wiki's page: a small loader with the button, and the editor over the page. Decisions and known gaps: [DECISIONS.md](DECISIONS.md), where a new one goes.

```bash
(cd apps/monument-lists && npm ci --ignore-scripts && npm run check && npm test)   # The monument lists editor's
(cd apps/monument-lists && npm run build:gadget)                              # Its files for a wiki's page, in dist/gadget/
```
