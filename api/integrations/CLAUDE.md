# api/integrations

- `cats`: `import ua.org.wikimedia.mediawiki4s.cats.syntax.{*, given}` brings in the `ApiRuntime` for any `cats.effect.Async` and `pager.stream`, an fs2 `Stream`; the stream method needs only `cats.Functor[F]`.
- `zio`: the same for `Task` (`ua.org.wikimedia.mediawiki4s.zio.syntax.{*, given}`) with `pager.zstream`.
- `pekko`: `ua.org.wikimedia.mediawiki4s.pekko.syntax.*` adds `pager.source`, a pekko-stream `Source`, to a `Pager[Future, A]`.
- `ox`: `import ua.org.wikimedia.mediawiki4s.ox.syntax.*` adds `pager.flow`, an ox `Flow` over a `Pager[Identity, A]`; the runtime is core's `identityRuntime` on the sync backend, and a failure caused by an interrupt (ox's cancellation) is never retried. sttp's own `ox` module is not used.

The effect-library adapters (`cats`, `zio`, `pekko`, `ox`) live in `api/integrations/{name}/`; the unpublished project `integrations` aggregates them, and `api` aggregates it.

Scala 3 wildcard imports skip givens, so the cats and zio imports need `{*, given}`. A new module binding adds no stream code: the adapters are written once per effect library, over `Pager`.
