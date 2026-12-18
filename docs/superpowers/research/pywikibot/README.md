# Pywikibot against the mediawiki4s metadata (research, 2026-12-17)

A record of one investigation: how much of the MediaWiki API Pywikibot 11.10.0 reaches, measured
by static introspection against the `paraminfo` snapshots of `snapshots/`, and how the response
oracle ([its design](../../specs/2026-12-17-response-oracle-design.md)) can later measure the
response side as well. Nothing here is part of the build; the scripts are research tools, kept so
the measurement can be repeated on a later Pywikibot or a later snapshot.

## Method

- Source: the published wheel `pywikibot-11.10.0` and, for its tests, a shallow clone of the
  project's repository. Both were read as untrusted data: each in its own directory, read with
  Python's `ast` only, never imported, installed or run; the scripts run with `python3 -I`.
- `tools/pwb_introspect.py {library root} {snapshots dir} {out json}`: finds, for every module of
  the three sets (`core`, `wikibase`, `wikimedia`), the functions that send it, by the patterns
  Pywikibot uses: `action=` in a request, `type_arg` (also inside a dict), a generator class named
  for a module (`api.ListGenerator`, `api.LogEntryListGenerator`, a class fixing its module in
  `super().__init__('logevents')`), a query key, a module name passed to a helper's `action`
  parameter, positional `_generator(api.ListGenerator, 'pagepropnames')`, and conditional actions
  (`'login' if … else 'clientlogin'`); helper calls are followed to a fixpoint. It records each
  function's parameters, their annotations, its return annotation, and `Literal[...]` annotations.
- `tools/pwb_report.py {facts json} {summary json}`: classifies each module (`dedicated`: a public
  function sends it; `internal only`; `parameters/doc only`; `none`), each return (`object`, `raw
  data`, `scalar`, `unannotated`) and the returned classes, and checks every `Literal[...]` against
  the snapshot's enumeration values. Its table is the report below.
- `tools/pwb_bindings.py {library root} {facts json} {out json} {snapshots dir}`: for each public
  function that sends a module, which of its arguments flow into which wire parameter, directly
  (`params['apfrom'] = start`, `gapfrom=start`) or through an expression.

Outputs, kept beside this note: `2026-12-17-pywikibot-11.10.0-report.md` (the table per module),
`…-summary.json` (the rows and the `Literal` checks) and `…-bindings.json` (the argument flows).
The facts file (1.5 MB, every function) is not kept; the first script writes it again.

## Findings

Request side (modules reached by a public function, "dedicated"):

| Set | Modules | Dedicated | mediawiki4s typed |
|---|---|---|---|
| core | 110 | 64 | 36 |
| wikibase | 35 | 20 | 2 |
| wikimedia | 28 | 11 | 7 |

- Parameters of the dedicated functions: 387 of 417 annotated, 2 as `Any`; 12 modules take open
  `**kwargs` that are passed to the request unchecked.
- Argument flows: 191 arguments go into a wire parameter directly, 64 through a conversion, 172
  could not be traced; most untraced ones follow a few conventions (`namespaces`, `reverse`,
  `total`, `content`, page objects), which a later version of the tracer could learn.
- `Literal` checks: `page/_wikibase.py:2023` and `:2056` are malformed (`Literal['value' |
  'somevalue' | 'novalue']`, a `|` of strings inside `Literal`; the file has `from __future__
  import annotations`, so nothing fails at run time). The `sort` values of `search` that look
  unknown are CirrusSearch's: `snapshots/core/` is stock MediaWiki.
- Known false attribution: `recentchanges(minor=…)` was traced to `edit`'s unprefixed `minor`.

Response side (what the dedicated functions return):

- Returns: 34 objects (21 of them `Page`), 28 raw `dict` or `Any`, 33 scalars, 16 unannotated.
- `Revision` (a `DataRecord`, a `Mapping`) and `LogEntry` (a `UserDict`) read their fields through
  a dynamic `__getattr__`, so their fields are not visible to a type checker or to `ast` as
  attributes; they are reached as subscripts and `.get(...)` of the raw answer.

Tests: unittest and pytest, 131 test files, mostly against live wikis of a CI site matrix; writes
only with `PYWIKIBOT_TEST_WRITE`, to test.wikipedia; `DrySite` and `DryRequest` (no network) in 47
files; no local MediaWiki.

## Measuring the response side later, with the oracle

The response oracle writes, per module, the keys a seeded wiki answers with, for which prop value,
in which states, and as which JSON types (`target/response-oracle/{module}.json` and
`schema/{module}.schema.json`). That is the denominator Pywikibot's request-side count lacked.
The planned measurement:

1. Extend the introspection to the response side: for each dedicated function and each class it
   returns, the keys it reads from the answer (`x['key']`, `x.get('key')`, `'key' in x`, keys
   handed to `DataRecord` or `LogEntry`), as key paths in the oracle's syntax.
2. Per module: keys read by Pywikibot ÷ keys the oracle observed (the module's own keys, without
   the baseline), split by prop value; and the same for mediawiki4s, which the oracle's probe
   already gives as the paths its decoders read.
3. Per key, the typed form each side gives it: mediawiki4s's field kind (plain, `Option`, flag),
   Pywikibot's annotation where one exists, raw where the key reaches the caller in a `dict`.
4. Optionally, the examples the help files carry (`snapshots/{set}/help/`), turned into Pywikibot
   calls, would exercise its decoding against the container; that means running Pywikibot, which
   this investigation did not do, and needs its own decision (in a container of its own, never on
   the host).

A request-side table of every framework against the snapshots (Pywikibot, and later others) can
grow from `pwb_report.py`'s rows; the response-side columns come from step 2.
