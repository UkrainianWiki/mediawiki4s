# api/integrations

The adapters of the effect libraries, `cats`, `zio`, `pekko` and `ox`, each in the folder of its name; the unpublished project `integrations` aggregates them.

They are written once for each library, over `Pager`, so a new module binding adds no stream code. Scala 3's wildcard imports skip givens, so the imports of cats and zio need `{*, given}`.

| Library | Import, after `ua.org.wikimedia.` | What it adds |
|---|---|---|
| `cats` | `mediawiki4s.cats.syntax.{*, given}` | the `ApiRuntime` of any `cats.effect.Async`; `pager.stream`, an fs2 `Stream`, which needs only `cats.Functor[F]` |
| `zio` | `mediawiki4s.zio.syntax.{*, given}` | the `ApiRuntime` of `Task`; `pager.zstream` |
| `pekko` | `mediawiki4s.pekko.syntax.*` | `pager.source`, a `Source`, for a `Pager[Future, A]` |
| `ox` | `mediawiki4s.ox.syntax.*` | `pager.flow`, a `Flow`, for a `Pager[Identity, A]` |

`ox` runs on core's `identityRuntime` and the sync backend, and sttp's own `ox` module is not used. A failure that an interrupt caused (ox's cancellation) is never retried.
