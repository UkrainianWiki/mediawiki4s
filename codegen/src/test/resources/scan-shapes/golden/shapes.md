# Response shapes of the scanned versions

Generated whole by `scripts/version-scan.sh shapes` (`sbt "codegen/run scan-shapes"`) from `target/version-scan/`: the keys each version's response oracle saw (`response-oracle/`), beside the prop values the version knows (`paraminfo/`). The reference is 1.47: every count and mark is against it. `shapes.json` beside this file keeps every key path, shown here or not, with each version's facts.

Versions compared:

- 1.35 (MediaWiki 1.35.14)
- 1.47 (MediaWiki 1.47.1), the reference
- 1.48 (MediaWiki 1.48.0-alpha), 2 seeding gaps (await comment hidden; no kept row of 'comment hidden'), so its absent cells read `—*`

## Against 1.47

Counted over every key path, shown below or not, of the modules both the version and 1.47 observed. Dropped counts `—` and `—*` cells, never `n/a`; the gate is compared over the prop values both versions know. Newer values are the version's prop values beyond 1.47's that its run asked; refused, those at least one reader was refused.

| Version | Added | Dropped | Became optional | No longer optional | Type changed | Gate changed | Newer asked | Newer refused |
|---|---|---|---|---|---|---|---|---|
| 1.35 | 0 | 3 | 1 | 0 | 1 | 0 | 0 | 0 |
| 1.48 | 2 | 1 | 0 | 0 | 0 | 1 | 2 | 1 |

## Newer prop values

Each prop value a version knows beyond 1.47's, asked by every reader of its run: the code of each reader refused, and the key paths it brought that 1.47's keys of the module lack (`shapes.json` has every path it brought).

| Module | Value | Version | Refused | New keys |
|---|---|---|---|---|
| `parse` | `displaytitle` | 1.48 | — | `parse.displaytitle` |
| `parse` | `parsoidhtml` | 1.48 | Anonymous: `permissiondenied` | — |

## By module

The key paths whose cells differ between the versions, `?` cells left out, in path order; a module without one is not listed.

### `parse`

| Key path | 1.35 | 1.47 | 1.48 |
|---|---|---|---|
| `parse.displaytitle` | n/a | n/a | ✓ t:string g:displaytitle |
| `parse.headhtml` | — | ✓ ex | ✓ ex |
| `parse.jsconfigvars.wgParsoidHtmlVersion` | n/a | — | ✓ t:string g:jsconfigvars |
| `parse.subtitle` | — | ✓ | ✓ |
| `parse.title` | ✓ opt 0 | ✓ | ✓ g:displaytitle,text |
| `parse.tocdata` | n/a | ✓ | ✓ |

### `query+info`

| Key path | 1.35 | 1.47 | 1.48 |
|---|---|---|---|
| `query.pages[].lastrevid` | ✓ t:string | ✓ | ? |

### `query+siteinfo`

| Key path | 1.35 | 1.47 | 1.48 |
|---|---|---|---|
| `query.general.fallback8bitEncoding` | ✓ | ✓ | —* |
| `query.general.wikiid` | — | ✓ | ✓ |

## Legend

- `✓`: the version sent the key. Its marks: `opt`, some state's row lacked it; `0`, it held 0 or an empty string; `ex`, it was seen only in MediaWiki's examples; `t:{types}`, its JSON types, when they differ from 1.47's or 1.47 lacks the key; `g:{props}`, the prop values that brought it, when they differ from 1.47's over the values both versions know (`g:none` for none), or when 1.47 lacks the key and a prop value brought it.
- `n/a`: not sent, and the version knows none of the prop values that bring the key (its 1.47 props, or for a key 1.47 lacks those of the versions that sent it).
- `—`: not sent.
- `—*`: not sent, on a version whose seeding had a gap, which can hide keys.
- `?`: the module was not observed on the version, or the version's run was blocked.
