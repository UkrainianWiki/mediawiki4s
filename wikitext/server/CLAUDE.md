# wikitext/server

`wikitextServer` (package `wikitext.server`, on `wikitextApi` and `cli`, unpublished): the API behind HTTP, the command `wikitext-server --wiki uk.wikipedia.org` ([decisions, gaps and all bounds](DECISIONS.md)).

A request goes from `ApiServer` (Jetty's core) to `Requests`, which checks its host, its origin and its size and has it answered by the port `Answers` within `Workers`' bounds: `PassOn` passes reads on to the wiki, `AskWiki` (with `--ask-wiki`) asks it for what is not whole here, both through `AskedWiki`, and `WikitextApi` answers the rest. `CommandLine` and `Main` start them over a `LiveWiki`, which gives Wikidata a shorter time for its whole answer (`Hurried`).

`sbt wikitextServer/assembly` writes `wikitext/server/target/mediawiki4s-wikitext-server.jar`, which CI's build job builds and starts.
