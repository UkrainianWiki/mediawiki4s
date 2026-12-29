# Decisions and gaps of the wikitext server

`mediawiki4s-wikitext-server` puts [the API](../api/DECISIONS.md) behind HTTP. It is a program, not a library, and is not published.

## HTTP

- **The JDK's own server** (`com.sun.net.httpserver`), a virtual thread for each request; pages are made on threads of their own with 64 MB of stack.
- **A raw `|` in an address is refused** (400), as is any other character that an address may not have, such as a letter that is not percent-encoded: the JDK's server does it before any code of ours. MediaWiki takes them. An encoded `%7C` and a form sent by POST work, which is what Pywikibot, mwclient and mwn send.
- **Any path that ends in `/api.php`** is the API; another is 404.
- **A name that is not the server's own is refused** (421), so that a site cannot reach a server on somebody's computer by a name of its own that leads there. `--host` adds a name.
- **Pages of other sites are refused** (403) unless `--allow-origin` names them. MediaWiki answers them, and the browser hides the answer. `origin=` in the address changes nothing here.
- **Errors have the status 200** and the header `MediaWiki-API-Error`, as MediaWiki's have. The codes that are not MediaWiki's: `mediawiki4s-unsupported`, `mediawiki4s-timeout`, `mediawiki4s-wiki-failed`. When not even an error can be written, since the wiki does not tell about itself, the status is 502.

## Bounds

- 8 MiB for a request; as many pages at once as there are processors, 16 times as many waiting, then `concurrency-limit`; 60 s for a request with its waiting. A page that is given up is interrupted, and its place is free only when it has really ended.
- Pages are made within MediaWiki's limits (`Limits.Default`).

## What is asked of the wiki

- **`action=query` and `action=paraminfo` are passed on**, by POST, three at a time, with nothing of the client's but the parameters. Pywikibot stops without `paraminfo`. Every other action is refused, and so is a request with a parameter that may hold a secret.
- **What a read asks about its user is answered here**: `userinfo` as for somebody who is not logged in, with the address `127.0.0.1`, and of its other properties only `groups` and `rights`; every token is `+\`.
- **An answer that is not one of the API** (a limit of the wiki, a page in HTML) is the error `mediawiki4s-wiki-failed`. The wiki's `Retry-After` is not given on.
- **`--ask-wiki`** gives the wiki's answer where a page has a problem or something is not supported here, and ours when the wiki has none. The text of such a request goes to the wiki.
