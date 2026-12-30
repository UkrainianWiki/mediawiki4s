# mediawiki4s-pageviews

[How to depend on it](../../README.md#install).

## Page views

`mediawiki4s-pageviews` reads how often the pages of a Wikimedia wiki were viewed, from both of Wikimedia's sources. `PageviewsApi` asks the [analytics API](https://doc.wikimedia.org/generated-data-platform/aqs/analytics-api/) for a page's or a wiki's views over some days, or a month's or a day's 1,000 most viewed pages. `Dumps` reads the [`pageview_complete` dumps](https://dumps.wikimedia.org/other/pageview_complete/readme.html), which count every page, not only the first 1,000: a file holds every wiki (4 to 5 GB for a month), so `Dumps` downloads only the wiki's part of it, by byte ranges, and keeps those lines and their counts in a folder (`SliceStore`), reading the network again only when Wikimedia publishes the file anew. With `DumpSource.fromEnv()`, as here, the same program reads the mounted files on Toolforge where they lie; `DumpSource.site(sys.env)` always takes the site ([more](../README.md#the-site-or-a-folder)). It is blocking code, on a synchronous sttp backend.

```scala
import java.time.{LocalDate, YearMonth}
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.dumps.{DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.pageviews.*

val http = Http(DefaultSyncBackend())
val (from, to) = (LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31))
println(PageviewsApi(http).total("uk.wikipedia", Agent.User, from, to))
val dumps = Dumps(http, SliceStore(SliceStore.defaultFolder(sys.env)), DumpSource.fromEnv())
val december = DumpFile(DumpSpan.Month(YearMonth.of(2025, 12)), Agent.User)
dumps.counts("uk.wikipedia", december).pages.top(10).foreach(page => println(page.title))
```

The requests carry the User-Agent of `MEDIAWIKI4S_USER_AGENT`, as the client's do; Wikimedia asks for a way to reach the operator in it. `Http`, the client both sources share, comes from `mediawiki4s-dumps`, which also reads the wikis' database dumps ([their README](../README.md#database-dumps)). [The popular-articles bot](../../bots/popular/README.md) is built on it.
