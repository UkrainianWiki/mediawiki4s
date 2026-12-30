# mediawiki4s-wikitext-api

[How to depend on it](../../README.md#install).

## Answering as the API

`mediawiki4s-wikitext-api` answers `action=parse` and `action=expandtemplates` as the API of MediaWiki 1.47 does, with its parameters, warnings and errors and in both versions of its JSON, so that what is written for a wiki can use [the renderer](../html/README.md) instead. It takes the parameters of a request and gives the answer; there is no HTTP server in it. Give it a `ServedWiki`: `LiveWiki`, as here with the `live` of [Expanding templates](../expand/README.md#expanding-templates), or one of your own, which has the `ExpansionSite`, `PageRules` and `PageSource` of [the renderer](../html/README.md) and the saved texts of pages. `LiveWiki` asks for the templates that a page is known to have in one go before the page is rendered (`expect`), and for a page that a request names anew each time. It also asks Wikidata for the items that the page takes something from: use its `scripting` rather than a `LuaModules` of your own, which has none. When Wikidata does not answer the page is there without them, with problems that say so.

```scala
import java.time.Instant
import ua.org.wikimedia.mediawiki4s.wikitext.api.WikitextApi
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Limits

val api = WikitextApi(live, live.scripting, Limits.Default, () => Instant.now())
val answer = api.answer(
  Vector(
    "action" -> "parse",
    "format" -> "json",
    "formatversion" -> "2",
    "contentmodel" -> "wikitext",
    "text" -> "== History ==\nSee [[Example]]."
  )
)
println(answer.json("parse")("text").str)
println(answer.problems.map(_.kind)) // what is not as the wiki would show it
```

Every parameter that MediaWiki knows is read by its rules. One that is not supported is refused with the code `mediawiki4s-unsupported`, and not left out in silence, but for a few that the list below names: Parsoid's HTML, skins, parse trees, reports of limits, and signatures in a text that is to be saved are refused. What of a page is not as the wiki would show it is told in the answer too, by a warning with the code `mediawiki4s-notrendered`. A `ServedWiki` of your own should load the messages of `WikitextApi.MessageKeys` instead of those of `ExpansionSite.MessageKeys`, so that the box of categories and the page of a redirect are in the wiki's language. Whoever sends a request can have any page rendered that the `ServedWiki` gives, so give it only what they may read. Where the answers differ from MediaWiki's is in [the module's list of decisions](DECISIONS.md).

The same over HTTP is a program of its own, for tools that know only the address of an API ([its decisions and gaps](../server/DECISIONS.md)):

```bash
sbt wikitextServer/assembly
java -jar wikitext/server/target/mediawiki4s-wikitext-server.jar --wiki uk.wikipedia.org
curl 'http://127.0.0.1:8100/w/api.php?action=expandtemplates&format=json&prop=wikitext&text=%7B%7Blc:ABC%7D%7D'
```

It listens for this computer alone unless `--listen` says otherwise, makes the pages itself with the templates of the wiki, and passes `action=query` and `action=paraminfo` on to the wiki without anything about who asks. A page of another site that a browser shows may ask it only when `--allow-origin` names that site. `--ask-wiki` gives the wiki's own answer where a page cannot be made whole here.
