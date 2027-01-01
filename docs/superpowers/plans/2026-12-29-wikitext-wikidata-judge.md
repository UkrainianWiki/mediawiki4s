# Wikidata, step 1: the judge and what readers see

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a local MediaWiki with Wikibase that expands and shows a page with given items, and from it, on 200 real articles, how much of what they take from Wikidata a reader sees, by type of value.

**Architecture:** a new mode `wikidata` of `scripts/wikitext-truth.sh` saves the items of its input in a throw-away wiki that is repository and client at once, then answers as the mode `html` does. A throw-away experiment outside the
repository fetches the items of the 200 articles and compares pages with all items, with none, and with one type of value taken away. Nothing of our renderer changes.

**Tech Stack:** Bash, PHP 8.3 in `mediawiki:1.47`, Wikibase REL1_47, Composer 2 in its image, Python 3 for the experiment.

**Spec:** [the design](../specs/2026-12-29-wikitext-wikidata-design.md), step 1.

## Global Constraints

- **Pinned:** Wikibase at commit `551f71f…` of `REL1_47` (its full hash and the SHA-256 of the archive in the script); its libraries by a committed `composer.lock`, installed with `--no-dev --no-scripts --no-plugins`.
- **No network** for the wiki itself (`--network none`). Only the two downloads before it use one.
- **Nothing of a real page or item in the repository:** items name people. Cases in the repository are made up. The items, pages and answers of the 200 articles stay in `~/.cache/mediawiki4s/perf/2026-12-29-wikidata-use/`.
- **Requests to Wikidata:** one at a time, at most 50 items each, a second apart, the User-Agent naming the project's page only. About 32 requests in all.
- **Wikimedia's settings:** 500 items a page, `mul` as a language of labels, no access in the reader's language.
- **Modes that are there keep their answers:** `save-expansions` and `html` write byte for byte what they wrote before.

## Review Focus

1. **A page whose item is not in the input:** answered as a page without an item, not with an error.
2. **An item that names one that is not in the input:** its label is its number, as on a wiki where it is missing. The experiment counts such pages, since they would look like gaps of Wikidata.
3. **A redirect among items** (`Q5` leads to `Q6`): saved as a redirect, or the pages that ask for the old number show nothing.
4. **A value of a type that this wiki lacks** (a lexeme, a table, a map shape): the item is saved without that statement, and the mode tells how many it left out.
5. **An interrupted run** leaves no container and no half-written output.

---

### Task 1: Wikibase and its libraries, pinned

**Files:**
- Modify: `scripts/extension-source.sh` (a name `wikibase`)
- Create: `docker/wikitext/wikibase/composer.lock`, `scripts/wikibase-source.sh`

**Interfaces:**
- Produces: `scripts/wikibase-source.sh` prints a folder with Wikibase and its `vendor/`, kept in the cache under the commit and the SHA-256 of the lock file; exit status 0, 1 a failure (nothing kept), 2 a usage error, as `extension-source.sh`.

- [ ] **Step 1:** Add `wikibase` to `extension-source.sh` with `REPOSITORY=mediawiki-extensions-Wikibase`, the full commit and the archive's SHA-256. Run it twice; expected: the same folder, the second time without a download.
- [ ] **Step 2:** Copy the `composer.lock` that Composer 2 makes for that commit to `docker/wikitext/wikibase/`. Read it for names and addresses of people: its `authors` entries have them, and the build does not need them, so remove
  every `authors`, `support` and `funding` key with `python3`. Expected: `composer install` still succeeds and `grep -c '@.*\.' composer.lock` finds no address.
- [ ] **Step 3:** Write `wikibase-source.sh`: copy the source to a working folder beside its place, `docker run --rm -u {the caller} composer:2 install --no-dev --no-scripts --no-plugins --ignore-platform-reqs` there, then rename it to
  its place. Expected: a folder with `vendor/autoload.php`; a run killed in the middle leaves nothing under the final name.
- [ ] **Step 4:** `bash -n` on both (`shellcheck` too where it is installed); commit.

### Task 2: The mode `wikidata`

**Files:**
- Modify: `scripts/wikitext-truth.sh`, `docker/wikitext/Truth.php`
- Create: `docker/wikitext/Items.php` (saves entities), `docker/wikitext/wikidata-cases.jsonl`

**Interfaces:**
- Consumes: `scripts/wikibase-source.sh`.
- Produces: `scripts/wikitext-truth.sh wikidata {in.jsonl} {out.jsonl} [en]`. The first line of the input is `{"entities": [ … ]}`, each as `wbgetentities` writes it (`formatversion=2`), a redirect as `{"id":"Q5","redirect":"Q6"}`. The other
  lines are those of the mode `html`. Each comes back with `html` and with `usage`, the sorted list of `{item}#{aspect}` that the page took. The wiki's line has `"leftOut": {type: number of statements}`. A page belongs to the item whose
  sitelink `ukwiki` (`enwiki` with `en`) is its title.

- [ ] **Step 1: The cases first.** Write `wikidata-cases.jsonl` with made-up entities: properties `P1` to `P9`, one of each common type (item, text, text in a language, file, external identifier, quantity, time, address, coordinates) and
  `P10` of a type left out (`tabular-data`); `Q1` with a value of each and the sitelink of `Zz item`; `Q2` with the Ukrainian label `Київ`; `Q3` with an English label only; `Q5` a redirect to `Q2`; `Q1` also names `Q99`, which is not there.
  Pages, each with the answer that it must give:

  | id | text | shows |
  | --- | --- | --- |
  | `label` | `{{#invoke:T\|label\|Q2}}` | `Київ` |
  | `fallback` | `{{#invoke:T\|label\|Q3}}` | the English label |
  | `redirect` | `{{#invoke:T\|label\|Q5}}` | `Київ` |
  | `date` | `{{#property:P7\|from=Q1}}` | `24 серпня 1991` |
  | `quantity` | `{{#property:P6\|from=Q1}}` | `2 952 301` |
  | `own` (title `Zz item`) | `{{#property:P2}}` | the text of `Q1` |
  | `none` (title `Zz other`) | `a{{#property:P2}}b` | `ab` |
  | `absent` | `{{#property:P1\|from=Q1}}` | `Київ, Q99` |
  | `rich` | `{{#statements:P1\|from=Q1}}` | as `absent`, in `<span>` elements |

- [ ] **Step 2:** Run the mode on them. Expected: a usage error, exit status 2, since there is no such mode.
- [ ] **Step 3:** Write `Items.php`, a maintenance script that reads the first line and saves, in this order: properties, items (their statements of types left out taken away and counted), redirects. It uses Wikibase's own deserialiser and
  `EntityStore::saveEntity` with `EDIT_NEW`. Then the settings (`with_wikidata`, after `with_functions`): repository and client in one wiki, `siteGlobalID` `ukwiki` or `enwiki`, `entityAccessLimit` 500, `enableMulLanguageCode`; the site in the
  table `sites`; `update` with `--skip-external-dependencies`.
- [ ] **Step 4:** Add the mode to `Truth.php` beside `html`, with `usage` from the `ParserOutputUsageAccumulator` of the page.
- [ ] **Step 5:** Run the cases. Expected: each page shows what the table says, and `"leftOut": {"tabular-data": 1}`. A difference from the table is looked up in Wikibase's code before the table is changed.
- [ ] **Step 6:** Show that nothing else changed: `html` and `save-expansions` before and after, `cmp`. Commit.

### Task 3: The items of the 200 articles

**Files:** in `~/.cache/mediawiki4s/perf/2026-12-29-wikidata-use/`: `items.py`, `README.md`. Nothing in the repository.

**Interfaces:**
- Consumes: `rows200.txt` (the articles' rows of `wbc_entity_usage`) and `ids200.json`.
- Produces: `items.jsonl` (one entity a line, with the time it was fetched) and `in-all.jsonl`, the input of the mode `wikidata`: the entities, then the 200 articles with the pages they call.

- [ ] **Step 1:** Fetch the 1,023 items used beyond their labels whole, the 535 used by their labels with `props=labels|info`, then every property and unit that they name and that was not fetched. Answers are kept; a second run asks nothing.
- [ ] **Step 2:** Make `in-all.jsonl`, `in-none.jsonl` (the properties alone, since a page shows an error for one that is not there) and one `in-without-{type}.jsonl` for each of the nine types.
- [ ] **Step 3:** Count the items named by a value but not fetched. Fetch their labels, once more only: what these name in turn is not followed.

### Task 4: What a reader sees

**Files:** `compare.py` in the same folder; create `docs/research/2026-12-29-wikitext-wikidata.md`.

- [ ] **Step 1:** Run the mode on `in-all.jsonl` and `in-none.jsonl`, four processes. Expected: 200 answers each, none failed.
- [ ] **Step 2: Is the judge right?** Compare `usage` of `in-all` with the articles' rows of the live table. Expected: the same items for nearly all. The dump of the pages and the table are of one day but the items are newer, so differences are
  explained by hand for ten pages. More than one page in ten that lacks items the live wiki has means that the set-up is wrong: stop and find out.
- [ ] **Step 3:** `compare.py` counts the pages whose visible text differs between *all* and *none* (`shown.py` of `parser-features`), those that differ only in links, pictures or attributes, and those that are the same; and of each kind of
  difference how many words.
- [ ] **Step 4:** The same between *all* and each `without-{type}`. This gives, by type, the pages that would lose something.
- [ ] **Step 5:** Render the 200 pages by our renderer as it is and count where it stops for want of `mw.wikibase` and where it goes on in silence.
- [ ] **Step 6:** Write the note: the numbers, how they were made, versions and dates, no title or name; and **what follows for the order of steps 2 and 3**. The rule: a type whose loss shows on less than 1% of the pages is moved to the end of step 3.
- [ ] **Step 7:** Put the numbers in the design's "Why" and "Steps"; commit.

### Task 5: The pull request

- [ ] **Step 1:** `CONTRIBUTING.md`: the mode and the two scripts, beside the other modes; how to take another commit of Wikibase.
- [ ] **Step 2:** `python3 scripts/check-private-strings.py --range origin/main..HEAD`; the checks of the changed files; one review of the whole branch by a fresh reviewer, with the section "Review Focus" above.
- [ ] **Step 3:** Open the pull request with the design, this plan, the mode and the note. It is merged only when the owner approves it.
- [ ] **Step 4:** Write the plan of step 2 from the results.
