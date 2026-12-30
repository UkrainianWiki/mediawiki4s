# Effect libraries

One artifact for each: `mediawiki4s-cats`, `mediawiki4s-zio`, `mediawiki4s-pekko` and `mediawiki4s-ox`. [How to depend on it](../../README.md#install).

## Streaming

The same pagers become streams with the adapter of your effect library. With cats-effect (`mediawiki4s-cats`):

```scala
import cats.effect.IO
import cats.effect.unsafe.implicits.global
import sttp.client4.httpclient.cats.HttpClientCatsBackend
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.cats.syntax.{*, given}
import ua.org.wikimedia.mediawiki4s.modules.CategoryMembers
import ua.org.wikimedia.mediawiki4s.title.Category

val titles = HttpClientCatsBackend.resource[IO]().use { backend =>
  val wiki = Wiki("commons.wikimedia.org", backend)
  wiki
    .pager(CategoryMembers(Category("Example files")))
    .stream
    .map(_.title)
    .take(100)
    .compile
    .toList
}
println(titles.unsafeRunSync())
```

With ZIO, `import ua.org.wikimedia.mediawiki4s.zio.syntax.{*, given}` adds `pager.zstream`. With pekko, `import ua.org.wikimedia.mediawiki4s.pekko.syntax.*` adds `pager.source`, a `Source` over a `Pager[Future, A]`. With ox, `import ua.org.wikimedia.mediawiki4s.ox.syntax.*` adds `pager.flow`, an ox `Flow` over a `Pager[Identity, A]`.
