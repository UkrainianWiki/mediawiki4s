# A JSON-free model

## Intent

`mediawiki4s-model` holds the shared data (ids, titles, namespaces, records) that a dump reader, a
database module or the tables can produce or use without `core`. It depended on upickle for two
things only, so every user of `model`, `mediawiki4s-tables` among them, took six JSON jars it does
not use. This change takes JSON out of `model` before the next opaque ids (`RevisionId`, `UserId`,
…) add codecs of their own.

## Goals

- `model` depends on no library: its build has no `libraryDependencies` but its tests'.
- `PageId`'s JSON codec lives in `core`, in one public place that the later ids join:
  `ua.org.wikimedia.mediawiki4s.json.IdCodecs`, used as `import …json.IdCodecs.given`.
- Parsing `meta=siteinfo` lives in `core`'s `SiteInfo` binding; `title.SiteInfo` stays plain data
  in `model`.

## Non-goals

- No change to what is sent or read: a page id is still read and written as its number, and
  `SiteInfo` reads the same fields.

## Decisions (the owner's)

- The codec is a public object in `core`, imported explicitly where a case-class reader
  (`macroR`) or a `read`/`write` needs it; no re-exports into packages to save the imports. A
  library user who reads page ids with upickle adds the same import; before 1.0 this is allowed
  and the compatibility notes say so.
- `SiteInfo.General.raw` (the whole answer as a `ujson.Obj`) is dropped: nothing reads it, and the
  raw tier (`wiki.request(SiteInfoParams()…)`) gives the whole answer.

## Approaches

1. **Codec in `core`, explicit imports** (chosen): one place, visible at each use.
2. Re-export the codec at the top of `core`'s `model` and `modules` packages: no imports inside
   the library, but a reader cannot see where the codec comes from, and callers still import.
3. Keep `SiteInfo.General.raw` as JSON text in a `String`: JSON-free, but an awkward field with no
   reader.

## Left to the builder

Which files take the import (the compiler names them), and the codec object's scaladoc.
