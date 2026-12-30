# api/cache

`mediawiki4s-cache`, package `cache`: a wiki's answers kept in a folder ([README](README.md), [the design](../../docs/superpowers/specs/2026-12-25-answer-cache-design.md); decisions and gaps in [DECISIONS.md](DECISIONS.md)). It is on `core` and sttp's `caching-backend`, and a module of its own because that brings jsoniter-scala and the slf4j API.

`AnswerCache` is what a program uses. The rest is private:

- **`AskedRead`: which requests may be kept.** A GET, or a POST with the pipeline's `Promise-Non-Write-API-Action`. Never one without `action`, or with a parameter, an action or a `meta` value that `ApiRequest.isSecret` names, with `meta=userinfo` or `authmanagerinfo`, or with `random`. One with `assert` or an `Authorization` header only when `assertuser` names the account, which is then in the key. The key is the endpoint and the sorted parameters without `maxlag`.
- **`AnswerRules`: which answers.** Only a whole JSON object without `errors` or `error`, of status 200 without `MediaWiki-API-Error`; none of its headers is kept.
- **`AnswerFolder`: a file for each**, with the time of asking. A change of the form takes a new `Format`. One that cannot be written is left out, and one that does not read whole is asked for anew.
- **`KeptFile`** writes a file whole or not at all, readable by its owner only. The metrics bot's kept files use it too.
