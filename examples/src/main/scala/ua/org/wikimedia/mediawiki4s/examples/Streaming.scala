package ua.org.wikimedia.mediawiki4s.examples

/** The streaming snippet of `api/integrations/README.md`. Compiled, never run. */
object Streaming:

  def titles(): Unit =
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
