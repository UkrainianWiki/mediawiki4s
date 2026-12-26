package ua.org.wikimedia.mediawiki4s.examples

/** The README's snippet of kept answers. Compiled, never run. */
object Answers:

  def kept(): Unit =
    import java.nio.file.Path
    import scala.concurrent.duration.*
    import sttp.client4.DefaultSyncBackend
    import ua.org.wikimedia.mediawiki4s.cache.AnswerCache
    import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}

    val answers = AnswerCache(Path.of("answers"), 1.day)
    val config = WikiConfig.forHost("en.wikipedia.org")
    val wiki = Wiki(config, answers.over(DefaultSyncBackend()))
    println(wiki.site.info.namespaces.size) // a second run within a day sends nothing
