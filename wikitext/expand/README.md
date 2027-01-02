# mediawiki4s-wikitext-expand

[How to depend on it](../../README.md#install).

## Expanding templates

`mediawiki4s-wikitext-expand` fills in the templates of a page as MediaWiki 1.47 does it, with its parser functions (`#if`, `#switch`, `#expr`, `padleft`, `fullurl` and so on), without asking the wiki to: the templates come from a `PageSource`. That is a map of texts (`PageSource.of`), one of your own over a dump or a database or, as here, the wiki itself: `LiveWiki`, of `mediawiki4s-wikitext-api`, asks it for templates, links and files and keeps what it was told for 5 minutes (of Wikidata's properties for a day). A source is asked for each template at every page, one after another, so let one of your own keep its answers; for many pages take the templates from a dump. Use one `Expander` for all pages of a wiki: it keeps the templates that it has taken apart. This finds the categories of a page with those that its templates add:

```scala
import java.time.Instant
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}
import ua.org.wikimedia.mediawiki4s.api.RetryPolicy
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.api.LiveWiki
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Expander

val wiki = Wiki("en.wikipedia.org")
val commons = Wiki("commons.wikimedia.org") // has the tables that modules read
// has the items of pages, which wait neither for the lag of its query service nor for long
val ofItems = WikiConfig
  .forHost("www.wikidata.org")
  .copy(maxLag = None, retry = RetryPolicy(maxAttempts = 2))
val wikidata = Wiki(ofItems, DefaultSyncBackend())
val live = LiveWiki(wiki, commons, wikidata)
val expander = Expander(live.site, live.source)

val title = PageTitle("Example")
val text = wiki.pages.text(title).fold("")(_.content)
val page = expander.expand(title, text, Instant.now())
println(page.categories.map(_.name)) // those that templates add too
println(page.problems.map(_.kind)) // what could not be expanded, as NoFunction(invoke)
```

No page makes it fail. A call that needs what the module does not have stays in the text as it is written, and `problems` tells which call and why: Lua modules (`#invoke`), which [another module](../lua/README.md#running-lua-modules) runs, Wikidata, the pages of a namespace (`{{PAGESINNAMESPACE:}}`), the gender that an account has told of itself, and `grammar` in a language whose cases MediaWiki has in a program (Finnish, Hungarian, Armenian). What the wiki counts (`{{NUMBEROFARTICLES}}`), the pages of a category (`{{PAGESINCATEGORY:}}`), the protections of pages and when a page was saved are asked of the `PageSource`, when a page needs them; of the page itself the last comes with its state (`PageState.Saved(id, made = …)`). Numbers, plurals and dates are written in every language that MediaWiki knows. Parts of other pages (`{{#lst:}}`, `{{#lstx:}}`, `{{#lsth:}}`) are put in on a wiki that has them. Only what the `PageSource` throws comes through. `used` tells which pages the text was made of, with their revisions, so that you know when to make it again. The addresses of pages of other wikis and the names of special pages come from the `ExpansionSite` too (`interwiki` and `specialPages`, which `LiveWiki` loads): a prefix or a special page that it does not have is a problem. A message of the interface that a page names (`{{int:…}}`) is asked of the `PageSource` (`messages`) when the `ExpansionSite` does not have it. `ExpansionSite` also takes texts of the wiki's interface: those of `ExpansionSite.MessageKeys`, the names of months and days and MediaWiki's notices of errors, which `LiveWiki` loads, and those that pages ask for by `{{int:…}}`. Without them the notices are in English. Tags such as `<ref>` are kept, not rendered. Where the module does otherwise than MediaWiki is in [its list of decisions](DECISIONS.md).
