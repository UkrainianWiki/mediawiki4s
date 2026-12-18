# Version Scan Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A local, on-demand tool that measures how the MediaWiki Action API of every minor release
from 1.27 to 1.48 differs from 1.43 (the request layer on 22 versions, the response oracle in a
reporting mode on 1.27, 1.31, 1.35, 1.39, 1.43, 1.47 and 1.48) and writes a dated report with an
effort tier per typed binding and per layer.

**Architecture:** Four parts, landed in this order. (1) The containers: `setup.sh` learns the
versions from a static table, `scripts/mediawiki-container.sh` gets a `--scan` project of its own
and `--version`, and a 1.48 image is built locally; the default path is pinned by trace files.
(2) The request layer: `codegen` gets a tolerant crawl into `target/version-scan/{version}/` and a
`paraminfo` diff against `snapshots/core/`; core's test sources export what the typed bindings send
and probe those requests on each container; `scripts/version-scan.sh request` runs it. (3) The
response layer: the oracle's seeding learns to skip a state and say which layer failed, and a
reporting runner writes the oracle's findings per version as data. (4) The report: `codegen`
rates every finding by a fixed rule table and writes `docs/version-scan/{date}-report.md`.

**Tech Stack:** bash and Docker Compose (the current Docker context), Scala 3.9.0 with ujson and
sttp client4 (`codegen`, no project dependency), scalatest FlatSpec and the response oracle in
core's test sources.

**Spec:** [docs/superpowers/specs/2026-12-18-version-scan-design.md](../specs/2026-12-18-version-scan-design.md)

## Global Constraints

- Versions: the request layer runs on the 22 minor versions 1.27 to 1.48; the response layer on
  1.27, 1.31, 1.35, 1.39, 1.43, 1.47 and 1.48 (1.37 is not in the set). A version string is
  `1\.(2[7-9]|3[0-9]|4[0-8])`; anything else is refused before any path is built from it.
- Images: `mediawiki:{version}` for 1.27 to 1.47 (official, on Docker Hub); 1.48 is built locally
  as `mediawiki4s-scan/mediawiki:1.48` from a pinned `master` commit of MediaWiki core and of
  `mediawiki/vendor` (no `REL1_48` exists on 18 December 2026); the report names both commits.
- The everyday path is byte-identical: the default image `mediawiki:1.43`, the compose project
  `mediawiki4s-mediawiki`, `up`/`env`/`down`/`url` without the new options, the default `sbt test`
  (new specs are offline and pass), and `ResponseOracleSpec` (strict) against 1.43.
- The scan's containers live in the compose project `mediawiki4s-version-scan`, on loopback port
  `MEDIAWIKI4S_SCAN_PORT` (default 8090), one wiki, sitename `ExampleWiki`. The scan uses the
  current Docker context (no `--context`, no `DOCKER_HOST`), never stops or removes a container it
  did not start, and never runs `docker rm`, `docker stop` or `docker system prune`.
- No request leaves the loopback host during a scan: every endpoint is checked for a loopback host
  and every wiki's `generator` must start with `MediaWiki {version}.` before anything is recorded.
- Scan snapshots go only under `target/version-scan/{version}/paraminfo/`, never under
  `snapshots/`, and carry no `set.json` (their manifest is `scan.json`); `sbt generateModules`
  never reads them.
- `codegen` depends on no project of the build; the version scan adds no sbt project.
- The strict oracle (`ResponseOracleSpec`, `OracleTable`, `OracleRefusals`) is not weakened.
- Stop and report (the owner's decision): where the session, the pipeline or a typed write the
  seeding needs fails, the states it blocks are reported as blocked at that layer with the failing
  request and its answer; no second seeder, no login shim.
- Committed outputs: `docs/version-scan/{date}-report.md` and `docs/version-scan/{date}/{version}/`
  (the layers' JSON and the setup findings). Raw snapshots and `target/` output are never committed.
  Evidence carries no secret: a value under a key that `ApiRequest.isSecret` names (any key
  containing `token` or `password`, or `retype`) is written `<redacted>` at any depth, and no
  header or cookie is ever recorded.
- The census is no part of the tool: `docs/version-scan/census.md` is kept by hand and copied into
  the report verbatim; the reproducibility claim does not cover it. The report's "Conclusions"
  section is written empty.
- The output of `scripts/mediawiki-container.sh env` holds passwords: never printed or saved; the
  scan script evaluates it in a subshell only for the response layer.
- Style: CONTRIBUTING.md's code style; `.scalafix-test.conf` on tests; scalafmt 3.11.5 (column
  100); no tuple accessors, no nested `flatMap`, named constants; printing only at a command's edge
  (`// scalafix:ok DisableSyntax.println`).
- Privacy: neutral data (`Example*` accounts, `example.org`); no person's name, account name or
  local path in any file or commit message. Commits end with
  `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`; never `--no-verify`.
- Pull requests: opened, never merged without the owner's explicit approval; every review thread
  answered and resolved.

## Review Focus

- **A container that is not the version asked for** (the developer's 1.43 wiki on 8080, a leftover
  scan container of another version): the crawl, the probe and the oracle refuse a wiki whose
  `generator` does not start with `MediaWiki {version}.`, and nothing is written (Task 5 test
  "refuse a wiki that reports another version", Task 6 test "refuse to probe a wiki of another
  version").
- **Answers in the older format** (before 1.29: `warnings` as an object keyed by module, the
  legacy `error` object): a probe answer whose warnings are an object is `warned` with legacy
  warnings, never `accepted` (Task 6 test "record older-form warnings as warned, legacy"); a decode
  failure on such an answer is rated undetermined (Task 11 test "rate a decode failure on an
  older-form answer as undetermined").
- **A run-specific value leaking into the JSON** (the oracle's run prefix `Oracle {run}/`, random
  file names), which would make a second run's report differ: every request and evidence string
  written by the response layer has the run's prefix replaced by `Oracle {run}/` (Task 10 test
  "write the run's prefix as a placeholder").
- **A leftover scan project from an aborted run:** `--scan up` refuses to start and tells how to
  remove it; it never removes containers on its own (Task 3 test "refuse to start over a leftover
  scan project").
- **A state that could not be seeded,** whose absence would show as stale entries and missing keys
  that look like binding changes: on a version with any seeding gap, `NeverSent`,
  `OptionNeverAbsent`, `NoSample` and stale entries are rated undetermined, never binding
  (Task 11 test "rate a missing key as undetermined when the seeding had gaps").

---

## What the parts exchange

`target/version-scan/` is the contract between bash, `codegen` and core's test sources. Every
JSON file is written with sorted keys (`Snapshot.render` in `codegen`, `ujson.write(sortedKeys,
2)` in core: a helper `ScanJson.render(value): String` that sorts object keys recursively, indent
2, final newline) and arrays in a sorted order named below, so that two runs give equal files.

```
target/version-scan/
  binding-requests.json            Task 6: what the typed bindings send
  {version}/
    image.txt                      Task 8: image name, image id, for 1.48 the two commits
    setup-findings.tsv             Task 3: the container's findings, `{kind}\t{detail}` per line
    up-failed.txt                  Task 8: present only when `up` failed (the script's last 40 lines of stderr)
    paraminfo/scan.json            Task 5: {version, mediawiki|null, date, failures[], repairs[], droppedKeys[], modules[]}
    paraminfo/modules/{path}.json  Task 5: normalised module objects (Snapshot.normalise + render)
    request-diff.json              Task 7
    request-probe.json             Task 6
    response.json                  Task 10
    response-oracle/               Task 10: Report.write's files (summary.md, {module}.json, schema/)
```

`binding-requests.json`:
`{"requests":[{"module","label","form","pairs":[[name,value],…]}…],"writes":[path…]}`; requests
sorted by (module, form, label), pairs in the order `Pipeline.encode` gives (the fixed parameters
`format=json`, `formatversion=2`, `errorformat=plaintext` included).

`request-probe.json`: `{"version","mediawiki","results":[{"module","label","form","outcome",
"codes":[…],"legacyWarnings":[{"module","text"}],"detail":null|string}]}`, results sorted by
(module, form, label); `outcome` is `accepted`, `warned`, `refused` or `unreadable`.

`request-diff.json`: see Task 7. `response.json`: see Task 10.

---

## Task 1: setup.sh trace mode and the 1.43 golden (a pure refactor)

**Files:**
- Modify: `docker/mediawiki/setup.sh`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/RepositoryRoot.scala`
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Report.scala` (`directory` uses `RepositoryRoot.find()`)
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/container/SetupTraceSpec.scala`
- Create: `core/src/test/resources/container/setup-1.43.trace`

**Interfaces:**
- Produces: `object RepositoryRoot { def find(): Path }` (nearest ancestor of `user.dir`, itself
  included, holding `build.sbt`; `IllegalStateException` otherwise), used by Tasks 3, 6, 10.
- Produces: setup.sh's trace mode: `MEDIAWIKI4S_SETUP_TRACE=1` with `MEDIAWIKI4S_SETUP_VERSION`
  (overrides `MEDIAWIKI_MAJOR_VERSION`, which the official images set), `MEDIAWIKI4S_SERVER`,
  `MEDIAWIKI4S_SITENAME`, `MEDIAWIKI4S_VARIABLE_SUFFIX`. Under it the script changes no directory,
  reads and writes no file, runs no PHP, and prints one line per action:
  `run {command…}` for a command, `append {file}` then the appended text then `end`, `write {file}`
  then the text then `end`; every generated password prints as `{secret}`.
- Produces: `SetupTrace.run(version: String, env: Map[String, String] = Map.empty): String` in the
  spec's file (runs `bash docker/mediawiki/setup.sh` from `RepositoryRoot.find()` with the trace
  variables, returns stdout; fails on a non-zero exit with stderr), for Task 2.

- [ ] **Step 1: Wrap every action of setup.sh** in three functions, `run`, `append_to` and
  `write_file`, which act as today without the trace variable and print as above with it. The
  passwords come from `secret()`, which prints `{secret}` under the trace. The early exit
  (`[ -f "$ENV_FILE" ] && exit 0`) and `cd /var/www/html` are skipped under the trace. Nothing else
  changes: same commands, same order, same arguments, same LocalSettings text.

- [ ] **Step 2: Write the golden** `setup-1.43.trace` by running the trace once, then read it
  against the `git show HEAD:docker/mediawiki/setup.sh` text line by line: every command and every
  heredoc of the original appears once, in order, with the same arguments. Note in the commit
  message that the golden was checked against the original by reading.

- [ ] **Step 3: Write the spec**

```scala
class SetupTraceSpec extends AnyFlatSpec with Matchers:
  "setup.sh on 1.43" should "trace exactly the golden actions" in {
    SetupTrace.run("1.43") shouldBe Files.readString(
      RepositoryRoot.find().resolve("core/src/test/resources/container/setup-1.43.trace"))
  }
  it should "print no generated password" in {
    SetupTrace.run("1.43") should not include regex "[0-9a-f]{32}"
  }
```

- [ ] **Step 4: Move `Report.directory`'s root search** into `RepositoryRoot.find()`; `Report`
  keeps its folder name check.

- [ ] **Step 5: Run** `sbt "core/testOnly *SetupTraceSpec *ReportSpec"` — PASS.

- [ ] **Step 6: Commit** `container: a trace mode for setup.sh, with the 1.43 actions as a golden file`.

Estimate: 1.5 h.

## Task 2: setup.sh learns the versions

**Files:**
- Modify: `docker/mediawiki/setup.sh`
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/container/SetupTraceSpec.scala`

**Interfaces:**
- Consumes: Task 1's trace mode and `SetupTrace.run`.
- Produces: the findings file `/var/www/data/mediawiki4s.findings`, lines `{kind}\t{detail}`,
  written only when the version has a finding (1.43 writes none, so its trace is unchanged); read
  by `scripts/mediawiki-container.sh findings` (Task 3).

The decisions come from a static table keyed by the version (`since 1.35` style comparisons in a
function `at_least {major.minor}`), never from probing the files, so the trace of each version is
deterministic and 1.43 runs exactly the commands it runs today. The table, read from the release
branches' sources:

| Versions | Difference | What setup.sh does | Finding |
|---|---|---|---|
| 1.27–1.39 | no `maintenance/run.php` (1.40) | `mw {script} …` runs `php maintenance/{script}.php …`; from 1.40 `php maintenance/run.php {script} …` | none |
| 1.27–1.34 | no `createBotPassword.php` (1.35) | a bot password is made by `mw eval` reading a PHP snippet on stdin: `BotPassword::newUnsaved([...])` then `save('insert', $password)`, the `Password` from a `PasswordFactory` configured from `$wgPasswordConfig` and `$wgPasswordDefault` (1.27–1.31 `init($config)`, 1.32–1.34 constructor arguments); the account, app id, grants and password reach the snippet through environment variables, never its text or argv | `botpassword-made-by-eval\t{account}` per account |
| 1.27–1.32 | no grant `oversight` (1.33) | the grant is left out of `ExampleAdmin`'s bot password | `grant-missing\toversight` |
| 1.27–1.30 | `sql.php` has no `--json` (1.31) | the interwiki rows are inserted as today (`--query`), and the count check is skipped | `check-skipped\tinterwiki-rows` |
| every version | `--custom-groups`, `--sysop`, `--force` of `createAndPromote` exist from 1.27 | as today | none |
| every version | the installer creates the schema of its own version on a fresh SQLite file; no `update.php` is needed | as today | none |
| every version | the suppression rights (`hideuser`, `suppressrevision`, `suppressionlog`, `viewsuppressed`, `deletedhistory`, `deletedtext`, `deleterevision`, `deletelogentry`) exist from 1.27 | as today | none |
| every version | temporary accounts are off by default (`AutoCreateTempUser.enabled` false through master) | nothing | none |
| 1.27 | no `assertuser` (1.28); 1.27–1.28 no `errorformat` (1.29) | nothing in setup: the request layer reports them (Task 7) | none |

A version outside 1.27–1.48 fails at once (`setup: version {v} is not in 1.27 to 1.48`). Any table
entry found wrong by the first run (Task 12) is fixed here, with a line in the table.

- [ ] **Step 1: Write the failing tests** in `SetupTraceSpec`:

```scala
"setup.sh" should "use run.php from 1.40 and the .php scripts before" in {
  SetupTrace.run("1.40") should include ("run php maintenance/run.php install")
  SetupTrace.run("1.39") should include ("run php maintenance/install.php")
  SetupTrace.run("1.39") should not include ("maintenance/run.php")
}
it should "make bot passwords by eval before 1.35" in {
  SetupTrace.run("1.34") should not include ("createBotPassword")
  SetupTrace.run("1.34") should include ("run php maintenance/eval.php")
  SetupTrace.run("1.35") should include ("createBotPassword")
}
it should "leave out the oversight grant before 1.33 and record it" in {
  SetupTrace.run("1.32") should not include ("oversight")
  SetupTrace.run("1.32") should include ("grant-missing\toversight")
  SetupTrace.run("1.33") should include (",oversight")
}
it should "skip the interwiki count before 1.31" in {
  SetupTrace.run("1.30") should include ("check-skipped\tinterwiki-rows")
  SetupTrace.run("1.31") should include ("sql --json")
}
it should "write no findings file on 1.43" in {
  SetupTrace.run("1.43") should not include ("mediawiki4s.findings")
}
it should "refuse a version outside 1.27 to 1.48" in {
  a[RuntimeException] should be thrownBy SetupTrace.run("1.26")
}
it should "never put a password on the eval's command line" in {
  val evals = SetupTrace.run("1.27").linesIterator.filter(_.contains("eval")).toVector
  evals should not be empty
  evals.foreach(_ should not include ("{secret}"))
}
```

  (The 1.35+ `createBotPassword` lines still carry the password as an argument, as today.)

- [ ] **Step 2: Run** `sbt "core/testOnly *SetupTraceSpec"` — the new tests FAIL.

- [ ] **Step 3: Implement the table** in setup.sh: `at_least`, `mw`, `create_bot_password
  {account} {grants} {password variable}`, `grants_for {list}` (drops grants the version lacks and
  records each), `finding {kind} {detail}` (appends to a buffer written with `write_file` at the
  end only when non-empty).

- [ ] **Step 4: Run** `sbt "core/testOnly *SetupTraceSpec"` — PASS, the 1.43 golden unchanged.

- [ ] **Step 5: Commit** `container: setup.sh installs MediaWiki 1.27 to 1.48, a missing capability recorded as a finding`.

Estimate: 3 h (the eval snippet is checked on real containers in Task 8).

## Task 3: the image variable, `--scan`, `--version` and `findings`

**Files:**
- Modify: `docker/mediawiki/compose.yml` (all three services: `image: ${MEDIAWIKI4S_CONTAINER_IMAGE:-mediawiki:1.43}`)
- Modify: `scripts/mediawiki-container.sh`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/container/ContainerScriptSpec.scala`
- Create: `core/src/test/resources/container/up.trace`, `env.trace`, `down.trace`, `url.trace`

**Interfaces:**
- Consumes: `RepositoryRoot.find()`.
- Produces (for Task 8): `scripts/mediawiki-container.sh [--scan] up [--version {v}]`,
  `[--scan] down`, `[--scan] url`, `[--scan] env`, `[--scan] findings`.
  - `--scan`: project `mediawiki4s-version-scan`, one wiki (refuses `MEDIAWIKI4S_CONTAINER_WIKIS`
    other than unset or 1), port `MEDIAWIKI4S_SCAN_PORT` (8090), sitename `ExampleWiki`, its
    messages naming `--scan down`. `up` refuses when the scan project already has a container
    (`compose ps -a -q` not empty): `mediawiki-container: a scan container is left from an earlier
    run: run scripts/mediawiki-container.sh --scan down`.
  - `--version {v}`: checked against `1\.(2[7-9]|3[0-9]|4[0-8])`; exports
    `MEDIAWIKI4S_CONTAINER_IMAGE` as `mediawiki:{v}`, or `mediawiki4s-scan/mediawiki:1.48` for 1.48
    (failing when that image is not present locally: `build it with scripts/version-scan.sh image`).
    Without `--version` the variable is not set by the script.
  - `findings`: prints the running wiki's `/var/www/data/mediawiki4s.findings`, nothing when there
    is none.
- Produces: trace mode `MEDIAWIKI4S_CONTAINER_TRACE=1`: every `docker` and `curl` call and `sleep`
  goes through `run`/`fetch`, printed as `run {command…}`; stubs answer `compose ps …` with the
  services asked (or nothing for `ps -a -q`, unless `MEDIAWIKI4S_CONTAINER_TRACE_LEFTOVER=1`),
  `compose exec … cat …mediawiki4s.env` with `export MEDIAWIKI4S_CONTAINER=1`, and `fetch` of the
  siteinfo check with `"sitename":"{name}"`.

- [ ] **Step 1: Add the trace mode only** (no other change) and record the four goldens from it;
  read each against the original script's commands, as in Task 1.

- [ ] **Step 2: Write the failing tests**:

```scala
"mediawiki-container.sh without options" should "trace the golden commands" in {
  Seq("up", "env", "down", "url").foreach(cmd => ContainerScript.trace(cmd) shouldBe golden(cmd))
}
"--scan" should "use its own project, port 8090 and one wiki" in {
  val up = ContainerScript.trace("--scan", "up", "--version", "1.35")
  up should include ("docker compose -p mediawiki4s-version-scan")
  up should not include ("-p mediawiki4s-mediawiki ")
  up should include ("MEDIAWIKI4S_SERVER=http://localhost:8090")
}
it should "remove only its own project" in {
  ContainerScript.trace("--scan", "down") shouldBe
    "run docker compose -p mediawiki4s-version-scan -f docker/mediawiki/compose.yml --profile more down --volumes\n"
}
it should "refuse to start over a leftover scan project" in {
  val result = ContainerScript.traceWith(Map("MEDIAWIKI4S_CONTAINER_TRACE_LEFTOVER" -> "1"), "--scan", "up", "--version", "1.35")
  result.exit shouldBe 1
  result.stderr should include ("--scan down")
  result.stdout should not include ("down")
}
"--version" should "pick the official image to 1.47 and the local one for 1.48" in { … }
it should "refuse a version outside 1.27 to 1.48" in { exit 2 for "1.26", "1.49", "../x" }
"the script" should "never stop or remove a container by name" in {
  val text = Files.readString(RepositoryRoot.find().resolve("scripts/mediawiki-container.sh"))
  text should not include regex "docker (rm|stop|kill|system prune)"
}
```

  `ContainerScript.trace(args*)` and `traceWith(env, args*)` (in the spec file) run the script
  under the trace with `MEDIAWIKI4S_CONTAINER_IMAGE` removed from the environment.

- [ ] **Step 3: Run** `sbt "core/testOnly *ContainerScriptSpec"` — new tests FAIL.

- [ ] **Step 4: Implement** the options (parsed before the command; `--scan` sets `PROJECT`,
  `PORT1`, `WIKIS=1`); the `compose` function keeps `-p "$PROJECT"` explicit, so an exported
  `COMPOSE_PROJECT_NAME` reaches neither project.

- [ ] **Step 5: Run** `sbt "core/testOnly *ContainerScriptSpec *SetupTraceSpec"` — PASS.

- [ ] **Step 6: Check the everyday path on Docker** (start the engine if it is off; Rancher
  Desktop: `rdctl start`, then poll `docker info`):
  - `docker compose -p mediawiki4s-mediawiki -f docker/mediawiki/compose.yml --profile more config`
    with `MEDIAWIKI4S_CONTAINER_IMAGE` unset gives `image: mediawiki:1.43` for all three services.
  - `scripts/mediawiki-container.sh up`, then `eval "$(scripts/mediawiki-container.sh env)"`, then
    `sbt test` (with the Container specs) — PASS, `ResponseOracleSpec` included; then
    `scripts/mediawiki-container.sh down`.
  - `scripts/mediawiki-container.sh --scan up --version 1.43` while nothing else runs, `--scan
    url` prints `http://localhost:8090/api.php`, `--scan findings` prints nothing, `--scan down`.
  - Shut the engine down afterwards only if this step started it and `docker ps -q` is empty.

- [ ] **Step 7: Commit** `container: a scan project of its own and the version of the image`.

Estimate: 2.5 h.

## Task 4: the 1.48 image

**Files:**
- Create: `docker/mediawiki/scan/1.48/Dockerfile`
- Create: `docker/mediawiki/scan/1.48/commits.env`
- Create: `scripts/version-scan.sh` (the `image` command only; the others come in Tasks 8 and 10)

**Interfaces:**
- Produces: image `mediawiki4s-scan/mediawiki:1.48`, labels `org.mediawiki4s.core-commit` and
  `org.mediawiki4s.vendor-commit`, `ENV MEDIAWIKI_MAJOR_VERSION=1.48`,
  `ENV MEDIAWIKI_VERSION=1.48.0-alpha`; `scripts/version-scan.sh image` builds it when absent.

- [ ] **Step 1: Pin the commits.** `git ls-remote https://github.com/wikimedia/mediawiki
  refs/heads/master` and the same for `https://github.com/wikimedia/mediawiki-vendor`; write both
  full SHAs with the date in `commits.env` (`MEDIAWIKI_COMMIT=`, `VENDOR_COMMIT=`, `PINNED=`). If
  `REL1_48` exists by then (`git ls-remote … refs/heads/REL1_48`), pin that branch's head instead
  and say so in `commits.env`.

- [ ] **Step 2: Write the Dockerfile:** `FROM mediawiki:1.47` (the official image: PHP 8.3, the
  extensions MediaWiki needs, `/var/www/data`); `ARG MEDIAWIKI_COMMIT` and `ARG VENDOR_COMMIT`,
  each required (the build fails when empty); empty `/var/www/html`, then `git init`, `git fetch
  --depth 1 origin {commit}`, `git checkout FETCH_HEAD` for core into `/var/www/html` and for vendor
  into `/var/www/html/vendor`; remove both `.git` folders; `chown -R www-data:www-data` of
  `cache images`; the labels and the two `ENV` lines. No key list or name comment from the official
  file is copied.

- [ ] **Step 3: Write `scripts/version-scan.sh image`**: reads `commits.env`, runs `docker build
  --build-arg … -t mediawiki4s-scan/mediawiki:1.48 docker/mediawiki/scan/1.48` unless the image
  exists with the same labels.

- [ ] **Step 4: Build and check:** `scripts/version-scan.sh image` (10 to 20 min), then
  `scripts/mediawiki-container.sh --scan up --version 1.48`, then `curl -fsS
  'http://localhost:8090/api.php?action=query&meta=siteinfo&format=json'` shows
  `"generator":"MediaWiki 1.48.0-alpha"`, then `--scan down`.

- [ ] **Step 5: Commit** `container: a local MediaWiki 1.48 image from a pinned master commit`.

Estimate: 1.5 h, plus the build.

## Task 5: the tolerant crawl into target/version-scan

**Files:**
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ScanPaths.scala`
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ScanSnapshot.scala`
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Crawler.scala`
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Snapshot.scala` (`readModules`)
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Main.scala`
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/ScanSnapshotSpec.scala`

**Interfaces:**
- Produces:

```scala
object ScanPaths:
  val Version: Regex                                   // 1\.(2[7-9]|3[0-9]|4[0-8])
  def requireVersion(version: String): String          // CrawlError("not a version of the scan: …")
  def root(repo: Path): Path                           // repo/target/version-scan
  def of(repo: Path, version: String): Path            // root/{version}; refuses a path outside root
  val ParamInfo = "paraminfo"; val Manifest = "scan.json"; val BindingRequests = "binding-requests.json"
  val RequestDiff = "request-diff.json"; val RequestProbe = "request-probe.json"
  val Response = "response.json"; val SetupFindings = "setup-findings.tsv"; val Image = "image.txt"
  val UpFailed = "up-failed.txt"

final case class CrawlFailure(what: String, message: String)
final case class TolerantCrawl(mediawiki: Option[String], modules: Vector[ujson.Value], failures: Vector[CrawlFailure])
final case class ScanSet(version: String, mediawiki: Option[String], modules: Vector[SnapshotModule],
    failures: Vector[CrawlFailure], unreadable: Vector[CrawlFailure], repairs: Vector[String])

object ScanSnapshot:
  def repair(module: ujson.Value): (ujson.Value, Vector[String])  // `index` from position when absent; `tokentype` dropped when not a string
  def write(directory: Path, version: String, crawl: TolerantCrawl, today: LocalDate): Unit
  def read(directory: Path): ScanSet                               // a module file that fails is in `unreadable`

object Crawler:
  def crawlTolerant(endpoint: Uri, userAgent: String, backend: SyncBackend, limits: CrawlLimits): TolerantCrawl
object CrawlLimits:
  val Scan: CrawlLimits   // maxRequests = 1000, maxModules = 5000, maxBodyBytes = 32 MiB

object Snapshot:
  def readModules(directory: Path): Vector[SnapshotModule]  // the module files alone, as `read` reads them

object Main:  // new command
  def scanCrawl(root: Path, version: String, endpoint: Option[String], env: Map[String, String],
      backend: SyncBackend, today: LocalDate): Unit
```

  `Main` usage becomes `usage: snapshot {set} [{endpoint}] | generate | coverage | scan-crawl
  {version} [{endpoint}] | scan-diff {version} | scan-report [{date}]`.
- `crawlTolerant` asks no help. `siteinfo` and `main` failing fails the whole crawl (`mediawiki`
  None, one failure, no modules). A batch that fails is asked again module by module, and each
  module that still fails is a `CrawlFailure("paraminfo of {path}", message)`. The strict `crawl`
  keeps its behaviour and messages (the two share a private request helper factored from `crawl`'s
  closures).
- `scanCrawl`: endpoint from the argument, else `MEDIAWIKI4S_CONTAINER_URL`, else
  `http://localhost:8090/api.php`; refused unless on a loopback host (no override). The version
  must match `ScanPaths.Version`, and the reported version must start with `{version}.`, else
  `CrawlError("the wiki reports MediaWiki {reported}, not {version}")` and nothing is written. It
  replaces `{root}/target/version-scan/{version}/paraminfo/` whole and prints one line:
  `target/version-scan/{version}/paraminfo: {n} modules of MediaWiki {reported}; {k} failures; {r} repairs`.
- `scan.json`: `{"date","droppedKeys":[…],"failures":[{"what","message"}…],"mediawiki":…,
  "modules":[…],"repairs":["{path}:{param}:index", …],"version"}`, lists sorted.

- [ ] **Step 1: Write the failing tests** (`ScanSnapshotSpec`, the crawl on a `SyncBackendStub`
  as `CrawlerSpec` does):

```scala
"ScanSnapshot" should "write only under target/version-scan/{version}/paraminfo, with no set.json" in {
  val root = tempRepo()           // holds snapshots/core/set.json like the golden sample set
  Main.scanCrawl(root, "1.35", Some("http://localhost:8090/api.php"), Map.empty, stub135, today)
  filesUnder(root).filterNot(_.startsWith("snapshots/core/")) should contain only (
    "target/version-scan/1.35/paraminfo/scan.json", "target/version-scan/1.35/paraminfo/modules/main.json", …)
  filesUnder(root).exists(_.endsWith("set.json")) shouldBe true   // only snapshots/core/set.json
  filesUnder(root.resolve("target")).exists(_.endsWith("set.json")) shouldBe false
}
it should "leave generate to the sets of snapshots/" in {
  // after a scan crawl, Main.generate(root) generates exactly the sets it did before
}
it should "refuse a version that would leave target/version-scan" in {
  Seq("../snapshots/core", "1.26", "1.49", "1.35/..").foreach(v =>
    a[CrawlError] should be thrownBy ScanPaths.of(root, v))
}
it should "refuse a wiki that reports another version" in { stub answers 1.43.14 for "1.35"; nothing written }
it should "refuse an endpoint that is not on a loopback host" in { … "https://example.org/w/api.php" … }
it should "record a module paraminfo refuses and read the rest" in {
  // a batch answered with an error, then each module alone: one fails, one answers
  crawl.failures shouldBe Vector(CrawlFailure("paraminfo of query+broken", "the wiki answered with badvalue"))
}
it should "give parameters without index their position, and record the repair" in { … }
it should "read back what it wrote, putting a file that cannot be read among unreadable" in { … }
```

- [ ] **Step 2: Run** `sbt "codegen/testOnly *ScanSnapshotSpec"` — FAIL (nothing defined).

- [ ] **Step 3: Implement** as the Interfaces say; `ScanSnapshot.write` uses `Snapshot.normalise`
  and `Snapshot.render`, never `Snapshot.write` (which needs a set's configuration and help).

- [ ] **Step 4: Run** `sbt "codegen/test"` — PASS (`CrawlerSpec`, `SnapshotSpec` and `GeneratorSpec`
  unchanged).

- [ ] **Step 5: Commit** `codegen: scan-crawl records a version's paraminfo under target/version-scan`.

Estimate: 3 h.

## Task 6: what the bindings send, and the read-request probe

**Files (all in core's test sources, package `ua.org.wikimedia.mediawiki4s.oracle.scan`):**
- Create: `ScanTarget.scala`, `ScanJson.scala`, `Placeholder.scala`, `ExportBindingRequests.scala`,
  `ExchangeLog.scala`, `RequestProbe.scala`, `ProbeRequests.scala`
- Test: `RequestProbeSpec.scala`, `PlaceholderSpec.scala`, `ExchangeLogSpec.scala`

**Interfaces:**
- Consumes: `OracleModules.all`, `OracleModule.units`, `ClaimUnit.label/form/request`,
  `OracleModules.Writes`, `Pipeline.encode(request, config)`, `ContainerWiki.endpoint`,
  `ContainerWiki.config`, `RepositoryRoot.find()`.
- Produces:

```scala
object ScanTarget:
  val VersionVariable = "MEDIAWIKI4S_SCAN_VERSION"
  val Version: Regex                                        // same pattern as codegen's ScanPaths.Version
  def requireVersion(version: String): String
  def directory(version: String): Path                      // RepositoryRoot.find()/target/version-scan/{version}
  def requireGenerator(wiki: Wiki[Identity], version: String): String  // the reported version; fails unless it starts with "{version}."

object ScanJson:
  def render(value: ujson.Value): String                    // keys sorted at every level, indent 2, final newline
  def write(file: Path, value: ujson.Value): Unit

object Placeholder:
  def seeded(now: Instant): Seeded   // every state's targets from what a fresh install holds: page titles "Main Page"
                                     // (a template "Template:Main Page", a file "File:Example.png"), revisions 1 and 2
                                     // as OrdinaryPage, users ExampleOracle (Editor), ExampleOracleBlocked (Blocked),
                                     // ExampleOracleHidden (HiddenUser), "Probe nobody" (MissingUser), "Probe <invalid>"
                                     // (InvalidUser); run "probe", prefix "Main Page", started = now

object ExportBindingRequests:        // main: writes target/version-scan/binding-requests.json
  def requests(seeded: Seeded): Vector[ujson.Obj]
  def main(args: Array[String]): Unit

final case class Exchange(method: String, params: Vector[(String, String)], status: Option[Int], body: Option[String])
final class ExchangeLog(delegate: Backend[Identity]) extends DelegateBackend[Identity, Any](delegate) with Backend[Identity]:
  def last: Option[Exchange]          // the latest exchange of the calling thread
object Evidence:
  val MaxBody = 4096
  def redact(body: ujson.Value): ujson.Value            // a value under a key ApiRequest.isSecret names → "<redacted>", any depth
  def params(pairs: Vector[(String, String)]): Vector[(String, String)]   // same rule for parameters

enum ProbeOutcome:
  case Accepted
  case Warned(codes: Vector[String], legacy: Vector[LegacyWarning])
  case Refused(codes: Vector[String])
  case Unreadable(detail: String)       // HttpError status or DecodeError detail, never a body
final case class LegacyWarning(module: String, text: String)
object RequestProbe:
  def legacyWarnings(body: ujson.Value): Vector[LegacyWarning]   // `warnings` that is an object: per module its `warnings` or `*` text
  def outcome(attempt: Either[Throwable, ApiResponse]): ProbeOutcome
  def probe(wiki: Wiki[Identity], requests: Vector[ClaimUnit]): Vector[(ClaimUnit, ProbeOutcome)]
object ProbeRequests:                // main: args = version; writes {version}/request-probe.json
  def main(args: Array[String]): Unit
```

- `ExportBindingRequests` builds each module's units over `Placeholder.seeded`, encodes each
  request with `Pipeline.encode(request, ContainerWiki.config)` and writes the JSON of "What the
  parts exchange", with `writes` = `OracleModules.Writes` sorted. A module whose units cannot be
  built over the placeholder fails the export naming it (the placeholder is incomplete: fix it).
- `ProbeRequests` reads the version (argument, checked), checks the generator, sends every unit's
  request once through an anonymous `ContainerWiki.wiki()` (no login, no write, no continuation),
  and writes `request-probe.json`. A `warnings` array gives `Warned` with its codes; a `warnings`
  object gives `Warned` with legacy warnings; an `ApiError` gives `Refused` with its code and its
  `others`' codes; a `HttpError` or `DecodeError` gives `Unreadable`. A target-missing refusal
  (`nosuchrevid` and the like) is recorded as it came; rating it is Task 11's.

- [ ] **Step 1: Write the failing tests:**

```scala
"RequestProbe.outcome" should "accept an answer without warnings" in { … Accepted }
it should "record warning codes" in { Right(response with warnings [unrecognizedparams]) → Warned(Vector("unrecognizedparams"), Vector.empty) }
it should "record older-form warnings as warned, legacy" in {
  val body = ujson.read("""{"warnings":{"main":{"warnings":"Unrecognized parameter: errorformat."}},"query":{}}""")
  RequestProbe.legacyWarnings(body) shouldBe Vector(LegacyWarning("main", "Unrecognized parameter: errorformat."))
}
it should "record a refusal with every code" in { Left(ApiError("badvalue", …, others = List(msg("paramempty")))) → Refused(Vector("badvalue", "paramempty")) }
it should "record an answer the pipeline cannot read without its body" in { Left(DecodeError(…)) → Unreadable(detail) and detail excludes the body }
"Placeholder.seeded" should "build the units of every typed read module" in {
  OracleModules.all.foreach(m => noException should be thrownBy m.units(Placeholder.seeded(Instant.EPOCH)))
}
"ExportBindingRequests" should "list every module's units with the fixed parameters" in {
  val requests = ExportBindingRequests.requests(Placeholder.seeded(Instant.EPOCH))
  requests.map(_("module").str).distinct.sorted shouldBe OracleModules.all.map(_.path).sorted
  requests.foreach(r => r("pairs").arr.map(_.arr.head.str) should contain allOf ("format", "formatversion", "errorformat"))
}
"Evidence.redact" should "hide a token at any depth" in {
  Evidence.redact(ujson.read("""{"query":{"tokens":{"csrftoken":"abc+\\"}}}""")) shouldBe
    ujson.read("""{"query":{"tokens":{"csrftoken":"<redacted>"}}}""")
}
"ScanTarget" should "refuse to probe a wiki of another version" in { scripted siteinfo 1.43.14 for "1.35" → IllegalStateException }
"ExchangeLog" should "keep the last exchange per thread, its secrets redacted and its body cut" in { ScriptedBackend; lgpassword → <redacted>; body of 5000 chars cut to 4096 }
```

- [ ] **Step 2: Run** `sbt "core/testOnly *RequestProbeSpec *PlaceholderSpec *ExchangeLogSpec"` — FAIL.

- [ ] **Step 3: Implement** as the Interfaces say; the two mains print one line each
  (`target/version-scan/{version}/request-probe.json: {n} requests, {a} accepted, {w} warned,
  {r} refused, {u} unreadable`).

- [ ] **Step 4: Run** the specs again — PASS; `sbt "scalafixAll --check"` — PASS.

- [ ] **Step 5: Commit** `oracle: export what the typed bindings send, and probe it on a scanned version`.

Estimate: 4 h.

## Task 7: the paraminfo diff

**Files:**
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ScanDiff.scala`
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Main.scala` (`scan-diff`)
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/ScanDiffSpec.scala`

**Interfaces:**
- Consumes: `Snapshot.read(root/snapshots/core)`, `ScanSnapshot.read`, `binding-requests.json`.
- Produces:

```scala
final case class BindingRequest(module: String, label: String, form: String, pairs: Vector[(String, String)])
final case class BindingRequests(requests: Vector[BindingRequest], writes: Vector[String])
object BindingRequests:
  def read(file: Path): BindingRequests

final case class Change(kind: String, parameter: Option[String], base: Option[String], scanned: Option[String])
final case class ModuleDiff(path: String, changes: Vector[Change])
final case class LibraryMark(kind: String, module: String, parameter: Option[String], value: Option[String],
    labels: Vector[String], detail: String)
final case class RequestDiff(version: String, mediawiki: Option[String], failures: Vector[CrawlFailure],
    unreadable: Vector[CrawlFailure], added: Vector[String], removed: Vector[String],
    changed: Vector[ModuleDiff], library: Vector[LibraryMark]):
  def toJson: ujson.Obj

object ScanDiff:
  val FixedParams: Vector[(String, String)]  // format=json, formatversion=2, errorformat=plaintext
  val SessionParams: Vector[String]          // assert, assertuser
  def apply(base: Vector[SnapshotModule], scanned: ScanSet, library: BindingRequests): RequestDiff
  def selected(pairs: Vector[(String, String)]): Vector[Selected]   // main, the action, query's prop/list/meta values as query+{v}, generator=… as a generator
  final case class Selected(path: String, generator: Boolean)
```

- `Change.kind` for a module: `flag:mustbeposted`, `flag:writerights`, `flag:readrights`,
  `flag:generator`, `tokentype`; for a parameter: `parameter-added`, `parameter-removed`,
  `parameter-renamed` (a removed and an added parameter of the module with the same type, multi and
  values, the only such pair; `base` the old name, `scanned` the new), `type`, `multi`, `required`,
  `limit` (any of `lowlimit`, `highlimit`, `min`, `max`, `highmax`, with `{key}=` in `base` and
  `scanned`), `values-added` and `values-removed` (`base`/`scanned` the values joined by `|`).
  Help, `deprecated` and defaults are not compared (a non-goal). Modules and changes are sorted by
  path, then kind, then parameter.
- `LibraryMark.kind`, for what the library sends that this version lacks: `module-missing`,
  `parameter-missing`, `value-missing`, `parameter-changed` (type, multi, required or limit of a
  sent parameter), `flag-changed` (a flag of a module a binding selects), `token-changed`,
  `fixed-missing` (a fixed parameter absent from `main`, or its value absent from the enumeration),
  `session-param-missing` (`assert` or `assertuser` absent from `main`), and
  `write-parameter-missing` (a parameter of a typed write module of 1.43 that the version lacks,
  with `detail` "judged from the diff alone: the scan sends no write"). Each wire name of a request
  is attributed to the selected module whose 1.43 parameter it is (`{prefix}{name}`, `g{prefix}{name}`
  for the generator, a templated name by its pattern); `labels` are the unit labels whose requests
  send it. A value of a multi-value parameter is split on `|`, or on U+001F when the value starts
  with it.
- `scan-diff {version}` reads `target/version-scan/binding-requests.json` (missing: `CrawlError("run
  the export first: scripts/version-scan.sh request does")`), writes `request-diff.json` with
  `RequestDiff.toJson` through `Snapshot.render`, and prints one line with the counts.

- [ ] **Step 1: Write the failing tests** over small `SnapshotModule` values built with the
  existing test helpers (`TestModules`):

```scala
"ScanDiff" should "list modules added and removed" in { … }
it should "report a renamed parameter when exactly one pair matches" in { … Change("parameter-renamed", None, Some("rvold"), Some("rvnew")) }
it should "report removed and added, not renamed, when two pairs match" in { … }
it should "report limit, type, multi, required and value changes" in { … }
it should "mark a value a binding sends that the version lacks, with the units that send it" in {
  // binding request rvprop=ids|slotsize; scanned query+revisions lacks slotsize
  diff.library shouldBe Vector(LibraryMark("value-missing", "query+revisions", Some("rvprop"), Some("slotsize"), Vector("slotsize"), …))
}
it should "attribute a generator's parameter to its module" in { gcmtitle → query+categorymembers }
it should "mark errorformat absent from main as fixed-missing and assertuser as session-param-missing" in { … }
it should "mark a typed write's parameter judged from the diff alone" in { … }
it should "find nothing against the 1.43 snapshot itself" in {
  ScanDiff(core, ScanSet("1.43", Some("1.43.0"), core, Vector.empty, Vector.empty, Vector.empty), library).library shouldBe empty
}
it should "write the same JSON twice" in { render(toJson) equal across two runs }
```

- [ ] **Step 2: Run** `sbt "codegen/testOnly *ScanDiffSpec"` — FAIL.

- [ ] **Step 3: Implement.**

- [ ] **Step 4: Run** `sbt codegen/test` — PASS.

- [ ] **Step 5: Commit** `codegen: scan-diff compares a version's paraminfo with 1.43 and marks what the library sends`.

Estimate: 3.5 h.

## Task 8: `scripts/version-scan.sh request`, and the request layer's first runs

**Files:**
- Modify: `scripts/version-scan.sh`

**Interfaces:**
- Consumes: Tasks 3 to 7.
- Produces: `scripts/version-scan.sh request [{version}…]` (all 22 when none given), one version at
  a time from a fresh container:
  1. once per invocation, before the first version: `sbt Test/compile codegen/compile`, then
     `sbt "core/Test/runMain ua.org.wikimedia.mediawiki4s.oracle.scan.ExportBindingRequests"`;
  2. `scripts/version-scan.sh image` when 1.48 is asked;
  3. `scripts/mediawiki-container.sh --scan up --version {v}`; on failure the last 40 lines of its
     stderr go to `{v}/up-failed.txt`, the script runs `--scan down` and goes on to the next version;
  4. `--scan findings > {v}/setup-findings.tsv`; `{v}/image.txt` from `docker image inspect` (and
     `commits.env` for 1.48);
  5. one sbt run: `sbt "codegen/run scan-crawl {v}" "codegen/run scan-diff {v}"
     "core/Test/runMain ua.org.wikimedia.mediawiki4s.oracle.scan.ProbeRequests {v}"` with
     `MEDIAWIKI4S_CONTAINER_URL` set to `--scan url`'s output (no `env` is evaluated: the layer is
     anonymous);
  6. `--scan down`. A trap runs `--scan down` on exit only after this script's own `up` started.
  The version list is `ALL_VERSIONS` (1.27 … 1.48) and `RESPONSE_VERSIONS` (1.27 1.31 1.35 1.39
  1.43 1.47 1.48) at the top of the script; a version outside `ALL_VERSIONS` is refused.

- [ ] **Step 1: Write the command.**

- [ ] **Step 2: Run on the control and the floor:** `scripts/version-scan.sh request 1.43 1.27`.
  Expected: on 1.43, `request-diff.json` has an empty `library` and empty `added`/`removed` when the
  image's 1.43 minor equals the snapshot's (otherwise only the minor's differences, read and noted
  in the commit message), and every probe result is `accepted` or a target-missing `refused`; on
  1.27, `setup-findings.tsv` lists `botpassword-made-by-eval`, `grant-missing\toversight` and
  `check-skipped\tinterwiki-rows`, `library` holds `session-param-missing` for `assertuser` and
  `fixed-missing` for `errorformat`, and the probe results carry legacy warnings. Fix setup.sh
  (Task 2's table and its tests) for anything the install of 1.27 refuses.

- [ ] **Step 3: Check that nothing of the developer's project was touched:** `docker compose -p
  mediawiki4s-mediawiki ps -a` lists what it listed before the run.

- [ ] **Step 4: Commit** `scan: the request layer, one command for one version or all`.

Estimate: 2 h, plus about 10 min of runs.

## Task 9: the seeding skips a state and names the failing layer

**Files:**
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/scan/SeedAttempts.scala`
  (`Layer`, `SeedGap`, `SeedAttempts`)
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Seeder.scala`
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Seeded.scala` (`gaps`)
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/OracleContainer.scala`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/scan/SeedAttemptsSpec.scala`

**Interfaces:**
- Consumes: `ExchangeLog`, `Exchange` (Task 6).
- Produces:

```scala
enum Layer:
  case Session, Pipeline, Write, Seeding
object Layer:
  /** Session: LoginFailed; an ApiError assertuserfailed, assertnameduserfailed, assertbotfailed, badtoken,
    * notloggedin; any failure whose exchange is a login, clientlogin, logout or meta=tokens request.
    * Pipeline: HttpError, DecodeError, RetriesExhausted, a transport exception (SttpClientException).
    * Write: a ModuleError of a typed write, or an ApiError of a request with write = true.
    * Seeding: anything else (the seeder's own waits and checks). */
  def of(error: Throwable, exchange: Option[Exchange]): Layer

final case class SeedGap(states: Vector[StateId], step: String, layer: Layer, code: Option[String],
    detail: String, exchange: Option[Exchange])

final class SeedAttempts private (tolerant: Boolean, log: Option[ExchangeLog]):
  def attempt[A](step: String, states: StateId*)(work: => A): Option[A]  // strict: work, rethrowing; tolerant: a NonFatal failure → one gap, None
  def gaps: Vector[SeedGap]
object SeedAttempts:
  def strict(): SeedAttempts
  def tolerant(log: ExchangeLog): SeedAttempts

// Seeder: a sixth constructor parameter `attempts: SeedAttempts = SeedAttempts.strict()`.
// Seeded: a last field `gaps: Vector[SeedGap] = Vector.empty`.
// OracleContainer:
def seed(backend: Backend[Identity], attempts: SeedAttempts): Seeded
def readers(backend: Backend[Identity]): Map[Reader, Wiki[Identity]]
// the existing seed() and readers() call these with DefaultSyncBackend() and SeedAttempts.strict().
```

- In `Seeder.seed`, each element of `pages` and `accounts` goes through `attempts.attempt({state
  name}, {state})(…)`, a skipped one contributing nothing (`Made` gets an `empty`); the shared steps
  `purgeLinks`, `awaitPurge`, `awaitIndex` and `changesOf` go through `attempt({step})` with no
  state (a skipped `changesOf` gives no changes). `Seeded.gaps` is `attempts.gaps`. With
  `SeedAttempts.strict()` the order of calls and every failure are exactly today's.

- [ ] **Step 1: Write the failing tests:**

```scala
"SeedAttempts.strict" should "rethrow the failure unchanged" in { the same exception instance }
"SeedAttempts.tolerant" should "record a gap with the states, the layer, the code and the last exchange" in {
  // the work sends one request through an ExchangeLog over ScriptedBackend answering badvalue, then throws the ApiError
  attempts.gaps shouldBe Vector(SeedGap(Vector(Catalogue.TextHidden), "text hidden", Layer.Write, Some("badvalue"), …, Some(exchange)))
}
"Layer.of" should "name the session for a failed login and for a token fetch's decode failure" in { … }
it should "name the pipeline for an answer that is not JSON and for HTTP 500" in { … }
it should "name the write for a typed write's ModuleError" in { RevisionDeleteError.Other(ApiError("badvalue", …)) → Layer.Write }
it should "name the seeding for its own timeout" in { IllegalStateException → Layer.Seeding }
```

- [ ] **Step 2: Run** `sbt "core/testOnly *SeedAttemptsSpec"` — FAIL.

- [ ] **Step 3: Implement**, then `sbt "core/testOnly *oracle.*"` offline — PASS (the existing
  oracle specs unchanged).

- [ ] **Step 4: Prove the strict oracle unchanged on 1.43:** `scripts/mediawiki-container.sh up`,
  `eval "$(scripts/mediawiki-container.sh env)"`, `sbt "core/testOnly *oracle.*"` — PASS, and
  `target/response-oracle/summary.md` shows `## Failing findings (0)` and the same counts of
  accepted findings, refusals and rows per state as a run on `main` (run it there first and keep
  the counts); then `down`.

- [ ] **Step 5: Commit** `oracle: a seeding that can skip a state and name the layer that failed`.

Estimate: 3.5 h.

## Task 10: the oracle's reporting mode

**Files (package `ua.org.wikimedia.mediawiki4s.oracle.scan`):**
- Create: `ScanOracle.scala` (main), `ResponseJson.scala`
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Report.scala`
  (`describe` becomes `private[oracle]`; `write` accepts a folder named `response-oracle` anywhere)
- Modify: `scripts/version-scan.sh` (`response`)
- Test: `ResponseJsonSpec.scala`

**Interfaces:**
- Consumes: Task 9, `OracleRun.judge/stale/staleRefusals/rowsPerState/stateGaps/verdict`,
  `Report.write`, `Observer`, `OracleModules.all`, `OracleTable.entries`, `OracleRefusals.entries`,
  `ScanTarget`, `ScanJson`, `Evidence`.
- Produces:

```scala
final case class Blocked(layer: Layer, step: String, code: Option[String], detail: String, exchange: Option[Exchange])
enum ModuleOutcome:
  case Observed(run: ModuleRun)
  case NotObserved(path: String, layer: Layer, reason: String, exchange: Option[Exchange])
object ResponseJson:
  def apply(version: String, mediawiki: String, blocked: Option[Blocked], gaps: Vector[SeedGap],
      modules: Vector[ModuleOutcome], stale: Vector[Finding], stateGaps: Vector[String],
      runPrefix: Option[String]): ujson.Obj
  def placeholder(text: String, runPrefix: Option[String]): String   // "Oracle {run}/" for the run's prefix
  def legacyForm(body: ujson.Value): Boolean   // a key "*" at any depth, top-level warnings as an object, or a top-level error object
object ScanOracle:
  def main(args: Array[String]): Unit
```

- `ScanOracle` needs `MEDIAWIKI4S_SCAN_VERSION` (refuses to run without it: the variable selects
  the mode) and the container's `env`. It checks the generator, then: the readers' logins and the
  seeding's logins through `ExchangeLog` backends (a failure there is `Blocked` at its `Layer.of`,
  and the run writes `response.json` with `blocked` and no modules); the tolerant seeding; per
  module, `module.units(seeded)` and `observer.observe` inside `Try` (a failure is `NotObserved`
  with its layer); `OracleRun.judge` against the unchanged tables; `Report.write` into
  `{version}/response-oracle/`; `response.json`. It exits 0 whatever it found; only a failure of
  the tool itself (no variable, a wrong version, an unwritable folder) exits 1.
- `response.json`:

```
{"version","mediawiki",
 "blocked": null | {"layer","step","code","detail","exchange"},
 "gaps": [{"states":[…],"step","layer","code","detail","exchange"}],          sorted by step
 "modules": [{"path","observed":true|false,"layer"?, "reason"?, "exchange"?,
              "findings":[{"kind","label","path","state","reader","detail","legacyForm"}],
              "refusals":[{"reader","shape","code","expected"}]}],             sorted by path, then kind, label, path
 "stale": [{"kind":"Stale"|"StaleRefusal","module","entry","state"}],         state: an entry's state name, else null
 "stateGaps": [ … ]}
```

  `layer` is written lower case; `exchange` is `{"method","params":[[n,v]…],"status","body"}`
  through `Evidence`; every string that may hold a title goes through `placeholder`; `detail` of a
  finding is `Report.describe(finding)`; `legacyForm` is true for a `DecodeFailed` when any answer
  of its module has `legacyForm`.
- `scripts/version-scan.sh response [{version}…]` (the seven when none given): per version a fresh
  `--scan up --version {v}`, the findings and image files as in Task 8, then in a subshell `eval
  "$(scripts/mediawiki-container.sh --scan env)"` and `MEDIAWIKI4S_SCAN_VERSION={v} sbt
  "core/Test/runMain ua.org.wikimedia.mediawiki4s.oracle.scan.ScanOracle"`, then `--scan down`.

- [ ] **Step 1: Write the failing tests** (`ResponseJsonSpec`, offline, over hand-made
  `ModuleRun`s and gaps):

```scala
"ResponseJson" should "write the run's prefix as a placeholder" in {
  ResponseJson.placeholder("Oracle 20261218101500-ab12/Ordinary", Some("Oracle 20261218101500-ab12/")) shouldBe "Oracle {run}/Ordinary"
}
it should "write a blocked run with no modules" in { … "blocked":{"layer":"session",…}, "modules":[] }
it should "mark a decode failure on an older-form answer" in { legacyForm → true }
it should "keep the state of a stale entry that names one" in { PresenceNotSeeded(…, state = "text hidden") → "state":"text hidden" }
it should "redact a token in an exchange's body" in { … "<redacted>" … }
it should "give the same text for the same input" in { ScanJson.render twice equal }
```

- [ ] **Step 2: Run** `sbt "core/testOnly *ResponseJsonSpec"` — FAIL.

- [ ] **Step 3: Implement.**

- [ ] **Step 4: Run** the offline specs — PASS; then on containers:
  `scripts/version-scan.sh response 1.43 1.27`. Expected: on 1.43, `response.json` has no
  `blocked`, no `gaps`, no module with a finding but those the strict run accepts (its
  `response-oracle/summary.md` shows `## Failing findings (0)`); on 1.27, either a run with
  findings or a `blocked` naming its layer, its step and its exchange, and `--scan down` ran.

- [ ] **Step 5: Commit** `oracle: a reporting mode that writes a version's findings as data`.

Estimate: 3.5 h, plus about 15 min of runs.

## Task 11: the rule table and the report

**Files:**
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ScanTiers.scala`
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ScanReport.scala`
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Main.scala` (`scan-report`)
- Modify: `scripts/version-scan.sh` (`report`, `all`)
- Create: `docs/version-scan/census.md` (the design's census of 18 December 2026, as a section text)
- Modify: `CLAUDE.md`, `CONTRIBUTING.md` (a section "The version scan"), `.gitignore` if needed
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/ScanTiersSpec.scala`, `ScanReportSpec.scala`

**Interfaces:**
- Consumes: the files of "What the parts exchange".
- Produces:

```scala
enum Tier:
  case Works, Binding, Request, Pipeline, Session   // shown: works, binding, request, pipeline or session
final case class Rating(tier: Option[Tier], kind: String, module: Option[String], detail: String)  // None: undetermined
final case class Rule(layer: String, kind: String, condition: String, tier: String)
object ScanTiers:
  val Rules: Vector[Rule]                          // the table below, printed into the report
  val TargetMissing: Set[String]                   // nosuchrevid, missingtitle, nosuchpageid, nosuchuser
  val ValidationCodes: Set[String]                 // badvalue, paramempty, missingparam, invalidparammix, toomanyvalues,
                                                   // unknown_action, nosuchmodule, badinteger, badtimestamp, unrecognizedparams
  val ValidationPrefixes: Vector[String]           // "unknown_" (before 1.35 an unknown value is unknown_{param})
  def request(diff: ujson.Value, probe: ujson.Value): Vector[Rating]
  def response(response: ujson.Value, setup: Vector[(String, String)]): Vector[Rating]
  def binding(ratings: Vector[Rating]): String     // "works", or the highest determined tier, with " (+{n} undetermined)"
object ScanReport:
  def render(date: LocalDate, evidence: Vector[VersionEvidence], census: String): String
  def write(root: Path, date: LocalDate): Path     // docs/version-scan/{date}-report.md and docs/version-scan/{date}/{v}/
final case class VersionEvidence(version: String, image: Option[String], setup: Vector[(String, String)],
    upFailed: Boolean, diff: Option[ujson.Value], probe: Option[ujson.Value], response: Option[ujson.Value])
```

**The rule table** (`ScanTiers.Rules`; `Rating.tier` None is "undetermined", always with its
evidence):

| Layer | Finding kind | Condition | Tier |
|---|---|---|---|
| request | `module-missing`, `parameter-missing`, `value-missing`, `parameter-changed`, `flag-changed` | — | request |
| request | `write-parameter-missing` | judged from the diff alone | request |
| request | `token-changed` | — | session |
| request | `fixed-missing` (`format`, `formatversion`, `errorformat`) | — | pipeline |
| request | `session-param-missing` (`assert`, `assertuser`) | — | session |
| request | probe `accepted` | — | works |
| request | probe `warned` | warning codes | request |
| request | probe `warned` | older-form warnings (the pipeline does not read them) | pipeline |
| request | probe `refused` | a code of `TargetMissing` | works |
| request | probe `refused` | a validation code, or the diff marks a parameter or value of that module | request |
| request | probe `refused` | any other code | undetermined |
| request | probe `unreadable` | — | pipeline |
| request | crawl failure, unreadable module file | for a module a binding selects | undetermined |
| request | change of a module or parameter the library does not send | — | none (listed only) |
| response | `blocked` | layer session / pipeline | every binding of the version: "blocked at the session layer" / "at the pipeline layer"; the version's session / pipeline tier |
| response | seed gap, layer write | a validation code | request, for the write binding |
| response | seed gap | any other layer or code (a setup finding quoted as evidence when one exists) | undetermined |
| response | module `NotObserved` | — | undetermined |
| response | `PlainOmitted`, `GateMismatch` | — | binding |
| response | `DecodeFailed` | `legacyForm` | undetermined |
| response | `DecodeFailed` | otherwise | binding |
| response | `NeverSent`, `OptionNeverAbsent` | the version has no seed gap | binding |
| response | `NeverSent`, `OptionNeverAbsent`, `NoSample` | the version has a seed gap | undetermined |
| response | `NoSample` | no seed gap | undetermined |
| response | `Unread` | — | works (a key the version adds that no field reads; listed) |
| response | `Refused` (unexpected) | a validation code | request |
| response | `Refused` (unexpected) | any other code | undetermined |
| response | `Stale`, `StaleRefusal` | no seed gap | listed as "does not hold on {version}" (no binding tier) |
| response | `Stale`, `StaleRefusal` | the version has a seed gap | listed as undetermined |
| setup | `setup-findings.tsv` lines | — | listed; quoted as evidence of a gap they explain |
| setup | `up-failed.txt` | — | every binding of the version undetermined, "not installed" |

A binding's tier for a version is the highest determined tier of its ratings in the order works <
binding < request < pipeline or session, followed by the number of undetermined ones; "works" means
no rating above works and none undetermined.

**The report** (`docs/version-scan/{date}-report.md`), sections in order: the versions scanned
(per version the reported MediaWiki version, the image, for 1.48 the core and vendor commits);
"Context: the census" (`census.md` verbatim); "Summary by range" (for 1.39+, 1.35+, 1.31+ and
1.27+, each to 1.48: the distinct changes per tier, deduplicated by kind, module, parameter and
value, and the bindings at each tier, saying which evidence covers which versions: the request
layer every minor, the response layer the seven); "Request layer" (a matrix of the typed bindings,
reads and writes, by the 22 versions, cells `ok`, `B`, `R`, `PS`, `?` with the count of
undetermined, `-` not run), then the version-level pipeline and session rows; "Response layer"
(the same matrix over the seven, plus `blocked-S` and `blocked-P`); per version, the details: setup
findings, library marks, probe results other than accepted, response findings with their tier and
evidence, gaps, table entries that do not hold; "Rules" (`ScanTiers.Rules` as a table);
"Conclusions" (the heading alone). No timing and no run id appears; every list is sorted.
`scan-report` also copies, per version, `setup-findings.tsv`, `request-diff.json`,
`request-probe.json` and `response.json` (those present) to `docs/version-scan/{date}/{v}/`, and
never `paraminfo/` or `response-oracle/`.

- [ ] **Step 1: Write the failing tests:**

```scala
"ScanTiers.request" should "rate a refusal for a missing target as works" in { … Some(Tier.Works) }
it should "rate older-form warnings as a pipeline change" in { … Some(Tier.Pipeline) }
it should "rate a refusal the diff cannot explain as undetermined" in { … None }
it should "rate assertuser missing as a session change" in { … Some(Tier.Session) }
"ScanTiers.response" should "rate every binding blocked at the session layer when the run was blocked" in { … }
it should "rate a missing key as undetermined when the seeding had gaps" in {
  // NeverSent with one gap → None; the same without gaps → Some(Tier.Binding)
}
it should "rate a decode failure on an older-form answer as undetermined" in { … }
it should "rate a stale entry whose state was not seeded as undetermined" in { … }
"ScanTiers.binding" should "give the highest determined tier with the undetermined count" in {
  ScanTiers.binding(Vector(rating(Some(Tier.Binding)), rating(None))) shouldBe "binding (+1 undetermined)"
}
"ScanReport" should "render the sections in order with an empty Conclusions" in { … }
it should "render the same text for the same evidence, whatever the order the files were read" in { … }
it should "copy the layers' JSON and never paraminfo or response-oracle" in { … }
it should "include the census verbatim" in { … }
```

- [ ] **Step 2: Run** `sbt "codegen/testOnly *ScanTiersSpec *ScanReportSpec"` — FAIL.

- [ ] **Step 3: Implement**; `scripts/version-scan.sh report [{date}]` runs `sbt "codegen/run
  scan-report {date}"` (today by default); `scripts/version-scan.sh all` runs `request`, then
  `response`, then `report`.

- [ ] **Step 4: Document:** CLAUDE.md, under "Build & Development Commands", a block with
  `scripts/version-scan.sh image|request|response|report|all [{version}…]`, the scan project and
  port, `target/version-scan/` and `docs/version-scan/`; under "Testing", one line on the trace
  specs and the scan's offline specs. CONTRIBUTING.md, a section "The version scan": the commands,
  the time a full run takes (below), that Docker must be on and the developer's container may run
  beside it, that the census is refreshed by hand (one read-only request per site with the
  project's User-Agent) and that the Conclusions are a person's.

- [ ] **Step 5: Run** `sbt codegen/test`, `sbt test`, `sbt scalafmtCheckAll scalafmtSbtCheck`,
  `sbt "scalafixAll --check"` — PASS. Then `scripts/version-scan.sh report` over the 1.43 and 1.27
  outputs of Tasks 8 and 10 and read the report: 1.43 is `ok` in every cell; 1.27's cells carry
  their tiers or `?` with evidence. Do not commit this report.

- [ ] **Step 6: Commit** `scan: rate the findings by a fixed table and write the dated report`.

Estimate: 5 h.

## Task 12: the first full run (the second pull request)

**Files:**
- Create: `docs/version-scan/{date}-report.md`, `docs/version-scan/{date}/{version}/…`
- Modify (only if the run shows a wrong table entry): `docker/mediawiki/setup.sh` and its tests

- [ ] **Step 1: Branch** from `main` after the tool's pull request has landed:
  `git switch -c version-scan-report origin/main`.

- [ ] **Step 2: Start Docker** if it is off and note whether this step started it; note the
  containers already running (`docker ps --format '{{.Names}}'`), which must be the same at the end.

- [ ] **Step 3: Run** `scripts/version-scan.sh all` (about 2 h; 2.5 h the first time, with 21
  image pulls of about 250 MB each and the 1.48 build). A version whose install fails is recorded
  (`up-failed.txt`) and the run goes on.

- [ ] **Step 4: Read the outputs.** 1.43 must be `ok` everywhere (the control); otherwise the tool
  is wrong: stop and fix it in a pull request of its own before going on. For each `up-failed.txt`
  and each setup finding, decide whether setup.sh's table is wrong (fix it, with its trace test,
  in a separate pull request against `main`, then run that version again) or the version cannot do
  it (it stays a finding).

- [ ] **Step 5: Run it a second time** on 1.27, 1.43 and 1.48 (`request` and `response`) and
  regenerate the report: the report must be identical (`git diff --no-index` of the two renders).
  Record the outcome in the pull request's description.

- [ ] **Step 6: Commit** the report and its JSON, after `python3 scripts/check-private-strings.py`
  passes and a read of the JSON for anything but `Example…` names and the container's texts:
  `scan: the first version scan of MediaWiki 1.27 to 1.48`. Open the pull request; its description
  names what the reader should look at (the summary by range, the blocked versions).

- [ ] **Step 7: Clean up:** `scripts/mediawiki-container.sh --scan down` (already done by the
  script; check `docker compose -p mediawiki4s-version-scan ps -a` is empty); the containers of
  Step 2 still run; shut the engine down only if this task started it and `docker ps -q` is empty.

Estimate: 2.5 h of wall time for the runs, and 2 to 6 h for setup fixes on the old versions (the
largest uncertainty of the plan).

---

## Pull requests

1. **The tool** (Tasks 1 to 11, on `version-scan`, with this plan and the design): usable after
   Task 8 for the request layer alone, after Task 10 for both layers, after Task 11 with the
   report. The commits are in the order of the tasks.
2. **The first report** (Task 12, a branch of its own after the first has landed): the report, its
   JSON and nothing else; a setup fix the run needs goes in a small pull request against `main`
   first.

## Estimates

| Task | Build |
|---|---|
| 1 trace mode | 1.5 h |
| 2 setup.sh versions | 3 h |
| 3 `--scan`, `--version` | 2.5 h |
| 4 1.48 image | 1.5 h |
| 5 tolerant crawl | 3 h |
| 6 export and probe | 4 h |
| 7 diff | 3.5 h |
| 8 request command | 2 h |
| 9 seeding gaps | 3.5 h |
| 10 reporting mode | 3.5 h |
| 11 rules and report | 5 h |
| 12 first run | 2.5 h wall + 2–6 h fixes |
| **Total** | **about 33 h of building, then 4.5 to 8.5 h for the first report** |

**A full scan's wall time:** the request layer, 22 versions × about 3.5 min (start and setup 1.5 to
3 min, one sbt run of crawl, diff and probe about 1 min) ≈ 75 to 80 min; the response layer, 7
versions × about 6 min (setup 2 to 3 min, sbt start, seeding and the oracle 2 to 3 min) ≈ 40 min;
the report under 1 min. **About 2 h**, and 2.5 h on a machine without the images (21 pulls of
about 250 MB, 5.5 GB in all, and the 1.48 build of 10 to 20 min).
