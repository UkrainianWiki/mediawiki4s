# Version scan: the API across MediaWiki 1.27 to 1.48 (design, 18 December 2026)

**Status:** design, for approval. It measures how the MediaWiki Action API differs from 1.43,
the version the library is built against, on every minor release from 1.27 to 1.48. It changes
nothing the library does: what the library should support is decided afterwards, with this scan's
report as the evidence.

## Intent

The library's request side is generated from MediaWiki 1.43's `paraminfo`, and its response side is
checked against 1.43 by the response oracle
([2026-12-17-response-oracle-design.md](2026-12-17-response-oracle-design.md)). Wikis run other
versions. Wikimedia runs the 1.48 development branch, the new long-term-support release is 1.47,
and third-party wikis run anything back to releases more than ten years old. Nobody knows today:
- how far the API those wikis offer is from the one the library speaks;
- what it would cost to support a given range;
- whether the PHP reasons in the oracle's table, read from 1.43, hold on other versions.

The scan answers these three questions with evidence, as a tool run locally on demand. It does not
answer them from release notes alone.

The owner's purposes, in their words: to "understand how much the api changed or evolved and what
effort would be needed to support the version ranges we might decide to support", and to ground the
oracle table's answers ("a scan across mediawiki versions for a more grounded answer").

## Context: which versions are run

**MediaWiki's lifecycle** (mediawiki.org, Version lifecycle):
- 1.43 is the previous long-term-support release.
- 1.47 is the current one (30 November 2026 until November 2029).
- 1.48 is what Wikimedia's sites run (`1.48.0-wmf.9` on 18 December 2026).

**Pywikibot's support windows:**
- The current stable line (11.x) supports MediaWiki 1.31 to 1.46.
- The development line (12.0) supports 1.33 to 1.48.
- Older lines reached back to 1.14 (4.x).
- The investigation in `docs/superpowers/research/pywikibot/` records Pywikibot 11.10.0's own reach.

**A census taken on 18 December 2026.** The site lists came from WikiApiary: its ten most active
wikis, and member wikis of its fifteen largest farms. The versions came from the sites themselves
(`meta=siteinfo`'s `generator`, or Special:Version), because WikiApiary's own version data is years
old. It claims 1.23.16 for a wiki that runs 1.45.6.
- Of 32 sites asked, 12 answered:
  - 1.39 ×1, 1.43 ×6 (Fandom and ShoutWiki among them), 1.45 ×1, 1.47 ×2 (Miraheze) and 1.48 ×2
    (Wikimedia);
  - none below 1.39.
- Twenty did not answer: seven refused the project's User-Agent with 403 or 406, and the rest had
  connection failures or unknown API paths.
- WikiApiary's counts of thousands of sites on 1.13 to 1.22, 1.37 and 1.39 therefore describe its
  own stale records, not today's wikis.

The scan's floor is 1.27 (the owner's decision), the oldest release with an official Docker image
(`mediawiki:1.27` to `mediawiki:1.47` exist; 1.48 does not). 1.27 is also the release that brought
bot passwords, which the oracle's accounts log in with. Below 1.27 the report estimates from the
release notes only. There, every answer is in the older format (`formatversion=2` arrived in 1.25),
so support would need a second decoding layer, not changes to individual bindings.

## Goals

1. **The request layer, on every minor version from 1.27 to 1.48 (22 versions).**
   - Start the version's container and record its `paraminfo` with the snapshot crawler.
   - Diff it against `snapshots/core/` (1.43):
     - the modules added and removed;
     - per module, the parameters added, removed or renamed;
     - type and multi-value changes;
     - required changes;
     - enumeration values added and removed;
     - limits;
     - the token type, and the flags `mustbeposted`, `writerights` and `generator`.
   - Mark what the library would send that this version refuses, and what it would send that the
     version ignores with a warning:
     - a parameter of a typed binding's request;
     - an enumeration value a binding's selection sends;
     - one of the fixed parameters (`formatversion=2`, `errorformat=plaintext`, `assertuser`).
2. **The response layer, on 1.27, 1.31, 1.35, 1.39, 1.43, 1.47 and 1.48.** These are the
   long-term-support releases, plus Wikimedia's branch. 1.37 is not in the set: the census found
   none of WikiApiary's 1.37 farm still on it.
   - On each, run the response oracle in a reporting mode, where its findings are data and nothing
     fails.
   - Record:
     - the oracle's findings against that version's answers;
     - which table entries are stale there (a reason that does not hold);
     - which seeded states could not be made, and why;
     - which requests were refused;
     - where the failure lies: in the pipeline (an answer or error the request layer cannot read),
       in the session (login, tokens, assertions), or in a binding.
3. **A report per run.** It is a dated document committed to the repository. Per version, it gives
   the effort tier of each typed binding and of the layers under it:
   - works as is;
   - a binding-level change (a field's gate, type or omission);
   - a request change (a parameter or value that version lacks);
   - a pipeline or session change.
   A summary gives, for each candidate range (for example 1.39+, 1.35+, 1.31+, 1.27+), the changes
   it would take. The census above is the report's context section, refreshed when the scan runs.
   The report is generated whole (builder check; my call). A fixed rule table maps each finding
   kind to a tier, and a finding whose cause is ambiguous (a key missing because a state could not
   be seeded, a decode failure caused by an error in the older format) gets the tier
   "undetermined" with its evidence rather than a guess. A person's conclusions go in a short
   section of their own at the end, which the tool leaves empty.
4. **Reproducible:** one command per layer runs one version or all of them, and a second run on the
   same versions gives the same report apart from timings.

## Non-goals

- Supporting any version other than 1.43 now, changing a binding, or adding version-dependent
  behaviour. The report feeds that decision; it does not make it.
- Versions below 1.27 in containers.
- Extensions: the scan covers core modules, as the oracle does, and leaves out the packs.
- A CI job. Like the oracle, the scan is local and on demand.
- Comparing help texts or examples across versions.

## Anti-goals (a failure even if it works)

- **A change to the normal build.** The everyday container stays `mediawiki:1.43`, the default
  `sbt test` and Container runs behave exactly as today, and the generator reads only `snapshots/`'s
  sets.
- **Scan snapshots that leak into generation:** a scanned version's `paraminfo` must never become a
  set that `sbt generateModules` reads.
- **A request to a wiki that is not a local container** during the scan. The census is no part of
  the tool: it is a section a person refreshes by hand (one read-only request per site, with the
  project's User-Agent), and the reproducibility of goal 4 does not cover it (builder check; my
  call).
- **A report that depends on run order or on a reused container's history:** each version starts
  from a fresh container.
- **Weakening the oracle's strict mode,** the one that runs against 1.43, to make other versions
  pass.

## Approaches

1. **Two layers (chosen by the owner).** A cheap `paraminfo` diff on every minor version, and the
   oracle in reporting mode on the long-term-support releases and 1.48. It is grounded where
   behaviour matters, and complete where changes are cheap to find.
2. **The full oracle on every minor version.** It is the most complete, but several times the cost
   (container setup and seeding made to work on 22 versions) for little: neighbouring minors seldom
   differ in ways the request diff would not already flag.
3. **A desk study** from release notes and published `paraminfo` dumps. It is cheap, but it is the
   ungrounded answer this project exists to replace.

## How (decided here)

**Containers.**
- The compose file takes the image from a variable: `MEDIAWIKI4S_CONTAINER_IMAGE`, default
  `mediawiki:1.43`.
- `scripts/mediawiki-container.sh up` accepts the version, and `setup.sh` learns the differences
  between versions:
  - installer options;
  - the database schema step;
  - the bot-password grants a version knows;
  - the suppression groups;
  - the maintenance scripts' names and options.
- A version whose setup cannot do something (a grant it lacks) records that as a finding of the run,
  not as an error.
- 1.48 has no image. Build one locally from the official image's Dockerfile at the release branch
  `REL1_48` if it exists by then, otherwise at a dated `master` commit, and name the commit in the
  report.

**Where the code lives (builder check; my call).** No new sbt project: `codegen` keeps depending
on no project of the build. The `paraminfo` diff lives in `codegen`, which owns `Snapshot`, as a
command beside `snapshot` and `coverage`. The binding probe and the oracle's reporting mode live in
core's test sources beside the oracle, and read `target/version-scan/` rather than the classpath.

**The request layer.**
- The crawler records into `target/version-scan/{version}/`, never under `snapshots/`, and with no
  `set.json` that the generator could read.
- A version whose `paraminfo` the crawler cannot read is a finding. It is diffed as far as it was
  read, and the crawler's strictness for `snapshots/` stays as it is.
- The diff reads both snapshots with the same `Snapshot` code and writes a JSON result and the
  report's section.
- Whether the version refuses or only warns about something the library sends is not in
  `paraminfo` (it is the version's validator, which changed around 1.35, and `errorformat` is
  absent before 1.29), so it is observed, not inferred (builder check; my call): on each of the 22
  containers, the request of every typed read binding's forms is sent once, anonymously and
  without seeding, and its answer recorded as accepted, warned (the warning codes) or refused (the
  error code, or an answer the pipeline cannot read). Writes are not sent there; their parameters
  are judged from the diff alone, and the report says so.

**The response layer.**
- The oracle gets a reporting mode, selected by an environment variable that names the version.
- In that mode:
  - a seeded state whose seeding fails is skipped and reported;
  - a refusal no entry expects is reported;
  - findings and stale entries are written per version and fail nothing.
- The strict mode against 1.43 is unchanged and stays what `ResponseOracleSpec` runs.

**When the library's own layers fail (the owner's decision, 18 December 2026: stop and report).**
The oracle seeds and logs its readers in through the library. On a version where the session (login,
tokens, assertions), the pipeline (an error or answer it cannot read) or a typed write the seeding
needs fails, the response layer stops at that layer for the states it blocks and reports it:
"blocked at the session layer" or "at the pipeline layer", with the failing request and its answer.
Bindings get tiers only where seeding and reading worked; there is no second seeder outside the
library and no login shim. The blocking layer is itself the cost answer for that version: its
support starts there.

**The report** is `docs/version-scan/{date}-report.md`, with the JSON of each layer beside it under
`docs/version-scan/{date}/`. Raw snapshots and the oracle's per-version `target/` output stay out of
the repository.

## Effort, estimated

- **The request layer:** the container's start and setup, plus a crawl, is 2 to 4 minutes per
  version, so about an hour for all 22 when run one at a time. Most of the building effort goes into
  making `setup.sh` version-aware.
- **The response layer:**
  - the oracle's own run is 1.5 to 3 minutes per version;
  - the work is in seeding on old versions;
  - each refused seeding step becomes a reported gap rather than a fix.
- **The 1.48 image:** one build, about 10 to 20 minutes.

## Left to the builder

- The version-awareness inside `setup.sh`, and how the 1.48 image is built.
- The diff's code and its JSON layout.
- The reporting mode's variable name and where its output goes under `target/`.
- The report's layout beyond the sections named above.
- The commands' names.
- Whether the request layer's crawl needs a tolerant mode of its own.
