# API client architecture design

One design for the six projects that take the library from four hand-written read modules to a
client that reaches every MediaWiki Action API module and types the ones people use. Each project
has its own plan under `docs/superpowers/plans/2026-11-30-p{N}-*.md`; this document is the spec all
six plans argue from. It also outlines what comes after them, so that the six projects do not close
the door on it: an object layer (project 6) and modules for other sources of wiki data (the
Wikidata entity model, dumps, database access, a markup parser) and a user interface for querying
and displaying what the object layer exposes. Those have no plans yet. The
[addendum](2026-11-30-sources-and-object-layer-addendum.md) tests this outline against the other
sources' real formats and against what the two existing consumers do.

Status: proposed on 2026-11-30, not yet approved by the owner. Every entry in "Decisions" marked
*call* was made without the owner's input and is open to correction.

## Intent

The library should let a Scala program call any module the target wiki exposes, with the protocol
handled once (POST, errors, warnings, continuation, lag, rate limits, session), and give exact
static types for the modules that matter most. Adding a module must cost a reviewable diff, not a
new trait, a new continuation loop and three stream implementations.

Why now: the four modules in `core` cost 85 to 220 lines of main code each plus several hundred
lines of tests, every module repeats the URL, the response wrapper and one hard-coded continuation
key, and each stream module repeats the loop per action. MediaWiki core has 52 actions and 64 query
submodules; a Wikimedia wiki has about 290 modules. The current shape does not reach that.

Evidence this design rests on (research of 2026-11-30, written up in
`reports/MediaWiki API client design.md`):

- `action=paraminfo` describes every request completely (names, prefixes, types, enums, limits,
  deprecations, `mustbeposted`, token type) and describes no response. No client in any language
  generates response types; all curate them by hand.
- Scala 3 macro annotations are experimental and cannot add members visible to user code, so the
  Rust `#[query(...)]` approach has no stable Scala counterpart. Named tuples (stable since 3.7)
  give the same "result has exactly the requested fields" guarantee as ordinary code.
- Wikimedia has enforced per-minute limits since 2026 (HTTP 429 with `Retry-After`; 10, 200 or
  2,000 requests per minute by identity tier; at most 3 concurrent requests). OAuth tokens count as
  authenticated for the limiter only if server-set cookies are returned.
- The legacy scalawiki consumers use a narrow slice: a generator (`categorymembers`, `embeddedin`)
  with `prop=info|revisions|imageinfo`, reads in batches of 50, whole-page edits (33 call sites),
  uploads (7), and user lookups.

## Goals

- Every module on any wiki is reachable through one public raw request path with full protocol
  handling, from project 1 on.
- One continuation implementation serves eager calls, a plain iterator and the fs2, ZIO and Pekko
  adapters. Stream modules contain no per-action code.
- Request parameters are generated from checked-in `paraminfo` snapshots as checked-in Scala.
- Responses of the most used modules are typed exactly by the props requested.
- Session, tokens, retry, `maxlag`, pacing and rate-limit handling are values, never globals.
- `core` keeps depending only on sttp client4 and upickle.

## Non-goals

- Typing the response of every module. Untyped modules stay reachable as JSON.
- In projects 0 to 5: wikitext parsing, dump reading, database access, a Wikidata entity model and
  an object layer. They are outlined under "Project 6" and "Later modules", and projects 2 and 5
  prepare the shared model they need.
- At all: a bot framework, a response cache, OAuth 1.0a, the REST API.
- Compatibility with the legacy scalawiki DSL. The legacy *usage patterns* are supported instead.
- MediaWiki older than 1.43, `formatversion=1`, `rawcontinue`. The pager still follows the older
  `query-continue` of one module, which a module may write by hand (SiteMatrix), and fails on one
  of several modules rather than stop after one answer.

## Anti-goals

- A `Wiki` type whose signature changes when a module is added.
- A second continuation, retry or error-decoding implementation anywhere outside the pipeline.
- Types that claim a field is present when the server may omit it, or sentinel values (`""`, `0`)
  standing in for absent data.
- Generated code that nobody can read or review (managed sources, macro output).
- Process-wide mutable state, or I/O in a constructor.

## Constraints

- Privacy rules of `CLAUDE.md` apply to every file, fixture, snapshot and commit: neutral accounts
  (`ExampleUser`, `ExampleBot`, `example.org`), no contact in code, credentials only from the
  environment, recorded responses sanitised before they are saved.
- `sbt test` passes offline. Live tests stay tagged `Integration` (`MEDIAWIKI4S_INTEGRATION=1`).
- `sbt scalafmtCheckAll` passes; scalafmt `maxColumn = 100`, `runner.dialect = scala3`.
- Every request carries `format=json` and `formatversion=2`.
- Public API breaks are allowed until the first published release (version `0.1.0-SNAPSHOT`, no
  consumers). From the first release on, MiMa and TASTy-MiMa gate changes (project 5).
- Work lands on `main` as grouped commits under the organisation account after the private-strings
  range check; detailed history stays on the feature branch.

## Approaches

**A. Keep one trait per module, add a shared helper layer.** Smallest change. Rejected: the cost
per module stays linear in hand-written code, `Wiki` keeps growing, and stream code stays
per-action.

**B. Generic pipeline, modules as values, requests generated, responses curated (chosen).** A
module is an immutable description (`ApiCall`, `PagedCall`, `PropModule`, `ListModule`) executed by
a fixed set of verbs on `Wiki`. Request builders come from `paraminfo`; response descriptors are
written by hand for the modules that are typed. Costs a restructuring of the four existing modules
and a generator; pays back from the fifth module.

**C. Runtime metadata only (Pywikibot style).** A generic request plus `paraminfo` fetched and
cached at run time, no generated code. Works on every wiki and version. Rejected as the only layer:
it gives no static knowledge, which is the reason to use Scala here. Kept as the foundation: B's
raw request path is exactly C without the cache.

**D. Compile-time type provider (`transparent inline` macro reading metadata).** Rejected: an
experiment showed a metadata edit does not trigger recompilation, the macro body becomes part of
the TASTy contract, and IDE support is weaker than for plain code.

## Decisions

| # | Decision | Status |
|---|---|---|
| 1 | Scala 3.9 LTS line compiles the build (latest 3.9.x at execution time); stay on 3.8.3 only if a dependency fails on 3.9 | call |
| 2 | Response field descriptors are hand-written Scala values, not a data file | call |
| 3 | Prop-selected results are named tuples; a `Selectable` row is the fallback if the compile-time gate in project 2 fails | call |
| 4 | Generated code is checked in under `core/src/main/scala`, produced by an explicit sbt task, guarded by a regenerate-and-diff CI job | call |
| 5 | `core` defines its own minimal capability `ApiRuntime[F]` (sleep, mutable cell, permits, stack-safe loop) with `Identity` and `Future` instances; cats and zio modules supply theirs | call |
| 6 | Defaults: `maxlag=5`; 1 concurrent request per wiki (configurable up to 3); 10 s between writes; a missing operator contact on a Wikimedia host is a warning, not an error | call |
| 7 | Minimum MediaWiki 1.43 (long-term support) | call |
| 8 | Authentication: bot passwords (`action=login`) and OAuth 2 bearer tokens; `clientlogin` in project 5; no OAuth 1.0a | call |
| 9 | JSON stays upickle/ujson; `ujson.Value` is public only in the raw tier and in the `raw` field of typed results | call |
| 10 | Enum families that site configuration can extend (content models, content formats, tags, groups, rights, languages, slots, log types, skins and the like) are generated as open enums with an `Other(value)` case, driven by a hand-kept list; the setter of an open enum also accepts a plain string | call |
| 11 | No response cache in the library | call |
| 12 | The four existing public methods and the per-action stream methods are replaced, not kept as aliases | call |
| 13 | Generation comes after the core, the query engine and writes are proven by hand on a dozen modules | from the research roadmap |
| 14 | Which failures of a write are retried (see the pipeline rules) | call |
| 15 | Selected rows stay the API's result type; each typed module also offers a record selection and a conversion into a fixed, source-independent record | call, after the owner asked for dumps and database access to stay possible |
| 16 | Dumps (XML, SQL, JSON), database access, the Wikidata entity model and a markup parser are separate later modules on the shared model, each with its own design when taken up | owner, 2026-11-30 |
| 17 | The high-level object layer is its own project and artifact on top of the query engine, not part of `core` | owner, 2026-11-30 |
| 18 | A user interface for querying and displaying entities may come on top of the object layer; to keep it possible, kinds and relations of the object layer are described as values, and platform-specific code stays behind `ApiRuntime` and the backend | owner raised it 2026-11-30; the two constraints are a call |
| 19 | A wikitext parser of our own, `mediawiki4s-wikitext`, checked against MediaWiki's preprocessor ([design](2026-12-26-wikitext-parser-design.md)); rendering and expansion stay MediaWiki's (`parse`, `expandtemplates`, Parsoid HTML). Until 2026-12-26: no parser of our own was planned, and Sweble was to be wrapped | owner, 2026-12-26; before that 2026-11-30 |
| 20 | Object-layer handles belong to a source that lists the relations it can follow; one result type serves all sources; continuations can be stored and resumed; sources are addressed by site id | call, from the addendum |
| 21 | The shared records hold a `Title` without prefix, a `Sha1` with one canonical encoding, five kinds of contributor and a `Visibility` | call, from the addendum's field mapping |
| 22 | The shared model has a `FileSummary` (name, page id, file id, first and latest version, version count) and an `AccountRecord` with separate local and global ids | owner, 2026-11-30 |
| 23 | The project is named `mediawiki4s`: package `ua.org.wikimedia.mediawiki4s`, artifacts `mediawiki4s-{module}`, environment prefix `MEDIAWIKI4S_`. The private-strings check keeps its own names. Renaming the repository is the owner's | owner, 2026-11-30 |

## Architecture

Five layers. Each typed layer is a total wrapper over the one below: every typed call has a
`request: ApiRequest`, so continuation, errors and retry exist once.

| Layer | Owns | Origin | Project |
|---|---|---|---|
| 1. Pipeline | `ApiRequest` to HTTP; GET or POST; `format`, `formatversion`, `errorformat`; errors and warnings; retry, `maxlag`, limiter; User-Agent; endpoint | hand-written | 1 |
| 2. Session | cookie jar, credentials, login, token wallet, `assert`, user rights | hand-written | 3 |
| 3. Query engine | page set plus props, lists, meta; continuation merge until `batchcomplete`; batching by 50 or 500; title map; `Pager` | hand-written | 1 (pager), 2 |
| 4. Module bindings | parameter builders, enums, registry; field descriptors, result models, per-action errors | generated (requests), curated (responses) | 2, 3, 4, 5 |
| 5. Convenience and adapters | `wiki.pages`, `wiki.site`; title codec; fs2, ZIO, Pekko adapters | hand-written, small | 1, 2, 3 |
| 6. Object layer | page, category, file and user handles; relations between them; explicit batch loading | hand-written, separate artifact | 6 |

Beside the layers sits the **shared model**: the packages `title` and `record`. They describe wiki
data independently of where it came from, so that the API, dumps and a database can produce the
same values. They import nothing from sttp and nothing from `api`, `query`, `session`, `modules` or
`model` (the API-shaped result models, which may refer to requests).

### Package and file layout

Base package `ua.org.wikimedia.mediawiki4s`, all under `core/src/main/scala/ua/org/wikimedia/mediawiki4s/`.

| Path | Contents | Project |
|---|---|---|
| `Wiki.scala` | `Wiki[F]`, `object Wiki` | 1 |
| `WikiConfig.scala` | `WikiConfig`, `UserAgent` | 1 |
| `WikiError.scala` | `WikiError`, `ApiError`, `HttpError`, `DecodeError`, `RetriesExhausted`, `ApiMessage` | 1 |
| `api/ApiRequest.scala` | `ApiRequest`, `ParamValue`, `FilePart` | 1 |
| `api/ApiResponse.scala` | `ApiResponse`, `Continuation` | 1 |
| `api/ApiCall.scala` | `ApiCall[R]`, `PagedCall[A]` | 1 |
| `api/Pipeline.scala` | request encoding, transport, decoding, retry (package-private) | 1 |
| `api/RetryPolicy.scala` | `RetryPolicy` | 1 |
| `api/ApiRuntime.scala` | `ApiRuntime[F]`, `Cell`, `Limiter`, instances for `Identity` and `Future` | 1 |
| `api/Pager.scala` | `Pager[F, A]`, `Batch[A]` | 1 |
| `query/` | `QueryBuilder`, `QueryRun`, `PageSet`, `PropModule`, `ListModule`, `Fields`, `Row`, `PageResult`, `TitleMap` | 2 |
| `title/` | `Namespace`, `NamespaceInfo`, `Title`, `TitleCodec`, `SiteInfo`; part of the shared model | 2 |
| `session/` | `Credentials`, `Session`, `CookieJar`, `TokenWallet`, `UserInfo` | 3 |
| `modules/` | one file per module binding, hand-written part | 1, 2, 3, 5 |
| `modules/generated/` | generated parameter builders, enums, `ModuleRegistry` (package `…modules.generated`; each binding file re-exports its class with `export generated.{Module}Params`) | 4 |
| `modules/ModuleMeta.scala` | `WireValue`, `ModuleGroup`, `ParamMeta`, `ModuleMeta`, `ModuleSet` | 4 |
| `model/` | fixed-shape result models of API modules (existing models move or stay here) | all |
| `record/` | source-independent records: `PageRecord`, `RevisionRecord`, `FileVersionRecord`, `FileSummary`, `AccountRecord`, `Contributor`, `Sha1`, `Visibility`; part of the shared model | 2 |

Other sbt projects: `testkit` (published, project 1), `codegen` (unpublished, project 4),
`ext-wikibase` and `ext-wikimedia` (project 5). `cats`, `zio`, `pekko` keep one adapter file each.
`core`'s tests compile `testkit/src/main/scala` directly, because sbt forbids the project cycle
`core` (test) to `testkit` to `core`. Project 5 moves the shared model into its own artifact, `model`
(`mediawiki4s-model`, depending on upickle only at first and on no library since the JSON-free model
(docs/superpowers/specs/2026-12-23-json-free-model-design.md)), which `core` depends on. `paraminfo` snapshots live in `snapshots/{set}/` at the repository
root, one set per source of modules (`core` first; extension packs add their own). A set recorded
from a live wiki lists in `enumsAsString` the parameters whose values people define on the wiki;
they are stored as strings, so no on-wiki name enters the repository. `examples` (unpublished,
project 5) holds every code block of the documentation; `smoke` is a stand-alone consumer build.

### Cross-project contract

These signatures cross project boundaries. A plan may add members; it may not rename or reshape
these without updating this document and every later plan.

```scala
package ua.org.wikimedia.mediawiki4s.api

sealed trait ParamValue
object ParamValue:
  final case class Single(value: String) extends ParamValue
  /** Sent pipe-joined; with the U+001F separator form when any value contains `|`. */
  final case class Multi(values: Seq[String]) extends ParamValue
  /** A boolean parameter that is on. Off, and an absent optional, are expressed by omission. */
  case object Flag extends ParamValue

final case class FilePart(name: String, fileName: String, contentType: String, bytes: Array[Byte])

final case class ApiRequest(
    action: String,
    params: Vector[(String, ParamValue)] = Vector.empty,
    files: Vector[FilePart] = Vector.empty,
    post: Boolean = false,          // module is `mustbeposted` or carries a sensitive parameter
    write: Boolean = false,         // changes the wiki: POST, paced, never retried blindly
    token: Option[String] = None    // token type such as "csrf"; resolved by the session
):
  def param(name: String, value: ParamValue): ApiRequest
  def param(name: String, value: Option[ParamValue]): ApiRequest   // None omits
  def flag(name: String, on: Boolean): ApiRequest                  // false omits
object ApiRequest:
  def apply(action: String, params: (String, ParamValue)*): ApiRequest

/** Every key of the response's top-level `continue` object, fed back unchanged.
  *
  * The query engine makes one exception: a prop module may decline its own continuation, and the
  * engine then drops its keys and adds the module to the finished list of `continue`. `imageinfo`
  * declines `iistart`, because the server continues a file's versions only when a request holds
  * one file.
  *
  * A continuation handed out by the query engine also carries the reserved key `mediawiki4s-batch`,
  * which is never sent: `{offset}` or `{offset}:{size}`, the position in an explicit page set, so
  * that a stored continuation resumes in a fresh pager. A continuation that `fragments` takes
  * inside a batch ends in `/partial` and resumes `fragments` only. */
opaque type Continuation = Map[String, String]

final case class ApiResponse(
    body: ujson.Value,
    warnings: List[ApiMessage],
    continuation: Option[Continuation],
    batchComplete: Boolean
):
  /** The answer of a dry run to a write it did not send, not an answer of the server. */
  def isDryRun: Boolean                                         // added by project 3

trait ApiCall[+R]:
  def request: ApiRequest
  def decode(response: ApiResponse): R
  /** Lets a binding turn a pipeline failure into its own error type; applied by `Wiki.call`. */
  def mapError(error: WikiError): WikiError = error   // added by project 3

trait PagedCall[+A]:
  def request: ApiRequest
  def decodeBatch(response: ApiResponse): Vector[A]
  /** As `ApiCall.mapError`, for every step's request; applied by `Wiki.pager`. */
  def mapError(error: WikiError): WikiError = error
// extension on PagedCall[A]: def posted: PagedCall[A]  (the request as a form POST)

final case class Batch[+A](
    items: Vector[A],
    next: Option[Continuation],
    warnings: List[ApiMessage]
)

trait Pager[F[_], A]:
  def step(continuation: Option[Continuation]): F[Batch[A]]
  def all: F[Vector[A]]                             // stack-safe for every F
  def take(n: Int): F[Vector[A]]                    // stops requesting once n items are held
  def foldLeft[B](zero: B)(f: (B, A) => B): F[B]
  def map[B](f: A => B): Pager[F, B]
// extension on Pager[Identity, A]: def iterator: Iterator[A]

trait ApiRuntime[F[_]]:
  def sleep(duration: FiniteDuration): F[Unit]
  def monotonic: F[FiniteDuration]                  // for write pacing
  def unsafeCell[A](initial: A): Cell[F, A]         // allocation only, no I/O
  def unsafeLimiter(permits: Int): Limiter[F]
  def loop[S, B](initial: S)(step: S => F[Either[S, B]]): F[B]   // stack-safe
  def cancelsByInterrupt: Boolean = false           // true where an interrupt cancels a call
trait Cell[F[_], A]:
  def get: F[A]
  def modify[B](f: A => (A, B)): F[B]
trait Limiter[F[_]]:
  def withPermit[A](fa: => F[A]): F[A]

final case class RetryPolicy(
    maxAttempts: Int = 10,
    initialDelay: FiniteDuration = 5.seconds,
    maxDelay: FiniteDuration = 120.seconds,
    lagFloor: FiniteDuration = 5.seconds
)
```

```scala
package ua.org.wikimedia.mediawiki4s

final case class ApiMessage(code: String, text: String, module: Option[String], data: ujson.Value)

sealed abstract class WikiError(message: String) extends RuntimeException(message)
final case class ApiError(
    code: String,
    info: String,
    module: Option[String] = None,
    data: ujson.Value = ujson.Null,
    others: List[ApiMessage] = Nil               // further errors of the same response
) extends WikiError(s"$code: $info")
final case class HttpError(status: Int, retryAfter: Option[FiniteDuration], body: String)
    extends WikiError(s"HTTP $status")
final case class DecodeError(detail: String, cause: Throwable) extends WikiError(detail)
final case class RetriesExhausted(attempts: Int, last: Throwable)
    extends WikiError(s"gave up after $attempts attempts")
final case class LoginFailed(result: String, reason: Option[String])   // project 3
    extends WikiError(s"login failed: $result${reason.fold("")(": " + _)}")
/** The one open case: per-action errors such as `EditError` extend it from their own files. */
abstract class ModuleError(message: String) extends WikiError(message)  // project 3

final case class UserAgent(value: String)

final case class WikiConfig(
    endpoint: Uri,                                // `WikiConfig.forHost` gives https://{host}/w/api.php
    userAgent: UserAgent = UserAgent.fromEnv,     // MEDIAWIKI4S_USER_AGENT, else UserAgent.Default
    maxLag: Option[Int] = Some(5),
    retry: RetryPolicy = RetryPolicy(),
    maxConcurrent: Int = 1,
    writeInterval: FiniteDuration = 10.seconds,
    dryRun: Boolean = false,                      // project 3: writes are logged, not sent
    onWarning: ApiMessage => Unit = WikiConfig.logWarning,
    onDryRun: ApiRequest => Unit = WikiConfig.logDryRun,    // project 3
    assertAs: AssertAs = AssertAs.User,                     // project 3; sent while credentials are set, also after a failed login
    anonymousWrites: Boolean = false                        // project 3; false: a write with no credentials fails in F, unsent
)
enum AssertAs(val value: String):
  case User extends AssertAs("user")
  case Bot extends AssertAs("bot")

final class Wiki[F[_]] /* private constructor */:
  def config: WikiConfig
  def request(request: ApiRequest): F[ApiResponse]              // raw tier, always available
  def call[R](call: ApiCall[R]): F[R]
  def pager(request: ApiRequest): Pager[F, ApiResponse]
  def pager[A](call: PagedCall[A]): Pager[F, A]
  def query: QueryBuilder[F, EmptyTuple, EmptyTuple, EmptyTuple]  // project 2
  def site: SiteOps[F]                                          // project 2
  def pages: PageOps[F]                                         // reads project 2, writes project 3
  def session: Session[F]                                       // project 3
object Wiki:
  def apply(host: String): Wiki[Identity]
  def apply[F[_]: ApiRuntime](host: String, backend: Backend[F]): Wiki[F]
  def apply[F[_]: ApiRuntime](config: WikiConfig, backend: Backend[F]): Wiki[F]
```

The set of methods on `Wiki` is closed: modules never add to it.

Pipeline rules (layer 1), each implemented once:

- Adds `format=json`, `formatversion=2`, `errorformat=plaintext`, and `maxlag` when configured.
  `maxlag` is not sent for `action=paraminfo`, `action=login`, `action=clientlogin`,
  `action=logout` or a query that consists only of `meta=` modules.
- GET by default. POST when `post` or `write` is set, when files are present, when a parameter can
  hold a secret (its name contains `token` or `password`, or is `retype`; project 3), or when the
  encoded query exceeds 2,000 bytes; a POST that is not a write carries
  `Promise-Non-Write-API-Action: true`, except `action=login`, `action=clientlogin` and
  `action=logout`, which MediaWiki treats as write-mode modules. A request with a token type is
  always a POST and `token` is its last parameter. Files make the body multipart.
- An `errors` array in the body becomes `ApiError` (first error; the rest in `others`). `warnings`
  go to `ApiResponse.warnings` and to `config.onWarning`. A legacy top-level `error` object is
  decoded the same way. HTTP status outside 2xx becomes
  `HttpError` with `Retry-After` parsed. A body that is not JSON becomes `DecodeError`.
- Retried after waiting: `HttpError` 429 and 5xx, transport exceptions, non-JSON bodies, and
  `ApiError` codes `maxlag`, `readonly`, `ratelimited` and `internal_api_error_DB*`. The wait is
  `Retry-After` when present (at least `lagFloor` for `maxlag`), else `initialDelay` doubling up to
  `maxDelay`. After `maxAttempts` the failure is `RetriesExhausted`. Everything else fails at once.
- A write (`write = true`) is retried only on HTTP 429, on `maxlag`, `readonly` and `ratelimited`,
  and on a failure to connect, because any other failure may have reached the wiki. `Retry-After`
  is honoured up to `maxDelay`. The permit is held across the waits.
- Asserted (project 3): while credentials are set every request carries `assert={assertAs}`,
  and while a user is stored also `assertuser={user name}`, so a request that reaches the wiki in
  another account's session is refused with `assertnameduserfailed`, a write without a token too.
  Neither is added to `action=login`, `action=clientlogin`, `action=logout` or a request that
  carries an `assert` or `assertuser` of its own.
- Repaired once (project 3): `badtoken` by refreshing the token; `assertuserfailed`,
  `assertbotfailed` and `assertnameduserfailed` by logging in again.
- All requests of one `Wiki` pass through one `Limiter` with `maxConcurrent` permits; writes
  additionally wait until `writeInterval` has passed since the previous write. The chunks of one
  chunked upload are not spaced; the request that publishes the file is.

Module binding shape (layer 4). Since project 4 every request side is generated (package
`…modules.generated`, from `snapshots/{set}/`), and the binding file re-exports it:

- **Request side:** `final class {Module}Params` with a private constructor; the companion `apply`
  takes the parameters `paraminfo` marks required, except two kinds, which stay setters: the
  parameter named `token` that has a token type, which the session supplies, unless the module is
  a session action (`login`, `clientlogin`, `logout`: the session fills no token into those, so
  `LogoutParams(token)` takes it), and a templated, `boolean`, `limit` or `upload` parameter,
  which has no single value to give; one fluent method per optional parameter, named after
  the unprefixed API name as the API spells it (camel case only where the name has a separator:
  `offset-dir` is `offsetDir`); `toParams: Vector[(String, ParamValue)]` yields prefixed wire names
  in the order the parameters were first set. Adding a parameter upstream adds a method and breaks
  nothing. A boolean is two overloads, `x()` and `x(on: Boolean)`; a variadic setter carries
  `@varargs`, but for a title setter, whose repeated parameter is followed by the form's `using`
  clause, which Scala 3.9.0 refuses with it (the titles design, 2026-12-24); no generated method has a default argument; `integer` is `Long`; a limit also has
  `limitMax()`, and a parameter with an all specifier `{name}All()` (`namespaceAll()`); a
  templated setter takes its variables first. A closed enumeration is an `enum` of its values;
  an open one (listed in `open-enums.tsv`, selecting submodules, or without values) adds
  `Other(value)` and `of(value)`, and its setter takes `String | {Enum}`. Every class has `param(wireName, value)`,
  `get(wireName)` and `contains(wireName)`; a generator adds `toGeneratorParams`, an action
  `toRequest` (built by `ModuleMeta.request`), a module with an `upload` parameter `toFiles`;
  `{Module}Params.meta` is its `ModuleMeta`, and the set's registry (`ModuleRegistry` for `core`)
  is a `ModuleSet` of them.
- **Response side:** an object named after the module that holds its field descriptors and
  decoders and builds an `ApiCall`, `PagedCall`, `PropModule` or `ListModule` from a `Params`
  value. This part is always hand-written, in `modules/{Module}.scala`, which starts with
  `export generated.{Module}Params`. A response type never uses `Option` to mean "this prop was
  not requested": a module with selectable props takes a `Fields` selection, and inside it a field
  is `Option` only when the server can omit it for a selected prop.
- **Three response tiers**, stated per module in its scaladoc: *raw* (`ApiResponse`), *fixed*
  (a case class whose not-guaranteed fields are `Option`), *selected* (a named tuple computed from
  the chosen `Fields`).

```scala
package ua.org.wikimedia.mediawiki4s.modules   // modules/ModuleMeta.scala, project 4

trait WireValue:
  def wire: String
enum ModuleGroup:
  case Main, Action, Prop, List, Meta
  case Other(name: String)
final case class ParamMeta(name: String, wireName: String, typeName: String,
    required: Boolean = false, multi: Boolean = false, deprecated: Boolean = false,
    sensitive: Boolean = false, templated: Boolean = false,
    values: Vector[String] = Vector.empty,   // an enumeration's wire values, internal ones left out
    open: Boolean = false)                   // an enumeration that accepts other values too
final case class ModuleMeta(path: String, name: String, prefix: String, group: ModuleGroup,
    source: String, generator: Boolean, mustBePosted: Boolean, readRights: Boolean,
    writeRights: Boolean, deprecated: Boolean, dynamicParameters: Boolean,
    tokenType: Option[String], parameters: Vector[ParamMeta]):
  def sensitiveNames: Set[String]
  /** post: must be posted or a sensitive parameter is set; write: writeRights, except the session
    * actions; token: the type, only when not a session action and a parameter is named `token`. */
  def request(params: Vector[(String, ParamValue)], files: Vector[FilePart] = Vector.empty): ApiRequest
trait ModuleSet:
  def modules: Vector[ModuleMeta]
  def get(path: String): Option[ModuleMeta]  // concrete: the first module with that path
```

Query engine shapes (project 2 fixes the exact members; later plans consume these names):

```scala
package ua.org.wikimedia.mediawiki4s.query

/** A selection of response fields: the API prop values to send and how to read each field. */
final class Fields[N <: Tuple, V <: Tuple] /* private[mediawiki4s] constructor */:
  type Row = RowOf[N, V]      // RowOf[N, V] = NamedTuple.NamedTuple[N, V], defined in query/Row.scala
  def labels: Vector[String]
  def values: Set[String]
  def decode(obj: ujson.Obj): Row
  type Slice = SliceOf[N, V]  // every cell an Option: RowOf[N, Tuple.Map[V, Option]]
  def decodeSlice(obj: ujson.Obj): Slice      // None for a field none of whose keys is there
  def ++[N2 <: Tuple, V2 <: Tuple](that: Fields[N2, V2])(using
      Fields.Distinct[N, N2]                      // compile error with a readable message on overlap
  ): Fields[Tuple.Concat[N, N2], Tuple.Concat[V, V2]]

/** A `prop=` module: what it adds to the request and how its part of a page is read. `R` is the row
  * of a found page, `P` the row of a slice; a module whose data arrives whole has `P = R`. */
trait PropModule[Name <: String & Singleton, R, P]:
  def name: Name                                  // "revisions"
  def params: Vector[(String, ParamValue)]
  def decode(page: ujson.Obj): R                  // a found page, merged over its batch's answers
  def decodeSlice(page: ujson.Obj): P             // one answer's page or a known page
  def pageLimit: Option[Int] = None               // most pages per request for this module
  def declinedContinuation: Set[String] = Set.empty  // own continuation keys not followed

/** A `list=` module; usable alone as a `PagedCall`, or as a generator when it supports it. */
trait ListModule[A] extends PagedCall[A]:
  def name: String
  def params: Vector[(String, ParamValue)]
trait GeneratorModule:
  def generatorParams: Vector[(String, ParamValue)]   // `generator=` plus g-prefixed parameters

sealed trait PageResult[+R, +P]:
  def title: Option[String]
  def map[B](f: R => B): PageResult[B, P]
object PageResult:
  final case class Found[+R](pageId: PageId, ns: Namespace, title0: String, props: R, raw: ujson.Obj)
  /** No row in this wiki but readable: a file from a shared repository, a default message. */
  final case class Known[+P](ns: Namespace, title0: String, props: P, raw: ujson.Obj)
  final case class Missing(title0: Option[String], pageId: Option[PageId])
  final case class Invalid(title0: String, reason: Option[String])
  final case class Special(title0: String)
  final case class Interwiki(title0: String, prefix: String)

/** One answer's view of one page, as `fragments` gives it. */
final case class PageFragment[+P](page: PageResult[P, P])

// wiki.query.titles(...) | .pageIds(...) | .revIds(...) | .generator(g)
//   .prop(p)            each call appends (p.name: R) to the row and (p.name: P) to the slice row
//   .redirects()
//   .pages      : Pager[F, PageResult[Row, Slice]]  complete pages, emitted at `batchcomplete`;
//                                                   a found page decoded once, from all answers
//   .fragments  : Pager[F, PageFragment[Slice]]     what each response holds, unmerged
//   .batches    : Pager[F, QueryBatch[Row, Slice]]  one item per complete batch, with its title map
//                 QueryBatch[+R, +P](pages: Vector[PageResult[R, P]], titles: TitleMap)
//   .titleMap   : F[TitleMap]                   normalized, converted, redirects
```

Session shapes (project 3):

```scala
package ua.org.wikimedia.mediawiki4s.session

enum Credentials:
  case BotPassword(user: String, password: String)
  case OAuth2(accessToken: String)
  case Account(user: String, password: String)   // project 5: a main-account password, for clientlogin
object Credentials:
  /** MEDIAWIKI4S_BOT_USER with MEDIAWIKI4S_BOT_PASSWORD, else MEDIAWIKI4S_OAUTH2_TOKEN,
    * else MEDIAWIKI4S_ACCOUNT_USER with MEDIAWIKI4S_ACCOUNT_PASSWORD. */
  def fromEnv: Option[Credentials]
  def from(env: Map[String, String]): Option[Credentials]
// `toString` of a Credentials value never shows the secret.

trait Session[F[_]]:
  def login(credentials: Credentials): F[UserInfo]   // fails on a failed login, never stays anonymous
  def userInfo: F[UserInfo]                          // name, id (Option[UserId], none for anonymous), groups, rights (incl. apihighlimits)
  def token(tokenType: String): F[String]            // cached; refetched once on badtoken
  def logout: F[Unit]
  def clientLogin(account: Credentials.Account)(
      respond: ClientLogin.Challenge => F[ClientLogin.Answer]): F[UserInfo]   // project 5
```

Pins between projects 2, 3 and 4:

```scala
package ua.org.wikimedia.mediawiki4s

/** The current revision's text, as a read-modify-write cycle needs it. */
final case class PageText(pageId: PageId, title: String, revId: RevisionId, timestamp: Instant, content: String)

final class PageOps[F[_]] /* file PageOps.scala; created by project 2, extended by project 3 */:
  // project 2
  def text(title: String): F[Option[PageText]]                      // None when the page is missing
  def texts(titles: Seq[String]): Pager[F, PageResult[PageText, Nothing]]  // by multiValueLimit
  def exists(titles: Seq[String]): F[Map[String, Boolean]]          // keyed by the input title
  def revisionIds(generator: GeneratorModule): Pager[F, PageRevision]
  // project 3
  def save(title: String, text: String, summary: String): F[EditResult]
  def edit(title: String, summary: String)(transform: String => String): F[EditResult]
  def addSection(title: String, heading: String, text: String, summary: String): F[EditResult]
  def upload(fileName: String, bytes: Array[Byte], text: String, comment: String): F[UploadResult]
  def upload(fileName: String, bytes: Array[Byte], text: String, comment: String,
      options: UploadOptions): F[UploadResult]       // content type, ignorewarnings, chunk size

final case class PageRevision(pageId: PageId, title: String, revId: RevisionId, timestamp: Instant)

final class SiteOps[F[_]] /* file SiteOps.scala; project 2 */:
  def info: F[SiteInfo]              // fetched once per Wiki, then cached in a Cell
  def titleCodec: F[TitleCodec]
  def missingModules(modules: Seq[ModuleMeta]): F[Vector[ModuleMeta]]   // project 5: asked through paraminfo, cached
  def require(modules: ModuleMeta*): F[Unit]                            // project 5: fails with ModuleUnavailable

// On Wiki: how many values one multi-value parameter may carry.
// Project 2 creates it returning 50; project 3 returns 500 when the logged-in user has `apihighlimits`.
private[mediawiki4s] def multiValueLimit: F[Int]
```

Shared model (project 2 creates it; project 5 moves it to its own artifact). The shapes follow from
mapping every field onto the API, XML dumps and the database; the addendum has the table and the
reasons:

```scala
package ua.org.wikimedia.mediawiki4s.record

/** A SHA-1 held as 40 lower-case hexadecimal characters, whatever the source's encoding. */
opaque type Sha1 = String
object Sha1:
  def fromHex(value: String): Option[Sha1]        // the Action API
  def fromBase36(value: String): Option[Sha1]     // XML dumps and the database
  extension (sha1: Sha1)
    def hex: String
    def base36: String                            // 31 characters, zero-padded

/** Who made a revision or an upload, as far as the source tells. */
enum Contributor:
  case Named(id: UserId, name: String)
  case Temporary(id: UserId, name: String)         // a temporary account: registered, not named
  case Ip(address: String)
  case Unregistered(name: String)                 // no account id and not an IP address
  case Hidden                                     // suppressed
object Contributor:
  /** Hidden wins; then temporary; then IP; then `unregistered` (the source's account id 0) is an
    * unregistered name; else named. */
  def from(user: Option[String], userId: Option[UserId], unregistered: Boolean, hidden: Boolean,
      anonymous: Boolean, temporary: Boolean): Option[Contributor]

/** Which parts an administrator has hidden; tells "hidden" from "empty" and "not asked for". */
final case class Visibility(contentHidden: Boolean = false, commentHidden: Boolean = false,
    contributorHidden: Boolean = false)

/** Identity is required; everything a source may not carry is an Option. */
final case class PageRecord(pageId: PageId, title: Title, redirect: Option[Boolean] = None,
    redirectTarget: Option[Title] = None, latestRevId: Option[RevisionId] = None,
    length: Option[Long] = None, contentModel: Option[String] = None, touched: Option[Instant] = None)

final case class RevisionRecord(revId: RevisionId, pageId: Option[PageId], parentId: Option[RevisionId],
    timestamp: Instant, contributor: Option[Contributor], comment: Option[String],
    minor: Option[Boolean], bytes: Option[Long], sha1: Option[Sha1], content: Option[String],
    contentModel: Option[String], visibility: Visibility = Visibility())

final case class FileVersionRecord(file: Title, timestamp: Option[Instant],
    contributor: Option[Contributor], comment: Option[String], bytes: Option[Long],
    width: Option[Int], height: Option[Int], sha1: Option[Sha1], mime: Option[String],
    url: Option[String], archiveName: Option[String], visibility: Visibility = Visibility())

/** A file as a whole, as opposed to one of its versions. */
final case class FileSummary(file: Title, pageId: Option[PageId] = None, fileId: Option[Long] = None,
    first: Option[FileVersionRecord] = None, latest: Option[FileVersionRecord] = None,
    versions: Option[Int] = None)
object FileSummary:
  /** From every version of one file, in any order; None for an empty list. */
  def fromVersions(file: Title, versions: Seq[FileVersionRecord], pageId: Option[PageId] = None): Option[FileSummary]

/** An account. `localId` belongs to one wiki; `globalId` is the same on all wikis that share accounts. */
final case class AccountRecord(name: String, localId: Option[UserId] = None,
    globalId: Option[GlobalUserId] = None,
    registered: Option[Instant] = None, editCount: Option[Long] = None)
```

A file has three identities and `FileSummary` holds all of them: its name, its page id, and the
file id of the newer database tables, which the API does not expose. `first` is what every
consumer means by "the original uploader"; from the API it costs reading every version of the
file, from a database one query.

An account id inside a `Contributor` is always the local one (`id.UserId`; the global account's is
`id.GlobalUserId`, and neither is ever 0). The global id comes from other
places: the profile of an OAuth sign-in, `meta=globaluserinfo` and `list=globalallusers`
(CentralAuth, in the Wikimedia pack), and the CentralAuth tables of a database. `Users.toRecord`
leaves `globalId` as `None`; whether `list=users` with `usprop=centralids` and the replicas can
supply it is to be verified when those conversions are built. Conversions:
`FileSummary.fromVersions` (project 2), `Users.toRecord` from `Users.recordFields` (project 4),
`GlobalUserInfo.toRecord` (project 5).

Records hold a `Title(ns, text)` without the namespace prefix, because every source can give that
without a namespace table; `Title.fromPrefixed(ns, prefixed)` cuts the prefix of an API or XML
title.

A typed module that has a matching record offers a *record selection* (a `Fields` value that asks
for exactly what the record needs) and a conversion: `Revisions.recordFields` with
`Revisions.toRecord`, `Revisions.recordFieldsWithContent` with `Revisions.toRecordWithContent`,
`Info.toRecord`, `ImageInfo.recordFields` with `ImageInfo.toRecord`. A caller who wants exact types
selects fields; a caller who wants values comparable with a dump or a database asks for records.
`TitleCodec` can be built from parts as well as from a `SiteInfo`
(`TitleCodec(namespaces, aliases, interwiki)`), because a dump header carries namespaces and the
case rule but not the rest of `siteinfo`.

The disposable MediaWiki container is created by project 3 and reused by project 4:
`docker/mediawiki/compose.yml` and `docker/mediawiki/setup.sh` (stock MediaWiki 1.43 image, SQLite,
one admin account and one bot password, both with made-up names) and
`scripts/mediawiki-container.sh` with the subcommands `up`, `down`, `url` and `env`. Passwords are
generated at `up`, never stored in the repository, and exported by `env` as
`MEDIAWIKI4S_CONTAINER_BOT_USER` and `MEDIAWIKI4S_CONTAINER_BOT_PASSWORD`. Tests and tasks read the endpoint from
`MEDIAWIKI4S_CONTAINER_URL` (default `http://localhost:8080/api.php`) and run only when
`MEDIAWIKI4S_CONTAINER=1`.

Stream adapters (project 1), one per module and nothing else:
`pager.stream: fs2.Stream[F, A]`, `pager.zstream: ZStream[Any, Throwable, A]`,
`pager.source: Source[A, NotUsed]`. The cats and zio modules need
`import ….syntax.{*, given}`, because their `ApiRuntime` instance is a given; `stream` takes
`using cats.Functor[F]`.

## The six projects

Each produces working, tested software on its own. They are executed in the order 0 to 5. The
plans for 2, 3 and 4 were written side by side against the pins below, so each states in its first
task how to confirm that the earlier projects left what it consumes.

### Project 0: guard rails

Plan: `docs/superpowers/plans/2026-11-30-p0-guard-rails.md`.
Scope: a CI job that compiles, tests and checks formatting on every push and pull request; the
Scala 3.9 LTS baseline; this design recorded; research material kept out of the tree or cleaned.
Done when: CI is red on a failing test and green on `main`.

### Project 1: request core

Plan: `docs/superpowers/plans/2026-11-30-p1-request-core.md`.
Scope: layer 1 complete; `Pager` and the generic stream adapters; `ApiRuntime` instances for
`Identity`, `Future`, cats-effect and ZIO; the `testkit` project with a scripted backend that
asserts the parameter map of each request in order; the four existing modules re-expressed as
bindings (`CategoryMembers`, `Revisions`, `ImageInfo`, `ParamInfo`); the complete `ParamInfo`
model; a test that checks every parameter and enum value the bindings send against the recorded
`paraminfo` fixtures; `CLAUDE.md` updated.
Done when: any module is callable through `wiki.request`; the stream modules hold no per-action
code; the known gaps "no retry or maxlag" and "not stack-safe on `Identity`" are closed.

### Project 2: query engine and flagship read

Plan: `docs/superpowers/plans/2026-11-30-p2-query-engine.md`.
Scope: `QueryBuilder`; merge until `batchcomplete`; batching of titles, ids and revision ids by 50
or 500; `TitleMap`; `PageResult`; `Fields` with compile-time distinctness, replacing imageinfo's
`Props`; a compile-time gate that measures a 30-field selection before the representation is
fixed; bindings for `info`, `revisions` (with content and slots), `imageinfo`, `categoryinfo`,
`categorymembers` and `embeddedin` (both as list and as generator); `meta=siteinfo`, `Namespace`,
`Title` and `TitleCodec`; `wiki.pages` reads (`text`, `exists`, `revisionIds`) and `wiki.site`; the source-independent
records of the shared model with the record selections and conversions, and a test that the
shared model stays free of HTTP and query imports.
Done when: a generator plus `info|revisions|imageinfo` is one typed call that streams complete
pages with bounded memory.

### Project 3: session and writes

Plan: `docs/superpowers/plans/2026-11-30-p3-session-and-writes.md`.
Scope: `CookieJar`, `Credentials`, login by bot password and OAuth 2 bearer, `UserInfo` with
rights feeding the 50 or 500 batch size, `TokenWallet` with one retry on `badtoken`, `assert`,
re-login on assertion failure; `Edit` with `baserevid` and a sealed `EditError`;
`wiki.pages.save`, `wiki.pages.edit(title, summary)(transform)` with conflict retry, `addSection`; simple
and chunked `Upload`; write pacing and dry run; tests against a disposable MediaWiki container,
tagged `Container` and run only with `MEDIAWIKI4S_CONTAINER=1`.
Done when: a page is saved with conflict detection and a file uploaded against the container.

### Project 4: generation from paraminfo

Plan: `docs/superpowers/plans/2026-11-30-p4-generation.md`.
Scope: a snapshot task that crawls `paraminfo` (`+**`) from a stock MediaWiki container into
checked-in JSON; the `codegen` sbt project; generated `ModuleRegistry`, `{Module}Params` and enums
for every MediaWiki core module, replacing the hand-written request sides of projects 1 to 3 with
an empty or reviewed diff; the regenerate-and-diff CI job (`generated`) and a refresh workflow
(`Snapshot refresh`, started by hand; its weekly schedule is the repository owner's to add);
fixed-tier responses for `links`, `images` and `templates` (`model.PageLink`) and selected-tier
responses for `users`, `usercontribs`, `allusers`, `langlinks` and `categories`.
Done when: adding the request side of a core module is a snapshot refresh and a reviewed diff.

### Project 5: breadth and publication

Plan: `docs/superpowers/plans/2026-11-30-p5-breadth-and-publication.md`.
Scope: fixed-tier responses for the remaining commonly used core actions (`parse`,
`expandtemplates`, `compare`, `move`, `delete`, `undelete`, `protect`, `purge`, `logevents`,
`recentchanges`, `allpages`, `search`, `backlinks`, `userinfo`); `ext-wikibase` and `ext-wikimedia`
packs generated from Wikimedia snapshots (`globaluserinfo` is in the latter); `clientlogin`; MiMa and TASTy-MiMa;
the shared model moved into the `model` artifact; README, a migration guide from the legacy usage
patterns, published artifacts and a stated compatibility policy.
Done when: artifacts are published and coverage is reported as two numbers, modules reachable and
modules typed.

### Project 6: object layer

No plan yet. Its own artifact (`mediawiki4s-objects`, package `…mediawiki4s.objects`), built only on the
public API of layers 3 to 5; it adds no protocol code. It can start once project 4 has typed the
link and user modules, and does not block project 5.

Purpose: let a caller move between related things without knowing which API module serves the
relation. The lower levels stay public and are what the object layer is written in, so a caller can
drop down at any point.

- **Handles** are immutable values that hold a source and an identity and nothing loaded: `PageRef`,
  `CategoryRef`, `FileRef`, `UserRef`. `wiki.page(title)`, `wiki.category(name)`, `wiki.file(name)`
  and `wiki.user(name)` are extension methods from `import …objects.*`, so `Wiki` itself stays
  closed.
- **A handle belongs to a source, not to a `Wiki`.** The Action API is the first source and the
  only one that serves every relation; a database serves most relations and no text; a dump
  serves a scan. A source lists the relations it can follow, and following one it cannot fails
  with a typed error. Results come as one type over all sources (`Results[F, A]`, which `Pager`
  extends), and a set of sources is addressed by site id (`ukwiki`, `commonswiki`), the id that
  `siteinfo` reports and Wikidata site links use.
- **Cursors can be stored.** A continuation survives being written down and handed to a fresh
  pager, so a job can do one step per run.
- **Reading** returns an effect: `page.text`, `page.info`, `page.exists`, `file.versions`,
  `file.summary` (first and latest upload), `user.account` (local and, where the source knows it,
  global id).
- **Relations** return a `Pager` of handles: `page.categories`, `page.links`, `page.backlinks`,
  `page.transclusions`, `page.langlinks`, `page.revisions`, `category.members`,
  `category.subcategories`, `category.files`, `file.usage`, `user.contributions`. Relations served
  by an extension (`file.globalUsage`, a page's Wikidata item) come from the pack that owns the
  module.
- **Batch loading is explicit.** A pager or collection of handles is resolved through the query
  engine in batches (`refs.load(_.prop(Info()).prop(Revisions(…)))`), giving handles paired with
  typed rows or records. No method issues one request per handle behind the caller's back, and no
  field access performs I/O. This is the lesson of the lazily loading, mutable page objects of
  older clients.
- **Writing** delegates to `wiki.pages`: `page.save`, `page.edit(summary)(transform)`,
  `file.upload`.
- **Kinds and relations are values as well as methods.** Each kind of handle and each relation is
  described by a value (its name, the kind it starts from, the kind it leads to, how it is
  fetched), collected in a registry; `category.members` is sugar over the `members` relation. A
  program can then list what can be followed from a given handle without knowing the API, which is
  what a generic browser or query builder needs (see "User interface" below).

Done when: the legacy read and write patterns and the README examples can be written without
naming an API module.

### Later modules

Each is a separate artifact that depends on the shared model and not on HTTP, and gets its own
design when it is taken up. Nothing here is scheduled. The addendum checked the formats named here
against current documentation and real files on 2026-11-30 and lists the constraints each module
inherits; what it could not verify is listed there too.

**Wikidata entity model** (in `ext-wikibase`, a pure sub-package). Items, properties, statements,
snaks, data values, references, terms and site links, decoded from the Wikibase JSON entity format.
One decoder serves `wbgetentities`, the JSON entity dumps and, later, the Wikibase REST API.
Project 5 leaves `wbgetentities` carrying raw JSON so that this model can replace it without
another representation in between. Typed entity edits come with it. The query service (SPARQL) is
a separate, small client and is not part of this.

**Dumps.** Three formats, three readers, one module family (`dumps-xml`, `dumps-sql`,
`dumps-json`), each exposing a resource-safe iterator with its own stream adapters; `Pager` is for
continuation over HTTP and is not reused here.

| Format | What it holds | What the reader yields | What it shares |
|---|---|---|---|
| XML | page and revision exports: `pages-articles` with its multistream index, and the content exports that replace the full-history and stub files after January 2027 | a header with local namespace names and the case rule, then `PageRecord` with its `RevisionRecord`s | `TitleCodec` built from the header (aliases come from a separate file of the dump run); the records |
| SQL | one table per file as `INSERT` statements (`page`, `categorylinks`, `pagelinks`, `templatelinks`, `imagelinks`, `langlinks`, `redirect`, `page_props`, `linktarget`, `image` and others); nothing that names a person, so no revisions, users or comments | typed table rows | the table-row types of database access; conversion of rows to records where a row holds enough |
| JSON | Wikibase entity dumps (Wikidata, Commons media info), one entity per line; search-index dumps with one document per page; HTML dumps as line-delimited JSON | entities; page documents | the Wikidata entity model; `PageRecord` for page documents |

**Database access** (`db`). Queries against wiki replicas or one's own MediaWiki database over
JDBC; credentials from the environment. It shares the table-row types with the SQL dump reader.
Those row types can be generated from MediaWiki's schema file (`sql/tables.json` in core, an array
of tables with columns, types and indexes), the way request parameters are generated from
`paraminfo`; replica views differ from the base tables, so the generator needs a list of
exceptions. Replicas allow no joins across databases and no connection pools, are not reachable
from the internet and withhold page text, and every link relation goes through `linktarget`.
Montage, the Python jury tool, is the working example to learn from: the files of a category and
the first and latest upload of 500 files per query, combined across two replica hosts by the
client (see the addendum). Titles in the database use underscores and a
separate namespace column, which `Title` and `TitleCodec` already model.

The choice of a Scala database library is open and is made in that module's design. The structure
keeps it from being a one-way door, the same way `core` stays free of an effect library:

- The base `db` module holds what no library owns: the row types, column metadata (table, column,
  SQL type, nullability), a set of ready queries as SQL text with typed parameters and a row
  decoder each, and a runner over plain JDBC, which is enough for `Identity` and blocking use.
- A library adapter is a thin optional module, as `cats`, `zio` and `pekko` are for streams. For a
  library that works from SQL text (doobie, Magnum, ScalikeJDBC, Anorm) it wraps the ready queries
  and decoders. For a library with its own table definitions (Slick, Quill, ScalaSql) those
  definitions are generated from the same column metadata, so they cannot drift from the row types.
- Criteria to settle then: Scala 3 support on the build's version, MariaDB (replicas) and SQLite
  (the test container), whether callers need a typed query builder or ready queries are enough,
  fit with `F[_]` and the three stream libraries, maintenance, and compile-time cost.
- Drivers that speak one database's wire protocol natively and bypass JDBC are out unless they
  cover MariaDB.

The legacy project's Slick mirror was removed and is not a starting point.

**Markup** (`wikitext`). Wikitext has no formal grammar: its meaning is defined by MediaWiki's
own parser, templates expand before the surrounding text is parsed, and a template can emit syntax.
The owner decided on 2026-12-26 for a parser of our own all the same, checked against MediaWiki's preprocessor
([design](2026-12-26-wikitext-parser-design.md)); which replaces routes 2 and 4 below for reading and changing
page texts; routes 1 and 3 stay for what needs a wiki, rendering and expansion. The rest of this part is the plan before that: a faithful
parser of our own was not planned. The module offers a small document model
(templates with their parameters, links, sections, tables) and gets it from parsers that already
exist, in this order:

1. **MediaWiki itself.** `action=parse` (sections, links, templates, the preprocessor parse tree)
   and `action=expandtemplates`, both typed in project 5, and Parsoid HTML, whose annotations carry
   each template call with its parameters and convert back to wikitext, so an edit can be made on
   the model and saved as wikitext. This is the first and main backend. It needs a connection.
2. **The Sweble parser, wrapped** (`wikitext-sweble`, an optional artifact, so its Java
   dependencies stay out of `core`). The legacy project already reads and rewrites templates and
   tables with it, through a wrapper of about 180 lines and a small markup model, and its consumer
   code depends on that heavily; the adapter ports that wrapper onto the document model. It works
   on any text, so it also serves dumps and local read-modify-write without a round trip to the
   server. It parses template calls as nodes and does not expand them, which is what reading and
   editing parameters needs; where its reading of an edge case differs from MediaWiki's, route 1
   decides. To settle when the module is designed: the original artifacts
   (`org.sweble.wikitext`, 3.1.9, last released in 2018, which legacy pins together with explicit
   JAXB and jsoup arrangements) or the fork that published releases in 2025.
3. **Parsed HTML offline** is not a route to count on: the free mirror of the HTML dumps ended in
   March 2025, and current snapshots need an account with the provider.
4. **A parser of our own** only if these routes prove insufficient for a concrete need, and then
   only a narrow, lossless reader of template calls, never a renderer.

API results stay free of markup semantics: a revision's `content` is a string, and parsing it is
this module's job.

**User interface** (on top of the object layer). A tool for querying a wiki and browsing the
results: pick a starting point, follow relations, choose fields, see pages, files, users and
(with the entity model) Wikidata items as tables and linked views. Whether it is a browser
application, a server with a web front end, or a notebook-style explorer is open. What it needs
from the layers below already exists or is cheap to keep:

- *What can be asked:* the generated `ModuleRegistry` (modules, parameters, types, enumerations)
  is enough to build a form for any module, as the wiki's own API sandbox does from `paraminfo`;
  the relation registry of the object layer gives the navigable graph.
- *What came back:* `Fields.labels` names the columns of a selected row, records are plain case
  classes, and every typed page result keeps its raw JSON for a generic fallback view.
- *Running in a browser* would mean cross-building `model`, `core` and `objects` for Scala.js.
  Nothing in the contract prevents it, because everything platform-specific sits behind
  `ApiRuntime` and the sttp backend, but projects 0 to 5 do not attempt it. Known differences to
  handle then: no blocking `Identity` runtime; the browser owns cookies, so the cookie jar is
  bypassed; a page cannot set `User-Agent`, so the operator contact travels in `Api-User-Agent`;
  cross-origin requests need the API's `origin` parameter; and signing in from a browser needs an
  OAuth 2 authorisation-code flow, which decision 8 leaves out.
- A server-side front end needs none of that and can use the JVM artifacts as they are.

**Explorer, snippets and reports** (the user interface above, made concrete by three kinds of user).
The wiki's own API sandbox builds a form from `paraminfo` and shows raw JSON; the aim here is the
same reach with results one can work with. Three flavours of one tool:

1. *An editor, analyst or project coordinator* explores: picks a module or a starting point, fills
   a form that knows the parameters, and sees the answer as a table to sort, filter and chart, in
   the manner of a data-exploration tool such as Superset.
2. *A tool author* takes what the interface showed and gets it as code, in the manner of an API
   reference with snippet generation such as Scalar: Scala over this library first, then curl and
   other languages.
3. *A pipeline* runs the same thing unattended and publishes a report (tables, charts, a wiki
   page), as the contest statistics of the legacy library do today.

They are one thing at three stages if what the interface builds is a saved *description* (source
and modules, selected fields, filters, grouping, outputs) rather than screen state: the interface
edits it, a snippet emitter renders it as code, a runner executes it on a schedule. What exists
for it: the snapshots and the generator's language-neutral model describe every module's request
side, and a snippet generator is one more emitter over that model; modules with typed field
selections give typed columns. What shapes it: MediaWiki publishes no schema for responses, so
typed tables exist only for curated modules and the rest is inferred from JSON; and grouping or
charting over many rows cannot be done through live paged requests, so extraction (this library:
the API, later dumps and replicas) lands rows in a local store and exploration and reports are
SQL and chart definitions over that store, not a query language of our own. A sensible order is
the pipeline first, as a library-level module without an interface, because it has a user and
requirements today and forces the description, the store and the outputs that the other two
need.

The store is a choice of deployment behind one export interface over JDBC: a DuckDB file with
Parquet as the interchange format on one machine (Polars, pandas and DuckDB read Parquet, and an
existing exploration tool can sit on the file, so the exploration half of the first flavour may
not need building at first), and MariaDB when the tool is hosted, which is where the jury tools
wlxjury and Montage already keep the contest data they import; wlxjury's import is the same
extract-and-load step and would be a second consumer of it. Table definitions are derived from a
field selection, with a nullable column only where the server can omit a value; a scheduled
export continues from a stored continuation instead of fetching again; report SQL stays within
what both dialects share or carries a query per dialect. Charts are published with MediaWiki's
Chart extension: a tabular data page and a chart definition page (both JSON content, written with
the guarded edit), included on a wiki page, so a scheduled run rewrites only the data page and
every page that shows the chart follows; only aggregated results go to the wiki, the rows stay in
the store; the same chart definition can also render to an image or HTML for a local report. To
verify before designing against them: the bulk-loading interface of DuckDB's JDBC driver, the
DuckDB driver of the exploration tool, that a tool's database and the wiki replicas cannot be
joined in one query, and the Chart extension's current formats, size limit, chart types and the
permissions that data pages need.

A command-line front end comes before the interface: it is the cheapest front end over the same
pieces and the runner for scheduled pipelines. Two layers: a raw tier generated from the module
registry (one subcommand per module, flags, enumeration values and shell completion from the
recorded parameters: the API sandbox in a terminal), and commands over a saved description (run
an export into a store, run a report, publish a chart page). Output as JSON lines, a table, CSV
or Parquet, with paging followed to the end or to a limit; credentials only from the environment;
a write is a dry run unless confirmed; an option prints the equivalent code, which is the tool
author's flavour without an interface. A survey of the libraries it could be built with is in
[docs/research/2026-12-01-cli-libraries-survey.md](../../research/2026-12-01-cli-libraries-survey.md): no library gives commands
built from data, Scala Native and shell completion together; decline with a completion generator
of our own over the registry, or picocli if Scala Native is given up, are the candidates. The three
were then built against the real registry and measured
([prototypes](../../research/2026-12-01-cli-prototypes-report.md), [corrections to the survey](../../research/2026-12-01-cli-survey-corrections.md)):
each builds as a GraalVM native image of about 22 MiB without a configuration file and starts in
4 to 12 ms, `core` included; decline is the recommendation (the shortest data-built tier, an
environment fallback built in, compiles for Scala Native unchanged; it needs our own completion
scripts and root help, about 150 lines), case-app if completion should call back into the program,
picocli if Scala Native is dropped. A Scala Native binary was not linked (no toolchain on the
machine). Decided: decline. What the other two offer is added by us, because the registry is
ours and decline only has to parse: help is rendered from the registry (a grouped root listing;
per-command help with types, allowed values, required and deprecated markers, and which secrets
are read from which environment variable; hidden and aliased commands), suggestions for a
mistyped command or value, exit status 2 for a usage error, and completion as a hidden callback
subcommand that receives the words typed so far and prints candidates, called by a short stub
per shell (dynamic, so later also namespaces or page titles; viable because the native binary
starts in a few milliseconds), with a command that installs the stubs. Estimated at 300 to 400
lines over decline. For the terminal side a survey of thirty-two libraries, six of them built
also as native images ([terminal UI libraries](../../research/2026-12-01-tui-libraries-survey.md)),
suggests per tier: prompts with JLine 4's prompt module (cue4s if Scala Native is wanted; it
needs one reflection entry in a native image), tables, colour and progress with Mordant behind a
thin Scala facade (layoutz as the Scala alternative), and a full-screen mode, if one is built,
with TamboUI (termflow as the Scala alternative). None is chosen yet. It runs on the JVM first. For a native binary, a GraalVM
native image is the first target because it carries the whole tool, JDBC drivers included, from
one code base (to verify: the native library that DuckDB's JDBC driver loads). Scala Native would
serve the raw tier only: sttp has a curl backend and upickle is published for it, and `core`'s
JVM-only surface is small (the default backend, Unicode normalisation, `java.util.concurrent`,
logging) apart from `java.time`, which needs a time library there; but there is no JDBC, so the
store would need a second implementation over C bindings, and the stream modules stay on the
JVM. Keeping `core`'s platform seams the same as for the Scala.js cross-build below keeps that
route open. The order is: the pipeline as a library module, the command line over it, then the
interface. Nothing of this is scheduled.

**Other languages.** Wide adoption outside Scala would come through wrappers, not through the core: the effect parameter of `Wiki[F]`, the typed field selections (named tuples) and Scala's `Option`, collections and default arguments cannot be used from other languages. In order of value:

1. A Java facade (`mediawiki4s-java`), written in Scala after Project 5: a blocking client and one returning `CompletableFuture`, `java.util` collections and `Optional`, pagers as `Iterator` or `Stream`, the `record` package in place of typed selections, raw JSON as the escape hatch. A thin Kotlin layer (`suspend` functions and `Flow`) sits on top.
2. Clients for other languages generated from the same `paraminfo` snapshots, which are language-neutral, in particular TypeScript, where compiled Scala would be a poor fit.
3. A native command-line tool or sidecar built with GraalVM native-image, driven by any language over standard input and output or local HTTP with JSON. It is also useful to bot operators on its own.
4. An in-process shared library, only for CPU-bound work such as dump parsing, after a spike.

A Scala.js cross-build of `core` is feasible and would serve a Scala.js front end of our own: the synchronous runtime, the default HTTP backend, logging and a few JDK calls would move to JVM-only sources, and in a browser a session is limited to anonymous reads and OAuth 2. Scala Native is not planned as the route to other languages: an API client is bound by the network, not the CPU, the typed layer cannot cross a C interface, and binding generators comparable to those of Rust do not exist for it. A Rust emitter is possible for the request side only, from the same snapshots: responses have no published schema and the client logic is hand-written, and both already exist in the Rust crates `mwapi` and mwbot-rs, so generated parameter types offered to those crates are worth more than another Rust client; Rust underneath Scala would cost the typed Scala API. For any of this the generator keeps a language-neutral model of the API with the Scala emitter as one backend. None of this has been built or measured.

## Testing

- **Behaviour:** sttp backend stubs through the `testkit` scripted backend, which fails when a
  request's parameter map differs from the script.
- **Vocabulary:** the `paraminfo` oracle test (project 1), then regenerate-and-diff (project 4).
- **Types:** compile-time tests (`scala.compiletime.testing.typeCheckErrors`) that an unrequested
  field and a duplicate selection do not compile.
- **Shape:** fixtures recorded from a live wiki through a sanitising recorder; hand-made fixtures
  only for conditions that cannot be recorded.
- **Contract:** `Integration` read tests against public wikis; `Container` write tests.
- Stream modules test their one adapter against a scripted pager, not every action.

## Left to the builders

Private helper names, test names beyond those the plans pin, the wording of scaladoc and warning
messages, the internal structure of `Pipeline` and of the generator's templates, and the choice of
JDK HTTP backend settings. Anything in "Cross-project contract" is not left open.
