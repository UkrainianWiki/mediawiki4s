# Decisions and gaps of the wikitext server

`mediawiki4s-wikitext-server` puts [the API](../api/DECISIONS.md) behind HTTP. It is a program, not a library, and is not published.

## HTTP

- **Jetty 12.1, its core without servlets** (five files, 2.3 MB), a virtual thread for each request; pages are made on threads of their own with 64 MB of stack. The JDK's own server (`com.sun.net.httpserver`) refuses a raw `|`, letters that are not percent-encoded and a lone `%` in an address, all of which MediaWiki takes. It also reads bodies inside `synchronized`, so on Java 21 as many unfinished uploads as there are processors held every virtual thread and stopped it. Of fifteen servers tried on 2026-12-29 with the same raw requests, Jetty alone took all of them with its default settings. Netty was the next best, with more of HTTP left to us; http4s's Blaze and Ember, Cask, Pekko HTTP, Tapir, Helidon, Undertow and Tomcat refuse some of these addresses, and ZIO HTTP runs on Netty with an effect system.
- **Forms are read as PHP reads them**: a `%` that begins no code stands for itself, of a name given twice the last counts, a part with a file name is no parameter, more than 1,000 parameters are refused (PHP leaves out the rest).
- **Any path that ends in `/api.php`** is the API; another is 404.
- **A name that is not the server's own is refused** (421), so that a site cannot reach a server on somebody's computer by a name of its own that leads there. `--host` adds a name.
- **Pages of other sites are refused** (403) unless `--allow-origin` names them. MediaWiki answers them, and the browser hides the answer. A browser tells them by `Origin`, and for a picture or a link by `Sec-Fetch-Site`; one that sends neither (made before 2023, or asking a server on another computer over plain HTTP) can still be made to ask by a page of another site, which cannot read the answer. `origin=` in the address changes nothing here.
- **Errors have the status 200** and the header `MediaWiki-API-Error`, as MediaWiki's have. The codes that are not MediaWiki's: `mediawiki4s-unsupported`, `mediawiki4s-timeout`, `mediawiki4s-wiki-failed`. When not even an error can be written within 2 s, since the wiki does not tell about itself, the status is 502.

## Bounds

- 8 MiB for a request (a client that sends far more may see the connection closed instead of the 413), 128 MiB for all that are held at the same time (then 503), 32 KiB for an address with its headers, 1,000 connections, 30 s of silence of a client. As many pages at once as there are processors, 16 times as many waiting, then `concurrency-limit`; 60 s for a request with its waiting. A page that is given up is interrupted, and its place is free only when it has really ended.
- The wiki is tried three times at most, a few seconds apart. Requests that are passed on take the places of pages while they wait, so a slow wiki slows pages too.
- What the wiki told is kept for 5 minutes, and what Wikidata told of its properties for a day: 20,000 texts at most, and as many states of links, files and tables each. Its settings and messages are asked for once, so a change of them needs a restart.
- Wikidata is given 10 s for a whole answer, to its last byte, and is tried twice; pages made at the same time wait for the same answer, so that a page is there within its time when Wikidata is not; it then lacks what comes from there and says so ([how](../api/DECISIONS.md#the-items-of-wikidata-liveentities)). Its whole items may take 64 MB, more only while one page takes more, and its whole properties another 64 MB.
- Pages are made within MediaWiki's limits (`Limits.Default`).

## What is asked of the wiki

- **Wikidata and Commons are asked too**, for items and for tables, with nothing of the client's but what its page names: a text that asks for an item sends its id, or the label of a property, to Wikidata.
- **So is `upload.wikimedia.org`**, whether it has the pictures of a page's timelines: it is sent the names that follow from their texts.
- **`action=query` and `action=paraminfo` are passed on**, by POST, three at a time, with nothing of the client's but the parameters. Pywikibot stops without `paraminfo`. Every other action is refused, and so is a request with a parameter that may hold a secret, or with a name of other characters than letters, digits, `_` and `-`: PHP drops a space before a name and cuts it at a NUL, so the wiki would read a parameter that was not seen here.
- **What a read asks about its user is answered here**: `userinfo` as for somebody who is not logged in, with the address `127.0.0.1`, and of its other properties only `groups` and `rights`; every token of MediaWiki's own types is `+\`, another type gives none and no warning. `globaluserinfo` without `guiuser` tells the server's address and is refused. `assert` is left to the wiki, which nobody is logged in to.
- **Gap:** should the server's address be blocked on the wiki, `prop=info` with `intestactionsdetail=full` may tell it in the reason.
- **An answer that is not one of the API** (a limit of the wiki, a page in HTML) is the error `mediawiki4s-wiki-failed`. The wiki's `Retry-After` is not given on.
- **`--ask-wiki`** gives the wiki's answer where a page has a problem or something is not supported here, and ours when the wiki has none. The text of such a request goes to the wiki. A text with `~~~` that is to be saved is not asked, since the wiki would sign with the server's address; `{{REVISIONUSER}}` in such a text, or in a preview, may still show it.
