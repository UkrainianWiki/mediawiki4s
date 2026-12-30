# mediawiki4s-cache

[How to depend on it](../../README.md#install).

## Keeping answers

`mediawiki4s-cache` keeps a wiki's answers in a folder, so that a program that is run again asks only for what it has not asked within the time you choose:

```scala
import java.nio.file.Path
import scala.concurrent.duration.*
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.cache.AnswerCache
import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}

val answers = AnswerCache(Path.of("answers"), 1.day)
val config = WikiConfig.forHost("en.wikipedia.org")
val wiki = Wiki(config, answers.over(DefaultSyncBackend()))
println(wiki.site.info.namespaces.size) // a second run within a day sends nothing
```

Only answers to reads are kept: no error, no write, no login, and nothing sent with a token or a password. An answer to an account is given to that account only. An answer is as old as it is, so do not give such a wiki to code that must see the wiki as it is now: `wiki.pages.edit` and `save` read the page before they write it. The files may name accounts; only you can read them, and nothing removes them but you. For now it takes the blocking backend only. It brings the slf4j API: a program without a logger that wants no line about that adds `slf4j-nop`.
