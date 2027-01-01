# Resume Tokens That Name Their Wiki Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A continuation that a `Wiki`'s pager hands out names its wiki, and a `Wiki` of another wiki refuses it before it sends a request.

**Architecture:** One wrapper, `Wiki.ownPager`, stands between a pager's step and its caller: it checks and removes the reserved key on the way in, and adds it on the way out. Both `wiki.pager` forms and `QueryRun`'s three pagers are built with it instead of with `Pager.fromStep`. `mwx` leaves the key out of its own token, whose digest names the wiki.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, sttp client4 (`Uri`), scalatest FlatSpec.

**Spec:** `docs/superpowers/specs/2027-01-01-resume-token-wiki-design.md`

## Global Constraints

- The reserved key is `mediawiki4s-wiki`, its value the wiki's canonical API address. It is never sent.
- Canonical: scheme and host in lower case, without a default port (443 for https, 80 for http), a fragment or user info.
- Another wiki's token fails inside `F` with `IllegalArgumentException`, before any request; the message names the key and both addresses.
- A continuation without the key is taken as today.
- `ApiResponse.continuation` stays the server's object, without the key.
- `mwx`'s tokens do not change, byte for byte.
- One pull request; nothing generated changes. It is merged only when the owner approves it.
- Warnings are fatal; scalafix and scalafmt must pass. Use `SBT_OPTS=-Xmx5g`. Fixtures use `example.org`.

## Review Focus

- **A token without the key whose server answer does not advance** still fails with `DecodeError` on its first step: the key added on the way out must not make the two look different. Test in Task 1.
- **An endpoint with a user name and password in it:** neither is in the token or in the error's message. Test in Task 1.
- **On `Future`,** a foreign token gives a failed future, never a throw from `step`. Test in Task 1.
- **A pager mapped from another** (`wiki.pages.texts`, `Pager.map`) gives a token that its like resumes, and refuses a foreign one. Test in Task 1.
- **A token both foreign and malformed** (a bad `mediawiki4s-batch`) is reported as another wiki's, the cause a person can act on. Test in Task 1.

---

### Task 1: every pager of a `Wiki` names and checks its wiki

**Files:**
- Create: `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/api/WikiMark.scala`
- Modify: `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/Wiki.scala` (`ownPager`; both `pager` forms)
- Modify: `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/QueryRun.scala` (`batches`, `collect`, `fragments`; `ChunkKey`'s scaladoc)
- Modify: `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/api/Pager.scala`, `api/ApiResponse.scala` (scaladoc of `Pager`, `step` and `Continuation`)
- Modify: `api/core/CLAUDE.md` (the items "Pager" and "Query engine"), `api/core/DECISIONS.md` (the known gap)
- Test: create `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/api/WikiMarkSpec.scala` and `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/ForeignTokenSpec.scala`; modify `query/QueryRunSpec.scala`, `query/QueryResumeSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  private[mediawiki4s] object WikiMark:
    val Key: String // "mediawiki4s-wiki"
    def canonical(endpoint: Uri): Uri
    def without(continuation: Continuation): Continuation // the same, less Key

  private[mediawiki4s] final class WikiMark(endpoint: Uri):
    def marked(continuation: Continuation): Continuation
    /** Without the key; empty when nothing else is in it, so that a server's empty `continue` still
      * fails as one that does not advance. */
    def opened(continuation: Continuation): Either[IllegalArgumentException, Continuation]

  // Wiki
  private[mediawiki4s] def ownPager[A](step: Option[Continuation] => F[Batch[A]]): Pager[F, A]
  ```

- [x] **Step 1: Write the failing `WikiMarkSpec`**

```scala
"canonical" should "give the spellings of one address as one" in {
  val one = uri"https://example.org/w/api.php"
  for other <- Seq(
      uri"HTTPS://Example.ORG/w/api.php",
      uri"https://example.org:443/w/api.php",
      uri"https://example.org/w/api.php#x",
      uri"https://ExampleUser:Zq9@example.org/w/api.php"
    )
  do WikiMark.canonical(other) shouldBe one
}
it should "keep other addresses apart" in {
  // http, port 8443, /api.php and de.example.org: four different results, none of them `one`
}
"opened" should "take its own mark off" in {
  mark.opened(mark.marked(c)) shouldBe Right(c) // c: continue and apcontinue
}
it should "take a continuation without a mark as it is" in { mark.opened(c) shouldBe Right(c) }
it should "refuse another wiki's, naming the key and both addresses" in {
  // the message includes "mediawiki4s-wiki", "https://example.org/w/api.php" and "https://de.example.org/w/api.php"
}
it should "show no user name or password of an endpoint" in {
  // marked by a WikiMark of https://ExampleUser:Zq9@example.org/w/api.php: neither params nor the refusal's message has ExampleUser or Zq9
}
```

- [x] **Step 2: Write the failing `ForeignTokenSpec`**, with `ScriptedBackend` and two configs, `TestWiki.config` and its copy with the endpoint `https://de.example.org/w/api.php`. Each pager takes one step that leaves a `next`:

```scala
// pagers: wiki.query…batches, .pages, .fragments (51 titles); wiki.pager(AllPages()); wiki.pager(ApiRequest(…list=allpages…)); wiki.pages.texts(51 titles); wiki.pager(AllPages()).map(identity)
"A token" should "name its wiki, from every pager" in {
  next.params(WikiMark.Key) shouldBe "https://example.org/w/api.php"
}
it should "resume on another Wiki of the same address, also spelled another way" in { /* https://EXAMPLE.org:443/w/api.php */ }
it should "be refused by another wiki, which is sent nothing" in {
  intercept[IllegalArgumentException](…).getMessage should include(WikiMark.Key)
  backend.sent shouldBe empty
}
it should "be refused inside F" in {
  // Future: `step` returns, and the future fails with IllegalArgumentException
}
it should "be refused as another wiki's also when its position is malformed" in { // mediawiki4s-batch=x
  …getMessage should include("de.example.org")
}
it should "never send its key" in { backend.sent.foreach(_.params.keySet should not contain WikiMark.Key) }
"A continuation without the key" should "resume" in { /* Continuation(Map("apcontinue" -> "B", "continue" -> "-||")) is sent as given */ }
it should "fail with DecodeError when the answer does not advance" in {
  // the server answers with the same continue object: DecodeError, one request sent
}
"An answer's continuation" should "stay the server's, without the key" in {
  // the ApiResponse item of wiki.pager(ApiRequest): continuation.get.params has the server's keys only
}
```

- [x] **Step 3: Run them to see them fail**

Run: `sbt "core/testOnly *WikiMarkSpec *ForeignTokenSpec"`
Expected: does not compile, `WikiMark` not found.

- [x] **Step 4: Implement `WikiMark`.** `canonical` and its `DefaultPorts` are `ResumeToken`'s, copied here; Task 2 removes them there.

- [x] **Step 5: Implement `Wiki.ownPager` and use it**

`ownPager` runs `opened`, then a step of an inner `Pager.fromStep(monad, runtime)(step)` with what is left, then marks `next`. The inner pager compares two unmarked continuations, which is what keeps the check of one that does not advance right for a token without the key. A `Left` goes through `monad.error`. Both `Wiki.pager` forms, and `batches`, `collect` and `fragments` of `QueryRun`, call it in place of `Pager.fromStep`. `PageOps.mapped` stays on `Pager.fromStep`: its source has marked the token.

- [x] **Step 6: Bring the existing specs to the new contract.** In `QueryRunSpec` and `QueryResumeSpec` each exact comparison of a handed-out `next` or `saved` gains `WikiMark.Key -> "https://example.org/w/api.php"`. Continuations written by hand as input stay as they are. `QueryRunSpec`'s "resume a page-id set from its offset, on another wiki" means another `Wiki` of the same address: rename it "on another Wiki of the same address".

- [x] **Step 7: Run core's tests and those of what stands on it**

Run: `sbt core/test apidocs/test cache/test wikimedia/test wikibase/test wikisource/test cats/test zio/test pekko/test ox/test` (take the project names from `sbt projects`)
Expected: PASS. `cli`'s specs may fail until Task 2.

- [x] **Step 8: Write the documents**

- `Continuation`'s and `Pager`'s scaladoc: one that a `Wiki`'s pager hands out holds the address of its wiki, resumes on any `Wiki` of that address and is refused by another; the server's own object, without the key, is taken unchecked.
- `api/core/CLAUDE.md`: in "Query engine", "also on another `Wiki`" becomes "also on another `Wiki` of the same address"; in "Pager", the key, that it is never sent, and that a new pager of a `Wiki` is made by `ownPager`.
- `api/core/DECISIONS.md`, known gaps: "A continuation names its wiki by its API address: one wiki under two (`http` and `https`, a mobile host) counts as two, and its token is refused. One without the key `mediawiki4s-wiki`, the server's own `continue` object, is not checked."

- [x] **Step 9: Commit**

```bash
git add api/core && git commit -m "feat(core): a continuation names its wiki, and another wiki refuses it"
```

### Task 2: `mwx`'s token stays as it is

**Files:**
- Modify: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/ResumeToken.scala` (`Read.at` without the key; `canonical` and `DefaultPorts` removed, `WikiMark.canonical` used)
- Test: `api/cli/src/test/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/ResumeTokenSpec.scala`, `RunSpec.scala`

**Interfaces:**
- Consumes: `WikiMark.Key`, `WikiMark.canonical(endpoint: Uri): Uri`, `WikiMark.without(continuation)`.

- [x] **Step 1: Pin today's token.** Before changing `ResumeToken.scala`, print `readOf(allPages).at(continuation, 1).encode` of `ResumeTokenSpec`'s read and write it as a literal in a new test, "be the token printed before continuations named their wiki". It passes now and must pass at the end.

- [x] **Step 2: Write the failing tests**

```scala
// ResumeTokenSpec
it should "leave out the key that names the wiki" in {
  val marked = WikiMark(endpoint).marked(continuation)
  readOf(allPages).at(Some(marked), 1) shouldBe readOf(allPages).at(Some(continuation), 1)
}
// RunSpec: a read cut at its first answer prints a token without "mediawiki4s-wiki", and --resume with it asks the next request
```

- [x] **Step 3: Run them to see them fail**

Run: `sbt "cli/testOnly *ResumeTokenSpec *RunSpec"`
Expected: FAIL, the token holds `mediawiki4s-wiki`.

- [x] **Step 4: Implement:** `Read.at` takes its keys from `WikiMark.without`, before it computes the digest.

- [x] **Step 5: Run them again.** Expected: PASS, the literal of Step 1 among them.

- [x] **Step 6: Check the whole build**

Run: `sbt scalafmtAll scalafmtSbt "scalafixAll --check" test compatCheck`
Expected: all pass; `DocumentsSpec` holds the size of `api/core/CLAUDE.md`.

- [x] **Step 7: Commit**

```bash
git add api/cli && git commit -m "feat(mwx): the resume token leaves out the continuation's wiki key"
```

- [ ] **Step 8: A fresh reviewer reads the whole branch.** Then push it and open the pull request, and report when its checks are green.
